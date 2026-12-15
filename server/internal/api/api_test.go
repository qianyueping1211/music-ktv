package api

import (
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/musicktv/music-ktv/server/internal/room"
)

func TestHandlerRoutesDoNotPanic(t *testing.T) {
	srv := New(nil, nil, nil, nil, room.NewManager(), nil, t.TempDir())
	h := srv.Handler()

	req := httptest.NewRequest(http.MethodGet, "/", nil)
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	if rec.Code != http.StatusFound {
		t.Fatalf("expected 302 redirect on /, got %d", rec.Code)
	}

	reqM := httptest.NewRequest(http.MethodGet, "/m/", nil)
	recM := httptest.NewRecorder()
	h.ServeHTTP(recM, reqM)
	if recM.Code != http.StatusOK {
		t.Fatalf("expected 200 on /m/, got %d", recM.Code)
	}
}
