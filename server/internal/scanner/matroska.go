package scanner

import (
	"bufio"
	"io"
	"os"
)

type trackInfo struct {
	size, modified int64
	dual           bool
}

// Scans are serialized by scanLock. Do not reread unchanged NAS files after downloads.
func (s *Scanner) dualMKV(path string) bool {
	st, err := os.Stat(path)
	if err != nil {
		return false
	}
	if v, ok := s.tracks[path]; ok && v.size == st.Size() && v.modified == st.ModTime().UnixNano() {
		return v.dual
	}
	f, err := os.Open(path)
	if err != nil {
		return false
	}
	defer f.Close()
	const limit = 256 << 10
	r := bufio.NewReaderSize(io.LimitReader(f, limit), 8192)
	dual := countAudio(r, limit, 0) >= 2
	if s.tracks == nil {
		s.tracks = make(map[string]trackInfo)
	}
	s.tracks[path] = trackInfo{st.Size(), st.ModTime().UnixNano(), dual}
	return dual
}

// Matroska EBML retains the marker bit on element IDs but strips it from sizes.
func vint(r *bufio.Reader, id bool) (uint64, int) {
	b, err := r.ReadByte()
	if err != nil || b == 0 {
		return 0, 0
	}
	n := 1
	mask := byte(0x80)
	for b&mask == 0 {
		n++
		mask >>= 1
	}
	if id && n > 4 {
		return 0, 0
	}
	if !id {
		b &^= mask
	}
	v := uint64(b)
	for i := 1; i < n; i++ {
		b, err = r.ReadByte()
		if err != nil {
			return 0, 0
		}
		v = v<<8 | uint64(b)
	}
	return v, n
}

// Only descend through Segment, Tracks and TrackEntry. Never scan compressed payloads.
func countAudio(r *bufio.Reader, left int, depth int) int {
	ids := [...]uint64{0x18538067, 0x1654ae6b, 0xae, 0x83}
	count := 0
	for left > 0 {
		id, a := vint(r, true)
		size, b := vint(r, false)
		left -= a + b
		if a == 0 || b == 0 || left < 0 {
			return count
		}
		if depth == 0 && id == ids[0] {
			return countAudio(r, int(min(size, uint64(left))), 1)
		}
		if size > uint64(left) {
			return count
		}
		n := int(size)
		switch {
		case id == ids[depth] && depth < 3:
			count += countAudio(r, n, depth+1)
			if depth == 1 || count >= 2 {
				return count
			}
		case depth == 3 && id == 0x83 && n == 1:
			typ, err := r.ReadByte()
			if err == nil && typ == 2 {
				count = 1
			}
		default:
			if _, err := r.Discard(n); err != nil {
				return count
			}
		}
		left -= n
	}
	return count
}
