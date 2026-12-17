package scanner

import (
	"bufio"
	"bytes"
	"testing"
)

func TestTracks(t *testing.T) {
	data := []byte{0x18, 0x53, 0x80, 0x67, 0xff, 0x16, 0x54, 0xae, 0x6b, 0x8f, 0xae, 0x83, 0x83, 0x81, 1, 0xae, 0x83, 0x83, 0x81, 2, 0xae, 0x83, 0x83, 0x81, 2}
	for i := 0; i <= len(data); i++ {
		n := countAudio(bufio.NewReader(bytes.NewReader(data[:i])), 256<<10, 0)
		if (n >= 2) != (i == len(data)) {
			t.Fatal(i, n)
		}
	}
	title, artist, lang := parseKTV("祁隆 - 把你放心上-国语-流行")
	if title != "把你放心上" || artist != "祁隆" || lang != "国语" {
		t.Fatal(title, artist, lang)
	}
}
