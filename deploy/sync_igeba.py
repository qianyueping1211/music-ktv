"""Read public i歌霸 metadata. Never send login credentials or download media."""
import argparse
import hashlib
import json
import os
import re
import shutil
import sqlite3
import tempfile
import time
import urllib.parse
import urllib.request
from contextlib import closing
from datetime import datetime, timezone
from pathlib import Path

from update_catalog import FILES, verify

NAME = "igeba_catalog.db"
SIZE = 1000


def request(command, **params):
    payload = urllib.parse.urlencode(dict(VER="6", CMD=command,
        PARAMS=json.dumps(params, ensure_ascii=False, separators=(",", ":")))).encode()
    req = urllib.request.Request("http://app.ige8.net/cloud.php", data=payload,
                                 headers={"User-Agent": "Mozilla/3.0 (compatible; Indy Library)"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=40) as res:
                doc = json.loads(res.read(16 * 1024 * 1024))
            if int(doc.get("Result", 0)) < 0:
                raise ValueError(f"{command} 被拒绝")
            return doc
        except (OSError, json.JSONDecodeError):
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)


def songs(filters, page, size):
    params = dict(UserId=0, Filter=filters, Page=dict(PageNo=page, PageSize=size))
    if size == SIZE and "Package" not in filters:
        params["Order"] = [{"SongName": 0}]
    return request("GET_SONGS", **params)


def packages(kind, page, size):
    return request("GET_PACGS", PackageType=kind, Filter="", Page=dict(PageNo=page, PageSize=size))


def number(row, field):
    value = str(row[field]).strip()
    if not re.fullmatch("[0-9]{1,16}", value):
        raise ValueError(f"无效编号 {field} {value!r}")
    return value


def pages(fetch, key, expected=None, size=SIZE, previous=None, confirmed=None):
    records = {}
    count = None
    for page in range(1, 10001):
        doc = fetch(page, size)
        if key == "RankId" and "Page" not in doc:
            rows = doc["List"]
            if len(rows) != int(doc["Count"]) or len({number(r,key) for r in rows}) != len(rows):
                raise ValueError("排行榜目录不完整")
            return rows
        total = int(doc["Page"]["RecordCount"])
        last = max(1, int(doc["Page"]["PageCount"]))
        if count is None:
            count = total, last
        if count != (total, last) or (expected is not None and total != expected):
            raise ValueError(f"{key} 同步时目录变化")
        for row in doc["List"]:
            ident = number(row, key)
            if ident in records:
                raise ValueError(f"{key} 重复编号 {ident}")
            records[ident] = row
        if page == last:
            if total == len(records) + 1 and records:
                ids = set(records)
                if confirmed == ids and page > 1:
                    return list(records.values())
                if previous == ids:
                    return list(records.values())
                if previous and len(previous) == total and ids < previous and total >= 4:
                    return pages(fetch, key, total, min(97, total - 2), confirmed=ids)
            if len(records) != total:
                raise ValueError(f"{key} 分页不完整 {len(records)}/{total}")
            return list(records.values())
    raise ValueError("页数异常")


def inspect():
    tags = request("GET_TAGS", TagType=1, TagFor=1, TagTo=2)["Tags"]
    stats = {}
    for lang in sorted(set(tags)):
        head = songs({"LanguageName": lang}, 1, 1)
        count = int(head["Page"]["RecordCount"])
        stats[lang] = [count, number(head["List"][0], "SongNumber") if count else ""]
    if not stats or not sum(v[0] for v in stats.values()):
        raise ValueError("语种目录为空")
    print("语种及曲目数", {k:v[0] for k,v in stats.items()}, flush=True)
    return stats


def collect(stats, previous):
    for lang, (count, _) in stats.items():
        print("获取歌曲", lang, count, flush=True)
        yield "songs", pages(lambda p, s: songs({"LanguageName": lang}, p, s), "SongNumber", count)
    yield "singers", pages(lambda p, s: packages(1, p, s), "SingerId")
    for kind, key in [(3, "PlayId"), (4, "RankId")]:
        lists = pages(lambda p, s: packages(kind, p, s), key)
        if not lists:
            raise ValueError(f"{key} 为空")
        for row in lists:
            ident = number(row, key)
            print("获取歌单", kind, ident, flush=True)
            def fetch(p, s):
                return songs({"Package": {"Type": kind, "Id": ident}}, p, s)
            members = pages(fetch, "SongNumber", previous=previous.get(ident) if kind == 3 else None)
            yield "playlist", (kind, ident, row, members)



def build(db, stats):
    from pypinyin import lazy_pinyin
    from functools import lru_cache

    @lru_cache(maxsize=120000)
    def spelling(text):
        parts = lazy_pinyin(text, errors=lambda text: list(text))
        return ("".join(p[:1] for p in parts).upper(), "".join(parts).upper())

    tables = [*FILES[NAME], "source_singer_songs"]
    old = {t: db.execute(f"SELECT count(*) FROM {t}").fetchone()[0] for t in tables}
    previous = {}
    for ident, song in db.execute("SELECT playlist_number,song_number FROM source_playlist_songs WHERE package_type=3"):
        previous.setdefault(ident, set()).add(song)
    for table in tables:
        db.execute(f"DELETE FROM {table}")
    artists, seen = {}, set()
    playlist_count = 0

    def put_song(row):
        ident = number(row, "SongNumber")
        if ident not in seen:
            title = row["SongName"]
            if not title.strip():
                raise ValueError(f"空歌名 {ident}")
            db.execute("INSERT INTO source_songs VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)", (
                ident, title, row.get("SingerName") or "", row.get("LanguageName") or "",
                row.get("FileName") or "", row.get("Version") or "", int(row.get("Duration") or 0),
                int(row.get("VoiceChannel") or 0), *spelling(title), sum(c.isalnum() for c in title),
                len(seen), row.get("Album") or ""))
            seen.add(ident)
        return ident

    digest = hashlib.sha256()
    for kind, data in collect(stats, previous):
        digest.update(json.dumps(data, ensure_ascii=False, sort_keys=True).encode())
        if kind == "songs":
            for row in data:
                put_song(row)
        elif kind == "singers":
            for index, row in enumerate(data):
                name = row["SingerName"].strip()
                ident = number(row, "SingerId")
                mark = row.get("Mark") or ""
                region = next((r for r in ["大陆", "港台", "日韩", "欧美"] if r in mark), "其他")
                category = "男" if "男" in mark else "女" if "女" in mark else "组合"
                db.execute("INSERT INTO source_singers VALUES(?,?,?,?,?,?,?,?)", (
                    ident, name, region, category, *spelling(name),
                    row.get("MidPicture") or row.get("SmallPicture") or "", index))
                artists[name] = ident
        else:
            typ, ident, row, members = data
            for index, member in enumerate(members):
                db.execute("INSERT INTO source_playlist_songs VALUES(?,?,?,?)",
                           (ident, typ, put_song(member), index))
            db.execute("INSERT INTO source_playlists VALUES(?,?,?,?,?,?,?)", (
                ident, typ, row["PlayTitle" if typ == 3 else "RankTitle"], row.get("Picture") or "",
                row.get("Description") or "", playlist_count, len(members)))
            playlist_count += 1
    for ident, artist in db.execute("SELECT number,singer FROM source_songs"):
        for part in {artist, *re.split(r"[/、&]+", artist)}:
            singer = artists.get(part.strip())
            if singer:
                db.execute("INSERT OR IGNORE INTO source_singer_songs VALUES(?,?)", (singer, ident))
    for table, before in old.items():
        after = db.execute(f"SELECT count(*) FROM {table}").fetchone()[0]
        if after < max(1, before * 0.90):
            raise ValueError(f"{table} 数量异常 {before} → {after}，取消更新")
    meta = dict(provider="igeba", schema_version="1", remote_version=digest.hexdigest(),
                snapshot_utc=datetime.now(timezone.utc).isoformat(), song_count=str(len(seen)),
                advertised_song_count=str(sum(v[0] for v in stats.values())),
                language_heads=json.dumps(stats, ensure_ascii=False))
    db.executemany("INSERT OR REPLACE INTO meta VALUES(?,?)", meta.items())
    return meta["remote_version"]


def sync(root, apply=False):
    target = root / NAME
    verify(target, NAME)
    before = target.stat()
    with closing(sqlite3.connect(target.resolve().as_uri() + "?mode=ro", uri=True)) as db:
        old = dict(db.execute("SELECT * FROM meta"))
    stats = inspect()
    print("本地歌曲", old["song_count"], "在线语种计数合计", sum(v[0] for v in stats.values()))
    if not apply:
        print("仅检查，语种合计未去重。完整核对歌单与曲目请使用 --apply。")
        return False
    with tempfile.TemporaryDirectory(dir=root) as tmp:
        staged = Path(tmp) / NAME
        shutil.copyfile(target, staged)
        with closing(sqlite3.connect(staged)) as db, db:
            version = build(db, stats)
        verify(staged, NAME)
        if version == old.get("remote_version"):
            print("在线目录内容未变化")
            return False
        if inspect() != stats:
            raise ValueError("拉取期间曲库发生变化，保留原库")
        backup = root / "backups" / datetime.now().strftime("%Y%m%d-%H%M%S-%f")
        backup.mkdir(parents=True)
        if target.stat() != before:
            raise RuntimeError("原库已被其他进程更新")
        shutil.copy2(target, backup / NAME)
        shutil.copymode(target, staged)
        os.replace(staged, target)
        print("已更新，备份位于", backup, "请重启 music-ktv-server")
        return True


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dir", type=Path, default=Path("/vol1/1000/Docker/music-ktv/data/catalog"))
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--restart", action="store_true", help="仅替换成功后重启 NAS 服务")
    args = parser.parse_args()
    if sync(args.dir, args.apply) and args.restart:
        import subprocess
        subprocess.run(["docker", "restart", "music-ktv-server"], check=True)
