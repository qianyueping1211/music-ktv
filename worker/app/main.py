import hashlib
import json
import os
import queue
import re
import shutil
import subprocess
import tempfile
import threading
import time
from collections import deque
from pathlib import Path
from typing import Any, Dict, List, Optional

import httpx

from . import igeba
from fastapi import FastAPI, HTTPException, Query
from pydantic import BaseModel

SERVER_URL = os.getenv("SERVER_URL", "http://music-ktv-server:8080").rstrip("/")
DOWNLOADS_DIR = Path(os.getenv("DOWNLOADS_DIR", "/data/downloads"))
KTV_DIR = Path(os.getenv("KTV_DIR", "/data/ktv"))
CACHE_DIR = Path(os.getenv("CACHE_DIR", "/data/cache"))
DEMUCS_MODEL = os.getenv("DEMUCS_MODEL", "htdemucs")
OMP_THREADS = os.getenv("OMP_NUM_THREADS", "4")

app = FastAPI(title="Music KTV Media Worker", version="1.0.0")

job_queue: "queue.Queue[Dict[str, Any]]" = queue.Queue()
jobs_state: Dict[str, Dict[str, Any]] = {}
cancelled_jobs: set = set()
active_procs: Dict[str, subprocess.Popen] = {}
proc_lock = threading.Lock()


def parse_ytdlp_progress(line: str) -> Optional[int]:
    m = re.search(r"\[download\]\s+(\d+(?:\.\d+)?)%", line or "")
    if not m:
        return None
    try:
        return max(0, min(100, int(float(m.group(1)))))
    except ValueError:
        return None


def is_cancelled(job_id: str) -> bool:
    return job_id in cancelled_jobs


def run_cancellable(job_id: str, cmd: List[str], env: Optional[Dict[str, str]] = None) -> subprocess.CompletedProcess:
    proc = subprocess.Popen(cmd, env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    with proc_lock:
        active_procs[job_id] = proc
    try:
        out, err = proc.communicate()
        return subprocess.CompletedProcess(cmd, proc.returncode, out, err)
    finally:
        with proc_lock:
            active_procs.pop(job_id, None)


class DownloadJobRequest(BaseModel):
    job_id: str
    url: str
    title: str = ""
    artist: str = ""
    source: str = "bilibili"
    auto_separate: bool = True
    cookie: str = ""
    proxy: str = ""


class SeparateJobRequest(BaseModel):
    job_id: str
    song_id: str
    file_path: str
    media_type: str = "audio"
    title: str = ""


def sanitize_filename(name: str, max_len: int = 80) -> str:
    cleaned = re.sub(r'[\\/:*?"<>|\r\n\t]+', " ", name or "").strip()
    cleaned = re.sub(r"\s+", " ", cleaned)
    return (cleaned[:max_len] or "untitled").strip()


def song_id_from_path(file_path: str) -> str:
    normalized = os.path.normpath(file_path)
    return hashlib.sha1(normalized.encode("utf-8")).hexdigest()[:16]


def post_callback(payload: Dict[str, Any]) -> None:
    jobs_state[payload["job_id"]] = payload
    if not SERVER_URL:
        return
    # The server also reconciles missing callbacks using the worker snapshot.
    for attempt in range(3 if payload["status"] in ("completed", "failed", "cancelled") else 1):
        try:
            httpx.post(f"{SERVER_URL}/api/internal/task-callback", json=payload, timeout=8.0).raise_for_status()
            return
        except httpx.HTTPError:
            if attempt < 2 and payload["status"] != "running":
                time.sleep(1 + attempt)


def parse_bili_duration(raw: Any) -> int:
    if isinstance(raw, (int, float)):
        return int(raw)
    s = str(raw or "").strip()
    if not s:
        return 0
    parts = [int(p) for p in s.split(":") if p.isdigit()]
    if len(parts) == 2:
        return parts[0] * 60 + parts[1]
    if len(parts) == 3:
        return parts[0] * 3600 + parts[1] * 60 + parts[2]
    return int(s) if s.isdigit() else 0


def strip_html_tags(s: str) -> str:
    return re.sub(r"<[^>]+>", "", s or "").strip()


KTV_BOOST_RE = re.compile(r"(ktv|伴奏|伴唱|消音|卡拉ok|karaoke|\bmv\b|纯享|原版|歌词)", re.IGNORECASE)


def filter_and_rank_search_items(items: List[Dict[str, Any]], query: str, limit: int) -> List[Dict[str, Any]]:
    tokens = [t for t in re.split(r"\s+", (query or "").strip().lower()) if t]
    if not tokens:
        return items[:limit]

    def haystack(it: Dict[str, Any]) -> str:
        return f"{it.get('title', '')} {it.get('uploader', '')}".lower()

    matched = [it for it in items if all(tok in haystack(it) for tok in tokens)]
    if not matched and len(tokens) > 1:
        sig = [t for t in tokens if len(t) >= 2] or tokens
        matched = [it for it in items if any(tok in haystack(it) for tok in sig)]

    matched.sort(key=lambda it: 0 if KTV_BOOST_RE.search(str(it.get("title") or "")) else 1)
    return matched[:limit]


def search_bilibili_api(query: str, limit: int = 12) -> List[Dict[str, Any]]:
    headers = {
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36",
        "Referer": "https://search.bilibili.com/",
    }
    with httpx.Client(headers=headers, timeout=12.0, follow_redirects=True) as client:
        # Obtain buvid3 cookie from bilibili homepage to avoid 412 risk control
        client.get("https://www.bilibili.com/")
        resp = client.get(
            "https://api.bilibili.com/x/web-interface/search/type",
            params={
                "search_type": "video",
                "keyword": query.strip(),
                "page": 1,
                "page_size": 20,
            },
        )
        resp.raise_for_status()
        payload = resp.json()
        if payload.get("code") != 0:
            raise RuntimeError(f"bilibili api error: {payload.get('message')}")
        results = (payload.get("data") or {}).get("result") or []
        items: List[Dict[str, Any]] = []
        for r in results:
            bvid = str(r.get("bvid") or "")
            if not bvid:
                continue
            pic = str(r.get("pic") or "")
            if pic.startswith("//"):
                pic = "https:" + pic
            items.append(
                {
                    "id": bvid,
                    "title": strip_html_tags(str(r.get("title") or "未知标题")),
                    "uploader": str(r.get("author") or ""),
                    "duration": parse_bili_duration(r.get("duration")),
                    "thumbnail": pic,
                    "url": f"https://www.bilibili.com/video/{bvid}",
                    "source": "bilibili",
                }
            )
        return filter_and_rank_search_items(items, query, limit)


def normalize_search_entries(entries: List[Dict[str, Any]], source: str) -> List[Dict[str, Any]]:
    items = []
    for e in entries or []:
        if not e:
            continue
        url = e.get("webpage_url") or e.get("url") or ""
        if source == "youtube" and url and not url.startswith("http"):
            url = f"https://www.youtube.com/watch?v={url}"
        items.append(
            {
                "id": str(e.get("id") or ""),
                "title": str(e.get("title") or "未知标题"),
                "uploader": str(e.get("uploader") or e.get("channel") or ""),
                "duration": int(e.get("duration") or 0),
                "thumbnail": str(e.get("thumbnail") or ""),
                "url": url,
                "source": source,
            }
        )
    return items


def run_separator(job_id, cmd, env, timeout=7200):
    """Read tqdm without blocking Demucs on a slow callback or waiting forever on a silent process."""
    proc = subprocess.Popen(cmd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, errors="replace")
    with proc_lock:
        active_procs[job_id] = proc
    tail = deque(maxlen=8)
    percent = 0

    def consume():
        nonlocal percent
        for line in proc.stdout:
            tail.append(line.strip()[-300:])
            # Ignore the model download bar, whose units are bytes.
            match = re.search(r"(\d{1,3})%\|.*\|\s*[\d.]+/[\d.]+\s*\[", line)
            if match:
                percent = max(percent, min(100, int(match[1])))

    reader = threading.Thread(target=consume, daemon=True)
    reader.start()
    started = last = time.monotonic()
    reported = 0
    try:
        while proc.poll() is None:
            if is_cancelled(job_id):
                raise RuntimeError("cancelled")
            now = time.monotonic()
            elapsed = int(now - started)
            if elapsed >= timeout:
                raise RuntimeError("AI 分离超时，请检查模型下载和 NAS 负载后重试")
            if now - last >= 15 or (percent > reported and now - last >= 2):
                state = jobs_state.get(job_id)
                if state:
                    start = 62 if state["type"] == "download" else 15
                    label = f"AI 分离 {percent}%" if percent else "准备模型与音频"
                    post_callback({**state, "progress": start + (87-start)*percent//100,
                                   "message": f"{label} · 已用 {elapsed//60}分{elapsed%60:02d}秒"})
                last, reported = now, percent
            try:
                proc.wait(timeout=1)
            except subprocess.TimeoutExpired:
                pass
    finally:
        if proc.poll() is None:
            proc.kill()
        proc.wait()
        reader.join(timeout=2)
        if not reader.is_alive():
            proc.stdout.close()
        with proc_lock:
            active_procs.pop(job_id, None)
    if proc.returncode:
        raise RuntimeError("Demucs 分离失败：" + " ".join(tail)[-180:])
    if job_id in jobs_state and not is_cancelled(job_id):
        post_callback({**jobs_state[job_id], "progress": 88, "message": "正在编码人声和伴奏"})


def run_demucs_two_stems(input_path: Path, stems_out_dir: Path, job_id: str = "") -> bool:
    stems_out_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="ktv_demucs_") as tmp:
        tmp_dir = Path(tmp)
        env = os.environ.copy()
        env["OMP_NUM_THREADS"] = OMP_THREADS
        env["MKL_NUM_THREADS"] = OMP_THREADS

        cmd = [
            "python3",
            "-m",
            "demucs",
            "--two-stems=vocals",
            "-n",
            DEMUCS_MODEL,
            "-o",
            str(tmp_dir),
            str(input_path),
        ]
        run_separator(job_id, cmd, env)
        if is_cancelled(job_id):
            raise RuntimeError("cancelled")

        model_dir = tmp_dir / DEMUCS_MODEL
        stem_folder = next((p for p in model_dir.iterdir() if p.is_dir()), None)
        if not stem_folder:
            raise RuntimeError("demucs output folder not found")

        vocals_wav = stem_folder / "vocals.wav"
        no_vocals_wav = stem_folder / "no_vocals.wav"
        if not vocals_wav.exists() or not no_vocals_wav.exists():
            raise RuntimeError("demucs vocals/no_vocals wav missing")

        # Encode to compact, fast-seeking AAC .m4a for TV dual-track playback
        for src, dst_name in [(vocals_wav, "vocals.m4a"), (no_vocals_wav, "instrumental.m4a")]:
            dst = stems_out_dir / dst_name
            ff = subprocess.run(
                [
                    "ffmpeg",
                    "-y",
                    "-i",
                    str(src),
                    "-c:a",
                    "aac",
                    "-b:a",
                    "192k",
                    "-movflags",
                    "+faststart",
                    str(dst),
                ],
                capture_output=True,
                text=True,
                timeout=600,
            )
            if ff.returncode != 0:
                raise RuntimeError(f"ffmpeg encode {dst_name} failed: {ff.stderr[-300:]}")
    return True


def mux_dual_track_video(video_path: Path, instrumental_path: Path) -> Path:
    dual_path = video_path.with_suffix(".mp4")
    with tempfile.TemporaryDirectory(dir=video_path.parent) as tmp:
        output = Path(tmp) / "muxed.mp4"
        cmd = [
            "ffmpeg",
            "-y",
            "-i",
            str(video_path),
            "-i",
            str(instrumental_path),
            "-map",
            "0:v:0",
            "-map",
            "0:a:0",
            "-map",
            "1:a:0",
            "-c:v",
            "copy",
            "-c:a",
            "aac",
            "-b:a",
            "192k",
            "-metadata:s:a:0",
            "title=Original",
            "-metadata:s:a:1",
            "title=Accompaniment",
            "-movflags",
            "+faststart",
            str(output),
        ]
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=900)
        if res.returncode != 0:
            raise RuntimeError(f"ffmpeg mux dual-track failed: {res.stderr[-300:]}")
        output.replace(dual_path)
    return dual_path


def _igeba_target_dir(artist: str, number: str) -> Path:
    artist_name = sanitize_filename(artist.strip(), 40) if artist and artist.strip() else "未知歌手"
    if not artist_name:
        artist_name = "未知歌手"
    if KTV_DIR and KTV_DIR.is_dir():
        try:
            folder = KTV_DIR / artist_name
            folder.mkdir(parents=True, exist_ok=True)
            probe_file = folder / f".music_ktv_write_test_{os.getpid()}"
            probe_file.write_bytes(b"")
            probe_file.unlink(missing_ok=True)
            return folder
        except OSError as exc:
            print(f"[igeba] KTV_DIR ({KTV_DIR}) not writable ({exc}), falling back to DOWNLOADS_DIR")
    folder = DOWNLOADS_DIR / "igeba" / number
    folder.mkdir(parents=True, exist_ok=True)
    return folder


def _probe_igeba_tracks(job_id: str, media: Path) -> bool:
    probe = run_cancellable(job_id, [
        "ffprobe", "-v", "error", "-protocol_whitelist", "file", "-f", "matroska",
        "-show_entries", "stream=codec_type", "-of", "json", str(media),
    ])
    if probe.returncode:
        raise igeba.IgebaError("无法读取 MKV")
    tracks = [s.get("codec_type") for s in json.loads(probe.stdout)["streams"]]
    if "video" not in tracks or "audio" not in tracks:
        raise igeba.IgebaError("MV 缺少视频或音频轨")
    return tracks.count("audio") >= 2


def process_igeba(req: DownloadJobRequest) -> None:
    previous = -1

    def report(value, message="正在下载 i歌霸 MV", status="running", **fields):
        nonlocal previous
        if value == previous and status == "running":
            return
        previous = value
        post_callback(dict(job_id=req.job_id, type="download", title=req.title, source="igeba",
                           status=status, progress=value, message=message, **fields))

    try:
        if not re.fullmatch(r"igeba:[0-9]{1,16}", req.url):
            raise igeba.IgebaError("无效的 i歌霸编号")
        number = req.url.split(":")[1]
        folder = _igeba_target_dir(req.artist, number)
        base = sanitize_filename(f"{req.artist} - {req.title}" if req.artist else req.title, 54)
        target = folder / f"{base}.mkv"
        # Reuse old downloads so a naming change does not invalidate library entries.
        legacy_dual = folder / f"{base} [igeba] [dual].mkv"
        legacy_single = folder / f"{base} [igeba].mkv"
        if target.is_file():
            dual_track = _probe_igeba_tracks(req.job_id, target)
        elif legacy_dual.is_file() or legacy_single.is_file():
            target = legacy_dual if legacy_dual.is_file() else legacy_single
            dual_track = target == legacy_dual
        else:
            report(0, "正在解析 i歌霸歌曲")
            with tempfile.TemporaryDirectory(dir=folder) as tmp:
                part = Path(tmp) / "media.part"
                igeba.download(number, part, lambda: is_cancelled(req.job_id), report)
                dual_track = _probe_igeba_tracks(req.job_id, part)
                if not is_cancelled(req.job_id):
                    part.replace(target)
        if is_cancelled(req.job_id):
            raise igeba.IgebaError("已取消")
        report(100, "i歌霸 MV 已入库", "completed", song_id=song_id_from_path(str(target)),
               file_path=str(target), dual_track_mv=dual_track, has_stems=False)
    except Exception as exc:
        # Transport exceptions may contain temporary signed URLs.
        if is_cancelled(req.job_id):
            report(0, "已取消", "cancelled")
        else:
            report(0, str(exc) if isinstance(exc, igeba.IgebaError) else "i歌霸下载失败，请检查网络、存储与媒体格式", "failed")


def process_download_job(req: DownloadJobRequest) -> None:
    if is_cancelled(req.job_id):
        post_callback(
            {
                "job_id": req.job_id,
                "type": "download",
                "status": "cancelled",
                "progress": 0,
                "message": "已取消",
                "title": req.title,
                "source": req.source,
            }
        )
        return

    if req.source == "igeba":
        process_igeba(req)
        return

    DOWNLOADS_DIR.mkdir(parents=True, exist_ok=True)
    base_name = sanitize_filename(f"{req.artist} - {req.title}" if req.artist else req.title)
    out_tpl = str(DOWNLOADS_DIR / f"{base_name}.%(ext)s")

    post_callback(
        {
            "job_id": req.job_id,
            "type": "download",
            "status": "running",
            "progress": 2,
            "message": "正在解析并拉取视频流...",
            "title": req.title,
            "source": req.source,
        }
    )

    cmd = [
        "yt-dlp",
        "--no-playlist",
        "--newline",
        "-f",
        "bestvideo[ext=mp4][height<=1080]+bestaudio[ext=m4a]/best[ext=mp4][height<=1080]/best",
        "--merge-output-format",
        "mp4",
        "-o",
        out_tpl,
        req.url,
    ]
    if req.proxy:
        cmd.extend(["--proxy", req.proxy])
    if req.cookie:
        cmd.extend(["--add-header", f"Cookie:{req.cookie}"])

    try:
        proc = subprocess.Popen(
            cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1
        )
        with proc_lock:
            active_procs[req.job_id] = proc

        last_pct = -1
        tail_lines: List[str] = []
        assert proc.stdout is not None
        for line in proc.stdout:
            tail_lines.append(line.strip())
            if len(tail_lines) > 12:
                tail_lines.pop(0)
            pct = parse_ytdlp_progress(line)
            if pct is not None:
                scaled = int(pct * (0.55 if req.auto_separate else 0.95))
                if scaled >= last_pct + 4 or pct == 100:
                    last_pct = scaled
                    post_callback(
                        {
                            "job_id": req.job_id,
                            "type": "download",
                            "status": "running",
                            "progress": max(3, scaled),
                            "message": f"正在下载视频流 {pct}%...",
                            "title": req.title,
                            "source": req.source,
                        }
                    )
        rc = proc.wait()
        with proc_lock:
            active_procs.pop(req.job_id, None)

        if is_cancelled(req.job_id):
            for f in DOWNLOADS_DIR.glob(f"{base_name}.*"):
                f.unlink(missing_ok=True)
            post_callback(
                {
                    "job_id": req.job_id,
                    "type": "download",
                    "status": "cancelled",
                    "progress": 0,
                    "message": "已取消下载",
                    "title": req.title,
                    "source": req.source,
                }
            )
            return

        if rc != 0:
            raise RuntimeError(" | ".join(tail_lines[-4:]) or "yt-dlp failed")

        expected = DOWNLOADS_DIR / f"{base_name}.mp4"
        downloaded = expected
        if not downloaded.exists():
            matches = sorted(
                (p for p in DOWNLOADS_DIR.glob(f"{base_name}.*") if p.suffix.lower() not in {".part", ".ytdl", ".temp"}),
                key=lambda p: p.stat().st_mtime,
                reverse=True,
            )
            if not matches:
                raise RuntimeError("downloaded file not found")
            downloaded = matches[0]

        has_stems = False
        dual_mv = False

        if req.auto_separate:
            post_callback(
                {
                    "job_id": req.job_id,
                    "type": "download",
                    "status": "running",
                    "progress": 62,
                    "message": "下载完成，正在 AI 分离人声与伴奏...",
                    "title": req.title,
                    "source": req.source,
                }
            )
            sid = song_id_from_path(str(downloaded))
            stems_dir = CACHE_DIR / "stems" / sid
            run_demucs_two_stems(downloaded, stems_dir, job_id=req.job_id)
            has_stems = True
            if downloaded.suffix.lower() in {".mp4", ".mkv", ".webm"}:
                post_callback(
                    {
                        "job_id": req.job_id,
                        "type": "download",
                        "status": "running",
                        "progress": 90,
                        "message": "正在封装双音轨 MV...",
                        "title": req.title,
                        "source": req.source,
                    }
                )
                dual_file = mux_dual_track_video(downloaded, stems_dir / "instrumental.m4a")
                if downloaded != dual_file:
                    downloaded.unlink(missing_ok=True)
                downloaded = dual_file
                dual_mv = True

        post_callback(
            {
                "job_id": req.job_id,
                "type": "download",
                "status": "completed",
                "progress": 100,
                "message": "已入库" + ("（含 AI 双音轨伴奏）" if (has_stems or dual_mv) else ""),
                "song_id": song_id_from_path(str(downloaded)),
                "file_path": str(downloaded),
                "title": req.title,
                "source": req.source,
                "has_stems": has_stems,
                "dual_track_mv": dual_mv,
            }
        )
    except Exception as exc:
        if is_cancelled(req.job_id):
            post_callback(
                {
                    "job_id": req.job_id,
                    "type": "download",
                    "status": "cancelled",
                    "progress": 0,
                    "message": "已取消",
                    "title": req.title,
                    "source": req.source,
                }
            )
            return
        post_callback(
            {
                "job_id": req.job_id,
                "type": "download",
                "status": "failed",
                "progress": 0,
                "message": str(exc)[:240],
                "title": req.title,
                "source": req.source,
            }
        )


def process_separate_job(req: SeparateJobRequest) -> None:
    if is_cancelled(req.job_id):
        post_callback(
            {
                "job_id": req.job_id,
                "type": "separate",
                "status": "cancelled",
                "progress": 0,
                "message": "已取消",
                "song_id": req.song_id,
                "title": req.title,
            }
        )
        return

    post_callback(
        {
            "job_id": req.job_id,
            "type": "separate",
            "status": "running",
            "progress": 15,
            "message": "正在使用 Demucs 分离原唱与伴奏...",
            "song_id": req.song_id,
            "title": req.title,
        }
    )
    try:
        src = Path(req.file_path)
        if not src.exists():
            raise FileNotFoundError(f"source file not found: {src}")

        stems_dir = CACHE_DIR / "stems" / req.song_id
        run_demucs_two_stems(src, stems_dir, job_id=req.job_id)

        post_callback(
            {
                "job_id": req.job_id,
                "type": "separate",
                "status": "completed",
                "progress": 100,
                "message": "AI 伴奏分离完成",
                "song_id": req.song_id,
                "title": req.title,
                "has_stems": True,
                "dual_track_mv": False,
            }
        )
    except Exception as exc:
        if is_cancelled(req.job_id):
            post_callback(
                {
                    "job_id": req.job_id,
                    "type": "separate",
                    "status": "cancelled",
                    "progress": 0,
                    "message": "已取消",
                    "song_id": req.song_id,
                    "title": req.title,
                }
            )
            return
        post_callback(
            {
                "job_id": req.job_id,
                "type": "separate",
                "status": "failed",
                "progress": 0,
                "message": str(exc)[:240],
                "song_id": req.song_id,
                "title": req.title,
            }
        )


def worker_loop() -> None:
    while True:
        item = job_queue.get()
        try:
            if item["kind"] == "download":
                process_download_job(item["req"])
            elif item["kind"] == "separate":
                process_separate_job(item["req"])
        except Exception as exc:
            req = item["req"]
            post_callback(dict(job_id=req.job_id, type=item["kind"], status="failed", progress=0,
                               message=f"任务中断 ({type(exc).__name__})", title=req.title))
        finally:
            job_queue.task_done()


threading.Thread(target=worker_loop, daemon=True).start()


@app.get("/health")
def health() -> Dict[str, Any]:
    return {
        "status": "ok",
        "ffmpeg": shutil.which("ffmpeg") is not None,
        "yt_dlp": shutil.which("yt-dlp") is not None,
        "queue_size": job_queue.qsize(),
        "model": DEMUCS_MODEL,
    }


@app.get("/search")
def search(
    q: str = Query(..., min_length=1),
    source: str = Query("bilibili"),
    limit: int = Query(12, ge=1, le=25),
    proxy: str = Query(""),
) -> Dict[str, Any]:
    if source == "bilibili":
        try:
            items = search_bilibili_api(q, limit=limit)
            if items:
                return {"items": items}
        except Exception:
            pass
        # Fallback to yt-dlp without --flat-playlist so titles/thumbnails populate
        query_str = f"bilisearch{min(limit, 8)}:{q.strip()}"
        cmd = ["yt-dlp", "--dump-single-json", "--no-warnings", "--skip-download", query_str]
    else:
        query_str = f"ytsearch{limit}:{q.strip()}"
        cmd = ["yt-dlp", "--dump-single-json", "--flat-playlist", "--no-warnings", query_str]

    if proxy:
        cmd.extend(["--proxy", proxy])
    res = subprocess.run(cmd, capture_output=True, text=True, timeout=30)
    if res.returncode != 0:
        raise HTTPException(status_code=502, detail=res.stderr[-300:] or "yt-dlp search failed")
    data = json.loads(res.stdout or "{}")
    entries = data.get("entries") or []
    return {"items": filter_and_rank_search_items(normalize_search_entries(entries, source), q, limit)}


@app.post("/jobs/download")
def enqueue_download(req: DownloadJobRequest) -> Dict[str, Any]:
    jobs_state[req.job_id] = {"job_id": req.job_id, "status": "queued"}
    job_queue.put({"kind": "download", "req": req})
    return {"queued": True, "job_id": req.job_id}


@app.post("/jobs/separate")
def enqueue_separate(req: SeparateJobRequest) -> Dict[str, Any]:
    jobs_state[req.job_id] = {"job_id": req.job_id, "status": "queued"}
    job_queue.put({"kind": "separate", "req": req})
    return {"queued": True, "job_id": req.job_id}


@app.post("/jobs/{job_id}/cancel")
def cancel_job(job_id: str) -> Dict[str, Any]:
    cancelled_jobs.add(job_id)
    with proc_lock:
        proc = active_procs.get(job_id)
    if proc is not None:
        try:
            proc.terminate()
        except Exception:
            pass
    return {"cancelled": True, "job_id": job_id}


@app.get("/jobs/{job_id}")
def get_job(job_id: str) -> Dict[str, Any]:
    if job_id not in jobs_state:
        raise HTTPException(status_code=404, detail="job not found")
    return jobs_state[job_id]

@app.post("/jobs/status")
def job_snapshot(ids: List[str]):
    # An explicit missing value is distinct from a network error or a pre-upgrade worker.
    return {job_id: jobs_state.get(job_id) for job_id in ids}
