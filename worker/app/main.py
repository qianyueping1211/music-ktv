import hashlib
import json
import os
import queue
import re
import shutil
import subprocess
import tempfile
import threading
from pathlib import Path
from typing import Any, Dict, List, Optional

import httpx
from fastapi import FastAPI, HTTPException, Query
from pydantic import BaseModel

SERVER_URL = os.getenv("SERVER_URL", "http://music-ktv-server:8080").rstrip("/")
DOWNLOADS_DIR = Path(os.getenv("DOWNLOADS_DIR", "/data/downloads"))
CACHE_DIR = Path(os.getenv("CACHE_DIR", "/data/cache"))
DEMUCS_MODEL = os.getenv("DEMUCS_MODEL", "htdemucs")
OMP_THREADS = os.getenv("OMP_NUM_THREADS", "4")

app = FastAPI(title="Music KTV Media Worker", version="1.0.0")

job_queue: "queue.Queue[Dict[str, Any]]" = queue.Queue()
jobs_state: Dict[str, Dict[str, Any]] = {}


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
    try:
        httpx.post(f"{SERVER_URL}/api/internal/task-callback", json=payload, timeout=8.0)
    except Exception:
        pass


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


def run_demucs_two_stems(input_path: Path, stems_out_dir: Path) -> bool:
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
        res = subprocess.run(cmd, env=env, capture_output=True, text=True)
        if res.returncode != 0:
            raise RuntimeError(f"demucs failed: {res.stderr[-400:]}")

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
            )
            if ff.returncode != 0:
                raise RuntimeError(f"ffmpeg encode {dst_name} failed: {ff.stderr[-300:]}")
    return True


def mux_dual_track_video(video_path: Path, instrumental_path: Path) -> Path:
    dual_path = video_path.with_name(f"{video_path.stem} [DUAL].mp4")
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
        str(dual_path),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(f"ffmpeg mux dual-track failed: {res.stderr[-300:]}")
    return dual_path


def process_download_job(req: DownloadJobRequest) -> None:
    DOWNLOADS_DIR.mkdir(parents=True, exist_ok=True)
    base_name = sanitize_filename(f"{req.artist} - {req.title}" if req.artist else req.title)
    tag = f"[{req.source}]"
    out_tpl = str(DOWNLOADS_DIR / f"{base_name} {tag}.%(ext)s")

    post_callback(
        {
            "job_id": req.job_id,
            "type": "download",
            "status": "running",
            "progress": 10,
            "message": "正在下载视频流（无广告）...",
            "title": req.title,
            "source": req.source,
        }
    )

    cmd = [
        "yt-dlp",
        "--no-playlist",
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

    cookie_file: Optional[str] = None
    try:
        if req.cookie:
            # Pass Cookie header directly for Bilibili SESSDATA convenience
            cmd.extend(["--add-header", f"Cookie:{req.cookie}"])

        res = subprocess.run(cmd, capture_output=True, text=True)
        if res.returncode != 0:
            raise RuntimeError(res.stderr[-400:] or "yt-dlp failed")

        expected = DOWNLOADS_DIR / f"{base_name} {tag}.mp4"
        downloaded = expected
        if not downloaded.exists():
            matches = sorted(DOWNLOADS_DIR.glob(f"{base_name} {tag}.*"), key=lambda p: p.stat().st_mtime, reverse=True)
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
                    "progress": 55,
                    "message": "下载完成，正在 AI 分离人声与伴奏...",
                    "title": req.title,
                    "source": req.source,
                }
            )
            sid = song_id_from_path(str(downloaded))
            stems_dir = CACHE_DIR / "stems" / sid
            run_demucs_two_stems(downloaded, stems_dir)
            has_stems = True
            if downloaded.suffix.lower() in {".mp4", ".mkv", ".webm"}:
                dual_file = mux_dual_track_video(downloaded, stems_dir / "instrumental.m4a")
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
                "title": req.title,
                "source": req.source,
                "has_stems": has_stems,
                "dual_track_mv": dual_mv,
            }
        )
    except Exception as exc:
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
    finally:
        if cookie_file and os.path.exists(cookie_file):
            os.unlink(cookie_file)


def process_separate_job(req: SeparateJobRequest) -> None:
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
        run_demucs_two_stems(src, stems_dir)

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
    prefix = "ytsearch" if source == "youtube" else "bilisearch"
    query_str = f"{prefix}{limit}:{q} KTV"
    cmd = ["yt-dlp", "--dump-single-json", "--flat-playlist", "--no-warnings", query_str]
    if proxy:
        cmd.extend(["--proxy", proxy])
    res = subprocess.run(cmd, capture_output=True, text=True, timeout=25)
    if res.returncode != 0:
        raise HTTPException(status_code=502, detail=res.stderr[-300:] or "yt-dlp search failed")
    data = json.loads(res.stdout or "{}")
    entries = data.get("entries") or []
    return {"items": normalize_search_entries(entries, source)}


@app.post("/jobs/download")
def enqueue_download(req: DownloadJobRequest) -> Dict[str, Any]:
    job_queue.put({"kind": "download", "req": req})
    return {"queued": True, "job_id": req.job_id}


@app.post("/jobs/separate")
def enqueue_separate(req: SeparateJobRequest) -> Dict[str, Any]:
    job_queue.put({"kind": "separate", "req": req})
    return {"queued": True, "job_id": req.job_id}


@app.get("/jobs/{job_id}")
def get_job(job_id: str) -> Dict[str, Any]:
    if job_id not in jobs_state:
        raise HTTPException(status_code=404, detail="job not found")
    return jobs_state[job_id]
