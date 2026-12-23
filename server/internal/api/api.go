package api

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io/fs"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/gorilla/websocket"
	"github.com/musicktv/music-ktv/server/internal/catalog"
	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/lyrics"
	"github.com/musicktv/music-ktv/server/internal/model"
	"github.com/musicktv/music-ktv/server/internal/room"
	"github.com/musicktv/music-ktv/server/internal/scanner"
	"github.com/musicktv/music-ktv/server/internal/workerclient"
	"github.com/musicktv/music-ktv/server/web"
)

type Server struct {
	store    *db.Store
	catalog  *catalog.Service
	scanner  *scanner.Scanner
	lyrics   *lyrics.Service
	room     *room.Manager
	worker   *workerclient.Client
	cacheDir string
	upgrader websocket.Upgrader
}

func New(store *db.Store, cat *catalog.Service, sc *scanner.Scanner, ly *lyrics.Service, rm *room.Manager, wk *workerclient.Client, cacheDir string) *Server {
	return &Server{
		store:    store,
		catalog:  cat,
		scanner:  sc,
		lyrics:   ly,
		room:     rm,
		worker:   wk,
		cacheDir: cacheDir,
		upgrader: websocket.Upgrader{
			CheckOrigin: func(r *http.Request) bool { return true },
		},
	}
}

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()

	// Health & Info
	mux.HandleFunc("GET /api/health", s.handleHealth)

	// Songs & Library
	mux.HandleFunc("GET /api/songs", s.handleListSongs)
	mux.HandleFunc("GET /api/songs/{id}", s.handleGetSong)
	mux.HandleFunc("POST /api/songs/{id}/separate", s.handleSeparateSong)
	mux.HandleFunc("POST /api/songs/{id}/archive", s.handleArchiveSong)

	mux.HandleFunc("GET /api/favorites", s.handleFavorites)
	mux.HandleFunc("POST /api/favorites", s.handleFavoriteName)
	mux.HandleFunc("PATCH /api/favorites/{id}", s.handleFavoriteName)
	mux.HandleFunc("PUT /api/favorites/{id}/songs/{song}", s.handleFavoriteSong)
	mux.HandleFunc("DELETE /api/favorites/{id}/songs/{song}", s.handleFavoriteSong)

	// Media Streaming (HTTP Range supported by http.ServeFile)
	mux.HandleFunc("GET /api/media/{id}", s.handleMedia)
	mux.HandleFunc("GET /api/media/{id}/vocals", s.handleStemVocals)
	mux.HandleFunc("GET /api/media/{id}/instrumental", s.handleStemInstrumental)
	mux.HandleFunc("GET /api/covers/{id}", s.handleCover)
	mux.HandleFunc("GET /api/lyrics/search", s.handleLyricsSearch)
	mux.HandleFunc("GET /api/lyrics/{id}", s.handleLyrics)
	mux.HandleFunc("PUT /api/lyrics/{id}", s.handleSaveLyrics)

	// Room & Playback Control
	mux.HandleFunc("GET /api/room", s.handleGetRoom)
	mux.HandleFunc("POST /api/room/queue", s.handleQueueAdd)
	mux.HandleFunc("POST /api/room/queue/{qid}/top", s.handleQueueTop)
	mux.HandleFunc("DELETE /api/room/queue/{qid}", s.handleQueueRemove)
	mux.HandleFunc("DELETE /api/room/queue", s.handleQueueClear)
	mux.HandleFunc("POST /api/room/control", s.handleRoomControl)

	// Online Search & Download
	mux.HandleFunc("GET /api/online/search", s.handleOnlineSearch)
	mux.HandleFunc("POST /api/online/download", s.handleOnlineDownload)

	// Voice KTV (SenseVoice /asr_ktv integration)
	mux.HandleFunc("POST /api/voice/ktv", s.handleVoiceKTV)

	// Local Catalog Enrichment (Singers Portrait Wall & 70 KTV Charts)
	mux.HandleFunc("GET /api/catalog/status", s.handleCatalogStatus)
	mux.HandleFunc("GET /api/catalog/singers/{id}/songs", s.handleSingerSongs)
	mux.HandleFunc("GET /api/catalog/singers", s.handleCatalogSingers)
	mux.HandleFunc("GET /api/catalog/playlists", s.handleCatalogPlaylists)
	mux.HandleFunc("GET /api/catalog/playlists/{id}", s.handleCatalogPlaylistSongs)

	// Tasks & Internal Worker Callback
	mux.HandleFunc("GET /api/tasks", s.handleListTasks)
	mux.HandleFunc("DELETE /api/tasks", s.handleClearFinishedTasks)
	mux.HandleFunc("DELETE /api/tasks/{id}", s.handleDeleteTask)
	mux.HandleFunc("POST /api/tasks/{id}/retry", s.handleRetry)
	mux.HandleFunc("POST /api/tasks/{id}/priority", s.handleTaskPriority)
	mux.HandleFunc("POST /api/tasks/{id}/cancel", s.handleCancelTask)
	mux.HandleFunc("POST /api/internal/task-callback", s.handleTaskCallback)

	// Admin
	mux.HandleFunc("POST /api/admin/scan", s.handleAdminScan)
	mux.HandleFunc("POST /api/admin/separate-all", s.handleAdminSeparateAll)
	mux.HandleFunc("GET /api/admin/settings", s.handleGetSettings)
	mux.HandleFunc("PUT /api/admin/settings", s.handleSaveSettings)

	// WebSocket
	mux.HandleFunc("GET /ws", s.handleWS)

	// Embedded Web UIs (/m mobile remote, /admin dashboard)
	mobileFS, _ := fs.Sub(web.Assets, "mobile")
	adminFS, _ := fs.Sub(web.Assets, "admin")
	mux.Handle("GET /m/", http.StripPrefix("/m/", http.FileServer(http.FS(mobileFS))))
	mux.HandleFunc("GET /m", func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, "/m/", http.StatusFound)
	})
	mux.Handle("GET /admin/", http.StripPrefix("/admin/", http.FileServer(http.FS(adminFS))))
	mux.HandleFunc("GET /admin", func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, "/admin/", http.StatusFound)
	})
	mux.HandleFunc("GET /{$}", func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, "/m/", http.StatusFound)
	})

	return withCORS(mux)
}

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	wkHealth, err := s.worker.Health()
	if err != nil {
		wkHealth = map[string]any{"status": "offline", "error": err.Error()}
	}
	cfg, _ := s.store.GetSettings()
	writeJSON(w, http.StatusOK, map[string]any{
		"status":      "ok",
		"server_name": cfg.ServerName,
		"scanning":    s.scanner.IsScanning(),
		"worker":      wkHealth,
	})
}

func (s *Server) handleListSongs(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query().Get("q")
	mediaType := r.URL.Query().Get("type")
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	offset, _ := strconv.Atoi(r.URL.Query().Get("offset"))
	songs, total, err := s.store.ListSongs(q, mediaType, limit, offset)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items": songs,
		"total": total,
	})
}

func (s *Server) handleGetSong(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	song, err := s.store.GetSong(id)
	if err != nil || song == nil {
		writeErr(w, http.StatusNotFound, "song not found")
		return
	}
	writeJSON(w, http.StatusOK, song)
}

func (s *Server) handleMedia(w http.ResponseWriter, r *http.Request) {
	song, err := s.store.GetSong(r.PathValue("id"))
	if err != nil || song == nil {
		http.NotFound(w, r)
		return
	}
	s.serveCompatibleMedia(w, r, song)
}

func (s *Server) handleStemVocals(w http.ResponseWriter, r *http.Request) {
	p := filepath.Join(s.cacheDir, "stems", r.PathValue("id"), "vocals.m4a")
	if _, err := os.Stat(p); err != nil {
		http.NotFound(w, r)
		return
	}
	http.ServeFile(w, r, p)
}

func (s *Server) handleStemInstrumental(w http.ResponseWriter, r *http.Request) {
	p := filepath.Join(s.cacheDir, "stems", r.PathValue("id"), "instrumental.m4a")
	if _, err := os.Stat(p); err != nil {
		http.NotFound(w, r)
		return
	}
	http.ServeFile(w, r, p)
}

func (s *Server) handleCover(w http.ResponseWriter, r *http.Request) {
	p := filepath.Join(s.cacheDir, "covers", r.PathValue("id")+".jpg")
	if _, err := os.Stat(p); err != nil {
		http.NotFound(w, r)
		return
	}
	w.Header().Set("Cache-Control", "public, max-age=86400")
	http.ServeFile(w, r, p)
}

func (s *Server) handleLyricsSearch(w http.ResponseWriter, r *http.Request) {
	q := strings.TrimSpace(r.URL.Query().Get("q"))
	items, err := s.lyrics.Search(q)
	if err != nil {
		writeErr(w, http.StatusBadGateway, "歌词搜索失败："+err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"items": items})
}

func (s *Server) handleSaveLyrics(w http.ResponseWriter, r *http.Request) {
	song, err := s.store.GetSong(r.PathValue("id"))
	if err != nil || song == nil {
		writeErr(w, http.StatusNotFound, "song not found")
		return
	}
	var body struct {
		Lrc string `json:"lrc"`
	}
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil || strings.TrimSpace(body.Lrc) == "" {
		writeErr(w, http.StatusBadRequest, "歌词内容不能为空")
		return
	}
	if err := s.lyrics.Save(song.ID, body.Lrc); err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	_ = s.store.SetSongLyrics(song.ID, true)
	if updated, err := s.store.GetSong(song.ID); err == nil && updated != nil {
		s.room.RefreshSongMetadata(*updated)
	}
	s.room.BroadcastEvent("lyrics_updated", map[string]any{
		"song_id": song.ID,
		"ts":      time.Now().UnixMilli(),
	})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true, "song_id": song.ID})
}

func (s *Server) handleLyrics(w http.ResponseWriter, r *http.Request) {
	song, err := s.store.GetSong(r.PathValue("id"))
	if err != nil || song == nil {
		writeErr(w, http.StatusNotFound, "song not found")
		return
	}
	lrc, storage, lookupErr := s.lyrics.GetOrFetch(song)
	ok := storage != ""
	if ok && !song.HasLyrics {
		_ = s.store.SetSongLyrics(song.ID, true)
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"song_id": song.ID,
		"found":   lrc != "",
		"synced":  ok,
		"storage": storage,
		"failed":  lookupErr != nil,
		"lrc":     lrc,
	})
}

func (s *Server) handleGetRoom(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.room.State())
}

func (s *Server) handleQueueAdd(w http.ResponseWriter, r *http.Request) {
	var body struct {
		SongID  string `json:"song_id"`
		AddedBy string `json:"added_by"`
		PlayNow bool   `json:"play_now"`
	}
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	song, err := s.store.GetSong(body.SongID)
	if err != nil || song == nil {
		writeErr(w, http.StatusNotFound, "song not found")
		return
	}
	if body.AddedBy == "" {
		body.AddedBy = "手机点歌"
	}
	state, status := s.room.TryAddSong(*song, body.AddedBy, body.PlayNow)
	writeJSON(w, http.StatusOK, struct {
		model.RoomState
		Status string `json:"order_status"`
	}{state, status})
}

func (s *Server) handleQueueTop(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.room.TopQueueItem(r.PathValue("qid")))
}

func (s *Server) handleQueueRemove(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.room.RemoveQueueItem(r.PathValue("qid")))
}

func (s *Server) handleQueueClear(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.room.ClearQueue())
}

func (s *Server) handleRoomControl(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Action         string  `json:"action"`
		AudioMode      string  `json:"audio_mode"`
		ChannelMode    string  `json:"channel_mode"`
		PitchSemitones int     `json:"pitch_semitones"`
		VocalVolume    float64 `json:"vocal_volume"`
		MasterVolume   float64 `json:"master_volume"`
		TvVolume       int     `json:"tv_volume"`
		PositionMs     int64   `json:"position_ms"`
	}
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	var state model.RoomState
	switch body.Action {
	case "next":
		state = s.room.Next()
	case "replay":
		state = s.room.Replay()
	case "toggle_play":
		state = s.room.TogglePlay()
	case "seek":
		state = s.room.Seek(body.PositionMs)
	case "audio_mode":
		state = s.room.SetAudioMode(body.AudioMode)
	case "channel_mode":
		state = s.room.SetChannelMode(body.ChannelMode)
	case "pitch":
		state = s.room.SetPitch(body.PitchSemitones)
	case "vocal_volume":
		state = s.room.SetVocalVolume(body.VocalVolume)
	case "master_volume":
		state = s.room.SetMasterVolume(body.MasterVolume)
	case "tv_volume":
		state = s.room.SetTvVolume(body.TvVolume)
	default:
		writeErr(w, http.StatusBadRequest, "unknown action")
		return
	}
	writeJSON(w, http.StatusOK, state)
}

func (s *Server) handleOnlineSearch(w http.ResponseWriter, r *http.Request) {
	q := strings.TrimSpace(r.URL.Query().Get("q"))
	artist := strings.TrimSpace(r.URL.Query().Get("artist"))
	if q == "" && artist == "" {
		writeJSON(w, http.StatusOK, map[string]any{"items": []model.OnlineResult{}})
		return
	}
	source := r.URL.Query().Get("source")
	if source == "auto" {
		s.unifiedSearch(w, r, q, artist)
		return
	}
	if source == "igeba" {
		items, err := s.catalog.IgebaFiltered(q, artist, false)
		if err != nil {
			writeErr(w, 503, err.Error())
			return
		}
		s.writeSearchResults(w, items)
		return
	}
	if source != "youtube" {
		source = "bilibili"
	}
	cfg, _ := s.store.GetSettings()
	proxy := ""
	if source == "youtube" {
		proxy = youtubeProxy(cfg)
		if proxy == "" {
			writeErr(w, 400, "请先启用 YouTube 并配置代理")
			return
		}
	}
	combined := strings.TrimSpace(strings.TrimSpace(artist) + " " + strings.TrimSpace(q))
	items, err := s.worker.Search(combined, source, 12, proxy)
	if err != nil {
		writeErr(w, http.StatusBadGateway, err.Error())
		return
	}
	s.writeSearchResults(w, items)
}

func (s *Server) writeSearchResults(w http.ResponseWriter, items []model.OnlineResult) {
	if len(items) > 0 {
		local, err := s.store.CatalogSongs()
		if err != nil {
			writeErr(w, 500, err.Error())
			return
		}
		catalog.MarkLocalResults(items, local)
	}
	writeJSON(w, 200, map[string]any{"items": items})
}

type downloadOrder struct {
	URL                string `json:"url"`
	Title              string `json:"title"`
	Artist             string `json:"artist"`
	Source             string `json:"source"`
	AutoSeparate       *bool  `json:"auto_separate"`
	AutoQueue          bool   `json:"auto_queue"`
	FavoritePlaylistID int64  `json:"favorite_playlist_id,omitempty"`
}

func (s *Server) handleRetry(w http.ResponseWriter, r *http.Request) {
	kind, raw, id, err := s.store.FailedOrder(r.PathValue("id"))
	if err != nil {
		writeErr(w, 409, "任务已变化")
		return
	}
	if id != "" {
		if song, _ := s.store.GetSong(id); song != nil {
			if kind == "separate" {
				task, e := s.enqueueSeparation(song)
				if e != nil {
					writeErr(w, 502, "提交失败")
					return
				}
				writeJSON(w, 202, task)
				return
			}
			state, _ := s.room.TryAddSong(*song, "重新点唱", false)
			writeJSON(w, 200, state)
			return
		}
	}
	var body downloadOrder
	if json.Unmarshal([]byte(raw), &body) != nil || (!body.AutoQueue && body.FavoritePlaylistID <= 0) || body.URL == "" {
		writeErr(w, 409, "旧任务没有保存来源，请重新搜歌")
		return
	}
	s.startOrder(w, body)
}

func (s *Server) handleOnlineDownload(w http.ResponseWriter, r *http.Request) {
	var body downloadOrder
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil || body.URL == "" {
		writeErr(w, http.StatusBadRequest, "url is required")
		return
	}
	s.startOrder(w, body)
}
func (s *Server) startOrder(w http.ResponseWriter, body downloadOrder) {
	cfg, _ := s.store.GetSettings()
	if body.Source == "youtube" && youtubeProxy(cfg) == "" {
		writeErr(w, 400, "请先启用 YouTube 并配置代理")
		return
	}
	if body.FavoritePlaylistID > 0 && !s.store.FavoriteExists(body.FavoritePlaylistID) {
		writeErr(w, http.StatusNotFound, "歌单不存在")
		return
	}
	if body.Source == "igeba" {
		items, err := s.catalog.Igeba(strings.TrimPrefix(body.URL, "igeba:"), true)
		if err != nil || len(items) != 1 || items[0].URL != body.URL {
			writeErr(w, 400, "曲库中找不到该 i歌霸编号")
			return
		}
		body.Title, body.Artist = items[0].Title, items[0].Uploader
	}
	autoSep := cfg.AutoSeparate
	if body.AutoSeparate != nil {
		autoSep = *body.AutoSeparate
	}
	jobID := newJobID()
	task := model.Task{
		AutoQueue: body.AutoQueue,
		ID:        jobID,
		Type:      "download",
		Status:    "queued",
		Progress:  0,
		Message:   "等待下载",
		Title:     body.Title,
		Source:    body.Source,
	}
	raw, _ := json.Marshal(body)
	if err := s.store.SaveOrder(task, string(raw)); err != nil {
		if strings.Contains(err.Error(), "one_active_order") {
			writeErr(w, 409, "该歌曲已在准备中")
			return
		}
		writeErr(w, 500, "无法保存下载任务")
		return
	}
	if body.FavoritePlaylistID > 0 {
		if err := s.store.AddPendingFavorite(body.FavoritePlaylistID, jobID, body.Title, body.Artist); err == nil {
			s.room.BroadcastEvent("favorites_updated", map[string]any{"playlist_id": body.FavoritePlaylistID})
		}
	}
	s.room.BroadcastEvent("task_update", task)

	proxy := ""
	cookie := ""
	if body.Source == "bilibili" {
		cookie = cfg.BilibiliCookie
	} else if body.Source == "youtube" {
		proxy = youtubeProxy(cfg)
	}

	err := s.worker.StartDownload(workerclient.DownloadRequest{
		JobID:        jobID,
		URL:          body.URL,
		Title:        body.Title,
		Artist:       body.Artist,
		Source:       body.Source,
		AutoSeparate: autoSep,
		Cookie:       cookie,
		Proxy:        proxy,
	})
	if err != nil {
		task.Status = "failed"
		task.Message = err.Error()
		_ = s.store.UpsertTask(task)
		s.room.BroadcastEvent("task_update", task)
		writeErr(w, http.StatusBadGateway, err.Error())
		return
	}
	writeJSON(w, http.StatusAccepted, task)
}

func (s *Server) handleSeparateSong(w http.ResponseWriter, r *http.Request) {
	song, err := s.store.GetSong(r.PathValue("id"))
	if err != nil || song == nil {
		writeErr(w, http.StatusNotFound, "song not found")
		return
	}
	task, err := s.enqueueSeparation(song)
	if err != nil {
		writeErr(w, http.StatusBadGateway, err.Error())
		return
	}
	writeJSON(w, http.StatusAccepted, task)
}

func (s *Server) handleArchiveSong(w http.ResponseWriter, r *http.Request) {
	song, err := s.store.GetSong(r.PathValue("id"))
	if err != nil || song == nil {
		writeErr(w, http.StatusNotFound, "歌曲不存在")
		return
	}
	var body struct {
		Artist string `json:"artist"`
		Title  string `json:"title"`
	}
	if r.Body != nil {
		_ = json.NewDecoder(r.Body).Decode(&body)
	}
	archived, err := s.scanner.ArchiveToKTV(song, body.Artist, body.Title)
	if err != nil {
		status := http.StatusInternalServerError
		if errors.Is(err, scanner.ErrAlreadyInKTV) || errors.Is(err, scanner.ErrNotInDownloads) || errors.Is(err, scanner.ErrKTVDirUnset) {
			status = http.StatusBadRequest
		}
		writeErr(w, status, err.Error())
		return
	}
	s.room.BroadcastEvent("library_updated", map[string]any{"archived_id": archived.ID})
	s.room.BroadcastEvent("favorites_updated", map[string]any{"song_id": archived.ID, "title": archived.Title})
	writeJSON(w, http.StatusOK, map[string]any{
		"ok":        true,
		"song":      archived,
		"file_path": archived.FilePath,
	})
}

func (s *Server) enqueueSeparation(song *model.Song) (model.Task, error) {
	jobID := newJobID()
	task := model.Task{
		ID:       jobID,
		Type:     "separate",
		Status:   "queued",
		Progress: 0,
		Message:  "排队等待 AI 伴奏分离",
		SongID:   song.ID,
		Title:    song.Title,
		Source:   song.Source,
	}
	_ = s.store.UpsertTask(task)
	s.room.BroadcastEvent("task_update", task)

	err := s.worker.StartSeparate(workerclient.SeparateRequest{
		JobID:     jobID,
		SongID:    song.ID,
		FilePath:  song.FilePath,
		MediaType: song.MediaType,
		Title:     song.Title,
	})
	if err != nil {
		task.Status = "failed"
		task.Message = err.Error()
		_ = s.store.UpsertTask(task)
		s.room.BroadcastEvent("task_update", task)
		return task, err
	}
	return task, nil
}

func (s *Server) handleListTasks(w http.ResponseWriter, r *http.Request) {
	tasks, err := s.store.ListTasks(40)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"items": tasks})
}

func (s *Server) handleDeleteTask(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	if id == "" {
		writeErr(w, http.StatusBadRequest, "missing task id")
		return
	}
	if err := s.store.DeleteTask(id); err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *Server) handleClearFinishedTasks(w http.ResponseWriter, r *http.Request) {
	deleted, err := s.store.ClearFinishedTasks()
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true, "deleted": deleted})
}

func (s *Server) handleTaskPriority(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Priority *bool `json:"priority"`
	}
	if json.NewDecoder(r.Body).Decode(&body) != nil || body.Priority == nil {
		writeErr(w, 400, "priority required")
		return
	}
	t, err := s.store.SetTaskPriority(r.PathValue("id"), *body.Priority)
	if err != nil {
		writeErr(w, 500, "task storage unavailable")
		return
	}
	if t == nil {
		writeErr(w, 409, "request no longer pending")
		return
	}
	s.room.BroadcastEvent("task_update", *t)
	writeJSON(w, 200, t)
}

func (s *Server) handleCancelTask(w http.ResponseWriter, r *http.Request) {
	jobID := r.PathValue("id")
	if jobID == "" {
		writeErr(w, http.StatusBadRequest, "missing task id")
		return
	}
	_ = s.worker.CancelJob(jobID)
	task := model.Task{
		ID:       jobID,
		Type:     "download",
		Status:   "cancelled",
		Progress: 0,
		Message:  "已取消",
	}
	changed, err := s.store.ApplyWorkerTask(&task, 0)
	if err != nil {
		writeErr(w, 500, "task storage unavailable")
		return
	}
	if !changed {
		writeErr(w, 409, "task is no longer active")
		return
	}
	s.room.BroadcastEvent("task_update", task)
	writeJSON(w, http.StatusOK, task)
}

type workerEvent struct {
	JobID       string `json:"job_id"`
	Type        string `json:"type"`
	Status      string `json:"status"`
	Progress    int    `json:"progress"`
	Message     string `json:"message"`
	SongID      string `json:"song_id"`
	FilePath    string `json:"file_path,omitempty"`
	Title       string `json:"title"`
	Source      string `json:"source"`
	HasStems    bool   `json:"has_stems"`
	DualTrackMV bool   `json:"dual_track_mv"`
}

func (s *Server) handleTaskCallback(w http.ResponseWriter, r *http.Request) {
	var body workerEvent
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil || body.JobID == "" {
		writeErr(w, 400, "invalid callback")
		return
	}
	if err := s.applyWorkerEvent(body, 0); err != nil {
		writeErr(w, 500, "task storage unavailable")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *Server) applyWorkerEvent(body workerEvent, expected int64) error {
	task := model.Task{
		ID:       body.JobID,
		Type:     body.Type,
		Status:   body.Status,
		Progress: body.Progress,
		Message:  body.Message,
		SongID:   body.SongID,
		Title:    body.Title,
		Source:   body.Source,
	}
	// Keep the request visible until the scanner can resolve its playable song.
	if body.Type == "download" && body.Status == "completed" {
		task.Status, task.Progress, task.Message = "running", 99, "正在入库"
	}
	changed, err := s.store.ApplyWorkerTask(&task, expected)
	if err != nil || !changed {
		return err
	}
	s.room.BroadcastEvent("task_update", task)

	if body.Status == "completed" {
		if body.Type == "separate" && body.SongID != "" {
			_ = s.store.SetSongStems(body.SongID, body.HasStems, body.DualTrackMV)
			if song, err := s.store.GetSong(body.SongID); err == nil && song != nil {
				s.room.RefreshSongMetadata(*song)
			}
		}
		if body.Type == "download" {
			go func() {
				var song *model.Song
				var scanErr, lookupErr error
				if body.FilePath != "" {
					song, scanErr = s.scanner.IndexFile(body.FilePath)
					if song != nil {
						task.SongID = song.ID
					}
				}
				if song == nil {
					_, scanErr = s.scanner.ScanAfterDownload()
					song, lookupErr = s.store.GetSong(task.SongID)
				}
				if (lookupErr != nil || song == nil) && task.Title != "" {
					// Fallback: match by title in case worker/server path normalization differed
					if matches, _, err := s.store.ListSongs(task.Title, "", 10, 0); err == nil && len(matches) > 0 {
						sCopy := matches[0]
						song = &sCopy
						task.SongID = sCopy.ID
						lookupErr = nil
					}
				}
				task.Status, task.Progress, task.Message = "completed", 100, body.Message
				if scanErr != nil || lookupErr != nil || song == nil {
					task.Status, task.Progress, task.Message = "failed", 0, "下载完成但入库失败，请检查曲库挂载并重新扫描"
				}
				// Pass expected=0 so concurrent priority/reconcile updates never strand the task at 99%;
				// ApplyWorkerTask still requires status IN ('running','queued'), so cancelled tasks stay cancelled.
				changed, err := s.store.ApplyWorkerTask(&task, 0)
				if err != nil {
					log.Printf("finish download %s: %v", task.ID, err)
				}
				if !changed {
					return
				}
				if task.Status == "completed" && song != nil {
					if rawOrder := s.store.OrderData(task.ID); rawOrder != "" {
						var order downloadOrder
						if json.Unmarshal([]byte(rawOrder), &order) == nil && order.FavoritePlaylistID > 0 {
							if err := s.store.ResolvePendingFavorite(order.FavoritePlaylistID, task.ID, song.ID); err != nil {
								log.Printf("auto-add favorite %d song %s failed: %v", order.FavoritePlaylistID, song.ID, err)
							} else {
								s.room.BroadcastEvent("favorites_updated", map[string]any{
									"playlist_id": order.FavoritePlaylistID,
									"song_id":     song.ID,
									"title":       song.Title,
								})
							}
						}
					}
					if task.AutoQueue {
						addedBy := "电视云端下载"
						if task.Source == "igeba" {
							addedBy = "i歌霸点唱"
						}
						s.room.AddPreparedSong(*song, addedBy, task.Priority)
					}
				}
				s.room.BroadcastEvent("task_update", task)
				s.room.BroadcastEvent("library_updated", map[string]any{"ts": time.Now().UnixMilli()})
			}()
		}
	}
	return nil
}

// Reconcile only tasks whose callbacks have gone quiet. A failed HTTP request
// never means a job was lost. Old workers do not implement the snapshot route.
func (s *Server) ReconcileTasks() {
	for {
		if err := s.reconcileOnce(time.Now().Add(-90 * time.Second).UnixMilli()); err != nil {
			log.Printf("task reconciliation deferred: %v", err)
		}
		time.Sleep(45 * time.Second)
	}
}

func (s *Server) reconcileOnce(cutoff int64) error {
	tasks, err := s.store.QuietTasks(cutoff)
	if err != nil || len(tasks) == 0 {
		return err
	}
	ids := make([]string, 0, len(tasks))
	for _, task := range tasks {
		ids = append(ids, task.ID)
	}
	var snapshot map[string]*workerEvent
	if err := s.worker.Snapshot(ids, &snapshot); err != nil {
		return err
	}
	for _, task := range tasks {
		event, ok := snapshot[task.ID]
		if !ok {
			continue
		}
		if event == nil && task.Type == "download" && task.SongID != "" {
			if song, _ := s.store.GetSong(task.SongID); song != nil {
				if info, e := os.Stat(song.FilePath); e == nil && info.Size() > 0 {
					event = &workerEvent{JobID: task.ID, Type: task.Type, SongID: song.ID, Status: "completed", Progress: 100, Message: "已核实本地入库"}
				}
			}
		}
		if event == nil {
			event = &workerEvent{JobID: task.ID, Type: task.Type, Status: "failed", Progress: task.Progress,
				Message: "Worker 已丢失任务，请在本地曲库检查歌曲或重新提交"}
		}
		if event.JobID != task.ID || event.Type != task.Type || event.Status == "queued" {
			continue
		}
		if event.Title == "" {
			event.Title = task.Title
		}
		if event.Source == "" {
			event.Source = task.Source
		}
		if event.SongID == "" {
			event.SongID = task.SongID
		}
		if err := s.applyWorkerEvent(*event, task.UpdatedAt); err != nil {
			return err
		}
	}
	return nil
}

func (s *Server) handleAdminScan(w http.ResponseWriter, r *http.Request) {
	mode := r.URL.Query().Get("mode")
	if mode != "full" {
		mode = "incremental"
	}
	if s.scanner.IsScanning() {
		writeJSON(w, http.StatusAccepted, map[string]any{"started": false, "scanning": true, "mode": mode})
		return
	}
	go func() {
		var count int
		if mode == "full" {
			count, _ = s.scanner.ScanAll()
		} else {
			count, _ = s.scanner.ScanIncremental()
		}
		s.room.BroadcastEvent("library_updated", map[string]any{"count": count, "mode": mode})
	}()
	writeJSON(w, http.StatusAccepted, map[string]any{"started": true, "mode": mode})
}

func (s *Server) handleAdminSeparateAll(w http.ResponseWriter, r *http.Request) {
	songs, _, err := s.store.ListSongs("", "audio", 200, 0)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	queued := 0
	for i := range songs {
		if !songs[i].HasStems {
			if _, err := s.enqueueSeparation(&songs[i]); err == nil {
				queued++
			}
		}
	}
	writeJSON(w, http.StatusAccepted, map[string]any{"queued": queued})
}

func (s *Server) handleGetSettings(w http.ResponseWriter, r *http.Request) {
	cfg, err := s.store.GetSettings()
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, cfg)
}

func (s *Server) handleSaveSettings(w http.ResponseWriter, r *http.Request) {
	var cfg model.Settings
	if err := json.NewDecoder(r.Body).Decode(&cfg); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	if err := s.store.SaveSettings(cfg); err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, cfg)
}

func (s *Server) handleWS(w http.ResponseWriter, r *http.Request) {
	role := r.URL.Query().Get("role")
	if role != "tv" {
		role = "mobile"
	}
	conn, err := s.upgrader.Upgrade(w, r, nil)
	if err != nil {
		return
	}
	client := s.room.Register(conn, role)
	defer s.room.Unregister(client)

	for {
		_, raw, err := conn.ReadMessage()
		if err != nil {
			return
		}
		var msg struct {
			Type           string  `json:"type"`
			PositionMs     int64   `json:"position_ms"`
			DurationMs     int64   `json:"duration_ms"`
			IsPlaying      bool    `json:"is_playing"`
			TvVolume       *int    `json:"tv_volume"`
			Action         string  `json:"action"`
			AudioMode      string  `json:"audio_mode"`
			ChannelMode    string  `json:"channel_mode"`
			PitchSemitones int     `json:"pitch_semitones"`
			VocalVolume    float64 `json:"vocal_volume"`
		}
		if err := json.Unmarshal(raw, &msg); err != nil {
			continue
		}
		switch msg.Type {
		case "tv_progress":
			s.room.UpdateProgress(msg.PositionMs, msg.DurationMs, msg.IsPlaying)
			if msg.TvVolume != nil {
				s.room.SyncTvVolumeFromDevice(*msg.TvVolume)
			}
		case "tv_ended":
			s.room.Next()
		case "control":
			switch msg.Action {
			case "next":
				s.room.Next()
			case "replay":
				s.room.Replay()
			case "toggle_play":
				s.room.TogglePlay()
			case "audio_mode":
				s.room.SetAudioMode(msg.AudioMode)
			case "channel_mode":
				s.room.SetChannelMode(msg.ChannelMode)
			case "pitch":
				s.room.SetPitch(msg.PitchSemitones)
			case "vocal_volume":
				s.room.SetVocalVolume(msg.VocalVolume)
			case "tv_volume":
				if msg.TvVolume != nil {
					s.room.SetTvVolume(*msg.TvVolume)
				}
			}
		}
	}
}

func (s *Server) handleCatalogStatus(w http.ResponseWriter, r *http.Request) {
	if s.catalog == nil {
		writeJSON(w, http.StatusOK, catalog.Status{})
		return
	}
	writeJSON(w, http.StatusOK, s.catalog.Status())
}

func (s *Server) handleSingerSongs(w http.ResponseWriter, r *http.Request) {
	local, err := s.store.CatalogSongs()
	if err != nil {
		writeErr(w, 500, err.Error())
		return
	}
	writeJSON(w, 200, map[string]any{"items": s.catalog.SingerSongs(r.PathValue("id"), local)})
}

func (s *Server) handleCatalogSingers(w http.ResponseWriter, r *http.Request) {
	if r.URL.Query().Get("source") == "igeba" {
		singers, err := s.catalog.OnlineSingers()
		if err != nil {
			writeErr(w, 500, err.Error())
			return
		}
		writeJSON(w, 200, map[string]any{"items": singers})
		return
	}
	counts, err := s.store.LocalSingerCounts()
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	var items []catalog.SingerItem
	if s.catalog != nil {
		items = s.catalog.BuildLocalSingersFromCounts(counts)
	} else {
		items = (&catalog.Service{}).BuildLocalSingersFromCounts(counts)
	}
	writeJSON(w, http.StatusOK, map[string]any{"items": items})
}

func (s *Server) handleCatalogPlaylists(w http.ResponseWriter, r *http.Request) {
	if s.catalog == nil {
		writeJSON(w, http.StatusOK, map[string]any{"items": []catalog.Playlist{}})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"items": s.catalog.ListPlaylists()})
}

func (s *Server) handleCatalogPlaylistSongs(w http.ResponseWriter, r *http.Request) {
	if s.catalog == nil {
		writeJSON(w, http.StatusOK, map[string]any{"items": []catalog.PlaylistSong{}})
		return
	}
	num := r.PathValue("id")
	pkgType, _ := strconv.Atoi(r.URL.Query().Get("package_type"))
	localSongs, err := s.store.CatalogSongs()
	if err != nil {
		writeErr(w, 500, err.Error())
		return
	}
	items := s.catalog.GetPlaylistSongs(num, pkgType, localSongs)
	writeJSON(w, http.StatusOK, map[string]any{"items": items})
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

func writeErr(w http.ResponseWriter, status int, msg string) {
	writeJSON(w, status, map[string]any{"error": msg})
}

func withCORS(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Authorization")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		next.ServeHTTP(w, r)
	})
}

func newJobID() string {
	b := make([]byte, 8)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func LogStartup(addr string) {
	log.Printf("[music-ktv] server listening on %s (mobile: /m, admin: /admin)", addr)
}
