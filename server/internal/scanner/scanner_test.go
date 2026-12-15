package scanner

import "testing"

func TestParseFilename(t *testing.T) {
	title, artist := ParseFilename("周杰伦 - 晴天 [bilibili]")
	if title != "晴天" || artist != "周杰伦" {
		t.Fatalf("expected 晴天 / 周杰伦, got %q / %q", title, artist)
	}

	title2, artist2 := ParseFilename("七里香 [DUAL]")
	if title2 != "七里香" || artist2 != "" {
		t.Fatalf("expected 七里香 / empty, got %q / %q", title2, artist2)
	}
}

func TestBuildPinyin(t *testing.T) {
	full, initials := BuildPinyin("晴天 周杰伦")
	if full != "qingtianzhoujielun" {
		t.Fatalf("unexpected full pinyin: %s", full)
	}
	if initials != "qtzjl" {
		t.Fatalf("unexpected initials: %s", initials)
	}
}
