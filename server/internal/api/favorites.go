package api

import (
	"database/sql"
	"encoding/json"
	"errors"
	"net/http"
	"strconv"
	"strings"
	"unicode/utf8"
)

func (s *Server) handleFavorites(w http.ResponseWriter, r *http.Request) {
	items, err := s.store.Favorites()
	if err != nil {
		writeErr(w, http.StatusInternalServerError, "无法读取常点歌单")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"items": items})
}

func (s *Server) handleFavoriteName(w http.ResponseWriter, r *http.Request) {
	var id int64
	if r.Method == http.MethodPatch {
		var err error
		id, err = strconv.ParseInt(r.PathValue("id"), 10, 64)
		if err != nil || id < 1 {
			writeErr(w, http.StatusBadRequest, "无效的歌单")
			return
		}
	}
	var body struct {
		Name string `json:"name"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 2048)).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "无效的歌单名称")
		return
	}
	name := strings.TrimSpace(body.Name)
	if name == "" || utf8.RuneCountInString(name) > 60 {
		writeErr(w, http.StatusBadRequest, "歌单名称需要 1–60 个字符")
		return
	}
	id, err := s.store.SaveFavoriteName(id, name)
	if errors.Is(err, sql.ErrNoRows) {
		writeErr(w, http.StatusNotFound, "歌单不存在")
		return
	}
	if err != nil {
		writeErr(w, http.StatusInternalServerError, "无法保存歌单")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"id": id, "name": name})
}

func (s *Server) handleFavoriteSong(w http.ResponseWriter, r *http.Request) {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil || id < 1 {
		writeErr(w, http.StatusBadRequest, "无效的歌单")
		return
	}
	err = s.store.SetFavoriteSong(id, r.PathValue("song"), r.Method == http.MethodPut)
	if errors.Is(err, sql.ErrNoRows) {
		writeErr(w, http.StatusNotFound, "歌单或歌曲不存在")
		return
	}
	if err != nil {
		writeErr(w, http.StatusInternalServerError, "无法更新歌单")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}
