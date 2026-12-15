"""i歌霸 adapter. Account cookies and signed URLs stay inside the worker."""
import ipaddress
import json
import os
import re
import socket
from pathlib import Path

import httpx

UA = "Mozilla/3.0 (compatible; Indy Library)"
CHUNK = 2 * 1024 * 1024


class IgebaError(Exception):
    pass


def check_media(url):
    target = httpx.URL(url)
    if target.scheme not in ("http", "https") or not target.host or target.userinfo:
        raise IgebaError("媒体地址无效")
    addresses = socket.getaddrinfo(target.host, target.port or 443, type=socket.SOCK_STREAM)
    if not addresses or any(not ipaddress.ip_address(a[4][0]).is_global for a in addresses):
        raise IgebaError("媒体地址不是公网地址")


def download(number, path: Path, cancelled, progress):
    if not re.fullmatch(r"[0-9]{1,16}", number):
        raise IgebaError("i歌霸编号无效")
    account = os.getenv("IGEBA_ACCOUNT", "").strip()
    password = os.getenv("IGEBA_PASSWORD", "")
    if not account or not password:
        raise IgebaError("请在 Worker 配置 i歌霸账号和密码")
    scheme = "http" if os.getenv("IGEBA_ALLOW_HTTP") == "1" else "https"
    endpoint = scheme + "://app.ige8.net/telnet.php"
    # The media host must never receive the account cookie jar.
    with httpx.Client(timeout=40, trust_env=False) as api, httpx.Client(timeout=40, trust_env=False) as media:
        def post(command, **params):
            if cancelled():
                raise IgebaError("已取消")
            response = api.post(endpoint, headers={"User-Agent": UA}, data={
                "VER": "10.0", "CMD": command, "PARAMS": json.dumps(params, ensure_ascii=False)
            })
            if response.status_code == 403 and command == "GET_SONGADDR":
                raise PermissionError
            if response.status_code != 200:
                raise IgebaError(f"i歌霸 {command} HTTP {response.status_code}")
            data = response.json()
            if int(data.get("Result", 0)) < 0:
                raise IgebaError(f"i歌霸拒绝 {command}")
            return data

        def login():
            api.cookies.clear()
            result = post("DO_LOGIN", UserName=account, Password=password,
                          ExeInfos=json.dumps({"MusicKTV": "1.0"}),
                          EnvInfos=json.dumps({"Os": "Linux"}), PlayerInfos="{}", ReferId=0)
            uid = int((result.get("UserInfo") or {}).get("UserId", 0))
            if int(result.get("Code", 0)) <= 0 or uid <= 0:
                raise IgebaError("i歌霸登录失败，请检查账号")
            return uid

        uid = login()

        def notify():
            post("NOTIFY_MYORDER", UserId=uid, Action=1, SongNumbers=number, Orders=number)

        def resolve():
            for attempt in range(3):
                data = post("GET_SONGADDR", UserId=uid, SongNumber=number)
                code = int((data.get("Rights") or {}).get("Code", -1))
                if code not in (0, 1):
                    raise IgebaError("当前账号没有该歌曲的播放权限")
                url = data.get("FileUrl")
                if url:
                    check_media(url)
                    return url
                if code != 1 or attempt == 2:
                    break
                if attempt == 1 and login() != uid:
                    raise IgebaError("账号已变化")
                notify()
            raise IgebaError("i歌霸未提供媒体地址")

        try:
            url = resolve()
        except PermissionError:
            if login() != uid:
                raise IgebaError("账号已变化")
            url = resolve()
        start, total, exclusive, retries = 0, None, False, 0
        with path.open("wb") as out:
            while total is None or start < total:
                if cancelled():
                    raise IgebaError("已取消")
                end = 63 if total is None else min(total, start + CHUNK) - (0 if exclusive else 1)
                with media.stream("GET", url, headers={
                    "User-Agent": UA, "Range": f"bytes={start}-{end}", "Accept-Encoding": "identity"
                }) as r:
                    if r.status_code == 403 and retries < 3:
                        detail = next(r.iter_raw(), b"")[:1024].lower()
                        if b"expired" in detail:
                            retries += 1
                            if retries == 3 and login() != uid:
                                raise IgebaError("账号已变化")
                            if retries in (1, 3):
                                notify()
                            url = resolve()
                            continue
                    if r.status_code != 206:
                        raise IgebaError(f"媒体分段请求失败 HTTP {r.status_code}")
                    match = re.fullmatch(r"bytes (\d+)-(\d+)/(\d+)", r.headers.get("Content-Range", ""), re.I)
                    if not match:
                        raise IgebaError("缺少分段信息")
                    first, last, size = map(int, match.groups())
                    if total is None:
                        if last not in (62, 63) or size > 8 * 1024**3:
                            raise IgebaError("媒体大小或分段协议异常")
                        total, exclusive = size, last == 62
                    if first != start or size != total or not first <= last < total or last > end or last-first >= CHUNK:
                        raise IgebaError("媒体分段不连续")
                    data = bytearray()
                    for piece in r.iter_bytes():
                        if cancelled() or len(data) + len(piece) > last-first+1:
                            raise IgebaError("媒体分段中断")
                        data.extend(piece)
                    if len(data) != last-first+1 or (not start and not data.startswith(bytes.fromhex("1a45dfa3"))):
                        raise IgebaError("媒体内容不完整或不是 MKV")
                    out.write(data)
                    start = last + 1
                    progress(start * 95 // total)
