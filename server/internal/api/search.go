package api

import (
	"net/http"
	"net/url"
	"sort"
	"strings"

	"github.com/musicktv/music-ktv/server/internal/catalog"
	"github.com/musicktv/music-ktv/server/internal/model"
)

func youtubeProxy(cfg model.Settings) string {
	if !cfg.YouTubeEnabled {
		return ""
	}
	raw := strings.TrimSpace(cfg.YouTubeProxy)
	u, err := url.Parse(raw)
	if err != nil || u.Hostname() == "" {
		return ""
	}
	switch u.Scheme {
	case "http", "https", "socks5", "socks5h":
		return raw
	}
	return ""
}

// A version suffix such as Live or DJ is part of a track's identity.
func songKey(title, artist string) string {
	clean := func(s string) string { return strings.ToLower(strings.Join(strings.Fields(s), "")) }
	return clean(title) + "\x00" + clean(artist)
}

func mergeSongs(local []model.Song, online []model.OnlineResult) ([]model.OnlineResult, bool) {
	out := make([]model.OnlineResult, 0, len(local)+len(online))
	seen := make(map[string]bool)
	add := func(it model.OnlineResult) {
		key := songKey(it.Title, it.Uploader)
		if seen[key] {
			return
		}
		seen[key] = true
		out = append(out, it)
	}
	// A double audio track takes precedence even when file dates differ.
	sort.SliceStable(local, func(i, j int) bool { return local[i].DualTrackMV && !local[j].DualTrackMV })
	for _, s := range local {
		if s.MediaType == "video" {
			add(localResult(s))
		}
	}
	for _, it := range online {
		if it.LocalMediaType == "video" {
			add(it)
		}
	}
	for _, it := range online {
		if it.LocalMediaType == "audio" {
			it.LocalSongID = ""
			it.LocalMediaType = ""
		}
		add(it)
	}
	mv := len(out) > 0
	for _, s := range local {
		if s.MediaType == "audio" {
			add(localResult(s))
		}
	}
	return out, mv
}

func localResult(s model.Song) model.OnlineResult {
	return model.OnlineResult{ID: s.ID, Title: s.Title, Uploader: s.Artist, Source: "local", LocalSongID: s.ID, LocalMediaType: s.MediaType, DualTrackMV: s.DualTrackMV, HasStems: s.HasStems}
}

func (s *Server) unifiedSearch(w http.ResponseWriter, r *http.Request, q, artist string) {
	local, _, err := s.store.ListSongsBy(q, artist, "", 200, 0)
	if err != nil {
		writeErr(w, 500, "本地曲库查询失败")
		return
	}
	catalogItems, catErr := s.catalog.IgebaFiltered(q, artist, false)
	var library []model.Song
	if len(catalogItems) > 0 {
		library, err = s.store.CatalogSongs()
		if err != nil {
			writeErr(w, 500, "本地匹配失败")
			return
		}
		catalog.MarkLocalResults(catalogItems, library)
	}
	items, mv := mergeSongs(local, catalogItems)
	note := ""
	if catErr != nil {
		note = "i歌霸曲库暂不可用"
	}
	if !mv && s.worker != nil {
		combined := strings.TrimSpace(artist + " " + q)
		cfg, _ := s.store.GetSettings()
		for _, source := range []string{"bilibili", "youtube"} {
			if r.Context().Err() != nil {
				return
			}
			proxy := ""
			if source == "youtube" {
				proxy = youtubeProxy(cfg)
				if proxy == "" {
					note = "未配置 YouTube 代理，已跳过"
					break
				}
			}
			results, e := s.worker.Search(combined, source, 12, proxy)
			if e != nil {
				note = "外部搜索暂不可用"
				continue
			}
			if len(results) == 0 {
				continue
			}
			if library == nil {
				library, _ = s.store.CatalogSongs()
			}
			catalog.MarkLocalResults(results, library)
			for _, it := range results {
				if it.LocalMediaType == "audio" {
					it.LocalSongID = ""
					it.LocalMediaType = ""
				}
				it.Source = source
				items = append(items, it)
			}
			note = ""
			break
		}
	}
	writeJSON(w, 200, map[string]any{"items": items, "notice": note})
}
