package api

import (
	"log"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"

	"github.com/musicktv/music-ktv/server/internal/model"
)

var (
	transcodeMu     sync.Mutex
	transcodeActive = make(map[string]bool)
)

func needsCompatTranscode(ext string) bool {
	switch strings.ToLower(ext) {
	case ".mpg", ".mpeg", ".vob", ".dat":
		return true
	default:
		return false
	}
}

func (s *Server) serveCompatibleMedia(w http.ResponseWriter, r *http.Request, song *model.Song) {
	if !needsCompatTranscode(song.FileExt) {
		http.ServeFile(w, r, song.FilePath)
		return
	}

	cacheDir := filepath.Join(s.cacheDir, "transcoded")
	cachedPath := filepath.Join(cacheDir, song.ID+".mp4")
	if info, err := os.Stat(cachedPath); err == nil && info.Size() > 0 {
		http.ServeFile(w, r, cachedPath)
		return
	}

	if _, err := exec.LookPath("ffmpeg"); err != nil {
		log.Printf("[transcode] ffmpeg not found, falling back to raw file for %s", song.FilePath)
		http.ServeFile(w, r, song.FilePath)
		return
	}

	// Kick off background MP4 cache build so subsequent plays are instant & seekable
	s.ensureBackgroundTranscode(song.ID, song.FilePath, cachedPath)

	// Stream fragmented H.264+AAC MP4 immediately, preserving all audio tracks (Original + Accompaniment)
	cmd := exec.CommandContext(r.Context(), "ffmpeg",
		"-hide_banner", "-loglevel", "error",
		"-fflags", "+genpts",
		"-i", song.FilePath,
		"-map", "0:v:0",
		"-map", "0:a",
		"-c:v", "libx264", "-preset", "ultrafast", "-crf", "23", "-pix_fmt", "yuv420p",
		"-c:a", "aac", "-b:a", "192k", "-ac", "2",
		"-f", "mp4",
		"-movflags", "frag_keyframe+empty_moov+default_base_moof",
		"pipe:1",
	)
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		http.ServeFile(w, r, song.FilePath)
		return
	}
	if err := cmd.Start(); err != nil {
		log.Printf("[transcode] start live stream failed for %s: %v", song.FilePath, err)
		http.ServeFile(w, r, song.FilePath)
		return
	}

	w.Header().Set("Content-Type", "video/mp4")
	w.Header().Set("Cache-Control", "no-store")
	buf := make([]byte, 64*1024)
	for {
		n, readErr := stdout.Read(buf)
		if n > 0 {
			if _, writeErr := w.Write(buf[:n]); writeErr != nil {
				break
			}
			if f, ok := w.(http.Flusher); ok {
				f.Flush()
			}
		}
		if readErr != nil {
			break
		}
	}
	_ = cmd.Wait()
}

func (s *Server) ensureBackgroundTranscode(songID, srcPath, dstPath string) {
	transcodeMu.Lock()
	if transcodeActive[songID] {
		transcodeMu.Unlock()
		return
	}
	transcodeActive[songID] = true
	transcodeMu.Unlock()

	go func() {
		defer func() {
			transcodeMu.Lock()
			delete(transcodeActive, songID)
			transcodeMu.Unlock()
		}()

		_ = os.MkdirAll(filepath.Dir(dstPath), 0o755)
		tmpPath := dstPath + ".tmp.mp4"
		cmd := exec.Command("ffmpeg",
			"-y", "-hide_banner", "-loglevel", "error",
			"-fflags", "+genpts",
			"-i", srcPath,
			"-map", "0:v:0",
			"-map", "0:a",
			"-c:v", "libx264", "-preset", "veryfast", "-crf", "22", "-pix_fmt", "yuv420p",
			"-c:a", "aac", "-b:a", "192k", "-ac", "2",
			"-movflags", "+faststart",
			tmpPath,
		)
		if err := cmd.Run(); err != nil {
			_ = os.Remove(tmpPath)
			log.Printf("[transcode] background cache failed for %s: %v", srcPath, err)
			return
		}
		if err := os.Rename(tmpPath, dstPath); err != nil {
			_ = os.Remove(tmpPath)
			return
		}
		log.Printf("[transcode] cached compatible MP4 for %s -> %s", srcPath, dstPath)
	}()
}
