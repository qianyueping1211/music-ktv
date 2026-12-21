import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from urllib.parse import parse_qs

import httpx

from app import igeba, main


class IgebaTest(unittest.TestCase):
    def transfer(self, folder, exclusive=False, denied=False, truncated=False):
        content = bytes.fromhex("1a45dfa3") + b"x" * 200
        calls = []

        def serve(request):
            if request.method == "POST":
                form = parse_qs(request.content.decode())
                cmd = form["CMD"][0]
                params = json.loads(form["PARAMS"][0])
                calls.append(cmd)
                if cmd == "DO_LOGIN":
                    return httpx.Response(200, json={"Code": 1, "UserInfo": {"UserId": 42}},
                                          headers={"Set-Cookie": "sid=test; Path=/"})
                self.assertIn("sid=test", request.headers["Cookie"])
                self.assertEqual(params["UserId"], 42)
                if cmd == "NOTIFY_MYORDER":
                    self.assertEqual(params["Orders"], "001")
                    return httpx.Response(200, json={})
                self.assertEqual(params["SongNumber"], "001")
                return httpx.Response(200, json={
                    "Rights": {"Code": 9 if denied else 1},
                    "FileUrl": "" if len(calls) == 2 else "https://example.org/test"
                })
            self.assertNotIn("cookie", request.headers)
            start, end = map(int, request.headers["Range"][6:].split("-"))
            end -= int(exclusive)
            body = content[start:end+1]
            return httpx.Response(206, headers={"Content-Range": f"bytes {start}-{end}/{len(content)}"},
                                  content=body[:-1] if truncated else body)

        client = httpx.Client
        target = Path(folder) / "test.part"
        with patch.dict("os.environ", IGEBA_ACCOUNT="fake", IGEBA_PASSWORD="fake"), \
                patch.object(igeba, "check_media"), \
                patch.object(httpx, "Client", side_effect=lambda **kw: client(transport=httpx.MockTransport(serve))):
            igeba.download("001", target, lambda: False, lambda pct: None)
        self.assertEqual(target.read_bytes(), content)
        self.assertEqual(calls, ["DO_LOGIN", "GET_SONGADDR", "NOTIFY_MYORDER", "GET_SONGADDR"])

    def test_ranges_and_rights(self):
        with tempfile.TemporaryDirectory() as folder:
            self.transfer(folder)
            self.transfer(folder, exclusive=True)
            with self.assertRaises(igeba.IgebaError):
                self.transfer(folder, denied=True)
            with self.assertRaises(igeba.IgebaError):
                self.transfer(folder, truncated=True)

    def test_job_and_cache(self):
        req = main.DownloadJobRequest(job_id="test", url="igeba:001", source="igeba", title="晴天", artist="周杰伦")
        with tempfile.TemporaryDirectory() as folder, \
                tempfile.TemporaryDirectory() as ktv_dir, \
                patch.object(main, "DOWNLOADS_DIR", Path(folder)), \
                patch.object(main, "KTV_DIR", Path(ktv_dir)), \
                patch.object(main, "post_callback") as callback, \
                patch.object(igeba, "download", side_effect=lambda n,p,c,r: p.write_bytes(b"test")) as download, \
                patch.object(main, "run_cancellable") as probe:
            probe.return_value.returncode = 0
            probe.return_value.stdout = json.dumps({"streams": [{"codec_type": t} for t in ["video","audio","audio"]]})
            for _ in range(2):
                main.process_download_job(req)
                result = callback.call_args.args[0]
                self.assertEqual(result["status"], "completed")
                self.assertTrue(result["dual_track_mv"])
                self.assertEqual(Path(result["file_path"]).parent.name, "周杰伦")
                self.assertEqual(Path(result["file_path"]).name, "周杰伦 - 晴天.mkv")
            download.assert_called_once()
            self.assertEqual(len(list((Path(ktv_dir) / "周杰伦").glob("*.mkv"))), 1)

    def test_mux_uses_clean_name_and_keeps_original_until_success(self):
        with tempfile.TemporaryDirectory() as folder:
            source = Path(folder) / "晴天 [bilibili].mp4"
            source.write_bytes(b"original")

            def ffmpeg(cmd, **kwargs):
                output = Path(cmd[-1])
                self.assertNotEqual(output, source)
                self.assertEqual(source.read_bytes(), b"original")
                output.write_bytes(b"dual")
                return main.subprocess.CompletedProcess(cmd, 0)

            with patch.object(main.subprocess, "run", side_effect=ffmpeg):
                result = main.mux_dual_track_video(source, Path(folder) / "backing.m4a")
            self.assertEqual(result, source)
            self.assertEqual(result.read_bytes(), b"dual")
            self.assertEqual(list(Path(folder).glob("*.mp4")), [source])

    def test_job_fallback_without_ktv_dir(self):
        req = main.DownloadJobRequest(job_id="test2", url="igeba:002", source="igeba", title="稻香", artist="周杰伦")
        with tempfile.TemporaryDirectory() as folder, \
                patch.object(main, "DOWNLOADS_DIR", Path(folder)), \
                patch.object(main, "KTV_DIR", Path(folder) / "missing_ktv"), \
                patch.object(main, "post_callback") as callback, \
                patch.object(igeba, "download", side_effect=lambda n,p,c,r: p.write_bytes(b"test")), \
                patch.object(main, "run_cancellable") as probe:
            probe.return_value.returncode = 0
            probe.return_value.stdout = json.dumps({"streams": [{"codec_type": t} for t in ["video","audio"]]})
            main.process_download_job(req)
            result = callback.call_args.args[0]
            self.assertEqual(result["status"], "completed")
            self.assertEqual(len(list((Path(folder) / "igeba" / "002").glob("*.mkv"))), 1)
