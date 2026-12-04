package api

import (
	"net/http"
	"strings"

	"familyguard/server/internal/model"
)

// handleDeviceEvents 给家长端 App 用的设备事件日志，带分页。
// Web 控制台走模板渲染，这里返回 JSON，两者共用同一套 EventsPage/EventsCount。
func (s *Server) handleDeviceEvents(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		writeError(w, 404, "设备不存在")
		return
	}
	page := atoiDefault(r.URL.Query().Get("page"), 1)
	size := atoiDefault(r.URL.Query().Get("size"), 20)
	if size < 1 || size > 100 {
		size = 20
	}
	total, err := s.Store.EventsCount(dev.ID)
	if err != nil {
		writeError(w, 500, "读取日志失败")
		return
	}
	pages := (total + size - 1) / size
	if pages < 1 {
		pages = 1
	}
	page = clampPage(page, pages)

	list, err := s.Store.EventsPage(dev.ID, size, (page-1)*size)
	if err != nil {
		writeError(w, 500, "读取日志失败")
		return
	}
	if list == nil {
		list = []model.Event{}
	}
	writeJSON(w, 200, map[string]any{
		"events": list,
		"total":  total,
		"page":   page,
		"pages":  pages,
		"size":   size,
	})
}

// handleSetDevicePin 设置或清除管控密码。
// 加盐哈希在服务端算，客户端只传明文 PIN，避免把哈希算法复制到 App 里各实现一遍。
func (s *Server) handleSetDevicePin(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		writeError(w, 404, "设备不存在")
		return
	}
	var req struct {
		Pin string `json:"pin"`
	}
	if err := decode(r, &req); err != nil {
		writeError(w, 400, "请求格式错误")
		return
	}
	pin := strings.TrimSpace(req.Pin)
	p, err := s.Store.Policy(dev.ID)
	if err != nil {
		p = model.DefaultPolicy()
	}

	if pin == "" {
		// 传空串表示清除密码：家长不再需要密码进入受管应用
		p.AppPassword = ""
		p.AppPasswordHash = ""
		p.AppPasswordSalt = ""
	} else {
		if len(pin) < 4 || len(pin) > 6 || strings.Trim(pin, "0123456789") != "" {
			writeError(w, 400, "密码需为 4-6 位数字")
			return
		}
		p.AppPasswordSalt = model.RandomSalt()
		p.AppPasswordHash = model.HashPin(p.AppPasswordSalt, pin)
		p.AppPassword = ""
	}
	p.Version++
	if err := s.Store.SavePolicy(dev.ID, p); err != nil {
		writeError(w, 500, "保存失败")
		return
	}
	if pin == "" {
		s.Store.Audit("parent", "pin_clear", dev.Name, "", clientIP(r))
	} else {
		s.Store.Audit("parent", "pin_set", dev.Name, "", clientIP(r))
	}
	s.Hub.Publish(dev.ID, map[string]any{"type": "sync"})
	saved, _ := s.Store.Policy(dev.ID)
	writeJSON(w, 200, map[string]any{
		"ok":     true,
		"pinSet": saved.AppPasswordHash != "",
		"policy": saved,
	})
}
