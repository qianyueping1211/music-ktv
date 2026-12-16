package api

import (
	"fmt"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/model"
	"github.com/musicktv/music-ktv/server/internal/room"
	"github.com/musicktv/music-ktv/server/internal/workerclient"
)

func TestRecoverLostJob(t *testing.T) {
	store, err := db.Open(":memory:")
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()
	for _, id := range []string{"lost", "active", "waiting", "recent"} {
		if err := store.UpsertTask(model.Task{ID: id, Title: id, Status: "running", Type: "download", Progress: 55}); err != nil {
			t.Fatal(err)
		}
	}
	cutoff := time.Now().Add(time.Minute).UnixMilli()
	fail := true
	worker := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/jobs/status" {
			t.Error(r.URL.Path)
		}
		if fail {
			w.WriteHeader(503)
			return
		}
		store.UpsertTask(model.Task{ID: "recent", Status: "completed", Progress: 100})
		fmt.Fprint(w, `{"lost":null,"active":{"job_id":"active","type":"download","progress":75,"status":"running"},"waiting":{"job_id":"waiting","status":"queued"},"recent":null}`)
	}))
	defer worker.Close()
	s := New(store, nil, nil, nil, room.NewManager(), workerclient.New(worker.URL), "")
	if err := s.reconcileOnce(cutoff); err == nil {
		t.Fatal("expected transport error")
	}
	tasks, _ := store.QuietTasks(cutoff)
	if len(tasks) != 4 {
		t.Fatal("network error must not invalidate jobs")
	}
	fail = false
	if err := s.reconcileOnce(cutoff); err != nil {
		t.Fatal(err)
	}
	if err := s.applyWorkerEvent(workerEvent{JobID: "lost", Status: "running", Progress: 55}, 0); err != nil {
		t.Fatal(err)
	}
	all, _ := store.ListTasks(10)
	want := map[string]string{"lost": "failed", "waiting": "running", "active": "running", "recent": "completed"}
	for _, v := range all {
		if want[v.ID] != v.Status || (v.ID == "active" && v.Progress != 75) {
			t.Fatal(v)
		}
	}
}
