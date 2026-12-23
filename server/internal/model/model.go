package model

type Song struct {
	ID          string `json:"id"`
	Title       string `json:"title"`
	Artist      string `json:"artist"`
	Album       string `json:"album"`
	Pinyin      string `json:"pinyin"`
	Initials    string `json:"initials"`
	Language    string `json:"language,omitempty"`
	MediaType   string `json:"media_type"` // "audio" or "video"
	FilePath    string `json:"-"`
	FileExt     string `json:"file_ext"`
	DurationMs  int64  `json:"duration_ms"`
	HasCover    bool   `json:"has_cover"`
	HasLyrics   bool   `json:"has_lyrics"`
	HasStems    bool   `json:"has_stems"`     // vocals.m4a + instrumental.m4a ready
	DualTrackMV bool   `json:"dual_track_mv"` // video file has dual audio tracks
	Source      string `json:"source"`        // "local", "local_ktv", "igeba", "bilibili", "youtube"
	SourceURL   string `json:"source_url,omitempty"`
	CreatedAt   int64  `json:"created_at"`
	UpdatedAt   int64  `json:"updated_at"`
}

type QueueItem struct {
	QueueID string `json:"queue_id"`
	Song    Song   `json:"song"`
	AddedBy string `json:"added_by"`
	AddedAt int64  `json:"added_at"`
}

type RoomState struct {
	History        []QueueItem `json:"history"`
	Current        *QueueItem  `json:"current"`
	Queue          []QueueItem `json:"queue"`
	IsPlaying      bool        `json:"is_playing"`
	PositionMs     int64       `json:"position_ms"`
	DurationMs     int64       `json:"duration_ms"`
	AudioMode      string      `json:"audio_mode"`      // "original", "guide", "accompaniment"
	ChannelMode    string      `json:"channel_mode"`    // "auto", "left", "right", "swap_track"
	PitchSemitones int         `json:"pitch_semitones"` // -4 .. +4
	VocalVolume    float64     `json:"vocal_volume"`    // 0.0 - 1.0
	MasterVolume   float64     `json:"master_volume"`
	TvVolume       int         `json:"tv_volume"`       // 0 - 100 (-1 = unset)
	TVConnected    bool        `json:"tv_connected"`
	ReplayNonce    int64       `json:"replay_nonce"`
	SeekNonce      int64       `json:"seek_nonce"`
	SeekTargetMs   int64       `json:"seek_target_ms"`
	UpdatedAt      int64       `json:"updated_at"`
}

type Task struct {
	Priority  bool   `json:"priority"`
	AutoQueue bool   `json:"auto_queue"`
	ID        string `json:"id"`
	Type      string `json:"type"`   // "download" or "separate"
	Status    string `json:"status"` // "queued", "running", "completed", "failed"
	Progress  int    `json:"progress"`
	Message   string `json:"message"`
	SongID    string `json:"song_id,omitempty"`
	Title     string `json:"title"`
	Source    string `json:"source,omitempty"`
	CreatedAt int64  `json:"created_at"`
	UpdatedAt int64  `json:"updated_at"`
}

type LocalOption struct {
	ID          string `json:"id"`
	Title       string `json:"title"`
	Artist      string `json:"artist"`
	MediaType   string `json:"media_type"`
	FileName    string `json:"file_name"`
	FileSize    int64  `json:"file_size"`
	DualTrackMV bool   `json:"dual_track_mv,omitempty"`
	HasStems    bool   `json:"has_stems,omitempty"`
}

type OnlineResult struct {
	DualTrackMV    bool          `json:"dual_track_mv,omitempty"`
	HasStems       bool          `json:"has_stems,omitempty"`
	LocalSongID    string        `json:"local_song_id,omitempty"`
	LocalMediaType string        `json:"local_media_type,omitempty"`
	LocalOptions   []LocalOption `json:"local_options,omitempty"`
	ID             string        `json:"id"`
	Title          string        `json:"title"`
	Uploader       string        `json:"uploader"`
	Duration       int64         `json:"duration"` // seconds
	Thumbnail      string        `json:"thumbnail"`
	URL            string        `json:"url"`
	Source         string        `json:"source"` // "bilibili", "youtube" or "igeba"
}

type Settings struct {
	BilibiliCookie string `json:"bilibili_cookie"`
	YouTubeEnabled bool   `json:"youtube_enabled"`
	YouTubeProxy   string `json:"youtube_proxy"`
	AutoSeparate   bool   `json:"auto_separate"`
	ServerName     string `json:"server_name"`
	AsrURL         string `json:"asr_url"`
}
