package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/model"
	"github.com/musicktv/music-ktv/server/internal/room"
	"github.com/musicktv/music-ktv/server/internal/scanner"
	"github.com/musicktv/music-ktv/server/internal/workerclient"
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

func TestOnlineDownloadAutoAddsToFavorite(t *testing.T) {
	store, err := db.Open(filepath.Join(t.TempDir(), "songs.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()

	ktvDir := t.TempDir()
	downloadsDir := t.TempDir()
	cacheDir := t.TempDir()
	rm := room.NewManager()
	sc := scanner.New(store, nil, ktvDir, "", downloadsDir, cacheDir)

	jobs := make(chan workerclient.DownloadRequest, 1)
	worker := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var job workerclient.DownloadRequest
		if err := json.NewDecoder(r.Body).Decode(&job); err != nil {
			t.Error(err)
		}
		jobs <- job
		w.WriteHeader(202)
	}))
	defer worker.Close()

	handler := New(store, nil, sc, nil, rm, workerclient.New(worker.URL), cacheDir).Handler()
	call := func(method, path, body string, status int) *httptest.ResponseRecorder {
		t.Helper()
		r := httptest.NewRecorder()
		handler.ServeHTTP(r, httptest.NewRequest(method, path, strings.NewReader(body)))
		if r.Code != status {
			t.Fatalf("%s %s got %d: %s", method, path, r.Code, r.Body)
		}
		return r
	}

	call(http.MethodPost, "/api/favorites", `{"name":"必点"}`, 200)
	// Non-existent playlist should be rejected upfront
	call(http.MethodPost, "/api/online/download",
		`{"source":"bilibili","url":"https://www.bilibili.com/video/BV1xx","title":"晴天","artist":"周杰伦","auto_queue":false,"favorite_playlist_id":999}`, 404)
	call(http.MethodPost, "/api/online/download",
		`{"source":"bilibili","url":"https://www.bilibili.com/video/BV1xx","title":"晴天","artist":"周杰伦","auto_queue":false,"favorite_playlist_id":1}`, 202)

	job := <-jobs
	// Immediately visible in playlist with "downloading" status before download finishes
	pendingItems, err := store.Favorites()
	if err != nil {
		t.Fatal(err)
	}
	if len(pendingItems) != 1 || len(pendingItems[0].Songs) != 1 ||
		pendingItems[0].Songs[0].Title != "晴天" || pendingItems[0].Songs[0].Status != "downloading" || pendingItems[0].Songs[0].Available {
		t.Fatalf("expected pending downloading favorite song, got: %+v", pendingItems)
	}
	artistDir := filepath.Join(ktvDir, "周杰伦")
	if err := os.MkdirAll(artistDir, 0o755); err != nil {
		t.Fatal(err)
	}
	savedPath := filepath.Join(artistDir, "周杰伦 - 晴天 [bilibili] [dual].mkv")
	if err := os.WriteFile(savedPath, []byte("fixture"), 0o644); err != nil {
		t.Fatal(err)
	}
	cb, _ := json.Marshal(map[string]any{
		"job_id":    job.JobID,
		"type":      "download",
		"status":    "completed",
		"source":    "bilibili",
		"song_id":   scanner.SongIDFromPath(savedPath),
		"file_path": savedPath,
	})
	call(http.MethodPost, "/api/internal/task-callback", string(cb), 200)

	for i := 0; i < 200; i++ {
		items, err := store.Favorites()
		if err != nil {
			t.Fatal(err)
		}
		if len(items) == 1 && len(items[0].Songs) == 1 && items[0].Songs[0].Available {
			if items[0].Songs[0].FilePath != savedPath || items[0].Songs[0].Status != "" {
				t.Fatalf("unexpected favorite song: %+v", items[0].Songs[0])
			}
			// Must NOT auto-queue into TV playback when auto_queue is false
			state := rm.State()
			if state.Current != nil || len(state.Queue) != 0 {
				t.Fatalf("song should not have been queued for playback: %+v", state)
			}
			return
		}
		time.Sleep(10 * time.Millisecond)
	}
	t.Fatal("downloaded song was not resolved in favorite playlist")
}
