import os
import sys
import unittest
from unittest.mock import patch
from app import main


class TestProgress(unittest.TestCase):
    def test_snapshot(self):
        with patch.dict(main.jobs_state, {"wait": {"status": "queued"}}):
            self.assertEqual(main.job_snapshot(["wait", "gone"]), {"wait": {"status": "queued"}, "gone": None})

    def test_demucs(self):
        events = []
        with patch.dict(main.jobs_state, {"job": {"job_id": "job", "type": "download", "status": "running"}}), \
                patch.object(main, "post_callback", side_effect=events.append):
            code = "import time;print(' 50%|#####     | 5/10 [00:04<00:04]',flush=True);time.sleep(3)"
            main.run_separator("job", [sys.executable, "-c", code], os.environ)
        self.assertEqual([e["progress"] for e in events], [74, 88])
        self.assertNotIn("job", main.active_procs)

    def test_timeout(self):
        with self.assertRaisesRegex(RuntimeError, "超时"):
            main.run_separator("job", [sys.executable, "-c", "import time;time.sleep(30)"], os.environ, timeout=0)
        self.assertNotIn("job", main.active_procs)
