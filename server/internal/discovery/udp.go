package discovery

import (
	"encoding/json"
	"log"
	"net"
	"strings"
)

const (
	DiscoverPort  = 18080
	DiscoverMagic = "MUSIC_KTV_DISCOVER"
)

type Announce struct {
	Name    string `json:"name"`
	Port    int    `json:"port"`
	Version string `json:"version"`
}

func StartUDPResponder(httpPort int, serverName string) {
	addr := &net.UDPAddr{IP: net.IPv4zero, Port: DiscoverPort}
	conn, err := net.ListenUDP("udp4", addr)
	if err != nil {
		log.Printf("[discovery] UDP listen :%d skipped: %v", DiscoverPort, err)
		return
	}
	log.Printf("[discovery] UDP responder listening on :%d", DiscoverPort)

	payload, _ := json.Marshal(Announce{
		Name:    serverName,
		Port:    httpPort,
		Version: "1.0.0",
	})

	go func() {
		defer conn.Close()
		buf := make([]byte, 512)
		for {
			n, remote, err := conn.ReadFromUDP(buf)
			if err != nil {
				continue
			}
			msg := strings.TrimSpace(string(buf[:n]))
			if msg == DiscoverMagic {
				_, _ = conn.WriteToUDP(payload, remote)
			}
		}
	}()
}
