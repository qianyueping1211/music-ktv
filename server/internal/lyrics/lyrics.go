package lyrics

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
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
		client:   &http.Client{Timeout: 10 * time.Second},
	}
}

type lrclibEntry struct {
	ID           int     `json:"id"`
	TrackName    string  `json:"trackName"`
	ArtistName   string  `json:"artistName"`
	SyncedLyrics string  `json:"syncedLyrics"`
	PlainLyrics  string  `json:"plainLyrics"`
	AlbumName    string  `json:"albumName"`
	Duration     float64 `json:"duration"`
}

type Candidate struct {
	ID         int     `json:"id"`
	TrackName  string  `json:"track_name"`
	ArtistName string  `json:"artist_name"`
	AlbumName  string  `json:"album_name"`
	Duration   float64 `json:"duration"`
	Synced     bool    `json:"synced"`
	Lrc        string  `json:"lrc"`
	Preview    string  `json:"preview"`
}

var timestamp = regexp.MustCompile(`\[[0-9]{1,2}:[0-5][0-9](?:\.[0-9]{1,3})?\]\s*[^\s\[]`)

func key(s string) string { return strings.ToLower(strings.Join(strings.Fields(s), "")) }

// Use a complete file or nothing, and never overwrite the user's own lyrics.
func save(path, lrc string, replace bool) error {
	dir := filepath.Dir(path)
	if err := os.MkdirAll(dir, 0755); err != nil {
		return err
	}
	f, err := os.CreateTemp(dir, ".ktv-lrc-*")
	if err != nil {
		return err
	}
	defer os.Remove(f.Name())
	_, err = f.WriteString(lrc)
	closeErr := f.Close()
	if err != nil {
		return err
	}
	if closeErr != nil {
		return closeErr
	}
	if replace {
		return os.Rename(f.Name(), path)
	}
	return os.Link(f.Name(), path)
}

func (s *Service) Save(songID, lrc string) error {
	cached := filepath.Join(s.cacheDir, "lyrics", songID+".lrc")
	return save(cached, strings.TrimSpace(lrc)+"\n", true)
}

func (s *Service) GetOrFetch(song *model.Song) (string, string, error) {
	sidecar := strings.TrimSuffix(song.FilePath, filepath.Ext(song.FilePath)) + ".lrc"
	cached := filepath.Join(s.cacheDir, "lyrics", song.ID+".lrc")
	var plain string
	// Check cache first so user-selected replacement lyrics take priority over sidecar
	for _, path := range []string{cached, sidecar} {
		if data, err := os.ReadFile(path); err == nil && len(data) > 0 {
			if timestamp.Match(data) {
				if path == sidecar {
					return string(data), "sidecar", nil
				}
				return string(data), "cache", nil
			}
			if plain == "" {
				plain = string(data)
			}
		}
	}
	if song.MediaType != "audio" || key(song.Title) == "" {
		return plain, "", nil
	}
	lrc, err := s.fetchLRCLIB(song)
	if err != nil || lrc == "" {
		return plain, "", err
	}
	if song.FilePath != "" && save(sidecar, lrc, false) == nil {
		return lrc, "sidecar", nil
	}
	if err := save(cached, lrc, true); err != nil {
		return lrc, "", err
	}
	return lrc, "cache", nil
}

func (s *Service) Search(query string) ([]Candidate, error) {
	q := strings.TrimSpace(query)
	if q == "" {
		return []Candidate{}, nil
	}
	params := url.Values{}
	params.Set("q", q)
	reqURL := "https://lrclib.net/api/search?" + params.Encode()
	req, err := http.NewRequest(http.MethodGet, reqURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "MusicKTV/1.0 (https://github.com/musicktv/music-ktv)")

	resp, err := s.client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return []Candidate{}, nil
	}

	var entries []lrclibEntry
	if err := json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(&entries); err != nil {
		return nil, err
	}

	out := make([]Candidate, 0, len(entries))
	for _, e := range entries {
		synced := strings.TrimSpace(e.SyncedLyrics)
		plain := strings.TrimSpace(e.PlainLyrics)
		if synced == "" && plain == "" {
			continue
		}
		lrc := synced
		isSynced := true
		if lrc == "" {
			lrc = plain
			isSynced = false
		}
		out = append(out, Candidate{
			ID:         e.ID,
			TrackName:  e.TrackName,
			ArtistName: e.ArtistName,
			AlbumName:  e.AlbumName,
			Duration:   e.Duration,
			Synced:     isSynced,
			Lrc:        lrc,
			Preview:    buildPreview(lrc),
		})
		if len(out) >= 15 {
			break
		}
	}
	return out, nil
}

func buildPreview(lrc string) string {
	lines := strings.Split(lrc, "\n")
	var kept []string
	for _, ln := range lines {
		ln = strings.TrimSpace(ln)
		if ln == "" {
			continue
		}
		if idx := strings.LastIndex(ln, "]"); idx >= 0 && strings.HasPrefix(ln, "[") {
			ln = strings.TrimSpace(ln[idx+1:])
		}
		if ln != "" {
			kept = append(kept, ln)
		}
		if len(kept) >= 2 {
			break
		}
	}
	return strings.Join(kept, " / ")
}

func (s *Service) fetchLRCLIB(song *model.Song) (string, error) {
	title, artist := strings.TrimSpace(song.Title), strings.TrimSpace(song.Artist)
	params := url.Values{}
	params.Set("track_name", title)
	if artist != "" {
		params.Set("artist_name", artist)
	}

	reqURL := "https://lrclib.net/api/search?" + params.Encode()
	req, err := http.NewRequest(http.MethodGet, reqURL, nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", "MusicKTV/1.0 (https://github.com/musicktv/music-ktv)")

	resp, err := s.client.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", errors.New(resp.Status)
	}

	var entries []lrclibEntry
	if err := json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(&entries); err != nil {
		return "", err
	}

	var best, match string
	for _, e := range entries {
		if key(e.TrackName) != key(title) || !timestamp.MatchString(e.SyncedLyrics) {
			continue
		}
		if artist != "" && key(e.ArtistName) != key(artist) {
			continue
		}
		if artist == "" && best != "" && key(e.ArtistName) != match {
			return "", nil
		}
		if best == "" || (song.Album != "" && key(e.AlbumName) == key(song.Album)) {
			best = e.SyncedLyrics
			match = key(e.ArtistName)
		}
	}
	return best, nil
}
