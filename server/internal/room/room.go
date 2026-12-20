package room

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"strings"
	"sync"
	"time"

	"github.com/gorilla/websocket"
	"github.com/musicktv/music-ktv/server/internal/model"
)

type Event struct {
	Type string `json:"type"`
	Data any    `json:"data"`
}

type Client struct {
	conn *websocket.Conn
	role string // "tv" or "mobile"
	send chan []byte
}

type Manager struct {
	mu         sync.RWMutex
	state      model.RoomState
	history    []model.QueueItem
	preMuteVol float64
	clients    map[*Client]bool
}

func NewManager() *Manager {
	return &Manager{
		state: model.RoomState{
			Queue:          make([]model.QueueItem, 0),
			AudioMode:      "original",
			ChannelMode:    "auto",
			PitchSemitones: 0,
			VocalVolume:    1.0,
			MasterVolume:   0.85,
			TvVolume:       -1,
			UpdatedAt:      time.Now().UnixMilli(),
		},
		history:    make([]model.QueueItem, 0),
		preMuteVol: 0.85,
		clients:    make(map[*Client]bool),
	}
}

func (m *Manager) Register(conn *websocket.Conn, role string) *Client {
	c := &Client{
		conn: conn,
		role: role,
		send: make(chan []byte, 32),
	}

	m.mu.Lock()
	m.clients[c] = true
	if role == "tv" {
		m.state.TVConnected = true
		m.state.UpdatedAt = time.Now().UnixMilli()
	}
	snapshot := m.snapshotLocked()
	m.mu.Unlock()

	go c.writePump()

	// Send initial snapshot directly
	if raw, err := json.Marshal(Event{Type: "room_state", Data: snapshot}); err == nil {
		select {
		case c.send <- raw:
		default:
		}
	}
	if role == "tv" {
		m.BroadcastState()
	}
	return c
}

func (m *Manager) Unregister(c *Client) {
	m.mu.Lock()
	if _, ok := m.clients[c]; !ok {
		m.mu.Unlock()
		return
	}
	delete(m.clients, c)
	close(c.send)
	if c.role == "tv" {
		hasOtherTV := false
		for cl := range m.clients {
			if cl.role == "tv" {
				hasOtherTV = true
				break
			}
		}
		m.state.TVConnected = hasOtherTV
		m.state.UpdatedAt = time.Now().UnixMilli()
	}
	m.mu.Unlock()

	if c.role == "tv" {
		m.BroadcastState()
	}
}

func (c *Client) writePump() {
	defer c.conn.Close()
	for msg := range c.send {
		_ = c.conn.SetWriteDeadline(time.Now().Add(8 * time.Second))
		if err := c.conn.WriteMessage(websocket.TextMessage, msg); err != nil {
			return
		}
	}
}

func (m *Manager) State() model.RoomState {
	m.mu.RLock()
	defer m.mu.RUnlock()
	return m.snapshotLocked()
}

func (m *Manager) snapshotLocked() model.RoomState {
	cp := m.state
	cp.History = make([]model.QueueItem, 0, len(m.history))
	for i := len(m.history) - 1; i >= 0; i-- {
		cp.History = append(cp.History, m.history[i])
	}
	cp.Queue = append([]model.QueueItem(nil), m.state.Queue...)
	if m.state.Current != nil {
		cur := *m.state.Current
		cp.Current = &cur
	}
	return cp
}

func (m *Manager) BroadcastState() {
	m.BroadcastEvent("room_state", m.State())
}

func (m *Manager) BroadcastEvent(eventType string, data any) {
	raw, err := json.Marshal(Event{Type: eventType, Data: data})
	if err != nil {
		return
	}
	m.mu.RLock()
	defer m.mu.RUnlock()
	for c := range m.clients {
		select {
		case c.send <- raw:
		default:
		}
	}
}

func (m *Manager) AddSong(song model.Song, addedBy string, playNow bool) model.RoomState {
	state, _ := m.TryAddSong(song, addedBy, playNow)
	return state
}

func (m *Manager) TryAddSong(song model.Song, addedBy string, playNow bool) (model.RoomState, string) {
	return m.addSong(song, addedBy, playNow, false)
}

func (m *Manager) AddPreparedSong(song model.Song, addedBy string, priority bool) model.RoomState {
	state, _ := m.addSong(song, addedBy, false, priority)
	return state
}

func (m *Manager) addSong(song model.Song, addedBy string, playNow, priority bool) (model.RoomState, string) {
	m.mu.Lock()
	// Check while holding the same lock as insertion, including download callbacks.
	if cur := m.state.Current; cur != nil && cur.Song.ID == song.ID {
		snap := m.snapshotLocked()
		m.mu.Unlock()
		return snap, "current"
	}
	for i, q := range m.state.Queue {
		if q.Song.ID != song.ID {
			continue
		}
		if playNow {
			m.state.Queue = append(m.state.Queue[:i], m.state.Queue[i+1:]...)
			break
		}
		snap := m.snapshotLocked()
		m.mu.Unlock()
		return snap, "queued"
	}
	item := model.QueueItem{
		QueueID: newID(),
		Song:    song,
		AddedBy: addedBy,
		AddedAt: time.Now().UnixMilli(),
	}
	if m.state.Current == nil || playNow {
		m.state.Current = &item
		m.state.IsPlaying = true
		m.state.PositionMs = 0
		m.state.DurationMs = song.DurationMs
		m.applyDefaultAudioModeLocked(&song)
	} else if priority {
		m.state.Queue = append([]model.QueueItem{item}, m.state.Queue...)
	} else {
		m.state.Queue = append(m.state.Queue, item)
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap, "added"
}

func (m *Manager) TopQueueItem(queueID string) model.RoomState {
	m.mu.Lock()
	for i, item := range m.state.Queue {
		if item.QueueID == queueID && i > 0 {
			m.state.Queue = append([]model.QueueItem{item}, append(m.state.Queue[:i], m.state.Queue[i+1:]...)...)
			break
		}
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) RemoveQueueItem(queueID string) model.RoomState {
	m.mu.Lock()
	for i, item := range m.state.Queue {
		if item.QueueID == queueID {
			m.state.Queue = append(m.state.Queue[:i], m.state.Queue[i+1:]...)
			break
		}
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) ClearQueue() model.RoomState {
	m.mu.Lock()
	m.state.Queue = make([]model.QueueItem, 0)
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) Next() model.RoomState {
	m.mu.Lock()
	if m.state.Current != nil {
		m.history = append(m.history, *m.state.Current)
		if len(m.history) > 30 {
			m.history = m.history[len(m.history)-30:]
		}
	}
	if len(m.state.Queue) > 0 {
		next := m.state.Queue[0]
		m.state.Queue = m.state.Queue[1:]
		m.state.Current = &next
		m.state.IsPlaying = true
		m.state.PositionMs = 0
		m.state.DurationMs = next.Song.DurationMs
		m.applyDefaultAudioModeLocked(&next.Song)
	} else {
		m.state.Current = nil
		m.state.IsPlaying = false
		m.state.PositionMs = 0
		m.state.DurationMs = 0
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) Prev() (model.RoomState, bool) {
	m.mu.Lock()
	if len(m.history) == 0 {
		snap := m.snapshotLocked()
		m.mu.Unlock()
		return snap, false
	}
	prev := m.history[len(m.history)-1]
	m.history = m.history[:len(m.history)-1]
	for i, q := range m.state.Queue {
		if q.Song.ID == prev.Song.ID {
			m.state.Queue = append(m.state.Queue[:i], m.state.Queue[i+1:]...)
			break
		}
	}
	if m.state.Current != nil && m.state.Current.Song.ID != prev.Song.ID {
		m.state.Queue = append([]model.QueueItem{*m.state.Current}, m.state.Queue...)
	}
	m.state.Current = &prev
	m.state.IsPlaying = true
	m.state.PositionMs = 0
	m.state.DurationMs = prev.Song.DurationMs
	m.applyDefaultAudioModeLocked(&prev.Song)
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap, true
}

func (m *Manager) SetPlaying(playing bool) model.RoomState {
	m.mu.Lock()
	if m.state.Current != nil {
		m.state.IsPlaying = playing
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) ToggleVocal() model.RoomState {
	m.mu.Lock()
	if m.state.AudioMode == "accompaniment" {
		m.state.AudioMode = "original"
		m.state.VocalVolume = 1.0
	} else {
		m.state.AudioMode = "accompaniment"
		m.state.VocalVolume = 0.0
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) StepMasterVolume(delta float64) model.RoomState {
	m.mu.Lock()
	v := m.state.MasterVolume + delta
	if v < 0 {
		v = 0
	}
	if v > 1 {
		v = 1
	}
	m.state.MasterVolume = v
	if v > 0.01 {
		m.preMuteVol = v
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) SetMuted(muted bool) model.RoomState {
	m.mu.Lock()
	if muted {
		if m.state.MasterVolume > 0.01 {
			m.preMuteVol = m.state.MasterVolume
		}
		m.state.MasterVolume = 0
	} else {
		restore := m.preMuteVol
		if restore <= 0.05 {
			restore = 0.85
		}
		m.state.MasterVolume = restore
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) TopLatestQueueItem() (model.RoomState, string) {
	m.mu.Lock()
	if len(m.state.Queue) < 2 {
		title := ""
		if len(m.state.Queue) == 1 {
			title = m.state.Queue[0].Song.Title
		}
		snap := m.snapshotLocked()
		m.mu.Unlock()
		return snap, title
	}
	last := m.state.Queue[len(m.state.Queue)-1]
	m.state.Queue = append([]model.QueueItem{last}, m.state.Queue[:len(m.state.Queue)-1]...)
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap, last.Song.Title
}

func (m *Manager) Replay() model.RoomState {
	m.mu.Lock()
	if m.state.Current != nil {
		m.state.PositionMs = 0
		m.state.IsPlaying = true
		m.state.ReplayNonce++
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) TogglePlay() model.RoomState {
	m.mu.Lock()
	if m.state.Current != nil {
		m.state.IsPlaying = !m.state.IsPlaying
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) Seek(targetMs int64) model.RoomState {
	m.mu.Lock()
	if m.state.Current != nil {
		if targetMs < 0 {
			targetMs = 0
		}
		m.state.PositionMs = targetMs
		m.state.SeekTargetMs = targetMs
		m.state.SeekNonce++
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) SetAudioMode(mode string) model.RoomState {
	m.mu.Lock()
	if mode == "guide" && !m.supportsGuideLocked() {
		snap := m.snapshotLocked()
		m.mu.Unlock()
		return snap
	}
	switch mode {
	case "accompaniment":
		m.state.AudioMode = "accompaniment"
		m.state.VocalVolume = 0.0
	case "guide":
		m.state.AudioMode = "guide"
		m.state.VocalVolume = 0.22
	default:
		m.state.AudioMode = "original"
		m.state.VocalVolume = 1.0
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) SetVocalVolume(vol float64) model.RoomState {
	m.mu.Lock()
	if vol > 0.02 && vol < 0.95 && !m.supportsGuideLocked() {
		snap := m.snapshotLocked()
		m.mu.Unlock()
		return snap
	}
	if vol < 0 {
		vol = 0
	}
	if vol > 1 {
		vol = 1
	}
	m.state.VocalVolume = vol
	switch {
	case vol <= 0.02:
		m.state.AudioMode = "accompaniment"
	case vol >= 0.95:
		m.state.AudioMode = "original"
	default:
		m.state.AudioMode = "guide"
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) SetPitch(semitones int) model.RoomState {
	m.mu.Lock()
	if semitones < -4 {
		semitones = -4
	}
	if semitones > 4 {
		semitones = 4
	}
	m.state.PitchSemitones = semitones
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) SetChannelMode(mode string) model.RoomState {
	m.mu.Lock()
	switch mode {
	case "left", "right", "swap_track":
		m.state.ChannelMode = mode
	default:
		m.state.ChannelMode = "auto"
	}
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) SetTvVolume(pct int) model.RoomState {
	m.mu.Lock()
	if pct < 0 {
		pct = 0
	}
	if pct > 100 {
		pct = 100
	}
	m.state.TvVolume = pct
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) SyncTvVolumeFromDevice(pct int) {
	if pct < 0 || pct > 100 {
		return
	}
	m.mu.Lock()
	if m.state.TvVolume == -1 {
		m.state.TvVolume = pct
		snap := m.snapshotLocked()
		m.mu.Unlock()
		m.BroadcastEvent("room_state", snap)
		return
	}
	m.mu.Unlock()
}

func (m *Manager) SetMasterVolume(vol float64) model.RoomState {
	m.mu.Lock()
	if vol < 0 {
		vol = 0
	}
	if vol > 1 {
		vol = 1
	}
	m.state.MasterVolume = vol
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_state", snap)
	return snap
}

func (m *Manager) UpdateProgress(posMs, durMs int64, isPlaying bool) {
	m.mu.Lock()
	m.state.PositionMs = posMs
	if durMs > 0 {
		m.state.DurationMs = durMs
	}
	m.state.IsPlaying = isPlaying
	m.state.UpdatedAt = time.Now().UnixMilli()
	snap := m.snapshotLocked()
	m.mu.Unlock()
	m.BroadcastEvent("room_progress", map[string]any{
		"position_ms": snap.PositionMs,
		"duration_ms": snap.DurationMs,
		"is_playing":  snap.IsPlaying,
	})
}

func (m *Manager) RefreshSongMetadata(song model.Song) {
	m.mu.Lock()
	changed := false
	if m.state.Current != nil && m.state.Current.Song.ID == song.ID {
		m.state.Current.Song = song
		changed = true
	}
	for i := range m.state.Queue {
		if m.state.Queue[i].Song.ID == song.ID {
			m.state.Queue[i].Song = song
			changed = true
		}
	}
	if changed {
		m.state.UpdatedAt = time.Now().UnixMilli()
		snap := m.snapshotLocked()
		m.mu.Unlock()
		m.BroadcastEvent("room_state", snap)
		return
	}
	m.mu.Unlock()
}

func (m *Manager) supportsGuideLocked() bool {
	return m.state.Current != nil && strings.EqualFold(m.state.Current.Song.FileExt, ".mp3")
}

func (m *Manager) applyDefaultAudioModeLocked(song *model.Song) {
	m.state.PitchSemitones = 0
	m.state.ChannelMode = "auto"
	if (song.HasStems || song.DualTrackMV) && (m.state.AudioMode != "guide" || m.supportsGuideLocked()) {
		// Keep user's preferred mode across songs
		return
	}
	m.state.AudioMode = "original"
	m.state.VocalVolume = 1.0
}

func newID() string {
	b := make([]byte, 6)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}
