package api

import (
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"

	"familyguard/server/internal/config"
	"familyguard/server/internal/model"
	"familyguard/server/internal/store"
)

type Server struct {
	Store        *store.Store
	Config       config.Config
	ConfigPath   string
	DataDir      string
	UploadDir    string
	StaticDir    string
	TemplatesDir string
	Templates    *Templates
	Hub          *Hub
	pairLimiter  *failLimiter
	loginLimiter *failLimiter
}

func New(st *store.Store, cfg config.Config, configPath, dataDir, templatesDir, staticDir string) *Server {
	s := &Server{
		Store:        st,
		Config:       cfg,
		ConfigPath:   configPath,
		DataDir:      dataDir,
		UploadDir:    filepath.Join(dataDir, "uploads"),
		StaticDir:    staticDir,
		TemplatesDir: templatesDir,
		Hub:          NewHub(),
		pairLimiter:  newFailLimiter(10),
		loginLimiter: newFailLimiter(8),
	}
	_ = os.MkdirAll(s.UploadDir, 0o755)
	s.Templates = LoadTemplates(cfg.SiteName, templatesDir)
	return s
}

// failLimiter 按 IP 限制失败次数，配对码和登录共用：
// 两者都是「6 位左右的口令 + 无锁定」，不限速就等于允许离线爆破。
// 内存计数：单实例部署够用；多实例要换成数据库或 Redis。
type failLimiter struct {
	mu     sync.Mutex
	fails  map[string][]int64
	window int64
	limit  int
}

func (l *failLimiter) blocked(ip string, now int64) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	kept := make([]int64, 0, len(l.fails[ip]))
	for _, ts := range l.fails[ip] {
		if now-ts < l.window {
			kept = append(kept, ts)
		}
	}
	if len(kept) == 0 {
		delete(l.fails, ip)
		return false
	}
	l.fails[ip] = kept
	return len(kept) >= l.limit
}

func (l *failLimiter) fail(ip string, now int64) {
	l.mu.Lock()
	defer l.mu.Unlock()
	// 内存兜底：被大量陌生 IP 打时不能让 map 无限长。
	// 先清过期的，还超就整体清空（代价是重置了所有人的计数，比 OOM 好）。
	if len(l.fails) >= failLimiterMaxIPs {
		for k, ts := range l.fails {
			if len(ts) == 0 || now-ts[len(ts)-1] >= l.window {
				delete(l.fails, k)
			}
		}
		if len(l.fails) >= failLimiterMaxIPs {
			l.fails = map[string][]int64{}
		}
	}
	l.fails[ip] = append(l.fails[ip], now)
}

func (l *failLimiter) reset(ip string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	delete(l.fails, ip)
}

func newFailLimiter(limit int) *failLimiter {
	return &failLimiter{fails: map[string][]int64{}, window: 10 * 60, limit: limit}
}

// failLimiterMaxIPs 是计数表的容量上限（见 fail 方法里的清理逻辑）。
const failLimiterMaxIPs = 10000

func (s *Server) ready() bool { return s.Store != nil }

func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()

	// 安装向导与官网
	mux.HandleFunc("GET /setup", s.pageSetup)
	mux.HandleFunc("POST /setup", s.actionSetup)
	mux.HandleFunc("GET /", s.pageLanding)
	mux.HandleFunc("GET /healthz", s.handleHealth)
	mux.Handle("GET /uploads/", http.StripPrefix("/uploads/", noIndexFileServer(s.UploadDir)))

	// 家长端 API
	mux.HandleFunc("POST /api/login", s.handleLogin)
	// GET 落到这里回 405：不写这条会被 "GET /" 的兜底吞成 404
	mux.HandleFunc("GET /api/login", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Allow", "POST")
		writeError(w, http.StatusMethodNotAllowed, "只支持 POST")
	})
	mux.HandleFunc("GET /api/devices", s.withUser(s.handleDevices))
	mux.HandleFunc("GET /api/devices/{id}", s.withUser(s.handleDevice))
	mux.HandleFunc("PUT /api/devices/{id}/policy", s.withUser(s.handleUpdatePolicy))
	mux.HandleFunc("POST /api/devices/{id}/command", s.withUser(s.handleCommand))
	mux.HandleFunc("GET /api/devices/{id}/usage", s.withUser(s.handleUsage))
	mux.HandleFunc("GET /api/devices/{id}/apps", s.withUser(s.handleDeviceApps))
	mux.HandleFunc("GET /api/devices/{id}/events", s.withUser(s.handleDeviceEvents))
	mux.HandleFunc("POST /api/devices/{id}/pin", s.withUser(s.handleSetDevicePin))
	mux.HandleFunc("GET /api/paircode", s.withUser(s.handlePairCode))

	// 被控端 API
	mux.HandleFunc("POST /api/child/pair", s.handlePair)
	mux.HandleFunc("GET /api/child/policy", s.withDevice(s.handleChildPolicy))
	mux.HandleFunc("POST /api/child/profile", s.withDevice(s.handleChildProfile))
	mux.HandleFunc("POST /api/child/apps", s.withDevice(s.handleChildApps))
	mux.HandleFunc("POST /api/child/usage", s.withDevice(s.handleChildUsage))
	mux.HandleFunc("POST /api/child/events", s.withDevice(s.handleChildEvent))
	mux.HandleFunc("GET /api/child/commands", s.withDevice(s.handleChildCommands))
	mux.HandleFunc("POST /api/child/commands/{id}/ack", s.withDevice(s.handleAckCommand))
	mux.HandleFunc("GET /api/child/ws", s.handleDeviceSocket)

	// 网页控制台
	mux.HandleFunc("GET /login", s.pageLogin)
	mux.HandleFunc("POST /login", s.actionLogin)
	mux.HandleFunc("GET /logout", s.pageLogout)
	mux.HandleFunc("GET /console", s.withBrowserUser(s.pageConsole))
	mux.HandleFunc("GET /console/status", s.withBrowserUser(s.handleConsoleStatus))
	mux.HandleFunc("GET /home", s.pageHome)
	mux.HandleFunc("GET /api/paircode/qr", s.withBrowserUser(s.handlePairQR))
	mux.HandleFunc("GET /devices/{id}", s.withBrowserUser(s.pageDevice))
	mux.HandleFunc("POST /devices/{id}/policy", s.withBrowserUser(s.actionSavePolicy))
	mux.HandleFunc("POST /devices/{id}/command", s.withBrowserUser(s.actionCommand))
	mux.HandleFunc("GET /audit", s.withBrowserUser(s.pageAudit))
	mux.HandleFunc("GET /app-versions", s.withBrowserUser(s.pageAppVersions))
	mux.HandleFunc("POST /app-versions/publish", s.withBrowserUser(s.actionPublishVersion))
	mux.HandleFunc("POST /app-versions/upload", s.withBrowserUser(s.actionPublishVersion))
	mux.HandleFunc("POST /app-versions/{id}/delete", s.withBrowserUser(s.actionDeleteVersion))
	mux.HandleFunc("GET /api/app/latest", s.handleLatestAppVersion)
	mux.HandleFunc("GET /questions", s.withBrowserUser(s.pageQuestions))
	mux.HandleFunc("GET /questions/template.csv", s.withBrowserUser(s.downloadQuestionTemplate))
	mux.HandleFunc("GET /coverage", s.withBrowserUser(s.pageCoverage))
	mux.HandleFunc("POST /questions/add", s.withBrowserUser(s.actionAddQuestion))
	mux.HandleFunc("POST /questions/import", s.withBrowserUser(s.actionImportQuestions))
	mux.HandleFunc("POST /questions/{id}/delete", s.withBrowserUser(s.actionDeleteQuestion))
	mux.HandleFunc("POST /questions/{id}/toggle", s.withBrowserUser(s.actionToggleQuestion))
	mux.HandleFunc("POST /devices/{id}/apps/rule", s.withBrowserUser(s.actionAppRule))

	mux.Handle("GET /static/", http.StripPrefix("/static/", noIndexFileServer(s.StaticDir)))
	return securityHeaders(logRequests(mux))
}

// securityHeaders 补几个浏览器默认不设、但能挡掉一整类攻击的响应头。
// 没上 CSP：页面里有内联脚本，加 CSP 得先把脚本抽出去。
func securityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("X-Frame-Options", "SAMEORIGIN")
		h.Set("Referrer-Policy", "strict-origin-when-cross-origin")
		next.ServeHTTP(w, r)
	})
}

func logRequests(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := time.Now()
		next.ServeHTTP(w, r)
		if strings.HasPrefix(r.URL.Path, "/api/") {
			log.Printf("%s %s %s", r.Method, r.URL.Path, time.Since(start))
		}
	})
}

// noIndexFileServer 提供静态文件，但拒绝目录索引。
// 默认的 http.FileServer 会把上传目录列成一张表，等于把服务器上所有 APK 对外公开。
func noIndexFileServer(dir string) http.Handler {
	fs := http.FileServer(http.Dir(dir))
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "" || strings.HasSuffix(r.URL.Path, "/") {
			http.NotFound(w, r)
			return
		}
		fs.ServeHTTP(w, r)
	})
}

/* ---------------- 鉴权 ---------------- */

func bearer(r *http.Request) string {
	h := r.Header.Get("Authorization")
	if strings.HasPrefix(h, "Bearer ") {
		return strings.TrimPrefix(h, "Bearer ")
	}
	return ""
}

func (s *Server) withUser(next func(http.ResponseWriter, *http.Request, int64)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.ready() {
			writeError(w, http.StatusServiceUnavailable, "系统尚未初始化，请先完成安装向导")
			return
		}
		uid, ok := store.ParseToken(s.Config.Secret, bearer(r))
		if !ok {
			writeError(w, http.StatusUnauthorized, "登录已过期，请重新登录")
			return
		}
		next(w, r, uid)
	}
}

func (s *Server) withDevice(next func(http.ResponseWriter, *http.Request, model.Device)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.ready() {
			writeError(w, http.StatusServiceUnavailable, "系统尚未初始化")
			return
		}
		token := bearer(r)
		if token == "" {
			writeError(w, http.StatusUnauthorized, "缺少设备令牌")
			return
		}
		dev, err := s.Store.DeviceByToken(token)
		if err != nil {
			writeError(w, http.StatusUnauthorized, "设备未配对")
			return
		}
		// 每个受控端请求都算一次「在线」：之前只有每 5 分钟的用量上报才刷新 last_seen，
		// 而在线判定是 3 分钟内有心跳，于是控制台每 5 分钟里有 2 分钟显示「离线」。
		_ = s.Store.TouchDevice(dev.ID, dev.Battery)
		next(w, r, dev)
	}
}

/* ---------------- 家长 API ---------------- */

func (s *Server) handleLogin(w http.ResponseWriter, r *http.Request) {
	if !s.ready() {
		writeError(w, http.StatusServiceUnavailable, "系统尚未初始化，请先访问 /setup")
		return
	}
	var req struct {
		Username string `json:"username"`
		Password string `json:"password"`
	}
	if err := decode(r, &req); err != nil {
		decodeError(w, err)
		return
	}
	ip, now := clientIP(r), time.Now().Unix()
	if s.loginLimiter.blocked(ip, now) {
		writeError(w, http.StatusTooManyRequests, "尝试次数过多，请十分钟后再试")
		return
	}
	uid, name, err := s.Store.Authenticate(strings.TrimSpace(req.Username), req.Password)
	if err != nil {
		s.loginLimiter.fail(ip, now)
		s.Store.Audit(req.Username, "login_failed", "", "密码错误", clientIP(r))
		writeError(w, http.StatusUnauthorized, "账号或密码不正确")
		return
	}
	s.loginLimiter.reset(ip)
	s.Store.Audit(req.Username, "login", "", "App 登录", clientIP(r))
	writeJSON(w, http.StatusOK, map[string]any{
		"token": store.SignToken(s.Config.Secret, uid, 30*24*time.Hour),
		"name":  name,
	})
}

func (s *Server) handleDevices(w http.ResponseWriter, r *http.Request, uid int64) {
	devices, err := s.Store.ListDevices(uid)
	if err != nil {
		writeError(w, 500, "读取设备失败")
		return
	}
	if devices == nil {
		devices = []model.Device{}
	}
	writeJSON(w, 200, map[string]any{"devices": devices})
}

func (s *Server) handleDevice(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		writeError(w, 404, "设备不存在")
		return
	}
	policy, _ := s.Store.Policy(dev.ID)
	writeJSON(w, 200, map[string]any{"device": dev, "policy": policy})
}

func (s *Server) handleUpdatePolicy(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		writeError(w, 404, "设备不存在")
		return
	}
	var p model.Policy
	if err := decode(r, &p); err != nil {
		writeError(w, 400, "策略格式错误")
		return
	}
	// 客户端 PUT 回来的是整份策略，但它不该、也无法决定服务端权威字段：
	// 密码哈希只在服务端算，版本号由服务端递增，UpdatedAt 由 SavePolicy 打时间戳。
	// 少了这一步，家长 App 每保存一次策略就把管控密码抹掉，孩子端随即失去解锁依据。
	old, _ := s.Store.Policy(dev.ID)
	if old.AppPasswordHash != "" || old.AppPasswordSalt != "" {
		p.AppPasswordHash = old.AppPasswordHash
		p.AppPasswordSalt = old.AppPasswordSalt
		p.AppPassword = ""
	}
	p.Version = old.Version + 1
	// 顺手把明显越界的数值夹回来：孩子端拿到的上限不能超过一天，
	// 答题奖励也不能是 0（否则答对也解不开）。
	p.DailyLimitMinutes = clampInt(p.DailyLimitMinutes, 0, 1440)
	p.QuizPassMinutes = clampInt(p.QuizPassMinutes, 1, 120)
	if err := s.Store.SavePolicy(dev.ID, p); err != nil {
		writeError(w, 500, "保存失败")
		return
	}
	s.Store.AddEvent(dev.ID, "policy", "", "家长更新了管控策略")
	s.Store.Audit("parent", "policy_update", dev.Name, "App 端保存策略", clientIP(r))
	s.Hub.Publish(dev.ID, map[string]any{"type": "sync"})
	saved, _ := s.Store.Policy(dev.ID)
	writeJSON(w, 200, map[string]any{"policy": saved})
}

func (s *Server) handleCommand(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		writeError(w, 404, "设备不存在")
		return
	}
	var req struct {
		Type    string `json:"type"`
		Payload string `json:"payload"`
	}
	if err := decode(r, &req); err != nil {
		decodeError(w, err)
		return
	}
	if err := s.pushCommand(dev, req.Type, clientIP(r)); err != nil {
		writeError(w, 500, "下发失败")
		return
	}
	writeJSON(w, 200, map[string]any{"ok": true})
}

// pushCommand 统一处理：入库、审计、通过 WebSocket 秒级推送给设备。
func (s *Server) pushCommand(dev model.Device, typ, ip string) error {
	if err := s.Store.PushCommand(dev.ID, typ, ""); err != nil {
		return err
	}
	s.Store.AddEvent(dev.ID, "command", "", "家长下发指令："+typ)
	s.Store.Audit("parent", "command:"+typ, dev.Name, "远程指令", ip)
	s.Hub.Publish(dev.ID, map[string]any{"type": "sync"})
	return nil
}

func (s *Server) handleUsage(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		writeError(w, 404, "设备不存在")
		return
	}
	date := r.URL.Query().Get("date")
	if date == "" {
		date = time.Now().Format("2006-01-02")
	}
	items, err := s.Store.Usage(dev.ID, date)
	if err != nil {
		writeError(w, 500, "读取用量失败")
		return
	}
	if items == nil {
		items = []model.UsageItem{}
	}
	writeJSON(w, 200, map[string]any{"date": date, "items": items})
}

func (s *Server) handlePairCode(w http.ResponseWriter, r *http.Request, uid int64) {
	code, err := s.Store.PairCode(uid)
	if err != nil {
		writeError(w, 500, "生成配对码失败")
		return
	}
	writeJSON(w, 200, map[string]any{"code": code})
}

/* ---------------- 被控端 API ---------------- */

func (s *Server) handlePair(w http.ResponseWriter, r *http.Request) {
	if !s.ready() {
		writeError(w, 503, "系统尚未初始化")
		return
	}
	var req struct {
		Code        string `json:"code"`
		Name        string `json:"name"`
		Model       string `json:"model"`
		SDK         int    `json:"sdk"`
		Battery     int    `json:"battery"`
		ChildName   string `json:"childName"`
		Age         int    `json:"age"`
		Grade       int    `json:"grade"`
		InstalledAt int64  `json:"installedAt"`
		// InstallID 是设备端的稳定安装标识（首次启动生成并持久化）。
		// 解绑后重新绑定 / 重装再配对时用它复用原设备，避免列表里出现重复设备。
		InstallID string `json:"installId"`
	}
	if err := decode(r, &req); err != nil {
		decodeError(w, err)
		return
	}
	var uid int64
	ip, now := clientIP(r), time.Now().Unix()
	if s.pairLimiter.blocked(ip, now) {
		writeError(w, http.StatusTooManyRequests, "尝试次数过多，请十分钟后再试")
		return
	}
	if err := s.Store.LookupPairCode(req.Code, &uid); err != nil {
		s.pairLimiter.fail(ip, now)
		writeError(w, 404, "配对码不正确")
		return
	}
	// 配对成功后换发新码：一条泄露出去的旧码不能再被反复使用
	defer func() {
		s.pairLimiter.reset(ip)
		s.Store.RotatePairCode(uid)
	}()
	name := req.Name
	if name == "" {
		name = "孩子的手机"
	}
	installID := strings.TrimSpace(req.InstallID)

	// 同一账号 + 同一安装标识 = 同一台设备：换发令牌而不是新建，
	// 策略和用量历史都保留，家长端列表也不会多出一台重复设备。
	if installID != "" {
		if existing, err := s.Store.DeviceByInstall(uid, installID); err == nil && existing.ID != "" {
			token, err := s.Store.RebindDevice(existing.ID, name, req.Model, req.SDK)
			if err != nil {
				writeError(w, 500, "重新绑定失败")
				return
			}
			if req.ChildName != "" || req.Age > 0 || req.Grade > 0 {
				_ = s.Store.UpdateDeviceProfile(existing.ID, req.ChildName, req.Age, clampGrade(req.Grade))
			}
			_ = s.Store.SetAppInstalledAt(existing.ID, req.InstalledAt)
			s.Store.TouchDevice(existing.ID, req.Battery)
			s.Store.AddEvent(existing.ID, "pair", "", "设备重新绑定（沿用原设备）")
			s.Store.Audit("device", "pair_rebind", name, req.Model, clientIP(r))
			writeJSON(w, 200, map[string]any{
				"deviceId":    existing.ID,
				"deviceToken": token,
				"deviceName":  existing.Name,
				"rebound":     true,
			})
			return
		}
	}

	dev, token, err := s.Store.CreateDevice(uid, name, req.Model, req.SDK)
	if err != nil {
		writeError(w, 500, "创建设备失败")
		return
	}
	if installID != "" {
		_ = s.Store.SetInstallID(dev.ID, installID)
	}
	if req.ChildName != "" || req.Age > 0 || req.Grade > 0 {
		_ = s.Store.UpdateDeviceProfile(dev.ID, req.ChildName, req.Age, clampGrade(req.Grade))
	}
	_ = s.Store.SetAppInstalledAt(dev.ID, req.InstalledAt)
	s.Store.TouchDevice(dev.ID, req.Battery)
	s.Store.AddEvent(dev.ID, "pair", "", "设备完成配对")
	s.Store.Audit("device", "pair", name, req.Model, clientIP(r))
	writeJSON(w, 200, map[string]any{"deviceId": dev.ID, "deviceToken": token, "deviceName": dev.Name})
}

func (s *Server) handleChildPolicy(w http.ResponseWriter, r *http.Request, dev model.Device) {
	policy, err := s.Store.Policy(dev.ID)
	if err != nil {
		policy = model.DefaultPolicy()
	}
	// 题库按孩子年级动态抽题：家长改了题库，孩子端下次同步（或 WS 推送）立刻生效。
	// 每次只下发本年级的 3 道题，不打包整个题库；年级未设置时不下发，
	// 由孩子端走引导流程补资料，避免给低年级塞高年级的题。
	if policy.QuizEnabled && dev.Grade >= 1 && dev.Grade <= 12 {
		grade := dev.Grade
		if bank, err := s.Store.RandomQuestions(grade, 3); err == nil && len(bank) > 0 {
			questions := make([]model.QuizQuestion, 0, len(bank))
			for _, q := range bank {
				questions = append(questions, model.QuizQuestion{
					ID:          strconv.FormatInt(q.ID, 10),
					Title:       q.Title,
					Options:     q.Options,
					AnswerIndex: q.AnswerIndex,
				})
			}
			policy.Questions = questions
		}
	}
	commands, _ := s.Store.PendingCommands(dev.ID)
	if commands == nil {
		commands = []model.Command{}
	}
	writeJSON(w, 200, map[string]any{
		"policy":     policy,
		"commands":   commands,
		"serverNow":  time.Now().Unix(),
		"deviceName": dev.Name,
		"grade":      dev.Grade,
	})
}

// handleChildProfile 接收孩子端设置向导的「年龄 / 年级」，服务端据此下发对应题库。
func (s *Server) handleChildProfile(w http.ResponseWriter, r *http.Request, dev model.Device) {
	var req struct {
		ChildName   string `json:"childName"`
		Age         int    `json:"age"`
		Grade       int    `json:"grade"`
		InstalledAt int64  `json:"installedAt"`
	}
	if err := decode(r, &req); err != nil {
		decodeError(w, err)
		return
	}
	if req.Grade < 1 || req.Grade > 12 {
		writeError(w, 400, "年级需在 1-12 之间")
		return
	}
	if req.Age < 3 || req.Age > 18 {
		writeError(w, 400, "年龄需在 3-18 岁之间")
		return
	}
	if err := s.Store.UpdateDeviceProfile(dev.ID, req.ChildName, req.Age, req.Grade); err != nil {
		writeError(w, 500, "保存孩子资料失败")
		return
	}
	_ = s.Store.SetAppInstalledAt(dev.ID, req.InstalledAt)
	s.Store.AddEvent(dev.ID, "profile", "", "孩子资料已更新")
	s.Store.Audit("device", "profile", dev.Name, fmt.Sprintf("age=%d grade=%d", req.Age, req.Grade), clientIP(r))
	writeJSON(w, 200, map[string]any{"ok": true})
}

func (s *Server) handleChildApps(w http.ResponseWriter, r *http.Request, dev model.Device) {
	var req struct {
		Apps []model.InstalledApp `json:"apps"`
	}
	if err := decode(r, &req); err != nil {
		decodeError(w, err)
		return
	}
	if len(req.Apps) > 800 {
		req.Apps = req.Apps[:800]
	}
	if err := s.Store.ReplaceApps(dev.ID, req.Apps); err != nil {
		writeError(w, 500, "写入应用清单失败")
		return
	}
	s.Store.TouchDevice(dev.ID, 0)
	writeJSON(w, 200, map[string]any{"ok": true, "count": len(req.Apps)})
}

func (s *Server) handleDeviceApps(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		writeError(w, 404, "设备不存在")
		return
	}
	apps, err := s.Store.Apps(dev.ID)
	if err != nil {
		writeError(w, 500, "读取应用清单失败")
		return
	}
	if apps == nil {
		apps = []model.InstalledApp{}
	}
	writeJSON(w, 200, map[string]any{"apps": apps, "grade": dev.Grade})
}

func clampGrade(grade int) int {
	if grade < 1 || grade > 12 {
		return 6
	}
	return grade
}

func (s *Server) handleChildUsage(w http.ResponseWriter, r *http.Request, dev model.Device) {
	var rep model.UsageReport
	if err := decode(r, &rep); err != nil {
		decodeError(w, err)
		return
	}
	if rep.Date == "" {
		rep.Date = time.Now().Format("2006-01-02")
	}
	// 日期必须是 YYYY-MM-DD：脏日期会让「今日用量」永远查不到，
	// 也会把 7 天趋势图撑成一堆乱七八糟的横轴。
	if _, err := time.Parse("2006-01-02", rep.Date); err != nil {
		writeError(w, 400, "日期格式应为 YYYY-MM-DD")
		return
	}
	if len(rep.Items) > 200 {
		rep.Items = rep.Items[:200]
	}
	for i := range rep.Items {
		rep.Items[i].Minutes = clampInt(rep.Items[i].Minutes, 0, 1440)
	}
	if err := s.Store.ReportUsage(dev.ID, rep); err != nil {
		writeError(w, 500, "写入用量失败")
		return
	}
	s.Store.TouchDevice(dev.ID, rep.Battery)
	writeJSON(w, 200, map[string]any{"ok": true})
}

func (s *Server) handleChildEvent(w http.ResponseWriter, r *http.Request, dev model.Device) {
	var req struct {
		Type    string `json:"type"`
		Package string `json:"package"`
		Message string `json:"message"`
	}
	if err := decode(r, &req); err != nil {
		decodeError(w, err)
		return
	}
	s.Store.AddEvent(dev.ID, req.Type, req.Package, req.Message)
	writeJSON(w, 200, map[string]any{"ok": true})
}

func (s *Server) handleChildCommands(w http.ResponseWriter, r *http.Request, dev model.Device) {
	commands, err := s.Store.PendingCommands(dev.ID)
	if err != nil {
		writeError(w, 500, "读取命令失败")
		return
	}
	if commands == nil {
		commands = []model.Command{}
	}
	s.Store.TouchDevice(dev.ID, 0)
	writeJSON(w, 200, map[string]any{"commands": commands})
}

func (s *Server) handleAckCommand(w http.ResponseWriter, r *http.Request, dev model.Device) {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		writeError(w, 400, "命令 ID 不合法")
		return
	}
	ok, err := s.Store.AckCommand(dev.ID, id)
	if err != nil {
		writeError(w, 500, "确认指令失败")
		return
	}
	if !ok {
		// 指令不存在或不属于这台设备：回 404，别让孩子端误以为已确认
		writeError(w, 404, "指令不存在")
		return
	}
	writeJSON(w, 200, map[string]any{"ok": true})
}

/* ---------------- 工具 ---------------- */

func decode(r *http.Request, dst any) error {
	defer r.Body.Close()
	// 只收 JSON：text/plain、表单这些能被跨站「简单请求」发出，
	// 挡住它们等于给 CSRF 多加一道锁（Cookie 也已经是 SameSite=Lax）。
	if ct := r.Header.Get("Content-Type"); ct != "" && !strings.HasPrefix(ct, "application/json") {
		return errNotJSON
	}
	dec := json.NewDecoder(http.MaxBytesReader(nil, r.Body, 1<<20))
	return dec.Decode(dst)
}

var errNotJSON = errors.New("content-type 必须是 application/json")

// decodeError 把 decode 的失败翻译成合适的状态码：
// 请求体超限是 413（不是「格式错误」），Content-Type 不对是 415。
func decodeError(w http.ResponseWriter, err error) {
	if _, tooLarge := err.(*http.MaxBytesError); tooLarge {
		writeError(w, http.StatusRequestEntityTooLarge, "请求体过大")
		return
	}
	if err == errNotJSON {
		writeError(w, http.StatusUnsupportedMediaType, "Content-Type 必须是 application/json")
		return
	}
	writeError(w, http.StatusBadRequest, "请求格式错误")
}

func writeJSON(w http.ResponseWriter, code int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(payload)
}

func writeError(w http.ResponseWriter, code int, msg string) {
	writeJSON(w, code, map[string]any{"error": msg})
}

// trustProxy 只有在明确配置了反向代理时才成立。
// 直接读 X-Forwarded-For 是最常见的漏洞：任何人都能编一个 IP，
// 于是按 IP 的限流形同虚设，审计日志里的来源也全是假的。
var trustProxy = os.Getenv("FG_TRUST_PROXY") == "1"

func clientIP(r *http.Request) string {
	if trustProxy {
		if v := r.Header.Get("X-Forwarded-For"); v != "" {
			return strings.TrimSpace(strings.Split(v, ",")[0])
		}
	}
	host := r.RemoteAddr
	if i := strings.LastIndex(host, ":"); i > 0 {
		host = host[:i]
	}
	return host
}
