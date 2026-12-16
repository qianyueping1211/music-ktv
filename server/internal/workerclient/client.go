package workerclient

import (
	"bytes"
	"encoding/json"
	"fmt"
	"net/http"
	"net/url"
	"time"

	"github.com/musicktv/music-ktv/server/internal/model"
)

type Client struct {
	baseURL string
	http    *http.Client
}

func New(baseURL string) *Client {
	return &Client{
		baseURL: baseURL,
		http:    &http.Client{Timeout: 25 * time.Second},
	}
}

func (c *Client) Health() (map[string]any, error) {
	if c.baseURL == "" {
		return map[string]any{"status": "disabled"}, nil
	}
	resp, err := c.http.Get(c.baseURL + "/health")
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	var out map[string]any
	if err := json.NewDecoder(resp.Body).Decode(&out); err != nil {
		return nil, err
	}
	return out, nil
}

func (c *Client) Search(query, source string, limit int, proxy string) ([]model.OnlineResult, error) {
	if c.baseURL == "" {
		return nil, fmt.Errorf("worker URL not configured")
	}
	params := url.Values{}
	params.Set("q", query)
	params.Set("source", source)
	params.Set("limit", fmt.Sprintf("%d", limit))
	if proxy != "" {
		params.Set("proxy", proxy)
	}
	resp, err := c.http.Get(c.baseURL + "/search?" + params.Encode())
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("worker search returned status %d", resp.StatusCode)
	}
	var res struct {
		Items []model.OnlineResult `json:"items"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&res); err != nil {
		return nil, err
	}
	return res.Items, nil
}

type DownloadRequest struct {
	JobID        string `json:"job_id"`
	URL          string `json:"url"`
	Title        string `json:"title"`
	Artist       string `json:"artist"`
	Source       string `json:"source"`
	AutoSeparate bool   `json:"auto_separate"`
	Cookie       string `json:"cookie,omitempty"`
	Proxy        string `json:"proxy,omitempty"`
}

func (c *Client) StartDownload(req DownloadRequest) error {
	return c.postJSON("/jobs/download", req)
}

type SeparateRequest struct {
	JobID     string `json:"job_id"`
	SongID    string `json:"song_id"`
	FilePath  string `json:"file_path"`
	MediaType string `json:"media_type"`
	Title     string `json:"title"`
}

func (c *Client) StartSeparate(req SeparateRequest) error {
	return c.postJSON("/jobs/separate", req)
}

func (c *Client) CancelJob(jobID string) error {
	return c.postJSON("/jobs/"+jobID+"/cancel", map[string]any{})
}

func (c *Client) postJSON(path string, payload any) error {
	if c.baseURL == "" {
		return fmt.Errorf("worker URL not configured")
	}
	raw, err := json.Marshal(payload)
	if err != nil {
		return err
	}
	resp, err := c.http.Post(c.baseURL+path, "application/json", bytes.NewReader(raw))
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode >= 300 {
		return fmt.Errorf("worker %s returned status %d", path, resp.StatusCode)
	}
	return nil
}

func (c *Client) Snapshot(ids []string, out any) error {
	payload, err := json.Marshal(ids)
	if err != nil {
		return err
	}
	resp, err := c.http.Post(c.baseURL+"/jobs/status", "application/json", bytes.NewReader(payload))
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("worker status HTTP %d", resp.StatusCode)
	}
	return json.NewDecoder(resp.Body).Decode(out)
}
