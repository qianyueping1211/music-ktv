package catalog

import (
	"database/sql"
	"os"
	"path/filepath"
	"testing"
)

func TestIgeba(t *testing.T) {
	dir := t.TempDir()
	db, err := sql.Open("sqlite", filepath.Join(dir, "igeba_catalog.db"))
	if err != nil {
		t.Fatal(err)
	}
	_, err = db.Exec(`CREATE TABLE source_songs(number TEXT,name TEXT,singer TEXT,duration INTEGER,pinyin TEXT,pinyin_full TEXT,sort_no INTEGER);
 INSERT INTO source_songs VALUES('00502291','晴天','周杰伦',260,'QT','QINGTIAN',1)`)
	db.Close()
	if err != nil {
		t.Fatal(err)
	}
	s := Open(dir)
	defer s.Close()
	for _, q := range []string{"晴天", "周杰伦", "qt", "qingtian", "周杰伦 晴天", "00502291"} {
		items, err := s.Igeba(q, false)
		if err != nil || len(items) != 1 || items[0].URL != "igeba:00502291" {
			t.Fatalf("%s %v %v", q, items, err)
		}
	}
	if _, err := s.Igeba("http://invalid", true); err == nil {
		t.Fatal("expected invalid number")
	}
}

func TestIgebaSnapshot(t *testing.T) {
	dir := os.Getenv("TEST_IGEBA_DIR")
	if dir == "" {
		t.Skip("optional local catalog")
	}
	s := Open(dir)
	defer s.Close()
	for _, q := range []string{"晴天", "周杰伦", "qingtian", "00502291"} {
		items, err := s.Igeba(q, false)
		if err != nil || len(items) == 0 {
			t.Fatalf("%s %v", q, err)
		}
		t.Log(q, items[0])
		exact, err := s.Igeba(items[0].ID, true)
		if err != nil || len(exact) != 1 || exact[0] != items[0] {
			t.Fatal("invalid lookup", err)
		}
	}
	if len(s.ListPlaylists()) == 0 || s.LookupPortrait("周杰伦") == "" {
		t.Fatal("missing playlists or portraits")
	}
}
