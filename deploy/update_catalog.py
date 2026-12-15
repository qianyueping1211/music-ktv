"""Check or install the two SQLite assets published by 麦动. Python 3.9+."""
import argparse
import base64
import hashlib
import json
import os
import shutil
import sqlite3
import tempfile
import urllib.request
from contextlib import closing
from datetime import datetime
from pathlib import Path

API = "https://gitee.com/api/v5/repos/yangyachao-X/maidong-ktv/git/"
FILES = {
    "igeba_catalog.db": {
        "source_songs": "number,name,singer,duration,language,pinyin,pinyin_full,sort_no,version",
        "source_singers": "number,name,image_url",
        "source_playlists": "number,package_type,name,picture,description,song_count,sort_no",
        "source_playlist_songs": "playlist_number,package_type,song_number,sort_no",
    },
    "singer_portraits.db": {"singer_portraits": "name,name_key,image_url"},
}


def get(route):
    with urllib.request.urlopen(API + route, timeout=90) as response:
        return json.load(response)


def digest(data):
    return hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest()


def verify(path, name):
    with closing(sqlite3.connect(path.resolve().as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        if db.execute("PRAGMA quick_check").fetchone() != ("ok",):
            raise ValueError(f"{name} 完整性检查失败")
        for table, columns in FILES[name].items():
            if not db.execute(f"SELECT {columns} FROM {table} LIMIT 1").fetchone():
                raise ValueError(f"{table} 为空")
        meta = dict(db.execute("SELECT * FROM meta"))
        if str(meta.get("schema_version")) != "1":
            raise ValueError("未知数据库版本")
        if name == "igeba_catalog.db" and meta.get("provider") != "igeba":
            raise ValueError("曲库来源不符")
        print(name, meta.get("snapshot_utc", ""), meta.get("song_count", meta.get("record_count")))
        return meta.get("snapshot_utc", "")


def update(root, apply):
    tree = get("trees/feature%2Figeba-media?recursive=1")["tree"]
    assets = {entry["path"]: entry for entry in tree}
    changed = []
    for name in FILES:
        info = assets["app/src/main/assets/" + name]
        target = root / name
        if target.exists() and digest(target.read_bytes()) == info["sha"]:
            verify(target, name)
            print(name, "与麦动一致")
        else:
            print(name, "可更新", info["sha"])
            changed.append((name, info["sha"]))
    if not changed or not apply:
        return
    root.mkdir(parents=True, exist_ok=True)
    backup = root / "backups" / datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    with tempfile.TemporaryDirectory(dir=root) as temp:
        for name, sha in changed:
            data = base64.b64decode(get("blobs/" + sha)["content"])
            if digest(data) != sha:
                raise ValueError("下载文件与 Git 哈希不符")
            staged = Path(temp) / name
            staged.write_bytes(data)
            new_date = verify(staged, name)
            target = root / name
            if target.exists():
                if verify(target, name) > new_date:
                    raise ValueError("本地快照较新，拒绝降级")
                backup.mkdir(parents=True, exist_ok=True)
                shutil.copy2(target, backup / name)
        for name, _ in changed:
            os.replace(Path(temp) / name, root / name)
    if backup.exists():
        print("原文件备份", backup)
    print("已更新，请重启 music-ktv-server")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dir", type=Path, default=Path("/vol1/1000/Docker/music-ktv/data/catalog"))
    parser.add_argument("--apply", action="store_true", help="下载并替换有变更的数据库")
    args = parser.parse_args()
    update(args.dir, args.apply)
