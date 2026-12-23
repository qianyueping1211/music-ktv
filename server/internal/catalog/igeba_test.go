package catalog

import (
	"database/sql"
	"github.com/musicktv/music-ktv/server/internal/model"
	"os"
	"path/filepath"
	"reflect"
	"testing"
)

func TestMarkLocalResults(t *testing.T) {
	songs := []model.Song{
		{ID: "mv", Title: "晴天", Artist: "周杰伦", MediaType: "video"},
		{ID: "audio", Title: "晴天", Artist: "周杰伦", MediaType: "audio", SourceURL: "song:1"},
		{ID: "concert", Title: "晴天 (地表最强世界巡回演唱会)[1080P]-国语-流行", Artist: "周杰伦", MediaType: "video"},
		{ID: "fukua", Title: "浮夸(高清)(演唱会)-粤语-流行歌曲 (2)", Artist: "陈奕迅", MediaType: "video"},
		{ID: "shinian", Title: "十年(现场版)", Artist: "陈奕迅", MediaType: "video"},
	}
	items := []model.OnlineResult{
		{Title: "晴 天", Uploader: "周杰伦"},
		{Title: "晴天", Uploader: "其他歌手"},
		{Title: "不同标题", URL: "song:1"},
		{Title: "浮夸", Uploader: "陈奕迅"},
		{Title: "十年", Uploader: "陈奕迅"},
	}
	MarkLocalResults(items, songs)
	if items[0].LocalSongID != "mv" || items[0].LocalMediaType != "video" || len(items[0].LocalOptions) != 3 ||
		items[1].LocalSongID != "" || items[2].LocalSongID != "audio" ||
		items[3].LocalSongID != "fukua" || items[4].LocalSongID != "shinian" {
		t.Fatalf("unexpected local matches: %+v", items)
	}
}

func TestIgeba(t *testing.T) {
	dir := t.TempDir()
	db, err := sql.Open("sqlite", filepath.Join(dir, "igeba_catalog.db"))
	if err != nil {
		t.Fatal(err)
	}
	_, err = db.Exec(`CREATE TABLE source_songs(number TEXT,name TEXT,singer TEXT,duration INTEGER,pinyin TEXT,pinyin_full TEXT,sort_no INTEGER);
 INSERT INTO source_songs VALUES('00502291','晴天','周杰伦',260,'QT','QINGTIAN',1)`)
	db.Close()
	if err != nil {
		t.Fatal(err)
	}
	s := Open(dir)
	defer s.Close()
	for _, q := range []string{"晴天", "周杰伦", "qt", "qingtian", "周杰伦 晴天", "00502291"} {
		items, err := s.Igeba(q, false)
		if err != nil || len(items) != 1 || items[0].URL != "igeba:00502291" {
			t.Fatalf("%s %v %v", q, items, err)
		}
	}
	if _, err := s.Igeba("http://invalid", true); err == nil {
		t.Fatal("expected invalid number")
	}
}

func TestIgebaSnapshot(t *testing.T) {
	dir := os.Getenv("TEST_IGEBA_DIR")
	if dir == "" {
		t.Skip("optional local catalog")
	}
	s := Open(dir)
	defer s.Close()
	for _, q := range []string{"晴天", "周杰伦", "qingtian", "00502291"} {
		items, err := s.Igeba(q, false)
		if err != nil || len(items) == 0 {
			t.Fatalf("%s %v", q, err)
		}
		t.Log(q, items[0])
		exact, err := s.Igeba(items[0].ID, true)
		if err != nil || len(exact) != 1 || !reflect.DeepEqual(exact[0], items[0]) {
			t.Fatal("invalid lookup", err)
		}
	}
	if len(s.ListPlaylists()) == 0 || s.LookupPortrait("周杰伦") == "" {
		t.Fatal("missing playlists or portraits")
	}
}

func TestSingerAndPlaylistMatch(t *testing.T) {
	dir := os.Getenv("TEST_IGEBA_DIR")
	if dir == "" {
		t.Skip("optional local catalog")
	}
	s := Open(dir)
	defer s.Close()
	artists, err := s.OnlineSingers()
	if err != nil || len(artists) == 0 {
		t.Fatal(err)
	}
	a := artists[0]
	tracks := s.SingerSongs(a.Number, nil)
	if len(tracks) != a.SongCount || len(tracks) == 0 {
		t.Fatal(a, len(tracks))
	}
	pl := s.ListPlaylists()[0]
	song := s.GetPlaylistSongs(pl.Number, pl.PackageType, nil)[0]
	items := s.GetPlaylistSongs(pl.Number, pl.PackageType, []model.Song{
		{ID: "other", MediaType: "video", Title: song.Title, Artist: "other artist"},
		{ID: "video", MediaType: "video", Title: song.Title, Artist: song.Artist},
		{ID: "mp3", MediaType: "audio", Title: song.Title, Artist: song.Artist}})
	if items[0].LocalSongID != "video" || items[0].LocalMediaType != "video" {
		t.Fatal(items[0])
	}
}
