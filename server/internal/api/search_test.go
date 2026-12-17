package api

import (
	"encoding/json"
	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/model"
	"github.com/musicktv/music-ktv/server/internal/room"
	"github.com/musicktv/music-ktv/server/internal/workerclient"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
)

func TestMergeVersions(t *testing.T) {
	local := []model.Song{
		{ID: "1", Title: "月色", Artist: "甲", MediaType: "video"},
		{ID: "2", Title: "月色", Artist: "甲", MediaType: "video", DualTrackMV: true},
		{ID: "3", Title: "月色", Artist: "乙", MediaType: "audio"},
	}
	cloud := []model.OnlineResult{{Title: "月色", Uploader: "甲"}, {Title: "月色", Uploader: "乙", Source: "igeba", LocalSongID: "3", LocalMediaType: "audio"}, {Title: "月色 (Live)", Uploader: "甲"}}
	got, mv := mergeSongs(local, cloud)
	if !mv || len(got) != 3 || got[0].LocalSongID != "2" || got[1].LocalSongID != "" || got[1].Source != "igeba" || got[2].Title != "月色 (Live)" {
		t.Fatal(got)
	}
}

func TestUnifiedSearchAndRetry(t *testing.T) {
	store, err := db.Open(filepath.Join(t.TempDir(), "test.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	const proxy = "http://nas:7890"
	calls := make(chan string, 10)
	worker := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/search" {
			source := r.URL.Query().Get("source")
			calls <- source
			if source == "youtube" && r.URL.Query().Get("proxy") != proxy {
				t.Error("missing proxy")
			}
			if source == "bilibili" {
				if r.URL.Query().Get("q") == "bili" {
					w.Write([]byte(`{"items":[{"title":"bili"}]}`))
					return
				}
				w.Write([]byte(`{"items":[]}`))
				return
			}
			w.Write([]byte(`{"items":[{"title":"test","url":"https://www.youtube.com/watch?v=example"}]}`))
			return
		}
		var job workerclient.DownloadRequest
		if err := json.NewDecoder(r.Body).Decode(&job); err != nil || job.Proxy != proxy || job.Source != "youtube" {
			t.Error("download did not use proxy")
		}
		calls <- "download"
		w.WriteHeader(202)
	}))
	defer worker.Close()
	h := New(store, nil, nil, nil, room.NewManager(), workerclient.New(worker.URL), t.TempDir()).Handler()
	req := func(method, path, body string, code int) string {
		t.Helper()
		rec := httptest.NewRecorder()
		h.ServeHTTP(rec, httptest.NewRequest(method, path, strings.NewReader(body)))
		if rec.Code != code {
			t.Fatalf("%s: %d %s", path, rec.Code, rec.Body.String())
		}
		return rec.Body.String()
	}
	check := func(want string) {
		t.Helper()
		var got []string
		for len(calls) > 0 {
			got = append(got, <-calls)
		}
		if strings.Join(got, ",") != want {
			t.Fatalf("got %v, want %s", got, want)
		}
	}
	const search = "/api/online/search?source=auto&q="
	const order = `{"source":"youtube","auto_queue":true,"title":"test","url":"https://www.youtube.com/watch?v=example"}`
	req("GET", search+"test", "", 200)
	check("bilibili")
	req("POST", "/api/online/download", order, 400)
	check("")
	if err := store.SaveSettings(model.Settings{YouTubeEnabled: true, YouTubeProxy: proxy}); err != nil {
		t.Fatal(err)
	}
	if err := store.UpsertSong(model.Song{ID: "vid", Title: "moon", Artist: "singer", FilePath: "a", MediaType: "video"}); err != nil {
		t.Fatal(err)
	}
	if err := store.UpsertSong(model.Song{ID: "audio", Title: "test", FilePath: "b", MediaType: "audio"}); err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(req("GET", search+"singer+moon", "", 200), "vid") {
		t.Fatal("missed local video")
	}
	check("")
	req("GET", search+"bili", "", 200)
	check("bilibili")
	got := req("GET", search+"test", "", 200)
	check("bilibili,youtube")
	if !strings.Contains(got, "audio") || !strings.Contains(got, "youtube") {
		t.Fatal(got)
	}
	var task model.Task
	if err := json.Unmarshal([]byte(req("POST", "/api/online/download", order, 202)), &task); err != nil {
		t.Fatal(err)
	}
	check("download")
	req("POST", "/api/online/download", order, 409)
	check("")
	task.Status = "failed"
	if ok, e := store.ApplyWorkerTask(&task, 0); !ok || e != nil {
		t.Fatal(e)
	}
	req("POST", "/api/tasks/"+task.ID+"/retry", "{}", 202)
	check("download")
}
