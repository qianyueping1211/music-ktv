package catalog

import (
	"errors"
	"regexp"
	"strings"

	"github.com/musicktv/music-ktv/server/internal/model"
)

var numberPattern = regexp.MustCompile("^[0-9]{1,16}$")

// Igeba uses opaque numeric strings. Never strip leading zeroes or accept media URLs from clients.
func (s *Service) Igeba(query string, exact bool) ([]model.OnlineResult, error) {
	return s.IgebaFiltered(query, "", exact)
}

func (s *Service) IgebaFiltered(query, artist string, exact bool) ([]model.OnlineResult, error) {
	if s == nil || s.catalogDB == nil {
		return nil, errors.New("请挂载 igeba_catalog.db 并重启服务")
	}
	query = strings.TrimSpace(query)
	artist = strings.TrimSpace(artist)
	var where string
	var orderBy string
	var args []any

	if exact {
		if !numberPattern.MatchString(query) {
			return nil, errors.New("无效的歌曲编号")
		}
		where = "number = ?"
		orderBy = "sort_no"
		args = append(args, query)
	} else if artist != "" {
		conds := []string{"instr(upper(coalesce(singer,'')), upper(?)) > 0"}
		args = append(args, artist)
		if query != "" {
			conds = append(conds, `(instr(upper(name), upper(?)) > 0 OR instr(upper(pinyin), upper(?)) > 0 OR instr(upper(pinyin_full), upper(?)) > 0 OR instr(number, ?) > 0)`)
			args = append(args, query, query, query, query)
			orderBy = "trim(name)=? DESC, sort_no"
			args = append(args, query)
		} else {
			orderBy = "trim(singer)=? DESC, sort_no"
			args = append(args, artist)
		}
		where = strings.Join(conds, " AND ")
	} else {
		where = `instr(upper(name),upper(?1)) OR instr(upper(singer),upper(?1)) OR
 instr(upper(pinyin),upper(?1)) OR instr(upper(pinyin_full),upper(?1)) OR
 instr(number,?1) OR instr(upper(trim(singer)||' '||trim(name)),upper(?1))`
		orderBy = "number=?1 DESC,trim(name)=?1 DESC,sort_no"
		args = append(args, query)
	}
	rows, err := s.catalogDB.Query(`SELECT number,trim(name),trim(coalesce(singer,'')),coalesce(duration,0)
 FROM source_songs WHERE `+where+` ORDER BY `+orderBy+` LIMIT 50`, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	items := make([]model.OnlineResult, 0)
	for rows.Next() {
		var item model.OnlineResult
		if err := rows.Scan(&item.ID, &item.Title, &item.Uploader, &item.Duration); err != nil {
			return nil, err
		}
		if !numberPattern.MatchString(item.ID) {
			continue
		}
		item.Source = "igeba"
		item.URL = "igeba:" + item.ID
		items = append(items, item)
	}
	return items, rows.Err()
}
