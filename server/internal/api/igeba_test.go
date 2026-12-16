package api

import (
	"encoding/json"
	"github.com/musicktv/music-ktv/server/internal/model"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/musicktv/music-ktv/server/internal/catalog"
	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/room"
	"github.com/musicktv/music-ktv/server/internal/scanner"
	"github.com/musicktv/music-ktv/server/internal/workerclient"
)

func TestIgebaQueue(t *testing.T) {
	dir := os.Getenv("TEST_IGEBA_DIR")
	if dir == "" {
		t.Skip("optional local catalog")
	}
	cat := catalog.Open(dir)
	defer cat.Close()
	store, err := db.Open(filepath.Join(t.TempDir(), "library.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	rm := room.NewManager()
	folder := t.TempDir()
	sc := scanner.New(store, cat, "", "", folder, t.TempDir())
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
	handler := New(store, cat, sc, nil, rm, workerclient.New(worker.URL), t.TempDir()).Handler()
	post := func(path, body string, status int) {
		rec := httptest.NewRecorder()
		handler.ServeHTTP(rec, httptest.NewRequest("POST", path, strings.NewReader(body)))
		if rec.Code != status {
			t.Fatalf("%s: %d %s", path, rec.Code, rec.Body.String())
		}
	}
	post("/api/online/download", `{"source":"igeba","url":"https://example.org"}`, 400)
	post("/api/online/download", `{"source":"igeba","url":"igeba:00502291","auto_queue":true}`, 202)
	job := <-jobs
	post("/api/tasks/"+job.JobID+"/priority", `{"priority":true}`, 200)
	rm.AddSong(model.Song{ID: "current"}, "", false)
	rm.AddSong(model.Song{ID: "waiting"}, "", false)
	// Simulate a server restart between submitting the download and receiving the callback.
	handler = New(store, cat, sc, nil, rm, workerclient.New(worker.URL), t.TempDir()).Handler()
	if job.Title == "" || job.URL != "igeba:00502291" || job.Source != "igeba" {
		t.Fatal(job)
	}
	path := filepath.Join(folder, job.Artist+" - "+job.Title+" [igeba] [dual].mkv")
	if err := os.WriteFile(path, []byte("fixture"), 0644); err != nil {
		t.Fatal(err)
	}
	post("/api/internal/task-callback", `{"job_id":"`+job.JobID+`","type":"download","status":"completed","source":"igeba","song_id":"`+scanner.SongIDFromPath(path)+`"}`, 200)
	for i := 0; i < 200; i++ {
		state := rm.State()
		if len(state.Queue) == 2 {
			if state.Current.Song.ID != "current" || state.Queue[1].Song.ID != "waiting" {
				t.Fatal(state)
			}
			song := state.Queue[0].Song
			if !state.IsPlaying || song.Source != "igeba" || !song.DualTrackMV || song.Title != job.Title {
				t.Fatal(song)
			}
			return
		}
		time.Sleep(10 * time.Millisecond)
	}
	t.Fatal("not queued")
}
