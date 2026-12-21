package main

import (
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strconv"

	"github.com/musicktv/music-ktv/server/internal/api"
	"github.com/musicktv/music-ktv/server/internal/catalog"
	"github.com/musicktv/music-ktv/server/internal/db"
	"github.com/musicktv/music-ktv/server/internal/discovery"
	"github.com/musicktv/music-ktv/server/internal/lyrics"
	"github.com/musicktv/music-ktv/server/internal/room"
	"github.com/musicktv/music-ktv/server/internal/scanner"
	"github.com/musicktv/music-ktv/server/internal/workerclient"
)

func main() {
	port := envInt("PORT", 8080)
	ktvDir := envStr("KTV_DIR", "/data/ktv")
	musicDir := envStr("MUSIC_DIR", "/data/music")
	downloadsDir := envStr("DOWNLOADS_DIR", "/data/downloads")
	cacheDir := envStr("CACHE_DIR", "/data/cache")
	catalogDir := envStr("CATALOG_DIR", "/data/catalog")
	dbPath := envStr("DB_PATH", "/data/db/music-ktv.db")
	workerURL := envStr("WORKER_URL", "http://music-ktv-worker:8090")

	_ = os.MkdirAll(filepath.Dir(dbPath), 0o755)
	_ = os.MkdirAll(downloadsDir, 0o755)
	_ = os.MkdirAll(cacheDir, 0o755)
	_ = os.MkdirAll(catalogDir, 0o755)

	store, err := db.Open(dbPath)
	if err != nil {
		log.Fatalf("open db: %v", err)
	}
	defer store.Close()

	cat := catalog.Open(catalogDir)
	defer cat.Close()
	if st := cat.Status(); st.HasCatalog || st.HasPortraits {
		log.Printf("[catalog] loaded (catalog=%v songs=%d playlists=%d portraits=%v)",
			st.HasCatalog, st.SongCount, st.PlaylistCount, st.HasPortraits)
	}

	sc := scanner.New(store, cat, ktvDir, musicDir, downloadsDir, cacheDir)
	ly := lyrics.New(cacheDir)
	rm := room.NewManager()
	wk := workerclient.New(workerURL)

	if n, err := store.SongCount(); err == nil && n > 0 {
		log.Printf("[music-ktv] loaded %d songs from database (skipping startup scan; use /admin for incremental/full scan)", n)
	} else {
		go func() {
			if _, err := sc.ScanAll(); err != nil {
				log.Printf("initial scan error: %v", err)
			}
		}()
	}

	cfg, _ := store.GetSettings()
	discovery.StartUDPResponder(port, cfg.ServerName)

	srv := api.New(store, cat, sc, ly, rm, wk, cacheDir)
	go srv.ReconcileTasks()
	addr := ":" + strconv.Itoa(port)
	api.LogStartup(addr)
	if err := http.ListenAndServe(addr, srv.Handler()); err != nil {
		log.Fatalf("http server error: %v", err)
	}
}

func envStr(key, def string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return def
}

func envInt(key string, def int) int {
	if v := os.Getenv(key); v != "" {
		if n, err := strconv.Atoi(v); err == nil {
			return n
		}
	}
	return def
}
