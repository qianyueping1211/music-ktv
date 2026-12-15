package api

import (
	"testing"

	"github.com/musicktv/music-ktv/server/internal/model"
	"github.com/musicktv/music-ktv/server/internal/room"
)

func TestExecuteVoiceControlIntents(t *testing.T) {
	rm := room.NewManager()
	rm.AddSong(model.Song{ID: "s1", Title: "晴天", Artist: "周杰伦"}, "test", false)
	rm.AddSong(model.Song{ID: "s2", Title: "稻香", Artist: "周杰伦"}, "test", false)
	srv := New(nil, nil, nil, nil, rm, nil, t.TempDir())

	cases := []struct {
		action string
		check  func() bool
	}{
		{"pause", func() bool { return !rm.State().IsPlaying }},
		{"resume", func() bool { return rm.State().IsPlaying }},
		{"accompaniment", func() bool { return rm.State().AudioMode == "accompaniment" }},
		{"original", func() bool { return rm.State().AudioMode == "original" }},
		{"toggle_vocal", func() bool { return rm.State().AudioMode == "accompaniment" }},
		{"mute", func() bool { return rm.State().MasterVolume == 0 }},
		{"unmute", func() bool { return rm.State().MasterVolume > 0.5 }},
		{"next", func() bool { return rm.State().Current != nil && rm.State().Current.Song.ID == "s2" }},
		{"prev", func() bool { return rm.State().Current != nil && rm.State().Current.Song.ID == "s1" }},
	}

	for _, tc := range cases {
		res := srv.executeVoiceIntent(asrKtvResponse{Intent: "control", Action: tc.action})
		if !res.Executed {
			t.Fatalf("action %s expected executed=true, got msg=%q", tc.action, res.Message)
		}
		if !tc.check() {
			t.Fatalf("action %s state check failed: %+v", tc.action, rm.State())
		}
	}
}
