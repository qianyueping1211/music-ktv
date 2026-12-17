package scanner

import (
	"bytes"
	"encoding/binary"
	"testing"
)

func TestProgramStreamAudioIDs(t *testing.T) {
	pack := []byte{0, 0, 1, 0xba, 0x21, 0, 1, 0, 1, 0, 0, 1}
	packet := func(id byte, payload []byte) []byte {
		return append([]byte{0, 0, 1, id, 0, byte(len(payload))}, payload...)
	}
	a := packet(0xc0, []byte{0x80, 0, 0, 1})
	b := packet(0xc1, []byte{0x80, 0, 0, 1})
	single := bytes.Join([][]byte{pack, a, a, packet(0xe0, b)}, nil)
	if dualProgramStream(bytes.NewReader(single)) {
		t.Fatal("repeated or embedded stream ID counted twice")
	}
	if !dualProgramStream(bytes.NewReader(append(single, b...))) {
		t.Fatal("missed second audio stream")
	}
	if dualProgramStream(bytes.NewReader(append(single, b[:8]...))) {
		t.Fatal("truncated packet")
	}
}

func TestMP4AudioTracks(t *testing.T) {
	box := func(name string, data ...[]byte) []byte {
		h := make([]byte, 8)
		copy(h[4:], name)
		h = append(h, bytes.Join(data, nil)...)
		binary.BigEndian.PutUint32(h, uint32(len(h)))
		return h
	}
	track := func(kind string) []byte { return box("trak", box("mdia", box("hdlr", make([]byte, 8), []byte(kind)))) }
	for _, n := range []int{0, 1, 2} {
		data := bytes.Join([][]byte{box("ftyp"), box("mdat", track("soun")), box("moov", track("vide"), bytes.Repeat(track("soun"), n))}, nil)
		budget := 1024
		if got := mp4Audio(bytes.NewReader(data), 0, int64(len(data)), 0, &budget); got != n {
			t.Fatalf("got %d, want %d", got, n)
		}
	}
}
