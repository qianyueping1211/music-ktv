package api

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"

	"github.com/musicktv/music-ktv/server/internal/model"
)

type asrKtvResponse struct {
	Intent string `json:"intent"`
	Action string `json:"action"`
	Artist string `json:"artist"`
	Song   string `json:"song"`
	Search string `json:"search"`
	Text   string `json:"text"`
	Raw    string `json:"raw_text"`
}

type VoiceResult struct {
	Intent       string       `json:"intent"`
	Action       string       `json:"action"`
	Text         string       `json:"text"`
	Artist       string       `json:"artist,omitempty"`
	Song         string       `json:"song,omitempty"`
	Search       string       `json:"search,omitempty"`
	Executed     bool         `json:"executed"`
	Message      string       `json:"message"`
	MatchedSongs []model.Song `json:"matched_songs,omitempty"`
	OnlineQuery  string       `json:"online_query,omitempty"`
}

func (s *Server) handleVoiceKTV(w http.ResponseWriter, r *http.Request) {
	audioBytes, err := io.ReadAll(io.LimitReader(r.Body, 15<<20)) // max 15MB
	if err != nil || len(audioBytes) < 100 {
		writeErr(w, http.StatusBadRequest, "音频数据为空或过短")
		return
	}

	asrBase := "http://192.168.3.11:8780"
	if s.store != nil {
		if cfg, err := s.store.GetSettings(); err == nil && strings.TrimSpace(cfg.AsrURL) != "" {
			asrBase = strings.TrimRight(strings.TrimSpace(cfg.AsrURL), "/")
		}
	}

	req, err := http.NewRequest(http.MethodPost, asrBase+"/asr_ktv", bytes.NewReader(audioBytes))
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	ct := r.Header.Get("Content-Type")
	if ct == "" {
		ct = "audio/wav"
	}
	req.Header.Set("Content-Type", ct)

	client := &http.Client{Timeout: 15 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		writeErr(w, http.StatusBadGateway, fmt.Sprintf("语音服务连接失败 (%s): %v", asrBase, err))
		return
	}
	defer resp.Body.Close()

	respBody, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusOK {
		writeErr(w, http.StatusBadGateway, fmt.Sprintf("语音识别返回 %d: %s", resp.StatusCode, string(respBody)))
		return
	}

	var parsed asrKtvResponse
	if err := json.Unmarshal(respBody, &parsed); err != nil {
		writeErr(w, http.StatusBadGateway, "语音识别结果解析失败")
		return
	}

	res := s.executeVoiceIntent(parsed)

	// Broadcast Apple TV Siri-style voice toast to TV & phones
	s.room.BroadcastEvent("voice_toast", map[string]any{
		"text":     res.Text,
		"message":  res.Message,
		"intent":   res.Intent,
		"action":   res.Action,
		"executed": res.Executed,
	})

	writeJSON(w, http.StatusOK, res)
}

func (s *Server) executeVoiceIntent(p asrKtvResponse) VoiceResult {
	spoken := strings.TrimSpace(p.Text)
	if spoken == "" {
		spoken = strings.TrimSpace(p.Raw)
	}
	res := VoiceResult{
		Intent: p.Intent,
		Action: p.Action,
		Text:   spoken,
		Artist: strings.TrimSpace(p.Artist),
		Song:   strings.TrimSpace(p.Song),
		Search: strings.TrimSpace(p.Search),
	}

	if p.Intent == "control" {
		switch p.Action {
		case "next":
			s.room.Next()
			res.Executed = true
			res.Message = "已切到下一首"
		case "prev":
			if _, ok := s.room.Prev(); ok {
				res.Executed = true
				res.Message = "已切回上一首"
			} else {
				res.Message = "没有上一首记录"
			}
		case "pause":
			s.room.SetPlaying(false)
			res.Executed = true
			res.Message = "已暂停播放"
		case "resume":
			s.room.SetPlaying(true)
			res.Executed = true
			res.Message = "继续播放"
		case "replay":
			s.room.Replay()
			res.Executed = true
			res.Message = "重唱当前歌曲"
		case "original":
			s.room.SetAudioMode("original")
			res.Executed = true
			res.Message = "已切换为原唱"
		case "accompaniment":
			s.room.SetAudioMode("accompaniment")
			res.Executed = true
			res.Message = "已切换为纯伴奏"
		case "toggle_vocal":
			st := s.room.ToggleVocal()
			res.Executed = true
			if st.AudioMode == "accompaniment" {
				res.Message = "已切换为纯伴奏"
			} else {
				res.Message = "已切换为原唱"
			}
		case "volume_up":
			st := s.room.StepMasterVolume(0.12)
			res.Executed = true
			res.Message = fmt.Sprintf("音量调大至 %d%%", int(st.MasterVolume*100+0.5))
		case "volume_down":
			st := s.room.StepMasterVolume(-0.12)
			res.Executed = true
			res.Message = fmt.Sprintf("音量调小至 %d%%", int(st.MasterVolume*100+0.5))
		case "mute":
			s.room.SetMuted(true)
			res.Executed = true
			res.Message = "已静音"
		case "unmute":
			s.room.SetMuted(false)
			res.Executed = true
			res.Message = "已取消静音"
		case "top":
			_, title := s.room.TopLatestQueueItem()
			if title != "" {
				res.Executed = true
				res.Message = "已置顶：" + title
			} else {
				res.Message = "点歌队列为空"
			}
		default:
			res.Message = "未识别的控制指令"
		}
		return res
	}

	if p.Intent == "music" {
		songs := s.matchLocalSongs(res.Artist, res.Song, res.Search)
		res.MatchedSongs = songs
		qText := res.Search
		if qText == "" {
			qText = strings.TrimSpace(res.Artist + " " + res.Song)
		}
		if strings.TrimSpace(qText) == "" {
			res.Message = "没听清歌名或歌手，请再说一次"
			return res
		}
		if len(songs) == 0 {
			res.OnlineQuery = qText
			res.Message = fmt.Sprintf("本地未找到「%s」，可一键在线搜索", qText)
			return res
		}
		if p.Action == "play" {
			chosen := songs[0]
			_, status := s.room.TryAddSong(chosen, "语音点歌", false)
			res.Executed = true
			if status == "current" {
				res.Message = "这首歌正在播放"
				return res
			}
			if status == "queued" {
				res.Message = "这首歌已点"
				return res
			}
			if chosen.Artist != "" {
				res.Message = fmt.Sprintf("已点播：%s - %s", chosen.Title, chosen.Artist)
			} else {
				res.Message = fmt.Sprintf("已点播：%s", chosen.Title)
			}
		} else {
			res.Executed = true
			res.Message = fmt.Sprintf("找到 %d 首相关歌曲", len(songs))
		}
		return res
	}

	if spoken != "" {
		res.Message = "听到「" + spoken + "」，但未匹配到 KTV 指令"
	} else {
		res.Message = "没听清，请再说一次"
	}
	return res
}

func (s *Server) matchLocalSongs(artist, song, search string) []model.Song {
	if s.store == nil {
		return nil
	}
	// 1. Try exact song title first and prefer matching artist
	if song != "" {
		if items, _, err := s.store.ListSongs(song, "", 20, 0); err == nil && len(items) > 0 {
			if artist != "" {
				lowArtist := strings.ToLower(artist)
				var exact []model.Song
				for _, it := range items {
					if strings.Contains(strings.ToLower(it.Artist), lowArtist) ||
						strings.Contains(strings.ToLower(it.Title), lowArtist) {
						exact = append(exact, it)
					}
				}
				if len(exact) > 0 {
					return exact
				}
			}
			return items
		}
	}
	// 2. Try combined search string
	if search != "" {
		if items, _, err := s.store.ListSongs(search, "", 20, 0); err == nil && len(items) > 0 {
			return items
		}
	}
	// 3. Fallback to artist only (e.g. "播放陈奕迅的歌")
	if artist != "" {
		if items, _, err := s.store.ListSongs(artist, "", 20, 0); err == nil && len(items) > 0 {
			return items
		}
	}
	return nil
}
