package lyrics

import (
	"encoding/json"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/musicktv/music-ktv/server/internal/model"
)

type Service struct {
	cacheDir string
	client   *http.Client
}

func New(cacheDir string) *Service {
	return &Service{
		cacheDir: cacheDir,
		client:   &http.Client{Timeout: 8 * time.Second},
	}
}

type lrclibEntry struct {
	TrackName    string `json:"trackName"`
	ArtistName   string `json:"artistName"`
	SyncedLyrics string `json:"syncedLyrics"`
	PlainLyrics  string `json:"plainLyrics"`
}

func (s *Service) GetOrFetch(song *model.Song) (string, bool) {
	// 1. Sidecar .lrc next to media file
	sidecar := strings.TrimSuffix(song.FilePath, filepath.Ext(song.FilePath)) + ".lrc"
	if data, err := os.ReadFile(sidecar); err == nil && len(strings.TrimSpace(string(data))) > 0 {
		return string(data), true
	}

	// 2. Cached .lrc
	cached := filepath.Join(s.cacheDir, "lyrics", song.ID+".lrc")
	if data, err := os.ReadFile(cached); err == nil && len(strings.TrimSpace(string(data))) > 0 {
		return string(data), true
	}

	// 3. Fetch from LRCLIB
	fetched := s.fetchLRCLIB(song.Title, song.Artist)
	if fetched != "" {
		_ = os.MkdirAll(filepath.Join(s.cacheDir, "lyrics"), 0o755)
		_ = os.WriteFile(cached, []byte(fetched), 0o644)
		return fetched, true
	}
	return "", false
}

func (s *Service) fetchLRCLIB(title, artist string) string {
	params := url.Values{}
	params.Set("track_name", title)
	if artist != "" {
		params.Set("artist_name", artist)
	}

	reqURL := "https://lrclib.net/api/search?" + params.Encode()
	req, err := http.NewRequest(http.MethodGet, reqURL, nil)
	if err != nil {
		return ""
	}
	req.Header.Set("User-Agent", "MusicKTV/1.0 (https://github.com/musicktv/music-ktv)")

	resp, err := s.client.Do(req)
	if err != nil {
		return ""
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return ""
	}

	var entries []lrclibEntry
	if err := json.NewDecoder(resp.Body).Decode(&entries); err != nil {
		return ""
	}
	for _, e := range entries {
		if strings.TrimSpace(e.SyncedLyrics) != "" {
			return e.SyncedLyrics
		}
	}
	for _, e := range entries {
		if strings.TrimSpace(e.PlainLyrics) != "" {
			return e.PlainLyrics
		}
	}
	return ""
}
