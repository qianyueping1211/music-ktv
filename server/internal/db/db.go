package db

import (
	"database/sql"
	"encoding/json"
	"fmt"
	"strings"
	"time"

	"github.com/musicktv/music-ktv/server/internal/model"
	_ "modernc.org/sqlite"
)

type Store struct {
	db *sql.DB
}

func Open(path string) (*Store, error) {
	conn, err := sql.Open("sqlite", path)
	if err != nil {
		return nil, err
	}
	conn.SetMaxOpenConns(4)
	if _, err := conn.Exec(`PRAGMA journal_mode=WAL; PRAGMA synchronous=NORMAL; PRAGMA cache_size=-16000; PRAGMA busy_timeout=5000;`); err != nil {
		_ = conn.Close()
		return nil, err
	}
	s := &Store{db: conn}
	if err := s.migrate(); err != nil {
		_ = conn.Close()
		return nil, err
	}
	return s, nil
}

func (s *Store) Close() error {
	return s.db.Close()
}

func (s *Store) migrate() error {
	schema := `
	CREATE TABLE IF NOT EXISTS songs (
		id TEXT PRIMARY KEY,
		title TEXT NOT NULL,
		artist TEXT NOT NULL DEFAULT '',
		album TEXT NOT NULL DEFAULT '',
		pinyin TEXT NOT NULL DEFAULT '',
		initials TEXT NOT NULL DEFAULT '',
		media_type TEXT NOT NULL DEFAULT 'audio',
		file_path TEXT NOT NULL UNIQUE,
		file_ext TEXT NOT NULL DEFAULT '',
		duration_ms INTEGER NOT NULL DEFAULT 0,
		has_cover INTEGER NOT NULL DEFAULT 0,
		has_lyrics INTEGER NOT NULL DEFAULT 0,
		has_stems INTEGER NOT NULL DEFAULT 0,
		dual_track_mv INTEGER NOT NULL DEFAULT 0,
		source TEXT NOT NULL DEFAULT 'local',
		source_url TEXT NOT NULL DEFAULT '',
		created_at INTEGER NOT NULL,
		updated_at INTEGER NOT NULL
	);
	CREATE INDEX IF NOT EXISTS idx_songs_title ON songs(title);
	CREATE INDEX IF NOT EXISTS idx_songs_artist ON songs(artist);
	CREATE INDEX IF NOT EXISTS idx_songs_initials ON songs(initials);
	CREATE INDEX IF NOT EXISTS idx_songs_pinyin ON songs(pinyin);

	CREATE TABLE IF NOT EXISTS tasks (
		id TEXT PRIMARY KEY,
		type TEXT NOT NULL,
		status TEXT NOT NULL,
		progress INTEGER NOT NULL DEFAULT 0,
		message TEXT NOT NULL DEFAULT '',
		song_id TEXT NOT NULL DEFAULT '',
		title TEXT NOT NULL DEFAULT '',
		source TEXT NOT NULL DEFAULT '',
		created_at INTEGER NOT NULL,
		updated_at INTEGER NOT NULL
	);

	CREATE TABLE IF NOT EXISTS favorite_playlists (
		id INTEGER PRIMARY KEY,
		name TEXT NOT NULL
	);
	CREATE TABLE IF NOT EXISTS favorite_playlist_songs (
		id INTEGER PRIMARY KEY,
		playlist_id INTEGER NOT NULL,
		song_id TEXT NOT NULL,
		UNIQUE(playlist_id, song_id)
	);

	CREATE TABLE IF NOT EXISTS kv_settings (
		key TEXT PRIMARY KEY,
		value TEXT NOT NULL
	);
	`
	_, err := s.db.Exec(schema)
	if err != nil {
		return err
	}
	var count int
	if err := s.db.QueryRow(`SELECT count(*) FROM pragma_table_info('tasks') WHERE name='auto_queue'`).Scan(&count); err != nil {
		return err
	}
	if count == 0 {
		if _, err := s.db.Exec(`ALTER TABLE tasks ADD COLUMN auto_queue INTEGER NOT NULL DEFAULT 0`); err != nil {
			return err
		}
	}
	if err := s.db.QueryRow(`SELECT count(*) FROM pragma_table_info('tasks') WHERE name='priority'`).Scan(&count); err != nil {
		return err
	}
	if count == 0 {
		if _, err := s.db.Exec(`ALTER TABLE tasks ADD COLUMN priority INTEGER NOT NULL DEFAULT 0`); err != nil {
			return err
		}
	}
	if err := s.db.QueryRow("SELECT count(*) FROM pragma_table_info('tasks') WHERE name='order_data'").Scan(&count); err != nil {
		return err
	}
	if count == 0 {
		if _, err := s.db.Exec("ALTER TABLE tasks ADD COLUMN order_data TEXT NOT NULL DEFAULT ''"); err != nil {
			return err
		}
	}
	if _, err := s.db.Exec("CREATE UNIQUE INDEX IF NOT EXISTS one_active_order ON tasks(json_extract(order_data,'$.url')) WHERE order_data!='' AND status IN ('queued','running') AND auto_queue=1"); err != nil {
		return err
	}
	// Non-destructive column migration for existing DBs
	_, _ = s.db.Exec(`ALTER TABLE songs ADD COLUMN language TEXT NOT NULL DEFAULT ''`)
	s.migrateFavorites()
	return nil
}

func (s *Store) UpsertSong(song model.Song) error {
	now := time.Now().UnixMilli()
	if song.CreatedAt == 0 {
		song.CreatedAt = now
	}
	song.UpdatedAt = now
	_, err := s.db.Exec(`
		INSERT INTO songs (
			id, title, artist, album, pinyin, initials, language, media_type, file_path, file_ext,
			duration_ms, has_cover, has_lyrics, has_stems, dual_track_mv, source, source_url,
			created_at, updated_at
		) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		ON CONFLICT(id) DO UPDATE SET
			title=excluded.title,
			artist=excluded.artist,
			album=excluded.album,
			pinyin=excluded.pinyin,
			initials=excluded.initials,
			language=CASE WHEN excluded.language != '' THEN excluded.language ELSE songs.language END,
			media_type=excluded.media_type,
			file_path=excluded.file_path,
			file_ext=excluded.file_ext,
			duration_ms=CASE WHEN excluded.duration_ms > 0 THEN excluded.duration_ms ELSE songs.duration_ms END,
			has_cover=excluded.has_cover,
			has_lyrics=CASE WHEN excluded.has_lyrics = 1 THEN 1 ELSE songs.has_lyrics END,
			has_stems=excluded.has_stems,
			dual_track_mv=excluded.dual_track_mv,
			source=excluded.source,
			source_url=CASE WHEN excluded.source_url != '' THEN excluded.source_url ELSE songs.source_url END,
			updated_at=excluded.updated_at
	`,
		song.ID, song.Title, song.Artist, song.Album, song.Pinyin, song.Initials, song.Language,
		song.MediaType, song.FilePath, song.FileExt, song.DurationMs,
		boolToInt(song.HasCover), boolToInt(song.HasLyrics), boolToInt(song.HasStems),
		boolToInt(song.DualTrackMV), song.Source, song.SourceURL,
		song.CreatedAt, song.UpdatedAt,
	)
	return err
}

func (s *Store) SongCount() (int, error) {
	var total int
	err := s.db.QueryRow(`SELECT COUNT(*) FROM songs`).Scan(&total)
	return total, err
}

func (s *Store) LocalSingerCounts() (map[string]int, error) {
	rows, err := s.db.Query(`SELECT TRIM(artist), COUNT(*) FROM songs WHERE TRIM(artist) != '' GROUP BY TRIM(artist)`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	counts := make(map[string]int)
	for rows.Next() {
		var name string
		var cnt int
		if err := rows.Scan(&name, &cnt); err != nil {
			return nil, err
		}
		counts[name] = cnt
	}
	return counts, rows.Err()
}

func (s *Store) ExistingSongPaths() (map[string]string, error) {
	rows, err := s.db.Query(`SELECT id, file_path FROM songs`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	paths := make(map[string]string)
	for rows.Next() {
		var id, p string
		if err := rows.Scan(&id, &p); err != nil {
			return nil, err
		}
		paths[id] = p
	}
	return paths, rows.Err()
}

func (s *Store) ExistingSongIDs() (map[string]bool, error) {
	rows, err := s.db.Query(`SELECT id FROM songs`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	ids := make(map[string]bool)
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		ids[id] = true
	}
	return ids, rows.Err()
}

func (s *Store) DeleteSong(id string) error {
	_, err := s.db.Exec(`DELETE FROM songs WHERE id = ?`, id)
	return err
}

func (s *Store) DeleteMissingSongs(existingIDs map[string]bool) error {
	rows, err := s.db.Query(`SELECT id FROM songs`)
	if err != nil {
		return err
	}
	defer rows.Close()

	var toDelete []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err == nil {
			if !existingIDs[id] {
				toDelete = append(toDelete, id)
			}
		}
	}
	for _, id := range toDelete {
		if _, err := s.db.Exec(`DELETE FROM songs WHERE id = ?`, id); err != nil {
			return err
		}
	}
	return nil
}

func (s *Store) GetSong(id string) (*model.Song, error) {
	row := s.db.QueryRow(`
		SELECT id, title, artist, album, pinyin, initials, language, media_type, file_path, file_ext,
		       duration_ms, has_cover, has_lyrics, has_stems, dual_track_mv, source, source_url,
		       created_at, updated_at
		FROM songs WHERE id = ?
	`, id)
	song, err := scanSong(row)
	if err == sql.ErrNoRows {
		return nil, nil
	}
	return &song, err
}

// Apply priority before pagination and use the path-derived ID to break ties.
const songOrder = `(source='local_ktv' AND media_type='video') DESC,
 (media_type='video') DESC, has_stems DESC, updated_at DESC, title ASC, id ASC`

// Catalog matching needs every title and artist, including tracks beyond the first page.
func (s *Store) CatalogSongs() ([]model.Song, error) {
	rows, err := s.db.Query(`SELECT id,title,artist,file_path,has_stems,dual_track_mv,media_type,source_url FROM songs ORDER BY ` + songOrder)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var songs []model.Song
	for rows.Next() {
		var song model.Song
		if err := rows.Scan(&song.ID, &song.Title, &song.Artist, &song.FilePath, &song.HasStems, &song.DualTrackMV, &song.MediaType, &song.SourceURL); err != nil {
			return nil, err
		}
		songs = append(songs, song)
	}
	return songs, rows.Err()
}

func (s *Store) ListSongs(query, mediaType string, limit, offset int) ([]model.Song, int, error) {
	return s.ListSongsBy(query, "", mediaType, limit, offset)
}

func (s *Store) ListSongsBy(query, artist, mediaType string, limit, offset int) ([]model.Song, int, error) {
	if limit <= 0 || limit > 500 {
		limit = 50
	}
	if offset < 0 {
		offset = 0
	}

	var where []string
	var args []any

	a := strings.TrimSpace(strings.ToLower(artist))
	if a != "" {
		likeA := "%" + a + "%"
		where = append(where, `LOWER(artist) LIKE ?`)
		args = append(args, likeA)
	}

	q := strings.TrimSpace(strings.ToLower(query))
	if q != "" {
		if a != "" {
			like := "%" + q + "%"
			where = append(where, `(LOWER(title) LIKE ? OR LOWER(album) LIKE ? OR LOWER(pinyin) LIKE ? OR LOWER(initials) LIKE ?)`)
			args = append(args, like, like, like, like)
		} else {
			for _, tok := range strings.Fields(q) {
				like := "%" + tok + "%"
				where = append(where, `(LOWER(title) LIKE ? OR LOWER(artist) LIKE ? OR LOWER(album) LIKE ? OR LOWER(pinyin) LIKE ? OR LOWER(initials) LIKE ? OR LOWER(language) LIKE ? OR LOWER(artist || ' ' || title) LIKE ? OR LOWER(title || ' ' || artist) LIKE ?)`)
				args = append(args, like, like, like, like, like, like, like, like)
			}
		}
	}
	if mediaType == "audio" || mediaType == "video" {
		where = append(where, `media_type = ?`)
		args = append(args, mediaType)
	}

	whereSQL := ""
	if len(where) > 0 {
		whereSQL = " WHERE " + strings.Join(where, " AND ")
	}

	var total int
	if err := s.db.QueryRow(`SELECT COUNT(*) FROM songs`+whereSQL, args...).Scan(&total); err != nil {
		return nil, 0, err
	}

	listArgs := append(append([]any{}, args...), limit, offset)
	rows, err := s.db.Query(`
		SELECT id, title, artist, album, pinyin, initials, language, media_type, file_path, file_ext,
		       duration_ms, has_cover, has_lyrics, has_stems, dual_track_mv, source, source_url,
		       created_at, updated_at
		FROM songs`+whereSQL+`
		ORDER BY `+songOrder+`
		LIMIT ? OFFSET ?
	`, listArgs...)
	if err != nil {
		return nil, 0, err
	}
	defer rows.Close()

	songs := make([]model.Song, 0)
	for rows.Next() {
		song, err := scanSong(rows)
		if err != nil {
			return nil, 0, err
		}
		songs = append(songs, song)
	}
	return songs, total, nil
}

func (s *Store) SetSongStems(id string, hasStems, dualTrackMV bool) error {
	_, err := s.db.Exec(`UPDATE songs SET has_stems = ?, dual_track_mv = ?, updated_at = ? WHERE id = ?`,
		boolToInt(hasStems), boolToInt(dualTrackMV), time.Now().UnixMilli(), id)
	return err
}

func (s *Store) SetSongLyrics(id string, hasLyrics bool) error {
	_, err := s.db.Exec(`UPDATE songs SET has_lyrics = ?, updated_at = ? WHERE id = ?`,
		boolToInt(hasLyrics), time.Now().UnixMilli(), id)
	return err
}

func (s *Store) UpsertTask(t model.Task) error { return s.SaveOrder(t, "") }

func (s *Store) FailedOrder(id string) (string, string, string, error) {
	var kind, raw, song string
	err := s.db.QueryRow("SELECT type,order_data,song_id FROM tasks WHERE id=? AND status='failed'", id).Scan(&kind, &raw, &song)
	return kind, raw, song, err
}

func (s *Store) OrderData(id string) string {
	var raw string
	_ = s.db.QueryRow("SELECT order_data FROM tasks WHERE id=?", id).Scan(&raw)
	return raw
}

func (s *Store) SaveOrder(t model.Task, raw string) error {
	now := time.Now().UnixMilli()
	if t.CreatedAt == 0 {
		t.CreatedAt = now
	}
	t.UpdatedAt = now
	_, err := s.db.Exec(`
		INSERT INTO tasks (id, type, status, progress, message, song_id, title, source, created_at, updated_at, auto_queue,order_data)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		ON CONFLICT(id) DO UPDATE SET
			status=excluded.status,
			progress=excluded.progress,
			message=excluded.message,
			song_id=CASE WHEN excluded.song_id != '' THEN excluded.song_id ELSE tasks.song_id END,
			title=CASE WHEN excluded.title != '' THEN excluded.title ELSE tasks.title END,
			updated_at=excluded.updated_at
	`, t.ID, t.Type, t.Status, t.Progress, t.Message, t.SongID, t.Title, t.Source, t.CreatedAt, t.UpdatedAt, t.AutoQueue, raw)
	return err
}

func (s *Store) ListTasks(limit int) ([]model.Task, error) {
	if limit <= 0 || limit > 100 {
		limit = 30
	}
	rows, err := s.db.Query(`
		SELECT id, type, status, progress, message, song_id, title, source, created_at, updated_at, auto_queue,priority
		FROM tasks ORDER BY (status IN ('running','queued')) DESC,updated_at DESC LIMIT ?
	`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	tasks := make([]model.Task, 0)
	for rows.Next() {
		var t model.Task
		if err := rows.Scan(&t.ID, &t.Type, &t.Status, &t.Progress, &t.Message, &t.SongID, &t.Title, &t.Source, &t.CreatedAt, &t.UpdatedAt, &t.AutoQueue, &t.Priority); err != nil {
			return nil, err
		}
		tasks = append(tasks, t)
	}
	return tasks, nil
}

func (s *Store) DeleteTask(id string) error {
	_, err := s.db.Exec(`DELETE FROM tasks WHERE id = ?`, id)
	return err
}

func (s *Store) ClearFinishedTasks() (int64, error) {
	res, err := s.db.Exec(`DELETE FROM tasks WHERE status IN ('completed', 'failed', 'cancelled')`)
	if err != nil {
		return 0, err
	}
	return res.RowsAffected()
}

func (s *Store) MarkTaskArchived(oldSongID, newSongID string) error {
	_, err := s.db.Exec(`UPDATE tasks SET song_id = ?, message = '已转存到 KTV' WHERE song_id = ?`, newSongID, oldSongID)
	return err
}

func (s *Store) GetSettings() (model.Settings, error) {
	def := model.Settings{
		ServerName:   "Music KTV",
		AutoSeparate: true,
		AsrURL:       "http://192.168.3.11:8780",
	}
	var raw string
	err := s.db.QueryRow(`SELECT value FROM kv_settings WHERE key = 'app_settings'`).Scan(&raw)
	if err == sql.ErrNoRows {
		return def, nil
	}
	if err != nil {
		return def, err
	}
	if err := json.Unmarshal([]byte(raw), &def); err != nil {
		return def, fmt.Errorf("decode settings: %w", err)
	}
	if def.ServerName == "" {
		def.ServerName = "Music KTV"
	}
	if def.AsrURL == "" {
		def.AsrURL = "http://192.168.3.11:8780"
	}
	return def, nil
}

func (s *Store) SaveSettings(cfg model.Settings) error {
	raw, err := json.Marshal(cfg)
	if err != nil {
		return err
	}
	_, err = s.db.Exec(`
		INSERT INTO kv_settings (key, value) VALUES ('app_settings', ?)
		ON CONFLICT(key) DO UPDATE SET value = excluded.value
	`, string(raw))
	return err
}

type rowScanner interface {
	Scan(dest ...any) error
}

func scanSong(r rowScanner) (model.Song, error) {
	var song model.Song
	var hasCover, hasLyrics, hasStems, dualTrackMV int
	err := r.Scan(
		&song.ID, &song.Title, &song.Artist, &song.Album, &song.Pinyin, &song.Initials, &song.Language,
		&song.MediaType, &song.FilePath, &song.FileExt, &song.DurationMs,
		&hasCover, &hasLyrics, &hasStems, &dualTrackMV,
		&song.Source, &song.SourceURL, &song.CreatedAt, &song.UpdatedAt,
	)
	song.HasCover = hasCover == 1
	song.HasLyrics = hasLyrics == 1
	song.HasStems = hasStems == 1
	song.DualTrackMV = dualTrackMV == 1
	return song, err
}

func boolToInt(b bool) int {
	if b {
		return 1
	}
	return 0
}

// A late callback must not bring a cancelled job back to life or queue a song twice.
func (s *Store) ApplyWorkerTask(t *model.Task, expected int64) (bool, error) {
	err := s.db.QueryRow(`UPDATE tasks SET status=?,progress=?,message=?,
        song_id=COALESCE(NULLIF(?,''),song_id),title=COALESCE(NULLIF(?,''),title),
        updated_at=MAX(updated_at+1,?) WHERE id=? AND status IN ('running','queued')
        AND (?=0 OR updated_at=?) RETURNING auto_queue,priority,source,song_id,title,updated_at,type`, t.Status, t.Progress, t.Message, t.SongID, t.Title, time.Now().UnixMilli(), t.ID, expected, expected).Scan(&t.AutoQueue, &t.Priority, &t.Source, &t.SongID, &t.Title, &t.UpdatedAt, &t.Type)
	if err == sql.ErrNoRows {
		return false, nil
	}
	return err == nil, err
}

func (s *Store) QuietTasks(cutoff int64) ([]model.Task, error) {
	rows, err := s.db.Query(`SELECT id,type,progress,song_id,title,source,updated_at
    FROM tasks WHERE status IN ('running','queued') AND updated_at<? ORDER BY updated_at`, cutoff)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var result []model.Task
	for rows.Next() {
		var t model.Task
		if err := rows.Scan(&t.ID, &t.Type, &t.Progress, &t.SongID, &t.Title, &t.Source, &t.UpdatedAt); err != nil {
			return nil, err
		}
		result = append(result, t)
	}
	return result, rows.Err()
}

func (s *Store) SetTaskPriority(id string, priority bool) (*model.Task, error) {
	var t model.Task
	err := s.db.QueryRow(`UPDATE tasks SET priority=? WHERE id=? AND auto_queue=1 AND status IN ('running','queued')
    RETURNING id,type,status,progress,message,song_id,title,source,created_at,updated_at,auto_queue,priority`, priority, id).Scan(&t.ID, &t.Type, &t.Status, &t.Progress, &t.Message, &t.SongID, &t.Title, &t.Source, &t.CreatedAt, &t.UpdatedAt, &t.AutoQueue, &t.Priority)
	if err == sql.ErrNoRows {
		return nil, nil
	}
	return &t, err
}
