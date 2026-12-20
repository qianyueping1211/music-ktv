package db

import "database/sql"

type FavoriteSong struct {
	ID        string `json:"id"`
	Title     string `json:"title"`
	Artist    string `json:"artist"`
	Available bool   `json:"available"`
}

type FavoritePlaylist struct {
	ID    int64          `json:"id"`
	Name  string         `json:"name"`
	Songs []FavoriteSong `json:"songs"`
}

func (s *Store) Favorites() ([]FavoritePlaylist, error) {
	rows, err := s.db.Query(`SELECT p.id, p.name, f.song_id,
		COALESCE(s.title, ''), COALESCE(s.artist, ''), s.id IS NOT NULL
		FROM favorite_playlists p LEFT JOIN favorite_playlist_songs f ON f.playlist_id = p.id
		LEFT JOIN songs s ON s.id = f.song_id ORDER BY p.id, f.id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	items := []FavoritePlaylist{}
	for rows.Next() {
		var id int64
		var name string
		var songID sql.NullString
		var song FavoriteSong
		if err := rows.Scan(&id, &name, &songID, &song.Title, &song.Artist, &song.Available); err != nil {
			return nil, err
		}
		if len(items) == 0 || items[len(items)-1].ID != id {
			items = append(items, FavoritePlaylist{ID: id, Name: name, Songs: []FavoriteSong{}})
		}
		if songID.Valid {
			song.ID = songID.String
			i := len(items) - 1
			items[i].Songs = append(items[i].Songs, song)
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

func (s *Store) SetFavoriteSong(playlist int64, song string, add bool) error {
	if !add {
		_, err := s.db.Exec("DELETE FROM favorite_playlist_songs WHERE playlist_id = ? AND song_id = ?", playlist, song)
		return err
	}
	// A duplicate add is idempotent. Missing songs or playlists are not recorded.
	_, err := s.db.Exec(`INSERT OR IGNORE INTO favorite_playlist_songs(playlist_id, song_id)
		SELECT p.id, s.id FROM favorite_playlists p, songs s WHERE p.id = ? AND s.id = ?`, playlist, song)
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
