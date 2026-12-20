package lyrics

import (
	"github.com/musicktv/music-ktv/server/internal/model"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

type lyricTransport func(*http.Request) (*http.Response, error)

func (f lyricTransport) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

func TestLyricsPersistence(t *testing.T) {
	for _, existing := range []bool{true, false} {
		dir := t.TempDir()
		song := &model.Song{ID: "abc", Title: "测试", Artist: "歌手", FilePath: filepath.Join(dir, "track.mp3"), MediaType: "audio"}
		sidecar := filepath.Join(dir, "track.lrc")
		if existing {
			if err := os.WriteFile(sidecar, []byte("plain"), 0644); err != nil {
				t.Fatal(err)
			}
		}
		s := New(dir)
		neteaseCalls, lrclibCalls := 0, 0
		s.client.Transport = lyricTransport(func(r *http.Request) (*http.Response, error) {
			switch r.URL.Hostname() {
			case "music.163.com":
				neteaseCalls++
				if r.URL.Query().Get("s") != "测试 歌手" {
					t.Fatal("missing title or artist in Netease search")
				}
				body := `{"result":{"songs":[]}}`
				return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader(body))}, nil
			case "lrclib.net":
				lrclibCalls++
			default:
				t.Fatalf("unexpected lyric host: %s", r.URL.Hostname())
			}
			if r.URL.Query().Get("artist_name") != "歌手" {
				t.Fatal("missing artist")
			}
			body := `[{"trackName":"测试","artistName":"其他","syncedLyrics":"[00:01]wrong"},{"trackName":"测试","artistName":"歌手","syncedLyrics":"[00:01.25]demo"}]`
			return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader(body))}, nil
		})
		want := "sidecar"
		if existing {
			want = "cache"
		}
		for i := 0; i < 2; i++ {
			line, storage, err := s.GetOrFetch(song)
			if err != nil || storage != want || line != "[00:01.25]demo" || neteaseCalls != 1 || lrclibCalls != 1 {
				t.Fatal(line, storage, neteaseCalls, lrclibCalls, err)
			}
		}
		if data, _ := os.ReadFile(sidecar); existing && string(data) != "plain" {
			t.Fatal("overwrote existing LRC")
		}
	}
}
