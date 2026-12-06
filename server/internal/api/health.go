package api

import (
	"encoding/json"
	"familyguard/server/internal/config"
	"net/http"
)

// handleHealth 给容器健康检查用，不要求登录。
func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(http.StatusOK)
	_ = json.NewEncoder(w).Encode(map[string]any{
		"status":    "ok",
		"installed": s.Config.Installed,
		"driver":    s.Config.DriverName(),
		"version":   config.Version,
	})
}
