package catalog

import (
	"database/sql"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"sync"

	"github.com/musicktv/music-ktv/server/internal/model"
	_ "modernc.org/sqlite"
)

type Service struct {
	catalogDB      *sql.DB
	portraitsDB    *sql.DB
	portraitOnce   sync.Once
	portraitByKey  map[string]string
	portraitByName map[string]string
	portraitMu     sync.RWMutex
	portraitCache  map[string]string
	langMu         sync.RWMutex
	langCache      map[string]string
}

type Status struct {
	HasCatalog    bool `json:"has_catalog"`
	HasPortraits  bool `json:"has_portraits"`
	SongCount     int  `json:"song_count"`
	SingerCount   int  `json:"singer_count"`
	PlaylistCount int  `json:"playlist_count"`
}

type SingerItem struct {
	Number    string `json:"number,omitempty"`
	Pinyin    string `json:"pinyin,omitempty"`
	Name      string `json:"name"`
	AvatarURL string `json:"avatar_url"`
	SongCount int    `json:"song_count"`
	Region    string `json:"region,omitempty"`
}

type Playlist struct {
	Number      string `json:"number"`
	PackageType int    `json:"package_type"`
	Name        string `json:"name"`
	Picture     string `json:"picture"`
	Description string `json:"description"`
	SongCount   int    `json:"song_count"`
}

type PlaylistSong struct {
	LocalMediaType string `json:"local_media_type,omitempty"`
	Number         string `json:"number"`
	Title          string `json:"title"`
	Artist         string `json:"artist"`
	Language       string `json:"language"`
	Duration       int    `json:"duration"`
	Version        string `json:"version,omitempty"`
	LocalSongID    string `json:"local_song_id,omitempty"`
	HasStems       bool   `json:"has_stems,omitempty"`
}

func Open(catalogDir string) *Service {
	s := &Service{
		portraitCache: make(map[string]string),
		langCache:     make(map[string]string),
	}
	if catalogDir == "" {
		return s
	}
	catPath := filepath.Join(catalogDir, "igeba_catalog.db")
	if _, err := os.Stat(catPath); err == nil {
		if db, err := sql.Open("sqlite", catPath+"?mode=ro"); err == nil {
			db.SetMaxOpenConns(1)
			s.catalogDB = db
		}
	}
	porPath := filepath.Join(catalogDir, "singer_portraits.db")
	if _, err := os.Stat(porPath); err == nil {
		if db, err := sql.Open("sqlite", porPath+"?mode=ro"); err == nil {
			db.SetMaxOpenConns(1)
			s.portraitsDB = db
		}
	}
	return s
}

func (s *Service) Close() {
	if s.catalogDB != nil {
		_ = s.catalogDB.Close()
	}
	if s.portraitsDB != nil {
		_ = s.portraitsDB.Close()
	}
}

func (s *Service) Status() Status {
	st := Status{
		HasCatalog:   s.catalogDB != nil,
		HasPortraits: s.portraitsDB != nil,
	}
	if s.catalogDB != nil {
		_ = s.catalogDB.QueryRow(`SELECT COUNT(*) FROM source_songs`).Scan(&st.SongCount)
		_ = s.catalogDB.QueryRow(`SELECT COUNT(*) FROM source_singers`).Scan(&st.SingerCount)
		_ = s.catalogDB.QueryRow(`SELECT COUNT(*) FROM source_playlists`).Scan(&st.PlaylistCount)
	}
	return st
}

func (s *Service) ensurePortraitsLoaded() {
	s.portraitOnce.Do(func() {
		byKey := make(map[string]string)
		byName := make(map[string]string)
		if s.portraitsDB != nil {
			if rows, err := s.portraitsDB.Query(`SELECT name_key, name, image_url FROM singer_portraits WHERE image_url != ''`); err == nil {
				defer rows.Close()
				for rows.Next() {
					var k, n, img string
					if rows.Scan(&k, &n, &img) == nil && img != "" {
						u := upgradeAvatarURL(img)
						if k != "" {
							if _, exists := byKey[k]; !exists {
								byKey[k] = u
							}
						}
						if n != "" {
							if _, exists := byName[n]; !exists {
								byName[n] = u
							}
						}
					}
				}
			}
		}
		if s.catalogDB != nil {
			if rows, err := s.catalogDB.Query(`SELECT TRIM(name), image_url FROM source_singers WHERE image_url != ''`); err == nil {
				defer rows.Close()
				for rows.Next() {
					var n, img string
					if rows.Scan(&n, &img) == nil && n != "" && img != "" {
						u := upgradeAvatarURL(img)
						if _, exists := byName[n]; !exists {
							byName[n] = u
						}
						k := normalizeKey(n)
						if k != "" {
							if _, exists := byKey[k]; !exists {
								byKey[k] = u
							}
						}
					}
				}
			}
		}
		s.portraitByKey = byKey
		s.portraitByName = byName
	})
}

func (s *Service) LookupPortrait(artist string) string {
	clean := strings.TrimSpace(artist)
	if clean == "" {
		return ""
	}
	s.ensurePortraitsLoaded()
	candidates := []string{clean}
	for _, sep := range []string{"/", "、", ",", "&", " feat. ", " ft. "} {
		if idx := strings.Index(clean, sep); idx > 0 {
			candidates = append(candidates, strings.TrimSpace(clean[:idx]))
			break
		}
	}
	for _, c := range candidates {
		if u := s.portraitByName[c]; u != "" {
			return u
		}
		if u := s.portraitByKey[normalizeKey(c)]; u != "" {
			return u
		}
	}
	return ""
}

func (s *Service) LookupLanguage(title, artist string) string {
	if s.catalogDB == nil || strings.TrimSpace(title) == "" {
		return ""
	}
	t := strings.TrimSpace(title)
	a := strings.TrimSpace(artist)
	cacheKey := t + "|" + a
	if s.langCache != nil {
		s.langMu.RLock()
		if v, ok := s.langCache[cacheKey]; ok {
			s.langMu.RUnlock()
			return v
		}
		s.langMu.RUnlock()
	}
	found := ""
	var lang string
	if a != "" {
		err := s.catalogDB.QueryRow(
			`SELECT language FROM source_songs WHERE TRIM(name) = ? AND TRIM(singer) LIKE ? LIMIT 1`,
			t, "%"+a+"%",
		).Scan(&lang)
		if err == nil && strings.TrimSpace(lang) != "" {
			found = strings.TrimSpace(lang)
		}
	}
	if found == "" {
		err := s.catalogDB.QueryRow(
			`SELECT language FROM source_songs WHERE TRIM(name) = ? LIMIT 1`,
			t,
		).Scan(&lang)
		if err == nil {
			found = strings.TrimSpace(lang)
		}
	}
	if s.langCache != nil {
		s.langMu.Lock()
		s.langCache[cacheKey] = found
		s.langMu.Unlock()
	}
	return found
}

func (s *Service) BuildLocalSingers(songs []model.Song) []SingerItem {
	counts := make(map[string]int)
	for _, song := range songs {
		a := strings.TrimSpace(song.Artist)
		if a == "" {
			continue
		}
		counts[a]++
	}
	return s.BuildLocalSingersFromCounts(counts)
}

func (s *Service) BuildLocalSingersFromCounts(counts map[string]int) []SingerItem {
	s.ensurePortraitsLoaded()
	out := make([]SingerItem, 0, len(counts))
	for name, cnt := range counts {
		out = append(out, SingerItem{
			Name:      name,
			AvatarURL: s.LookupPortrait(name),
			SongCount: cnt,
		})
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].SongCount != out[j].SongCount {
			return out[i].SongCount > out[j].SongCount
		}
		return out[i].Name < out[j].Name
	})
	return out
}

func (s *Service) ListPlaylists() []Playlist {
	if s.catalogDB == nil {
		return []Playlist{}
	}
	rows, err := s.catalogDB.Query(`
		SELECT number, package_type, TRIM(name), picture, description, song_count
		FROM source_playlists
		ORDER BY sort_no ASC, song_count DESC
		LIMIT 100
	`)
	if err != nil {
		return []Playlist{}
	}
	defer rows.Close()

	list := make([]Playlist, 0)
	for rows.Next() {
		var p Playlist
		if err := rows.Scan(&p.Number, &p.PackageType, &p.Name, &p.Picture, &p.Description, &p.SongCount); err == nil {
			list = append(list, p)
		}
	}
	return list
}

func (s *Service) GetPlaylistSongs(number string, pkgType int, localSongs []model.Song) []PlaylistSong {
	if s.catalogDB == nil {
		return []PlaylistSong{}
	}
	rows, err := s.catalogDB.Query(`
		SELECT s.number, TRIM(s.name), TRIM(s.singer), TRIM(s.language), s.duration, TRIM(s.version)
		FROM source_playlist_songs ps
		JOIN source_songs s ON s.number = ps.song_number
		WHERE ps.playlist_number = ? AND (? = 0 OR ps.package_type = ?)
		ORDER BY ps.sort_no ASC
	`, number, pkgType, pkgType)
	return matchRows(rows, err, localSongs)
}

func (s *Service) OnlineSingers() ([]SingerItem, error) {
	if s == nil || s.catalogDB == nil {
		return []SingerItem{}, nil
	}
	rows, err := s.catalogDB.Query(`SELECT s.number,trim(s.name),s.pinyin||' '||s.pinyin_full,s.image_url,count(*)
 FROM source_singers s JOIN source_singer_songs m ON m.singer_number=s.number
 GROUP BY s.number ORDER BY s.sort_no,s.number`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []SingerItem{}
	for rows.Next() {
		var x SingerItem
		if err := rows.Scan(&x.Number, &x.Name, &x.Pinyin, &x.AvatarURL, &x.SongCount); err != nil {
			return nil, err
		}
		x.AvatarURL = upgradeAvatarURL(x.AvatarURL)
		out = append(out, x)
	}
	return out, rows.Err()
}

func (s *Service) SingerSongs(number string, local []model.Song) []PlaylistSong {
	if s == nil || s.catalogDB == nil {
		return []PlaylistSong{}
	}
	rows, err := s.catalogDB.Query(`SELECT s.number,trim(s.name),trim(s.singer),trim(s.language),s.duration,trim(s.version)
 FROM source_singer_songs m JOIN source_songs s ON m.song_number=s.number
 WHERE m.singer_number=? ORDER BY s.sort_no,s.number`, number)
	return matchRows(rows, err, local)
}

var artistSeparators = strings.NewReplacer("/", "", "、", "", "&", "", "／", "", ",", "", "，", "")

var (
	catalogGenreSuffix = regexp.MustCompile(`-(国语|粤语|闽南语|英语|日语|韩语)-.*$`)
	catalogDescTag     = regexp.MustCompile(`(?i)\s*[\(（](?:高清|超清|蓝光|标清|演唱会|演唱会版|现场|现场版|原版|正式版|完整版|高清版|修复版|重制版|纯享版|国语|粤语|闽南语|国语版|粤语版|mv|mtv|ktv|hd|sd|4k|1080p|720p|\d+)[\)）]`)
	catalogBracketTag  = regexp.MustCompile(`\[[^\]]*\]`)
)

func stripCatalogDesc(title string) string {
	s := catalogGenreSuffix.ReplaceAllString(title, "")
	s = catalogBracketTag.ReplaceAllString(s, "")
	s = catalogDescTag.ReplaceAllString(s, "")
	return strings.TrimSpace(s)
}

func localKey(title, artist string) string {
	return normalizeKey(title) + "|" + artistSeparators.Replace(normalizeKey(artist))
}

func matchRows(rows *sql.Rows, err error, localSongs []model.Song) []PlaylistSong {
	if err != nil {
		return []PlaylistSong{}
	}
	index := make(map[string]model.Song, len(localSongs))
	fuzzy := make(map[string]model.Song, len(localSongs))
	for _, song := range localSongs {
		key := localKey(song.Title, song.Artist)
		if _, found := index[key]; !found {
			index[key] = song
		}
		if base := stripCatalogDesc(song.Title); base != "" {
			fkey := localKey(base, song.Artist)
			if _, found := fuzzy[fkey]; !found {
				fuzzy[fkey] = song
			}
		}
	}
	defer rows.Close()

	items := make([]PlaylistSong, 0)
	for rows.Next() {
		var ps PlaylistSong
		if err := rows.Scan(&ps.Number, &ps.Title, &ps.Artist, &ps.Language, &ps.Duration, &ps.Version); err != nil {
			continue
		}
		m, ok := index[localKey(ps.Title, ps.Artist)]
		if !ok {
			m, ok = fuzzy[localKey(stripCatalogDesc(ps.Title), ps.Artist)]
		}
		if !ok {
			m, ok = index[localKey(ps.Title, "")]
		}
		if ok {
			ps.LocalSongID = m.ID
			ps.LocalMediaType = m.MediaType
			ps.HasStems = m.HasStems || m.DualTrackMV
		}
		items = append(items, ps)
	}
	return items
}

func normalizeKey(s string) string {
	s = strings.ToLower(strings.TrimSpace(s))
	s = strings.ReplaceAll(s, " ", "")
	return s
}

func upgradeAvatarURL(u string) string {
	return strings.ReplaceAll(u, "/w/100/h/100/", "/w/300/h/300/")
}

// MarkLocalResults preserves CatalogSongs ordering (preferred MV first).
func MarkLocalResults(items []model.OnlineResult, songs []model.Song) {
	byURL := make(map[string]int)
	bySong := make(map[string]int)
	byBase := make(map[string]int)
	for i, song := range songs {
		if song.SourceURL != "" && byURL[song.SourceURL] == 0 {
			byURL[song.SourceURL] = i + 1
		}
		if strings.TrimSpace(song.Artist) != "" {
			key := localKey(song.Title, song.Artist)
			if bySong[key] == 0 {
				bySong[key] = i + 1
			}
			if base := stripCatalogDesc(song.Title); base != "" {
				bkey := localKey(base, song.Artist)
				if byBase[bkey] == 0 {
					byBase[bkey] = i + 1
				}
			}
		}
	}
	for i, item := range items {
		pos := byURL[item.URL]
		if pos == 0 {
			pos = bySong[localKey(item.Title, item.Uploader)]
		}
		if pos == 0 {
			pos = byBase[localKey(stripCatalogDesc(item.Title), item.Uploader)]
		}
		if pos > 0 {
			items[i].LocalSongID = songs[pos-1].ID
			items[i].LocalMediaType = songs[pos-1].MediaType
		}
	}
}
