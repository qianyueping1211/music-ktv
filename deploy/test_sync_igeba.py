import unittest
from unittest.mock import patch
import sync_igeba as sync


class SyncTest(unittest.TestCase):
    def test_ranks_without_page(self):
        rows = [{"RankId": "007"}]
        self.assertEqual(sync.pages(lambda p, n: {"List": rows, "Count": 1}, "RankId"), rows)

    def test_public_playlist_overcount(self):
        def fetch(p, n):
            ids = range((p-1)*n, min(p*n, 198))
            return {"Page": {"RecordCount": 199, "PageCount": (199+n-1)//n},
                    "List": [{"SongNumber": str(i)} for i in ids]}
        prior = set(map(str, range(199)))
        self.assertEqual(len(sync.pages(fetch, "SongNumber", previous=prior)), 198)
        with self.assertRaises(ValueError):
            sync.pages(fetch, "SongNumber")

    def test_duplicate_number(self):
        def fetch(p,n):
            return {"Page": {"RecordCount": 2, "PageCount": 1},
                    "List": [{"SongNumber":"001"}]*2}
        with self.assertRaises(ValueError):
            sync.pages(fetch, "SongNumber")

    def test_no_empty_catalog(self):
        with patch.object(sync, "request", return_value={"Tags": []}):
            with self.assertRaises(ValueError):
                sync.inspect()
