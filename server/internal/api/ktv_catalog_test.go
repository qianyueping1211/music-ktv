package api

import (
	"database/sql"
	"encoding/json"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"

	"github.com/musicktv/music-ktv/server/internal/catalog"
	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/room"
	"github.com/musicktv/music-ktv/server/internal/scanner"
)

func TestKTVLocalMatchAcrossCatalogRoutes(t *testing.T) {
	dir := t.TempDir()
	cx, err := sql.Open("sqlite", filepath.Join(dir, "igeba_catalog.db"))
	if err != nil {
		t.Fatal(err)
	}
	_, err = cx.Exec(`
 CREATE TABLE source_songs(number TEXT,name TEXT,singer TEXT,language TEXT,duration INTEGER,version TEXT,sort_no INTEGER);
 CREATE TABLE source_singers(number TEXT,name TEXT,pinyin TEXT,pinyin_full TEXT,image_url TEXT,sort_no INTEGER);
 CREATE TABLE source_singer_songs(singer_number TEXT,song_number TEXT);
 CREATE TABLE source_playlist_songs(playlist_number TEXT,package_type INTEGER,song_number TEXT,sort_no INTEGER);
 INSERT INTO source_singers VALUES('012','测试歌手','CSGS','CESHIGESHOU','',1);
 INSERT INTO source_songs VALUES('003','月色','测试歌手','国语',220,'',1),('004','月色','另一位歌手','国语',200,'',2);
 INSERT INTO source_singer_songs VALUES('012','003');
 INSERT INTO source_playlist_songs VALUES('045',4,'003',1),('045',4,'004',2);`)
	cx.Close()
	if err != nil {
		t.Fatal(err)
	}
	cat := catalog.Open(dir)
	defer cat.Close()
	store, err := db.Open(filepath.Join(dir, "songs.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	ktv, music := t.TempDir(), t.TempDir()
	mv := filepath.Join(ktv, "测试歌手-月色[1080P]-国语-流行.mkv")
	for _, path := range []string{mv, filepath.Join(music, "测试歌手 - 月色.mp3")} {
		if err := os.WriteFile(path, []byte("fixture"), 0644); err != nil {
			t.Fatal(err)
		}
	}
	sc := scanner.New(store, cat, ktv, music, "", t.TempDir())
	if n, err := sc.ScanAll(); err != nil || n != 2 {
		t.Fatal(n, err)
	}
	h := New(store, cat, sc, nil, room.NewManager(), nil, t.TempDir()).Handler()
	get := func(path string, out any) {
		t.Helper()
		w := httptest.NewRecorder()
		h.ServeHTTP(w, httptest.NewRequest("GET", path, nil))
		if w.Code != 200 {
			t.Fatal(path, w.Body.String())
		}
		if err := json.Unmarshal(w.Body.Bytes(), out); err != nil {
			t.Fatal(err)
		}
	}
	var artists struct{ Items []catalog.SingerItem }
	get("/api/catalog/singers?source=igeba", &artists)
	if len(artists.Items) != 1 || artists.Items[0].Number != "012" {
		t.Fatal(artists)
	}
	for _, path := range []string{"/api/catalog/singers/012/songs", "/api/catalog/playlists/045?package_type=4"} {
		var result struct{ Items []catalog.PlaylistSong }
		get(path, &result)
		if len(result.Items) == 0 || result.Items[0].LocalMediaType != "video" || result.Items[0].LocalSongID != scanner.SongIDFromPath(mv) {
			t.Fatal(path, result)
		}
		if len(result.Items) > 1 && result.Items[1].LocalSongID != "" {
			t.Fatal("wrong artist matched", result)
		}
	}
}
