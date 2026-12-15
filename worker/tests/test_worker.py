import unittest
from app.main import normalize_search_entries, sanitize_filename, song_id_from_path


class WorkerHelpersTest(unittest.TestCase):
    def test_sanitize_filename(self):
        self.assertEqual(sanitize_filename('周杰伦 / 晴天: "KTV"'), "周杰伦 晴天 KTV")
        self.assertEqual(sanitize_filename("   "), "untitled")

    def test_song_id_from_path_stable(self):
        id1 = song_id_from_path("/data/music/test.mp3")
        id2 = song_id_from_path("/data/music//test.mp3")
        self.assertEqual(len(id1), 16)
        self.assertEqual(id1, id2)

    def test_normalize_search_entries(self):
        raw = [
            {
                "id": "abc123",
                "title": "晴天 KTV 伴奏",
                "uploader": "音乐馆",
                "duration": 269,
                "thumbnail": "https://example.com/1.jpg",
                "url": "abc123",
            }
        ]
        yt = normalize_search_entries(raw, "youtube")
        self.assertEqual(yt[0]["url"], "https://www.youtube.com/watch?v=abc123")
        self.assertEqual(yt[0]["source"], "youtube")


if __name__ == "__main__":
    unittest.main()
