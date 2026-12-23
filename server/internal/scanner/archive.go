package scanner

import (
	"errors"
	"fmt"
	"io"
	"log"
	"os"
	"path/filepath"
	"strings"

	"github.com/musicktv/music-ktv/server/internal/model"
)

var (
	ErrAlreadyInKTV    = errors.New("该歌曲已在 KTV 目录中")
	ErrNotInDownloads  = errors.New("仅支持转存下载目录中的在线文件")
	ErrKTVDirUnset     = errors.New("未配置 KTV_DIR 目录")
	illegalPathChars   = strings.NewReplacer("/", " ", "\\", " ", ":", " ", "*", " ", "?", " ", "\"", " ", "<", " ", ">", " ", "|", " ")
)

func sanitizePathPart(s string, maxRunes int) string {
	cleaned := strings.Join(strings.Fields(illegalPathChars.Replace(cleanDisplayTitle(s))), " ")
	cleaned = strings.Trim(cleaned, ". ")
	if maxRunes > 0 {
		runes := []rune(cleaned)
		if len(runes) > maxRunes {
			cleaned = strings.TrimSpace(string(runes[:maxRunes]))
		}
	}
	return cleaned
}

// ArchiveToKTV moves a downloaded file from downloadsDir into ktvDir/<artist>/,
// indexes the archived file immediately via IndexFile, removes the old DB row,
// and relinks any favorite playlists so they point to the new real KTV path.
func (s *Scanner) ArchiveToKTV(song *model.Song, artistOverride, titleOverride string) (*model.Song, error) {
	if s.ktvDir == "" {
		return nil, ErrKTVDirUnset
	}
	if song == nil || song.FilePath == "" {
		return nil, os.ErrNotExist
	}
	src := filepath.Clean(song.FilePath)
	if isSubPath(s.ktvDir, src) {
		return nil, ErrAlreadyInKTV
	}
	if s.downloadsDir == "" || !isSubPath(s.downloadsDir, src) {
		return nil, ErrNotInDownloads
	}
	if _, err := os.Stat(src); err != nil {
		return nil, err
	}

	artist := sanitizePathPart(artistOverride, 40)
	if artist == "" {
		artist = sanitizePathPart(song.Artist, 40)
	}
	if artist == "" {
		artist = "未知歌手"
	}

	title := sanitizePathPart(titleOverride, 80)
	if title == "" {
		title = sanitizePathPart(song.Title, 80)
	}
	if title == "" {
		ext := filepath.Ext(src)
		title = sanitizePathPart(strings.TrimSuffix(filepath.Base(src), ext), 80)
	}
	if title == "" {
		title = "未命名歌曲"
	}

	destDir := filepath.Join(s.ktvDir, artist)
	if err := os.MkdirAll(destDir, 0o755); err != nil {
		return nil, fmt.Errorf("无法创建 KTV 歌手目录（请确认 /data/ktv 可写）: %w", err)
	}

	ext := filepath.Ext(src)
	baseName := title
	if artist != "未知歌手" && !strings.HasPrefix(strings.ToLower(title), strings.ToLower(artist)+" - ") {
		baseName = artist + " - " + title
	}
	dest := filepath.Join(destDir, baseName+ext)
	for i := 2; ; i++ {
		if _, err := os.Stat(dest); os.IsNotExist(err) {
			break
		}
		dest = filepath.Join(destDir, fmt.Sprintf("%s (%d)%s", baseName, i, ext))
	}

	if err := moveFileCrossDevice(src, dest); err != nil {
		return nil, fmt.Errorf("转存文件失败: %w", err)
	}

	// Move sidecar .lrc if present next to the downloaded file.
	srcLrc := strings.TrimSuffix(src, ext) + ".lrc"
	if _, err := os.Stat(srcLrc); err == nil {
		dstLrc := strings.TrimSuffix(dest, ext) + ".lrc"
		_ = moveFileCrossDevice(srcLrc, dstLrc)
	}

	// Clean up empty per-song subfolder under downloadsDir (never remove downloadsDir itself).
	if parent := filepath.Dir(src); parent != filepath.Clean(s.downloadsDir) && isSubPath(s.downloadsDir, parent) {
		_ = os.Remove(parent)
	}

	newSong, err := s.IndexFile(dest)
	if err != nil {
		return nil, fmt.Errorf("文件已转存但入库失败: %w", err)
	}
	if newSong.ID != song.ID {
		if err := s.store.ReplaceFavoriteSong(song.ID, newSong.ID); err != nil {
			log.Printf("[archive] replace favorite song failed: %v", err)
		}
		_ = s.store.MarkTaskArchived(song.ID, newSong.ID)
		_ = s.store.DeleteSong(song.ID)
	}
	if err := s.store.RelinkFavorites(); err != nil {
		log.Printf("[archive] relink favorites failed: %v", err)
	}
	log.Printf("[archive] moved %s -> %s (id=%s)", src, dest, newSong.ID)
	return newSong, nil
}

// moveFileCrossDevice tries os.Rename first and falls back to atomic copy+rename+remove
// when source and destination reside on different filesystems/volumes (e.g. /vol1 -> /vol3).
func moveFileCrossDevice(src, dst string) error {
	if err := os.Rename(src, dst); err == nil {
		return nil
	}
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	part := dst + ".part"
	out, err := os.OpenFile(part, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o644)
	if err != nil {
		_ = in.Close()
		return err
	}
	_, copyErr := io.Copy(out, in)
	syncErr := out.Sync()
	closeOutErr := out.Close()
	_ = in.Close()
	if copyErr != nil {
		_ = os.Remove(part)
		return copyErr
	}
	if syncErr != nil {
		_ = os.Remove(part)
		return syncErr
	}
	if closeOutErr != nil {
		_ = os.Remove(part)
		return closeOutErr
	}
	if err := os.Rename(part, dst); err != nil {
		_ = os.Remove(part)
		return err
	}
	return os.Remove(src)
}
