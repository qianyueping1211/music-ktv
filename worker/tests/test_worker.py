import unittest
from app.main import (
    filter_and_rank_search_items,
    normalize_search_entries,
    parse_bili_duration,
    parse_ytdlp_progress,
    sanitize_filename,
    song_id_from_path,
    strip_html_tags,
)


class WorkerHelpersTest(unittest.TestCase):
    def test_sanitize_filename(self):
        self.assertEqual(sanitize_filename('周杰伦 / 晴天: "KTV"'), "周杰伦 晴天 KTV")
        self.assertEqual(sanitize_filename("   "), "untitled")

    def test_ytdlp_progress(self):
        self.assertEqual(parse_ytdlp_progress("[download]  42.8% of 18.2MiB at 3.2MiB/s ETA 00:03"), 42)
        self.assertIsNone(parse_ytdlp_progress("[Merger] Merging formats"))

    def test_bili_helpers(self):
        self.assertEqual(strip_html_tags('<em class="keyword">红豆</em> KTV 伴奏'), "红豆 KTV 伴奏")
        self.assertEqual(parse_bili_duration("4:28"), 268)
        self.assertEqual(parse_bili_duration("1:02:03"), 3723)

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

    def test_filter_and_rank_search_items(self):
        items = [
            {"id": "1", "title": "在KTV唱《境界的彼方》", "uploader": "红茶战士"},
            {"id": "2", "title": "星河九歌童声《倾听风雨》合唱版", "uploader": "音乐馆"},
            {"id": "3", "title": "倾听风雨 KTV 伴奏版", "uploader": "KTV官方"},
            {"id": "4", "title": "第一次去KTV vs 第N次去KTV", "uploader": "_1kuyo"},
        ]
        res = filter_and_rank_search_items(items, "倾听风雨", 12)
        self.assertEqual([x["id"] for x in res], ["3", "2"])


if __name__ == "__main__":
    unittest.main()
