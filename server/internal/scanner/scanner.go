package scanner

import (
	"crypto/sha1"
	"encoding/hex"
	"log"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"unicode"

	"github.com/dhowden/tag"
	"github.com/mozillazg/go-pinyin"
	"github.com/musicktv/music-ktv/server/internal/catalog"
	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/model"
)

var audioExts = map[string]bool{
	".mp3":  true,
	".flac": true,
	".m4a":  true,
	".wav":  true,
	".aac":  true,
	".ogg":  true,
}

var videoExts = map[string]bool{
	".mp4":  true,
	".mkv":  true,
	".webm": true,
	".mov":  true,
	".m4v":  true,
	".ts":   true,
	".m2ts": true,
	".mpg":  true,
	".mpeg": true,
}

type Scanner struct {
	tracksMu     sync.Mutex
	tracks       map[string]trackInfo
	store        *db.Store
	catalog      *catalog.Service
	ktvDir       string
	musicDir     string
	downloadsDir string
	cacheDir     string
	scanLock     sync.Mutex
	mu           sync.Mutex
	scanning     bool
}

func New(store *db.Store, cat *catalog.Service, ktvDir, musicDir, downloadsDir, cacheDir string) *Scanner {
	return &Scanner{
		store:        store,
		catalog:      cat,
		ktvDir:       ktvDir,
		musicDir:     musicDir,
		downloadsDir: downloadsDir,
		cacheDir:     cacheDir,
	}
}

func (s *Scanner) IsScanning() bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.scanning
}

func (s *Scanner) ScanAll() (int, error) {
	if !s.scanLock.TryLock() {
		return 0, nil
	}
	return s.scanLocked()
}

// ScanIncremental indexes newly added files and safely removes records for files
// deleted from disk without re-reading metadata of unchanged files.
// Safety guard: if a mounted root directory that previously held >=10 songs suddenly
// appears missing or completely empty (e.g. NAS mount drop or config typo), its songs
// are NOT wiped.
func (s *Scanner) ScanIncremental() (int, error) {
	if !s.scanLock.TryLock() {
		return 0, nil
	}
	defer s.scanLock.Unlock()
	s.mu.Lock()
	s.scanning = true
	s.mu.Unlock()
	defer func() {
		s.mu.Lock()
		s.scanning = false
		s.mu.Unlock()
	}()

	existing, err := s.store.ExistingSongPaths()
	if err != nil {
		return 0, err
	}

	_ = os.MkdirAll(filepath.Join(s.cacheDir, "covers"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "lyrics"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "stems"), 0o755)

	added := 0
	seen := make(map[string]bool, len(existing))
	dirs := []struct {
		path   string
		source string
	}{
		{s.ktvDir, "local_ktv"},
		{s.musicDir, "local"},
		{s.downloadsDir, "online"},
	}

	rootOK := make(map[string]bool, len(dirs))
	rootSeen := make(map[string]int, len(dirs))

	for _, d := range dirs {
		if d.path == "" {
			continue
		}
		if _, err := os.Stat(d.path); err != nil {
			continue
		}
		rootOK[d.path] = true
		err := filepath.WalkDir(d.path, func(p string, entry os.DirEntry, walkErr error) error {
			if walkErr != nil || entry.IsDir() {
				return nil
			}
			ext := strings.ToLower(filepath.Ext(entry.Name()))
			mediaType := ""
			if audioExts[ext] {
				mediaType = "audio"
			} else if videoExts[ext] {
				mediaType = "video"
			} else {
				return nil
			}
			id := SongIDFromPath(p)
			seen[id] = true
			rootSeen[d.path]++
			if _, ok := existing[id]; ok {
				return nil
			}
			song := s.buildSong(p, ext, mediaType, d.source)
			if err := s.store.UpsertSong(song); err != nil {
				log.Printf("[scanner] incremental upsert %s failed: %v", p, err)
				return nil
			}
			existing[song.ID] = p
			added++
			return nil
		})
		if err != nil {
			log.Printf("[scanner] incremental walk %s error: %v", d.path, err)
		}
	}

	// Count how many existing DB records belong to each root so we can guard against accidental unmount.
	rootExisting := make(map[string]int, len(dirs))
	for _, p := range existing {
		for _, d := range dirs {
			if d.path != "" && isSubPath(d.path, p) {
				rootExisting[d.path]++
				break
			}
		}
	}

	removed := 0
	for id, p := range existing {
		if seen[id] {
			continue
		}
		// Find owning root and verify it is mounted and not unexpectedly empty.
		canDelete := false
		for _, d := range dirs {
			if d.path != "" && isSubPath(d.path, p) {
				if rootOK[d.path] && !(rootExisting[d.path] >= 10 && rootSeen[d.path] == 0) {
					canDelete = true
				}
				break
			}
		}
		if !canDelete {
			continue
		}
		if err := s.store.DeleteSong(id); err != nil {
			log.Printf("[scanner] incremental delete %s failed: %v", id, err)
			continue
		}
		removed++
	}

	if added > 0 || removed > 0 {
		if err := s.store.RelinkFavorites(); err != nil {
			log.Printf("[scanner] relink favorites failed: %v", err)
		}
	}
	log.Printf("[scanner] incremental scan finished: +%d added, -%d removed", added, removed)
	return added, nil
}

// IndexFile indexes a single newly downloaded media file without walking the entire library.
func (s *Scanner) IndexFile(filePath string) (*model.Song, error) {
	if filePath == "" {
		return nil, os.ErrNotExist
	}
	clean := filepath.Clean(filePath)
	defaultSource := ""
	switch {
	case s.ktvDir != "" && isSubPath(s.ktvDir, clean):
		defaultSource = "local_ktv"
	case s.downloadsDir != "" && isSubPath(s.downloadsDir, clean):
		defaultSource = "online"
	case s.musicDir != "" && isSubPath(s.musicDir, clean):
		defaultSource = "local"
	default:
		return nil, os.ErrPermission
	}
	info, err := os.Stat(clean)
	if err != nil {
		return nil, err
	}
	if info.IsDir() {
		return nil, os.ErrInvalid
	}
	ext := strings.ToLower(filepath.Ext(clean))
	mediaType := ""
	if audioExts[ext] {
		mediaType = "audio"
	} else if videoExts[ext] {
		mediaType = "video"
	} else {
		return nil, os.ErrInvalid
	}
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "covers"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "lyrics"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "stems"), 0o755)

	song := s.buildSong(clean, ext, mediaType, defaultSource)
	if err := s.store.UpsertSong(song); err != nil {
		return nil, err
	}
	log.Printf("[scanner] indexed single file: %s (id=%s source=%s)", clean, song.ID, song.Source)
	return &song, nil
}

func isSubPath(root, target string) bool {
	rel, err := filepath.Rel(filepath.Clean(root), filepath.Clean(target))
	if err != nil {
		return false
	}
	return rel != ".." && !strings.HasPrefix(rel, ".."+string(os.PathSeparator))
}

// A scan already in progress may have passed the download directory.
// Do not block on scanLock so newly downloaded songs finish indexing immediately even during a full NAS scan.
func (s *Scanner) ScanAfterDownload() (int, error) {
	if s.downloadsDir == "" {
		return 0, nil
	}
	if _, err := os.Stat(s.downloadsDir); os.IsNotExist(err) {
		return 0, nil
	}
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "covers"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "lyrics"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "stems"), 0o755)

	count := 0
	err := filepath.WalkDir(s.downloadsDir, func(p string, entry os.DirEntry, walkErr error) error {
		if walkErr != nil || entry.IsDir() {
			return nil
		}
		ext := strings.ToLower(filepath.Ext(entry.Name()))
		mediaType := ""
		if audioExts[ext] {
			mediaType = "audio"
		} else if videoExts[ext] {
			mediaType = "video"
		} else {
			return nil
		}
		song := s.buildSong(p, ext, mediaType, "online")
		if err := s.store.UpsertSong(song); err != nil {
			log.Printf("[scanner] download upsert %s failed: %v", p, err)
			return nil
		}
		count++
		return nil
	})
	if err != nil {
		log.Printf("[scanner] download scan error: %v", err)
		return count, err
	}
	log.Printf("[scanner] fast download scan finished: %d files indexed", count)
	return count, nil
}

func (s *Scanner) scanLocked() (int, error) {
	defer s.scanLock.Unlock()
	s.mu.Lock()
	s.scanning = true
	s.mu.Unlock()

	defer func() {
		s.mu.Lock()
		s.scanning = false
		s.mu.Unlock()
	}()

	_ = os.MkdirAll(filepath.Join(s.cacheDir, "covers"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "lyrics"), 0o755)
	_ = os.MkdirAll(filepath.Join(s.cacheDir, "stems"), 0o755)

	seen := make(map[string]bool)
	count := 0

	dirs := []struct {
		path   string
		source string
	}{
		{s.ktvDir, "local_ktv"},
		{s.musicDir, "local"},
		{s.downloadsDir, "online"},
	}

	for _, d := range dirs {
		if d.path == "" {
			continue
		}
		if _, err := os.Stat(d.path); os.IsNotExist(err) {
			continue
		}
		err := filepath.WalkDir(d.path, func(p string, entry os.DirEntry, err error) error {
			if err != nil || entry.IsDir() {
				return nil
			}
			ext := strings.ToLower(filepath.Ext(entry.Name()))
			mediaType := ""
			if audioExts[ext] {
				mediaType = "audio"
			} else if videoExts[ext] {
				mediaType = "video"
			} else {
				return nil
			}

			song := s.buildSong(p, ext, mediaType, d.source)
			seen[song.ID] = true
			if err := s.store.UpsertSong(song); err != nil {
				log.Printf("[scanner] upsert %s failed: %v", p, err)
				return nil
			}
			count++
			return nil
		})
		if err != nil {
			log.Printf("[scanner] walk %s error: %v", d.path, err)
		}
	}

	if err := s.store.DeleteMissingSongs(seen); err != nil {
		log.Printf("[scanner] cleanup missing songs failed: %v", err)
	}
	// Moved/renamed files get a new path-derived ID; let playlists follow them.
	if err := s.store.RelinkFavorites(); err != nil {
		log.Printf("[scanner] relink favorites failed: %v", err)
	}
	log.Printf("[scanner] scan finished: %d songs indexed", count)
	return count, nil
}

func (s *Scanner) buildSong(filePath, ext, mediaType, defaultSource string) model.Song {
	id := SongIDFromPath(filePath)
	base := strings.TrimSuffix(filepath.Base(filePath), filepath.Ext(filePath))
	title, artist := ParseFilename(base)
	language := ""
	if defaultSource == "local_ktv" && mediaType == "video" {
		title, artist, language = parseKTV(base)
	}
	album := ""
	hasCover := false

	coverPath := filepath.Join(s.cacheDir, "covers", id+".jpg")
	if _, err := os.Stat(coverPath); err == nil {
		hasCover = true
	}

	if mediaType == "audio" {
		if f, err := os.Open(filePath); err == nil {
			if m, err := tag.ReadFrom(f); err == nil {
				if t := strings.TrimSpace(m.Title()); t != "" {
					title = t
				}
				if a := strings.TrimSpace(m.Artist()); a != "" {
					artist = a
				}
				album = strings.TrimSpace(m.Album())
				if !hasCover && m.Picture() != nil && len(m.Picture().Data) > 0 {
					if err := os.WriteFile(coverPath, m.Picture().Data, 0o644); err == nil {
						hasCover = true
					}
				}
			}
			_ = f.Close()
		}
	}

	if !hasCover {
		for _, imgExt := range []string{".jpg", ".jpeg", ".png", ".webp"} {
			sidecarImg := strings.TrimSuffix(filePath, filepath.Ext(filePath)) + imgExt
			if data, err := os.ReadFile(sidecarImg); err == nil && len(data) > 0 {
				if err := os.WriteFile(coverPath, data, 0o644); err == nil {
					hasCover = true
					break
				}
			}
		}
	}

	hasLyrics := false
	sidecarLrc := strings.TrimSuffix(filePath, filepath.Ext(filePath)) + ".lrc"
	cachedLrc := filepath.Join(s.cacheDir, "lyrics", id+".lrc")
	if _, err := os.Stat(sidecarLrc); err == nil {
		hasLyrics = true
	} else if _, err := os.Stat(cachedLrc); err == nil {
		hasLyrics = true
	}

	stemsDir := filepath.Join(s.cacheDir, "stems", id)
	hasStems := fileExists(filepath.Join(stemsDir, "vocals.m4a")) &&
		fileExists(filepath.Join(stemsDir, "instrumental.m4a"))

	dualTrackMV := false
	if mediaType == "video" && strings.Contains(strings.ToLower(base), "[dual]") {
		dualTrackMV = true
	} else if mediaType == "video" {
		dualTrackMV = s.dualVideo(filePath, ext)
	}

	py, init := BuildPinyin(title + " " + artist)

	source := defaultSource
	// Preserve KTV priority even when a local filename has a provider tag.
	if defaultSource != "local_ktv" {
		lowerBase := strings.ToLower(base)
		if strings.Contains(lowerBase, "[igeba]") || (defaultSource == "online" &&
			s.downloadsDir != "" && isSubPath(filepath.Join(s.downloadsDir, "igeba"), filePath)) {
			source = "igeba"
		} else if strings.Contains(lowerBase, "[bilibili]") {
			source = "bilibili"
		} else if strings.Contains(lowerBase, "[youtube]") {
			source = "youtube"
		}
	}
	displayTitle := cleanDisplayTitle(title)
	if language == "" && s.catalog != nil {
		language = s.catalog.LookupLanguage(displayTitle, artist)
	}

	return model.Song{
		ID:          id,
		Title:       displayTitle,
		Artist:      artist,
		Album:       album,
		Pinyin:      py,
		Initials:    init,
		Language:    language,
		MediaType:   mediaType,
		FilePath:    filePath,
		FileExt:     ext,
		HasCover:    hasCover,
		HasLyrics:   hasLyrics,
		HasStems:    hasStems,
		DualTrackMV: dualTrackMV,
		Source:      source,
	}
}

func SongIDFromPath(p string) string {
	sum := sha1.Sum([]byte(filepath.Clean(p)))
	return hex.EncodeToString(sum[:8])
}

// Library exports use Artist-Title [1080P]-Language-Genre. Keep editions in the display title.
var ktvSuffix = regexp.MustCompile(`(?i)\s*\[(?:[0-9]{3,4}p|[248]k|hd|sd)\](?:-([^-]+)(?:-.*)?)?$`)

var genreSuffix = regexp.MustCompile(`-(国语|粤语|闽南语|英语|日语|韩语)-(?:流行|摇滚|民歌|经典|舞曲|儿歌|其他|影视|戏曲|轻音乐|合唱)[^-]*$`)

var ktvDescTag = regexp.MustCompile(`(?i)\s*[\(（](?:高清|超清|蓝光|标清|演唱会|演唱会版|现场|现场版|原版|正式版|完整版|高清版|修复版|重制版|纯享版|国语|粤语|闽南语|国语版|粤语版|mv|mtv|ktv|hd|sd|4k|1080p|720p|\d+)[\)）]`)

func parseKTV(base string) (title, artist, language string) {
	cleaned := cleanDisplayTitle(base)
	if tags := genreSuffix.FindStringSubmatch(cleaned); tags != nil {
		language = tags[1]
		cleaned = strings.TrimSpace(strings.TrimSuffix(cleaned, tags[0]))
	}
	if loc := ktvSuffix.FindStringSubmatchIndex(cleaned); loc != nil {
		if loc[2] >= 0 {
			language = strings.TrimSpace(cleaned[loc[2]:loc[3]])
		}
		cleaned = strings.TrimSpace(cleaned[:loc[0]])
	}
	if strings.Contains(cleaned, " - ") {
		title, artist = ParseFilename(cleaned)
	} else if a, t, ok := strings.Cut(cleaned, "-"); ok && strings.TrimSpace(t) != "" && strings.TrimSpace(a) != "" {
		title, artist = strings.TrimSpace(t), strings.TrimSpace(a)
	} else {
		title = cleaned
	}
	if stripped := strings.TrimSpace(ktvDescTag.ReplaceAllString(title, "")); stripped != "" {
		title = stripped
	}
	return title, artist, language
}

func ParseFilename(base string) (title, artist string) {
	cleaned := cleanDisplayTitle(base)
	parts := strings.SplitN(cleaned, " - ", 2)
	if len(parts) == 2 {
		return strings.TrimSpace(parts[1]), strings.TrimSpace(parts[0])
	}
	return cleaned, ""
}

var providerTagRe = regexp.MustCompile(`(?i)\s*\[(igeba|dual|bilibili|youtube)\]\s*`)

func cleanDisplayTitle(s string) string {
	return strings.TrimSpace(providerTagRe.ReplaceAllString(s, " "))
}

func BuildPinyin(text string) (full string, initials string) {
	args := pinyin.NewArgs()
	args.Style = pinyin.Normal

	var fullBuf strings.Builder
	var initBuf strings.Builder

	for _, r := range text {
		if unicode.Is(unicode.Han, r) {
			py := pinyin.Pinyin(string(r), args)
			if len(py) > 0 && len(py[0]) > 0 {
				word := strings.ToLower(py[0][0])
				fullBuf.WriteString(word)
				initBuf.WriteByte(word[0])
			}
		} else if unicode.IsLetter(r) || unicode.IsDigit(r) {
			lr := unicode.ToLower(r)
			fullBuf.WriteRune(lr)
			initBuf.WriteRune(lr)
		}
	}
	return fullBuf.String(), initBuf.String()
}

func fileExists(p string) bool {
	info, err := os.Stat(p)
	return err == nil && !info.IsDir() && info.Size() > 0
}
