package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/model"
	"github.com/musicktv/music-ktv/server/internal/room"
)

func TestFavoritePlaylistLifecycle(t *testing.T) {
	path := filepath.Join(t.TempDir(), "songs.db")
	store, err := db.Open(path)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		if store != nil {
			_ = store.Close()
		}
	})
	if err := store.UpsertSong(model.Song{ID: "s1", Title: "演员", Artist: "薛之谦", FilePath: "song.mp3", FileExt: ".mp3"}); err != nil {
		t.Fatal(err)
	}
	handler := New(store, nil, nil, nil, room.NewManager(), nil, t.TempDir()).Handler()
	call := func(method, path, body string, status int) *httptest.ResponseRecorder {
		t.Helper()
		r := httptest.NewRecorder()
		handler.ServeHTTP(r, httptest.NewRequest(method, path, strings.NewReader(body)))
		if r.Code != status {
			t.Fatalf("%s %s got %d: %s", method, path, r.Code, r.Body)
		}
		return r
	}
	call(http.MethodPost, "/api/favorites", `{"name":"常唱"}`, 200)
	call(http.MethodPatch, "/api/favorites/1", `{"name":"聚会歌单"}`, 200)
	call(http.MethodPut, "/api/favorites/1/songs/s1", "", 200)
	call(http.MethodPut, "/api/favorites/1/songs/s1", "", 200)
	call(http.MethodPut, "/api/favorites/1/songs/missing", "", 404)
	if err := store.Close(); err != nil {
		t.Fatal(err)
	}
	store, err = db.Open(path)
	if err != nil {
		t.Fatal(err)
	}
	handler = New(store, nil, nil, nil, room.NewManager(), nil, t.TempDir()).Handler()
	list := func() []db.FavoritePlaylist {
		t.Helper()
		var result struct{ Items []db.FavoritePlaylist }
		r := call(http.MethodGet, "/api/favorites", "", 200)
		if err := json.Unmarshal(r.Body.Bytes(), &result); err != nil {
			t.Fatal(err)
		}
		return result.Items
	}
	items := list()
	if len(items) != 1 || items[0].Name != "聚会歌单" || len(items[0].Songs) != 1 ||
		items[0].Songs[0].Title != "演员" || !items[0].Songs[0].Available {
		t.Fatalf("unexpected playlist: %+v", items)
	}
	call(http.MethodDelete, "/api/favorites/1/songs/s1", "", 200)
	if items := list(); len(items[0].Songs) != 0 {
		t.Fatalf("song still in playlist: %+v", items)
	}

	// A KTV MV saved to a playlist keeps its real path, then gets moved into an artist folder.
	oldPath := "/data/ktv/华语/王菲 - 红豆 [igeba].mkv"
	newPath := "/data/ktv/王菲/王菲 - 红豆 [igeba].mkv"
	if err := store.UpsertSong(model.Song{ID: "old", Title: "红豆", Artist: "王菲", MediaType: "video",
		FilePath: oldPath, FileExt: ".mkv", Source: "local_ktv"}); err != nil {
		t.Fatal(err)
	}
	call(http.MethodPut, "/api/favorites/1/songs/old", "", 200)
	if items := list(); items[0].Songs[0].FilePath != oldPath {
		t.Fatalf("real path not stored: %+v", items)
	}
	if err := store.DeleteMissingSongs(map[string]bool{"s1": true}); err != nil {
		t.Fatal(err)
	}
	if err := store.UpsertSong(model.Song{ID: "new", Title: "红豆", Artist: "王菲", MediaType: "video",
		FilePath: newPath, FileExt: ".mkv", Source: "local_ktv"}); err != nil {
		t.Fatal(err)
	}
	items = list()
	if len(items[0].Songs) != 1 || items[0].Songs[0].ID != "new" ||
		items[0].Songs[0].FilePath != newPath || !items[0].Songs[0].Available {
		t.Fatalf("playlist did not follow moved file: %+v", items)
	}
}
