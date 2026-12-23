package scanner

import (
	"github.com/musicktv/music-ktv/server/internal/db"
	"os"
	"path/filepath"
	"testing"
)

func TestKTVSearchPriority(t *testing.T) {
	root := t.TempDir()
	store, err := db.Open(filepath.Join(root, "library.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ktv, music, downloads := filepath.Join(root, "KTV"), filepath.Join(root, "音乐"), filepath.Join(root, "downloads")
	mv := filepath.Join(ktv, "华语", "王菲 - 红豆 [igeba].MP4")
	mp3 := filepath.Join(music, "王菲 - 红豆.mp3")
	for _, path := range []string{mv, mp3, filepath.Join(downloads, "王菲 - 红豆 [dual].mkv")} {
		if err := os.MkdirAll(filepath.Dir(path), 0755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(path, []byte("fixture"), 0644); err != nil {
			t.Fatal(err)
		}
	}
	sc := New(store, nil, ktv, music, downloads, t.TempDir())
	if n, err := sc.ScanAll(); err != nil || n != 3 {
		t.Fatal(n, err)
	}
	if err := store.SetSongStems(SongIDFromPath(mp3), true, false); err != nil {
		t.Fatal(err)
	}
	for _, q := range []string{"", "王菲", "红豆", "hd", "hongdou"} {
		songs, total, err := store.ListSongs(q, "", 1, 0)
		if err != nil || total != 3 || len(songs) != 1 || songs[0].FilePath != mv || songs[0].Source != "local_ktv" {
			t.Fatal(q, songs, total, err)
		}
	}
	audio, total, err := store.ListSongs("红豆", "audio", 10, 0)
	if err != nil || total != 1 || audio[0].FilePath != mp3 {
		t.Fatal(audio, total, err)
	}
	titles, err := store.CatalogSongs()
	if err != nil || len(titles) != 3 || titles[0].ID != SongIDFromPath(mv) {
		t.Fatal(titles, err)
	}
	if err := os.Remove(mv); err != nil {
		t.Fatal(err)
	}
	if n, err := sc.ScanAll(); err != nil || n != 2 {
		t.Fatal(n, err)
	}
	songs, total, err := store.ListSongs("红豆", "", 10, 0)
	if err != nil || total != 2 || songs[0].MediaType != "video" || songs[1].FilePath != mp3 {
		t.Fatal(songs, total, err)
	}
}

func TestKTVExportName(t *testing.T) {
	title, artist, language := parseKTV("文夫-背着风流泪[1080P]-国语-流行")
	if title != "背着风流泪" || artist != "文夫" || language != "国语" {
		t.Fatal(title, artist, language)
	}
	title, artist, language = parseKTV("蔡健雅-坠落 (Live)[1080P]-国语-流行")
	if title != "坠落 (Live)" || artist != "蔡健雅" {
		t.Fatal(title, artist, language)
	}
	title, artist, language = parseKTV("陈奕迅-浮夸(高清)(演唱会)-粤语-流行歌曲 (2)")
	if title != "浮夸" || artist != "陈奕迅" || language != "粤语" {
		t.Fatalf("got title=%q artist=%q lang=%q", title, artist, language)
	}
	title, artist, _ = parseKTV("陈奕迅-十年(现场版)")
	if title != "十年" || artist != "陈奕迅" {
		t.Fatalf("got title=%q artist=%q", title, artist)
	}
}

func TestScanIncremental(t *testing.T) {
	root := t.TempDir()
	store, err := db.Open(filepath.Join(root, "library.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ktv := filepath.Join(root, "KTV")
	first := filepath.Join(ktv, "胡夏", "胡夏 - 那些年.mkv")
	if err := os.MkdirAll(filepath.Dir(first), 0755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(first, []byte("a"), 0644); err != nil {
		t.Fatal(err)
	}
	sc := New(store, nil, ktv, "", "", t.TempDir())
	if added, err := sc.ScanIncremental(); err != nil || added != 1 {
		t.Fatalf("first incremental: added=%d err=%v", added, err)
	}
	// Re-running with no new files adds 0
	if added, err := sc.ScanIncremental(); err != nil || added != 0 {
		t.Fatalf("second incremental: added=%d err=%v", added, err)
	}
	// Removing first and adding second: incremental adds second and cleans up deleted first
	if err := os.Remove(first); err != nil {
		t.Fatal(err)
	}
	second := filepath.Join(ktv, "胡夏", "胡夏 - 爱江山更爱美人.mkv")
	if err := os.WriteFile(second, []byte("b"), 0644); err != nil {
		t.Fatal(err)
	}
	if added, err := sc.ScanIncremental(); err != nil || added != 1 {
		t.Fatalf("third incremental: added=%d err=%v", added, err)
	}
	if total, err := store.SongCount(); err != nil || total != 1 {
		t.Fatalf("expected 1 song after incremental add+delete, got %d (err=%v)", total, err)
	}
}

func TestArchiveToKTV(t *testing.T) {
	root := t.TempDir()
	store, err := db.Open(filepath.Join(root, "library.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ktv := filepath.Join(root, "KTV")
	downloads := filepath.Join(root, "downloads")
	if err := os.MkdirAll(ktv, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(downloads, 0o755); err != nil {
		t.Fatal(err)
	}
	dlFile := filepath.Join(downloads, "魅力校园 - 《倾听风语》展演 [bilibili] [DUAL].mp4")
	if err := os.WriteFile(dlFile, []byte("video-bytes"), 0o644); err != nil {
		t.Fatal(err)
	}
	sc := New(store, nil, ktv, "", downloads, t.TempDir())
	orig, err := sc.IndexFile(dlFile)
	if err != nil {
		t.Fatal(err)
	}
	plID, err := store.SaveFavoriteName(0, "合唱")
	if err != nil {
		t.Fatal(err)
	}
	if err := store.SetFavoriteSong(plID, orig.ID, true); err != nil {
		t.Fatal(err)
	}

	archived, err := sc.ArchiveToKTV(orig, "魅力校园", "倾听风语")
	if err != nil {
		t.Fatal(err)
	}
	wantPath := filepath.Join(ktv, "魅力校园", "魅力校园 - 倾听风语.mp4")
	if archived.FilePath != wantPath || archived.Source != "local_ktv" {
		t.Fatalf("unexpected archived song: %+v", archived)
	}
	if _, err := os.Stat(dlFile); !os.IsNotExist(err) {
		t.Fatalf("source download file still exists: %v", err)
	}
	if old, _ := store.GetSong(orig.ID); old != nil {
		t.Fatalf("old download song row still in DB: %+v", old)
	}
	favs, err := store.Favorites()
	if err != nil || len(favs) != 1 || len(favs[0].Songs) != 1 || favs[0].Songs[0].FilePath != wantPath || !favs[0].Songs[0].Available {
		t.Fatalf("favorite did not relink to archived KTV path: %+v (err=%v)", favs, err)
	}
}
