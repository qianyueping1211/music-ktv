package db

import (
	"database/sql"
	"path/filepath"
	"strings"
	"unicode/utf8"
)

type FavoriteSong struct {
	ID        string `json:"id"`
	Title     string `json:"title"`
	Artist    string `json:"artist"`
	FilePath  string `json:"file_path"`
	MediaType string `json:"media_type"`
	Available bool   `json:"available"`
	Status    string `json:"status,omitempty"`
	Progress  int    `json:"progress,omitempty"`
}

type FavoritePlaylist struct {
	ID    int64          `json:"id"`
	Name  string         `json:"name"`
	Songs []FavoriteSong `json:"songs"`
}

// migrateFavorites adds the real-path snapshot columns. Song IDs are derived
// from file paths, so moving or renaming a file (e.g. re-sorting the KTV folder
// by artist) changes the ID. The snapshot lets playlists follow the file.
func (s *Store) migrateFavorites() {
	for _, col := range []string{"file_path", "title", "artist", "media_type"} {
		_, _ = s.db.Exec(`ALTER TABLE favorite_playlist_songs ADD COLUMN ` + col + ` TEXT NOT NULL DEFAULT ''`)
	}
	_, _ = s.db.Exec(`UPDATE favorite_playlist_songs SET
		file_path = COALESCE((SELECT file_path FROM songs WHERE songs.id = favorite_playlist_songs.song_id), ''),
		title = COALESCE((SELECT title FROM songs WHERE songs.id = favorite_playlist_songs.song_id), ''),
		artist = COALESCE((SELECT artist FROM songs WHERE songs.id = favorite_playlist_songs.song_id), ''),
		media_type = COALESCE((SELECT media_type FROM songs WHERE songs.id = favorite_playlist_songs.song_id), '')
		WHERE file_path = '' AND EXISTS (SELECT 1 FROM songs WHERE songs.id = favorite_playlist_songs.song_id)`)
}

// RelinkFavorites repairs playlist entries whose song ID no longer exists,
// matching by exact path, then same file name in another folder, then title+artist.
func (s *Store) RelinkFavorites() error {
	rows, err := s.db.Query(`SELECT f.id, f.file_path, f.title, f.artist, f.media_type
		FROM favorite_playlist_songs f LEFT JOIN songs s ON s.id = f.song_id
		WHERE s.id IS NULL AND f.song_id NOT LIKE 'pending:%'`)
	if err != nil {
		return err
	}
	type orphan struct {
		id                                int64
		path, title, artist, mediaType string
	}
	var orphans []orphan
	for rows.Next() {
		var o orphan
		if err := rows.Scan(&o.id, &o.path, &o.title, &o.artist, &o.mediaType); err != nil {
			rows.Close()
			return err
		}
		orphans = append(orphans, o)
	}
	rows.Close()

	for _, o := range orphans {
		newID, newPath := s.resolveFavorite(o.path, o.title, o.artist, o.mediaType)
		if newID == "" {
			continue
		}
		res, err := s.db.Exec(`UPDATE OR IGNORE favorite_playlist_songs SET song_id = ?, file_path = ? WHERE id = ?`,
			newID, newPath, o.id)
		if err != nil {
			return err
		}
		if n, _ := res.RowsAffected(); n == 0 {
			// The playlist already holds the relocated song; drop the stale duplicate.
			_, _ = s.db.Exec(`DELETE FROM favorite_playlist_songs WHERE id = ?`, o.id)
		}
	}
	return nil
}

func (s *Store) resolveFavorite(path, title, artist, mediaType string) (string, string) {
	var id, p string
	if path != "" {
		if err := s.db.QueryRow(`SELECT id, file_path FROM songs WHERE file_path = ?`, path).Scan(&id, &p); err == nil {
			return id, p
		}
		base := filepath.Base(strings.ReplaceAll(path, "\\", "/"))
		if base != "" && base != "." && base != "/" {
			suffix := "/" + base
			if err := s.db.QueryRow(`SELECT id, file_path FROM songs WHERE substr(file_path, -?) = ?
				ORDER BY (source='local_ktv') DESC, updated_at DESC LIMIT 1`,
				utf8.RuneCountInString(suffix), suffix).Scan(&id, &p); err == nil {
				return id, p
			}
		}
	}
	if title != "" {
		if err := s.db.QueryRow(`SELECT id, file_path FROM songs WHERE title = ? AND (? = '' OR artist = ?)
			ORDER BY (media_type = ?) DESC, (source='local_ktv') DESC, updated_at DESC LIMIT 1`,
			title, artist, artist, mediaType).Scan(&id, &p); err == nil {
			return id, p
		}
	}
	return "", ""
}

func (s *Store) Favorites() ([]FavoritePlaylist, error) {
	_ = s.RelinkFavorites()
	rows, err := s.db.Query(`SELECT p.id, p.name, f.song_id,
		COALESCE(NULLIF(s.title, ''), f.title, ''), COALESCE(NULLIF(s.artist, ''), f.artist, ''),
		COALESCE(s.file_path, f.file_path, ''), COALESCE(s.media_type, f.media_type, ''), s.id IS NOT NULL,
		COALESCE(t.status, ''), COALESCE(t.progress, 0)
		FROM favorite_playlists p LEFT JOIN favorite_playlist_songs f ON f.playlist_id = p.id
		LEFT JOIN songs s ON s.id = f.song_id
		LEFT JOIN tasks t ON f.song_id = 'pending:' || t.id
		ORDER BY p.id, f.id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	items := []FavoritePlaylist{}
	for rows.Next() {
		var id int64
		var name string
		var songID, title, artist, path, mediaType, taskStatus sql.NullString
		var available bool
		var taskProgress int
		if err := rows.Scan(&id, &name, &songID, &title, &artist, &path, &mediaType, &available, &taskStatus, &taskProgress); err != nil {
			return nil, err
		}
		if len(items) == 0 || items[len(items)-1].ID != id {
			items = append(items, FavoritePlaylist{ID: id, Name: name, Songs: []FavoriteSong{}})
		}
		if songID.Valid {
			status := ""
			progress := 0
			if strings.HasPrefix(songID.String, "pending:") {
				switch taskStatus.String {
				case "queued", "running", "":
					status = "downloading"
					progress = taskProgress
				case "failed", "cancelled":
					status = taskStatus.String
				}
			}
			i := len(items) - 1
			items[i].Songs = append(items[i].Songs, FavoriteSong{
				ID: songID.String, Title: title.String, Artist: artist.String,
				FilePath: path.String, MediaType: mediaType.String, Available: available,
				Status: status, Progress: progress,
			})
		}
	}
	return items, rows.Err()
}

func (s *Store) SaveFavoriteName(id int64, name string) (int64, error) {
	if id == 0 {
		row, err := s.db.Exec("INSERT INTO favorite_playlists(name) VALUES (?)", name)
		if err != nil {
			return 0, err
		}
		return row.LastInsertId()
	}
	result, err := s.db.Exec("UPDATE favorite_playlists SET name = ? WHERE id = ?", name, id)
	if err != nil {
		return 0, err
	}
	n, err := result.RowsAffected()
	if err != nil {
		return 0, err
	}
	if n == 0 {
		return 0, sql.ErrNoRows
	}
	return id, nil
}

func (s *Store) FavoriteExists(id int64) bool {
	if id <= 0 {
		return false
	}
	var exists bool
	_ = s.db.QueryRow("SELECT EXISTS(SELECT 1 FROM favorite_playlists WHERE id = ?)", id).Scan(&exists)
	return exists
}

func (s *Store) ReplaceFavoriteSong(oldSongID, newSongID string) error {
	if oldSongID == "" || newSongID == "" || oldSongID == newSongID {
		return nil
	}
	var filePath, title, artist, mediaType string
	if err := s.db.QueryRow(`SELECT file_path, title, artist, media_type FROM songs WHERE id = ?`, newSongID).
		Scan(&filePath, &title, &artist, &mediaType); err != nil {
		return err
	}
	if _, err := s.db.Exec(`UPDATE OR IGNORE favorite_playlist_songs
		SET song_id = ?, file_path = ?, title = ?, artist = ?, media_type = ?
		WHERE song_id = ?`,
		newSongID, filePath, title, artist, mediaType, oldSongID); err != nil {
		return err
	}
	// Drop any leftover duplicate row if the playlist already contained newSongID.
	_, err := s.db.Exec(`DELETE FROM favorite_playlist_songs WHERE song_id = ?`, oldSongID)
	return err
}

func (s *Store) AddPendingFavorite(playlist int64, taskID, title, artist string) error {
	if !s.FavoriteExists(playlist) {
		return sql.ErrNoRows
	}
	_, err := s.db.Exec(`INSERT OR IGNORE INTO favorite_playlist_songs(playlist_id, song_id, file_path, title, artist, media_type)
		VALUES (?, ?, '', ?, ?, 'video')`, playlist, "pending:"+taskID, title, artist)
	return err
}

func (s *Store) ResolvePendingFavorite(playlist int64, taskID, songID string) error {
	pendingKey := "pending:" + taskID
	var filePath, title, artist, mediaType string
	if err := s.db.QueryRow(`SELECT file_path, title, artist, media_type FROM songs WHERE id = ?`, songID).
		Scan(&filePath, &title, &artist, &mediaType); err != nil {
		return err
	}
	res, err := s.db.Exec(`UPDATE OR IGNORE favorite_playlist_songs
		SET song_id = ?, file_path = ?, title = ?, artist = ?, media_type = ?
		WHERE playlist_id = ? AND song_id = ?`,
		songID, filePath, title, artist, mediaType, playlist, pendingKey)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n > 0 {
		return nil
	}
	// Either the pending row was removed or the real song was already in the playlist.
	_, _ = s.db.Exec(`DELETE FROM favorite_playlist_songs WHERE playlist_id = ? AND song_id = ?`, playlist, pendingKey)
	return s.SetFavoriteSong(playlist, songID, true)
}

func (s *Store) SetFavoriteSong(playlist int64, song string, add bool) error {
	if !add {
		_, err := s.db.Exec("DELETE FROM favorite_playlist_songs WHERE playlist_id = ? AND song_id = ?", playlist, song)
		return err
	}
	// A duplicate add is idempotent. Missing songs or playlists are not recorded.
	// Persist the real on-disk path plus a title/artist snapshot so the entry survives moves.
	_, err := s.db.Exec(`INSERT INTO favorite_playlist_songs(playlist_id, song_id, file_path, title, artist, media_type)
		SELECT p.id, s.id, s.file_path, s.title, s.artist, s.media_type
		FROM favorite_playlists p, songs s WHERE p.id = ? AND s.id = ?
		ON CONFLICT(playlist_id, song_id) DO UPDATE SET
			file_path = excluded.file_path, title = excluded.title,
			artist = excluded.artist, media_type = excluded.media_type`, playlist, song)
	if err != nil {
		return err
	}
	var exists bool
	err = s.db.QueryRow(`SELECT EXISTS(SELECT 1 FROM favorite_playlist_songs f
		JOIN songs s ON s.id = f.song_id WHERE f.playlist_id = ? AND f.song_id = ?)`, playlist, song).Scan(&exists)
	if err != nil {
		return err
	}
	if !exists {
		return sql.ErrNoRows
	}
	return nil
}
