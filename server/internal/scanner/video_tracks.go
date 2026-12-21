package scanner

import (
	"bufio"
	"encoding/binary"
	"io"
	"os"
)

type trackInfo struct {
	size, modified int64
	dual           bool
}

// Scans are serialized by scanLock. Do not reread unchanged NAS files after downloads.
func (s *Scanner) dualVideo(path, ext string) bool {
	switch ext {
	case ".mkv", ".webm", ".mpg", ".mpeg", ".mp4", ".mov", ".m4v":
	default:
		return false
	}
	st, err := os.Stat(path)
	if err != nil {
		return false
	}
	s.tracksMu.Lock()
	v, ok := s.tracks[path]
	s.tracksMu.Unlock()
	if ok && v.size == st.Size() && v.modified == st.ModTime().UnixNano() {
		return v.dual
	}
	f, err := os.Open(path)
	if err != nil {
		return false
	}
	defer f.Close()
	var dual bool
	switch ext {
	case ".mkv", ".webm":
		const limit = 256 << 10
		r := bufio.NewReaderSize(io.LimitReader(f, limit), 8192)
		dual = countAudio(r, limit, 0) >= 2
	case ".mpg", ".mpeg":
		dual = dualProgramStream(f)
	case ".mp4", ".mov", ".m4v":
		budget := 1024
		dual = mp4Audio(f, 0, st.Size(), 0, &budget) >= 2
	}
	s.tracksMu.Lock()
	if s.tracks == nil {
		s.tracks = make(map[string]trackInfo)
	}
	s.tracks[path] = trackInfo{st.Size(), st.ModTime().UnixNano(), dual}
	s.tracksMu.Unlock()
	return dual
}

// MPEG-PS uses distinct PES IDs (0xc0..0xdf) for MPEG audio streams.
// Skip complete packets so embedded start codes in video data cannot be counted.
func dualProgramStream(src io.Reader) bool {
	r := bufio.NewReaderSize(io.LimitReader(src, 1<<20), 32<<10)
	var first byte
	var pack bool
	for {
		h, err := r.Peek(6)
		if err != nil {
			return false
		}
		if h[0] != 0 || h[1] != 0 || h[2] != 1 || h[3] < 0xb9 {
			_, _ = r.Discard(1)
			continue
		}
		id := h[3]
		switch id {
		case 0xb9:
			return false
		case 0xba:
			n := 12
			if h[4]&0xc0 == 0x40 {
				header, err := r.Peek(14)
				if err != nil {
					return false
				}
				n = 14 + int(header[13]&7)
			} else if h[4]&0xf0 != 0x20 {
				return false
			}
			if _, err := r.Discard(n); err != nil {
				return false
			}
			pack = true
		default:
			n := int(binary.BigEndian.Uint16(h[4:]))
			if n == 0 {
				return false
			}
			if _, err := r.Discard(6 + n); err != nil {
				return false
			}
			if pack && id >= 0xc0 && id <= 0xdf && n >= 4 {
				if first != 0 && first != id {
					return true
				}
				first = id
			}
		}
	}
}

// Follow moov/trak/mdia/hdlr only. Skip mdat by offset, including when
// the moov box is at the end of a large file. Limit I/O on malformed input.
func mp4Audio(r io.ReaderAt, pos, end int64, depth int, budget *int) int {
	path := [...]string{"moov", "trak", "mdia", "hdlr"}
	var h [16]byte
	count := 0
	for end-pos >= 8 && *budget > 0 {
		*budget--
		if _, err := r.ReadAt(h[:8], pos); err != nil {
			return count
		}
		typ := string(h[4:8])
		size := int64(binary.BigEndian.Uint32(h[:4]))
		header := int64(8)
		switch size {
		case 0:
			size = end - pos
		case 1:
			if end-pos < 16 {
				return count
			}
			if _, err := r.ReadAt(h[8:], pos+8); err != nil {
				return count
			}
			size = int64(binary.BigEndian.Uint64(h[8:]))
			header = 16
		}
		if size < header || size > end-pos {
			return count
		}
		if typ == path[depth] {
			if depth == 3 {
				if size-header >= 12 {
					if _, err := r.ReadAt(h[:4], pos+header+8); err == nil && string(h[:4]) == "soun" {
						return 1
					}
				}
				return 0
			}
			count += mp4Audio(r, pos+header, pos+size, depth+1, budget)
			if depth != 1 || count >= 2 {
				return count
			}
		}
		pos += size
	}
	return count
}
