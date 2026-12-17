package room

import (
	"github.com/musicktv/music-ktv/server/internal/model"
	"sync"
	"testing"
)

func TestConcurrentOrdersAndHistory(t *testing.T) {
	m := NewManager()
	a, b := model.Song{ID: "a"}, model.Song{ID: "b"}
	m.AddSong(a, "", false)
	var wg sync.WaitGroup
	for i := 0; i < 40; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			m.AddSong(a, "", false)
			m.AddSong(b, "", false)
			m.AddPreparedSong(b, "", true)
		}()
	}
	wg.Wait()
	if state := m.State(); len(state.Queue) != 1 || state.Queue[0].Song.ID != "b" {
		t.Fatal(state)
	}
	if _, status := m.TryAddSong(b, "", false); status != "queued" {
		t.Fatal(status)
	}
	if _, status := m.TryAddSong(a, "", false); status != "current" {
		t.Fatal(status)
	}
	next := m.Next()
	if len(next.History) != 1 || next.History[0].Song.ID != "a" {
		t.Fatal(next)
	}
	state, status := m.TryAddSong(a, "", false)
	if status != "added" || len(state.Queue) != 1 || state.Queue[0].Song.ID != "a" {
		t.Fatal(state)
	}
	m.RemoveQueueItem(state.Queue[0].QueueID)
	if _, status = m.TryAddSong(a, "", false); status != "added" {
		t.Fatal(status)
	}
	prev, _ := m.Prev()
	if prev.Current.Song.ID != "a" || len(prev.Queue) != 1 || prev.Queue[0].Song.ID != "b" {
		t.Fatal(prev)
	}
	m.Next()
	m.Next()
	if st := m.AddSong(a, "", false); st.Current.Song.ID != "a" || len(st.Queue) > 0 {
		t.Fatal(st)
	}
}
