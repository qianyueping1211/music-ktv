package lyrics

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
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
	Source     string  `json:"source,omitempty"`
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

	// 1. Try Netease first (fast & comprehensive for Chinese songs)
	q := strings.TrimSpace(song.Title + " " + song.Artist)
	if items, err := s.searchNetease(q, 5); err == nil {
		for _, c := range items {
			if c.Synced && c.Lrc != "" {
				if song.FilePath != "" && save(sidecar, c.Lrc, false) == nil {
					return c.Lrc, "sidecar", nil
				}
				if err := save(cached, c.Lrc, true); err == nil {
					return c.Lrc, "cache", nil
				}
				return c.Lrc, "", nil
			}
		}
	}

	// 2. Fallback to LRCLIB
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

	var (
		wg          sync.WaitGroup
		neItems     []Candidate
		lrclibItems []Candidate
		neErr       error
		lrcErr      error
	)

	wg.Add(2)
	go func() {
		defer wg.Done()
		neItems, neErr = s.searchNetease(q, 8)
	}()
	go func() {
		defer wg.Done()
		lrclibItems, lrcErr = s.searchLRCLIB(q)
	}()
	wg.Wait()

	out := make([]Candidate, 0, len(neItems)+len(lrclibItems))
	out = append(out, neItems...)
	out = append(out, lrclibItems...)
	if len(out) == 0 && neErr != nil && lrcErr != nil {
		return []Candidate{}, neErr
	}
	if len(out) > 20 {
		out = out[:20]
	}
	return out, nil
}

func (s *Service) searchNetease(query string, limit int) ([]Candidate, error) {
	params := url.Values{}
	params.Set("s", query)
	params.Set("type", "1")
	params.Set("limit", fmt.Sprintf("%d", limit))
	params.Set("offset", "0")

	reqURL := "https://music.163.com/api/search/get/web?" + params.Encode()
	req, err := http.NewRequest(http.MethodGet, reqURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36")
	req.Header.Set("Referer", "https://music.163.com/")

	resp, err := s.client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, errors.New(resp.Status)
	}

	var parsed struct {
		Result struct {
			Songs []struct {
				ID       int    `json:"id"`
				Name     string `json:"name"`
				Duration int64  `json:"duration"`
				Artists  []struct {
					Name string `json:"name"`
				} `json:"artists"`
				Album struct {
					Name string `json:"name"`
				} `json:"album"`
			} `json:"songs"`
		} `json:"result"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 4<<20)).Decode(&parsed); err != nil {
		return nil, err
	}

	songs := parsed.Result.Songs
	if len(songs) == 0 {
		return []Candidate{}, nil
	}
	if len(songs) > limit {
		songs = songs[:limit]
	}

	results := make([]*Candidate, len(songs))
	var wg sync.WaitGroup
	for i, sg := range songs {
		wg.Add(1)
		go func(idx int, id int, name string, durMs int64, artist string, album string) {
			defer wg.Done()
			lrcText := s.fetchNeteaseLyric(id)
			if strings.TrimSpace(lrcText) == "" {
				return
			}
			synced := timestamp.MatchString(lrcText)
			results[idx] = &Candidate{
				ID:         id,
				TrackName:  name,
				ArtistName: artist,
				AlbumName:  album,
				Duration:   float64(durMs) / 1000.0,
				Synced:     synced,
				Lrc:        lrcText,
				Preview:    buildPreview(lrcText),
				Source:     "netease",
			}
		}(i, sg.ID, sg.Name, sg.Duration, joinArtists(sg.Artists), sg.Album.Name)
	}
	wg.Wait()

	out := make([]Candidate, 0, len(songs))
	for _, r := range results {
		if r != nil {
			out = append(out, *r)
		}
	}
	return out, nil
}

func joinArtists(list []struct {
	Name string `json:"name"`
}) string {
	names := make([]string, 0, len(list))
	for _, a := range list {
		if n := strings.TrimSpace(a.Name); n != "" {
			names = append(names, n)
		}
	}
	return strings.Join(names, " / ")
}

func (s *Service) fetchNeteaseLyric(songID int) string {
	reqURL := fmt.Sprintf("https://music.163.com/api/song/lyric?id=%d&lv=1&tv=-1", songID)
	req, err := http.NewRequest(http.MethodGet, reqURL, nil)
	if err != nil {
		return ""
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36")
	req.Header.Set("Referer", "https://music.163.com/")

	resp, err := s.client.Do(req)
	if err != nil {
		return ""
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return ""
	}

	var parsed struct {
		Lrc struct {
			Lyric string `json:"lyric"`
		} `json:"lrc"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 2<<20)).Decode(&parsed); err != nil {
		return ""
	}
	return strings.TrimSpace(parsed.Lrc.Lyric)
}

func (s *Service) searchLRCLIB(q string) ([]Candidate, error) {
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
			Source:     "lrclib",
		})
		if len(out) >= 10 {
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
