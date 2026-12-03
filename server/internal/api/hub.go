package api

import (
	"encoding/json"
	"net/http"
	"strings"
	"sync"
	"time"

	"github.com/gorilla/websocket"

	"familyguard/server/internal/model"
)

// Hub 维护每台设备的 WebSocket 长连接，用于把「锁屏 / 同步」指令秒级送达。
// 设备离线时不报错，指令仍留在 commands 表里等待轮询。
type Hub struct {
	mu    sync.RWMutex
	conns map[string]map[*websocket.Conn]struct{}
}

func NewHub() *Hub {
	return &Hub{conns: make(map[string]map[*websocket.Conn]struct{})}
}

func (h *Hub) add(deviceID string, conn *websocket.Conn) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if h.conns[deviceID] == nil {
		h.conns[deviceID] = make(map[*websocket.Conn]struct{})
	}
	h.conns[deviceID][conn] = struct{}{}
}

func (h *Hub) remove(deviceID string, conn *websocket.Conn) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if set, ok := h.conns[deviceID]; ok {
		delete(set, conn)
		if len(set) == 0 {
			delete(h.conns, deviceID)
		}
	}
}

func (h *Hub) Count() int {
	h.mu.RLock()
	defer h.mu.RUnlock()
	total := 0
	for _, set := range h.conns {
		total += len(set)
	}
	return total
}

// Publish 向设备的全部连接推送一条 JSON 消息。
func (h *Hub) Publish(deviceID string, payload any) {
	raw, err := json.Marshal(payload)
	if err != nil {
		return
	}
	h.mu.RLock()
	targets := make([]*websocket.Conn, 0, len(h.conns[deviceID]))
	for conn := range h.conns[deviceID] {
		targets = append(targets, conn)
	}
	h.mu.RUnlock()

	for _, conn := range targets {
		conn.SetWriteDeadline(time.Now().Add(3 * time.Second))
		if err := conn.WriteMessage(websocket.TextMessage, raw); err != nil {
			conn.Close()
			h.remove(deviceID, conn)
		}
	}
}

// Broadcast 向所有在线设备推送，用于题库变更后立即刷新孩子端题目。
func (h *Hub) Broadcast(payload any) {
	h.mu.RLock()
	ids := make([]string, 0, len(h.conns))
	for id := range h.conns {
		ids = append(ids, id)
	}
	h.mu.RUnlock()
	for _, id := range ids {
		h.Publish(id, payload)
	}
}

var upgrader = websocket.Upgrader{
	ReadBufferSize:  1024,
	WriteBufferSize: 1024,
	CheckOrigin:     func(r *http.Request) bool { return true },
}

// handleDeviceSocket 处理 /api/child/ws，令牌可放 Authorization 或 query。
func (s *Server) handleDeviceSocket(w http.ResponseWriter, r *http.Request) {
	if !s.ready() {
		http.Error(w, "not installed", http.StatusServiceUnavailable)
		return
	}
	token := bearer(r)
	if token == "" {
		token = strings.TrimSpace(r.URL.Query().Get("token"))
	}
	dev, err := s.Store.DeviceByToken(token)
	if err != nil {
		http.Error(w, "unauthorized", http.StatusUnauthorized)
		return
	}
	handleSocket(s, w, r, dev)
}

func handleSocket(s *Server, w http.ResponseWriter, r *http.Request, dev model.Device) {
	conn, err := upgrader.Upgrade(w, r, nil)
	if err != nil {
		return
	}
	s.Hub.add(dev.ID, conn)
	defer func() {
		s.Hub.remove(dev.ID, conn)
		conn.Close()
	}()

	_ = conn.SetReadDeadline(time.Now().Add(90 * time.Second))
	conn.SetPongHandler(func(string) error {
		return conn.SetReadDeadline(time.Now().Add(90 * time.Second))
	})

	ticker := time.NewTicker(30 * time.Second)
	defer ticker.Stop()

	done := make(chan struct{})
	go func() {
		defer close(done)
		for {
			if _, _, err := conn.ReadMessage(); err != nil {
				return
			}
			_ = conn.SetReadDeadline(time.Now().Add(90 * time.Second))
		}
	}()

	s.Store.TouchDevice(dev.ID, 0)
	for {
		select {
		case <-done:
			return
		case <-ticker.C:
			conn.SetWriteDeadline(time.Now().Add(3 * time.Second))
			if err := conn.WriteMessage(websocket.PingMessage, nil); err != nil {
				return
			}
		}
	}
}
