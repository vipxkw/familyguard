package api

import (
	"encoding/json"
	"fmt"
	"html/template"
	"net/http"
	"path"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"familyguard/server/internal/config"
	"familyguard/server/internal/model"
	"familyguard/server/internal/store"
)

const cookieName = "fg_session"

type Templates struct {
	tpl  *template.Template
	site string
}

func LoadTemplates(site, dir string) *Templates {
	if dir == "" {
		dir = "web/templates"
	}
	funcs := template.FuncMap{
		"datetime": func(ts int64) string { return time.Unix(ts, 0).Format("01-02 15:04") },
		"add":      func(a, b int) int { return a + b },
		"minutes":  humanMinutes,
		// clamp 保证写进 <input min/max> 的值一定落在合法区间。
		// 少了这一步，库里存的 -1 会让浏览器判为非法控件，而控件又在隐藏面板里，
		// 于是提交时只报 "An invalid form control ... is not focusable"，点保存毫无反应。
		"clamp": func(v, lo, hi int) int {
			if v < lo {
				return lo
			}
			if v > hi {
				return hi
			}
			return v
		},
		// hhmm 把库里的时间串规范成 <input type="time"> 能接受的形式，非法值退回默认值。
		"hhmm": func(v string, def ...string) string {
			fallback := ""
			if len(def) > 0 {
				fallback = def[0]
			}
			v = strings.TrimSpace(v)
			if _, err := time.Parse("15:04", v); err != nil {
				return fallback
			}
			return v
		},
		"pct": func(v, total int) int {
			if total <= 0 {
				return 0
			}
			p := v * 100 / total
			if p > 100 {
				p = 100
			}
			return p
		},
		"statusText": func(online bool) string {
			if online {
				return "在线"
			}
			return "离线"
		},
		"onlineCount": func(list []deviceView) int {
			n := 0
			for _, d := range list {
				if d.Online {
					n++
				}
			}
			return n
		},
		"totalMinutes": func(list []deviceView) int {
			n := 0
			for _, d := range list {
				n += d.TodayMinutes
			}
			return n
		},
		"overLimitCount": func(list []deviceView) int {
			n := 0
			for _, d := range list {
				if d.Limit > 0 && d.TodayMinutes >= d.Limit {
					n++
				}
			}
			return n
		},
		"statusClass": func(online bool) string {
			if online {
				return "bg-emerald-500"
			}
			return "bg-slate-400"
		},
		"weekdays": func(days []int) string {
			if len(days) == 0 {
				return "每天"
			}
			names := []string{"一", "二", "三", "四", "五", "六", "日"}
			parts := make([]string, 0, len(days))
			for _, d := range days {
				if d >= 1 && d <= 7 {
					parts = append(parts, "周"+names[d-1])
				}
			}
			if len(parts) == 0 {
				return "每天"
			}
			return strings.Join(parts, " ")
		},
		"gradeName": gradeName,
		"grades":    func() []int { return []int{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12} },
		"megabytes": func(size int64) string {
			if size <= 0 {
				return "-"
			}
			return fmt.Sprintf("%.1f MB", float64(size)/1048576)
		},
		"answerText": func(q model.BankQuestion) string {
			if q.AnswerIndex >= 0 && q.AnswerIndex < len(q.Options) {
				return q.Options[q.AnswerIndex]
			}
			return "-"
		},
	}
	tpl := template.Must(template.New("layout.html").Funcs(funcs).ParseGlob(filepath.Join(dir, "*.html")))
	return &Templates{tpl: tpl, site: fallbackSite(site)}
}

// totalUsageText：旧版受控端不上报总时间（为 0）时返回空串，模板据此不显示这一行。
func totalUsageText(m int) string {
	if m <= 0 {
		return ""
	}
	return humanMinutes(m)
}

func humanMinutes(m int) string {
	if m <= 0 {
		return "0 分钟"
	}
	h := m / 60
	r := m % 60
	if h == 0 {
		return fmt.Sprintf("%d 分钟", r)
	}
	if r == 0 {
		return fmt.Sprintf("%d 小时", h)
	}
	return fmt.Sprintf("%d 小时 %d 分", h, r)
}

type deviceView struct {
	model.Device
	TodayMinutes int
	Limit        int
}

type usageView struct {
	Package string
	Label   string
	Minutes int
	Percent int
}

type totalView struct {
	Date    string
	Minutes int
	Percent int
}

type eventView struct {
	Type    string
	Package string
	Message string
	At      int64
}

type pageData struct {
	Site     string
	Title    string
	User     string
	Error    string
	PairCode string
	PairBase string
	// AppStates 把「已安装应用」当前生效的规则翻译成人话（禁用 / 封禁 / 限 N 分 / 不限），
	// 让页面上的状态和 App 端显示的一致，而不是只有一排看不出结果的动作按钮。
	AppStates     map[string]string
	Devices       []deviceView
	Device        model.Device
	Policy        model.Policy
	Usage         []usageView
	Totals        []totalView
	Events        []eventView
	QuestionsJSON string
	Today         string
	// 当天总使用时间文本（与计入额度的用量分开）
	TotalUsage  string
	PinSet      bool
	Audit       []store.AuditEntry
	AuditPage   int
	AuditPages  int
	AuditTotal  int
	AuditLinks  []pageLink
	Installed   bool
	LoggedIn    bool
	InstalledAt int64
	Version     string
	Apps        []model.InstalledApp
	GradeLabel  string
	BankCount   int
	Locked      bool

	// 设备详情页的标签与分页状态
	Tab          string
	AppType      string
	AppPage      int
	AppPages     int
	AppTotal     int
	UserAppCount int
	SysAppCount  int
	AppLinks     []pageLink
	LogPage      int
	LogPages     int
	LogTotal     int
	LogLinks     []pageLink
}

/* ---------------- 官网落地页 ---------------- */

const auditPageSize = 10

// pageHome：登录状态下也能打开的官网落地页。
// 根路径 "/" 登录后会跳控制台，所以导航栏的「官网」指向 "/home"。
func (s *Server) pageHome(w http.ResponseWriter, r *http.Request) {
	s.pageLanding(w, r)
}

func (s *Server) pageLanding(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path != "/" && r.URL.Path != "/home" {
		http.NotFound(w, r)
		return
	}
	// 只有根路径在登录后跳控制台；/home 永远显示落地页
	if r.URL.Path == "/" {
		if _, loggedIn := s.currentUser(r); loggedIn {
			http.Redirect(w, r, "/console", http.StatusSeeOther)
			return
		}
	}
	if !s.ready() {
		// 首次安装自动跳到安装向导
		http.Redirect(w, r, "/setup", http.StatusSeeOther)
		return
	}
	data := pageData{
		Site:      fallbackSite(s.Config.SiteName),
		Title:     "孩子手机时间管理 · 家庭守护",
		Installed: s.Config.Installed,
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "landing.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

/* ---------------- 登录 ---------------- */

func (s *Server) pageLogin(w http.ResponseWriter, r *http.Request) {
	if _, ok := s.currentUser(r); ok {
		http.Redirect(w, r, "/console", http.StatusSeeOther)
		return
	}
	if !s.ready() {
		http.Redirect(w, r, "/setup", http.StatusSeeOther)
		return
	}
	data := pageData{
		Site:  fallbackSite(s.Config.SiteName),
		Title: "登录",
		Error: r.URL.Query().Get("error"),
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "login.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

func (s *Server) actionLogin(w http.ResponseWriter, r *http.Request) {
	if !s.ready() {
		http.Redirect(w, r, "/setup", http.StatusSeeOther)
		return
	}
	_ = r.ParseForm()
	username := strings.TrimSpace(r.FormValue("username"))
	ip, now := clientIP(r), time.Now().Unix()
	if s.loginLimiter.blocked(ip, now) {
		http.Redirect(w, r, "/login?error="+template.URLQueryEscaper("尝试次数过多，请十分钟后再试"), http.StatusSeeOther)
		return
	}
	uid, _, err := s.Store.Authenticate(username, r.FormValue("password"))
	if err != nil {
		s.loginLimiter.fail(ip, now)
		s.Store.Audit(username, "login_failed", "", "网页密码错误", clientIP(r))
		http.Redirect(w, r, "/login?error="+template.URLQueryEscaper("账号或密码不正确"), http.StatusSeeOther)
		return
	}
	s.loginLimiter.reset(ip)
	s.setSessionCookie(w, uid)
	s.Store.Audit(username, "login", "", "网页登录", clientIP(r))
	http.Redirect(w, r, "/console", http.StatusSeeOther)
}

func (s *Server) setSessionCookie(w http.ResponseWriter, uid int64) {
	token := store.SignToken(s.Config.Secret, uid, 30*24*time.Hour)
	http.SetCookie(w, &http.Cookie{
		Name:     cookieName,
		Value:    token,
		Path:     "/",
		HttpOnly: true,
		MaxAge:   30 * 24 * 3600,
		// Lax 挡住跨站 POST（CSRF 的主要入口），站内跳转不受影响
		SameSite: http.SameSiteLaxMode,
	})
}

func (s *Server) pageLogout(w http.ResponseWriter, r *http.Request) {
	http.SetCookie(w, &http.Cookie{Name: cookieName, Value: "", Path: "/", MaxAge: -1, HttpOnly: true})
	http.Redirect(w, r, "/login", http.StatusSeeOther)
}

func (s *Server) currentUser(r *http.Request) (int64, bool) {
	c, err := r.Cookie(cookieName)
	if err != nil {
		return 0, false
	}
	return store.ParseToken(s.Config.Secret, c.Value)
}

func (s *Server) withBrowserUser(next func(http.ResponseWriter, *http.Request, int64)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.ready() {
			http.Redirect(w, r, "/setup", http.StatusSeeOther)
			return
		}
		uid, ok := s.currentUser(r)
		if !ok {
			http.Redirect(w, r, "/login", http.StatusSeeOther)
			return
		}
		next(w, r, uid)
	}
}

/* ---------------- 控制台 ---------------- */

// deviceViews 组装设备列表所需的运行时状态（在线、电量、今日用量）。
func (s *Server) deviceViews(uid int64) []deviceView {
	devices, _ := s.Store.ListDevices(uid)
	today := time.Now().Format("2006-01-02")
	var views []deviceView
	for _, d := range devices {
		p, _ := s.Store.Policy(d.ID)
		items, _ := s.Store.Usage(d.ID, today)
		total := 0
		for _, it := range items {
			total += it.Minutes
		}
		views = append(views, deviceView{Device: d, TodayMinutes: total, Limit: p.DailyLimitMinutes})
	}
	return views
}

// handleConsoleStatus 给控制台设备页做无感刷新：页面每 10 秒拉一次，只更新在线状态、电量、最近在线和今日用量。
func (s *Server) handleConsoleStatus(w http.ResponseWriter, r *http.Request, uid int64) {
	type item struct {
		ID           string `json:"id"`
		Online       bool   `json:"online"`
		Battery      int    `json:"battery"`
		LastSeen     int64  `json:"lastSeen"`
		TodayMinutes int    `json:"todayMinutes"`
		Limit        int    `json:"limit"`
	}
	out := make([]item, 0)
	for _, v := range s.deviceViews(uid) {
		out = append(out, item{ID: v.ID, Online: v.Online, Battery: v.Battery, LastSeen: v.LastSeen,
			TodayMinutes: v.TodayMinutes, Limit: v.Limit})
	}
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(out)
}

func (s *Server) pageConsole(w http.ResponseWriter, r *http.Request, uid int64) {
	name, _ := s.Store.User(uid)
	views := s.deviceViews(uid)
	code, _ := s.Store.PairCode(uid)
	data := pageData{
		Site:        fallbackSite(s.Config.SiteName),
		Title:       "设备",
		User:        name,
		Devices:     views,
		PairCode:    code,
		PairBase:    s.baseURL(r),
		Installed:   true,
		LoggedIn:    true,
		InstalledAt: s.Config.InstalledAt,
		Version:     config.Version,
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "index.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

func (s *Server) pageAudit(w http.ResponseWriter, r *http.Request, uid int64) {
	name, _ := s.Store.User(uid)
	page := atoiDefault(r.URL.Query().Get("page"), 1)
	total, _ := s.Store.AuditLogsCount()
	pages := pageCount(total, auditPageSize)
	page = clampPage(page, pages)
	entries, _ := s.Store.AuditLogsPage(auditPageSize, (page-1)*auditPageSize)
	data := pageData{
		Site:      fallbackSite(s.Config.SiteName),
		Title:     "操作日志",
		User:      name,
		Audit:     entries,
		AuditPage: page, AuditPages: pages, AuditTotal: total,
		AuditLinks: pageLinks(page, pages, func(n int) string { return fmt.Sprintf("/audit?page=%d", n) }),
		LoggedIn:   true,
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "audit.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

func (s *Server) pageDevice(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		http.NotFound(w, r)
		return
	}
	name, _ := s.Store.User(uid)
	policy, _ := s.Store.Policy(dev.ID)
	today := time.Now().Format("2006-01-02")
	items, _ := s.Store.Usage(dev.ID, today)

	maxMinutes := policy.DailyLimitMinutes
	for _, it := range items {
		if it.Minutes > maxMinutes {
			maxMinutes = it.Minutes
		}
	}
	if maxMinutes <= 0 {
		maxMinutes = 60
	}
	var usage []usageView
	for _, it := range items {
		usage = append(usage, usageView{
			Package: it.Package,
			Label:   it.Label,
			Minutes: it.Minutes,
			Percent: it.Minutes * 100 / maxMinutes,
		})
	}

	totals, _ := s.Store.DailyTotals(dev.ID, 7)
	maxTotal := 1
	for _, t := range totals {
		if t.Minutes > maxTotal {
			maxTotal = t.Minutes
		}
	}
	var totalViews []totalView
	for i := len(totals) - 1; i >= 0; i-- {
		totalViews = append(totalViews, totalView{
			Date:    totals[i].Date,
			Minutes: totals[i].Minutes,
			Percent: totals[i].Minutes * 100 / maxTotal,
		})
	}

	// ---- 标签页与分页：应用清单按系统/非系统分开，默认只显示非系统应用 ----
	query := r.URL.Query()
	tab := query.Get("tab")
	switch tab {
	case "apps", "rules", "apprules", "schedules", "usage", "logs":
	default:
		tab = "apps"
	}
	appType := query.Get("appType")
	if appType != "system" {
		appType = "user"
	}
	systemOnly := appType == "system"
	var sysFilter *bool
	if systemOnly {
		v := true
		sysFilter = &v
	} else {
		v := false
		sysFilter = &v
	}

	appPage := atoiDefault(query.Get("appPage"), 1)
	appTotal, _ := s.Store.AppsCount(dev.ID, sysFilter)
	appPages := pageCount(appTotal, deviceAppPageSize)
	appPage = clampPage(appPage, appPages)
	apps, _ := s.Store.AppsPage(dev.ID, sysFilter, deviceAppPageSize, (appPage-1)*deviceAppPageSize)
	userAppTotal, _ := s.Store.AppsCount(dev.ID, boolPtr(false))
	sysAppTotal, _ := s.Store.AppsCount(dev.ID, boolPtr(true))

	deviceBase := "/devices/" + dev.ID
	appHref := func(n int) string {
		return fmt.Sprintf("%s?tab=apps&appType=%s&appPage=%d#tab-apps", deviceBase, appType, n)
	}
	appLinks := pageLinks(appPage, appPages, appHref)

	logPage := atoiDefault(query.Get("logPage"), 1)
	logTotal, _ := s.Store.EventsCount(dev.ID)
	logPages := pageCount(logTotal, deviceLogPageSize)
	logPage = clampPage(logPage, logPages)
	var evsPaged []eventView
	if pageEvents, err := s.Store.EventsPage(dev.ID, deviceLogPageSize, (logPage-1)*deviceLogPageSize); err == nil {
		for _, e := range pageEvents {
			evsPaged = append(evsPaged, eventView{Type: e.Type, Package: e.Package, Message: e.Message, At: e.At})
		}
	}
	logHref := func(n int) string {
		return fmt.Sprintf("%s?tab=logs&logPage=%d#tab-logs", deviceBase, n)
	}
	logLinks := pageLinks(logPage, logPages, logHref)

	gradeLabel := gradeName(dev.Grade)
	bankCount := 0
	if dev.Grade >= 1 && dev.Grade <= 12 {
		// 只要题量，不要拉全表——题库上万条时这里原本会把整年级的题都读进内存
		if n, err := s.Store.QuestionsCount(dev.Grade, ""); err == nil {
			bankCount = n
		}
	}
	data := pageData{
		Site:          fallbackSite(s.Config.SiteName),
		Title:         dev.Name,
		User:          name,
		Device:        dev,
		Policy:        policy,
		TotalUsage:    totalUsageText(dev.TotalMinutes),
		Usage:         usage,
		Totals:        totalViews,
		Events:        evsPaged,
		QuestionsJSON: "",
		Today:         today,
		PinSet:        policy.AppPasswordHash != "" || policy.AppPassword != "",
		LoggedIn:      true,
		Apps:          apps,
		AppStates:     appStates(policy),
		GradeLabel:    gradeLabel,
		BankCount:     bankCount,
		Tab:           tab,
		AppType:       appType,
		AppPage:       appPage,
		AppPages:      appPages,
		AppTotal:      appTotal,
		UserAppCount:  userAppTotal,
		SysAppCount:   sysAppTotal,
		AppLinks:      appLinks,
		LogPage:       logPage,
		LogPages:      logPages,
		LogTotal:      logTotal,
		LogLinks:      logLinks,
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "device.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

// appStates 把策略翻译成每个应用的当前状态，供列表直接展示。
// 顺序和判定优先级一致：封禁 > 禁用 > 限时 > 不限。
func appStates(p model.Policy) map[string]string {
	out := make(map[string]string, len(p.Rules)+len(p.BlockedPackages))
	for _, pkg := range p.BlockedPackages {
		out[pkg] = "封禁"
	}
	for _, r := range p.Rules {
		if r.Locked {
			out[r.Package] = "禁用"
		} else if r.DailyLimitMinutes > 0 {
			out[r.Package] = "限 " + strconv.Itoa(r.DailyLimitMinutes) + " 分"
		}
	}
	return out
}

/* ---------------- 表单动作 ---------------- */
func (s *Server) actionSavePolicy(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		http.NotFound(w, r)
		return
	}
	_ = r.ParseForm()
	old, _ := s.Store.Policy(dev.ID)

	p := old
	p.DailyLimitMinutes = clampInt(atoiDefault(r.FormValue("dailyLimit"), old.DailyLimitMinutes), 0, 1440)
	// 宵禁改成开关式：关掉就存空字符串，孩子端据此判定「没有宵禁」，
	// 不能沿用旧值，否则家长关掉开关其实没生效。
	if r.FormValue("bedtimeEnabled") == "on" {
		p.BedtimeStart = normalizeTime(r.FormValue("bedtimeStart"), "21:30")
		p.BedtimeEnd = normalizeTime(r.FormValue("bedtimeEnd"), "07:00")
	} else {
		p.BedtimeStart = ""
		p.BedtimeEnd = ""
	}
	p.RequirePassword = r.FormValue("requirePassword") == "on"
	p.QuizEnabled = r.FormValue("quizEnabled") == "on"
	p.GuardSystem = r.FormValue("guardSystem") == "on"
	// 最少 1 分钟：存 0 会让页面上的 <input min="1"> 变成非法值
	p.QuizPassMinutes = clampInt(atoiDefault(r.FormValue("quizPassMinutes"), old.QuizPassMinutes), 1, 120)
	p.Version = old.Version + 1

	// 密码只存哈希：sha256(salt|pin)，孩子端本地校验，服务端不再保存明文。
	if newPin := strings.TrimSpace(r.FormValue("newPin")); newPin != "" {
		if len(newPin) < 4 || len(newPin) > 6 {
			http.Error(w, "密码需为 4-6 位", http.StatusBadRequest)
			return
		}
		p.AppPasswordSalt = model.RandomSalt()
		p.AppPasswordHash = model.HashPin(p.AppPasswordSalt, newPin)
		p.AppPassword = ""
	} else if p.AppPasswordHash == "" && p.AppPassword != "" {
		p.AppPasswordSalt = model.RandomSalt()
		p.AppPasswordHash = model.HashPin(p.AppPasswordSalt, p.AppPassword)
		p.AppPassword = ""
	}

	var blocked []string
	for _, line := range strings.Split(r.FormValue("blocked"), "\n") {
		line = strings.TrimSpace(line)
		if line != "" {
			blocked = append(blocked, line)
		}
	}
	p.BlockedPackages = blocked

	locked := map[string]bool{}
	for _, v := range r.Form["rule_locked"] {
		locked[v] = true
	}
	pkgs := r.Form["rule_pkg"]
	labels := r.Form["rule_label"]
	limits := r.Form["rule_minutes"]
	var rules []model.AppRule
	seen := make(map[string]bool, len(pkgs))
	for i, pkg := range pkgs {
		pkg = strings.TrimSpace(pkg)
		if pkg == "" || seen[pkg] || len(rules) >= 200 {
			continue
		}
		seen[pkg] = true
		rule := model.AppRule{Package: pkg, Locked: locked[pkg]}
		if i < len(labels) {
			rule.Label = strings.TrimSpace(labels[i])
		}
		if i < len(limits) {
			// 空值 = 不限时；负数是历史数据（「禁用」当初存的是 -1），统一归零，
			// 免得再写回 <input min="0"> 里变成非法值。
			rule.DailyLimitMinutes = clampInt(atoiDefault(limits[i], 0), 0, 1440)
		}
		rules = append(rules, rule)
	}
	p.Rules = rules

	// 多时段白名单：按星期 + 时间段，只允许列表内的应用。
	p.Schedules = parseSchedules(r)

	if raw := strings.TrimSpace(r.FormValue("questions_json")); raw != "" {
		var qs []model.QuizQuestion
		if err := json.Unmarshal([]byte(raw), &qs); err == nil && len(qs) > 0 {
			p.Questions = qs
		}
	}

	if err := s.Store.SavePolicy(dev.ID, p); err != nil {
		http.Error(w, "保存失败", 500)
		return
	}
	s.Store.AddEvent(dev.ID, "policy", "", "网页端更新了管控策略")
	s.Store.Audit("parent", "policy_update", dev.Name, "网页保存策略", clientIP(r))
	s.Hub.Publish(dev.ID, map[string]any{"type": "sync"})
	http.Redirect(w, r, path.Join("/devices", dev.ID), http.StatusSeeOther)
}

func parseSchedules(r *http.Request) []model.ScheduleWindow {
	labels := r.Form["schedule_label"]
	starts := r.Form["schedule_start"]
	ends := r.Form["schedule_end"]
	daysRaw := r.Form["schedule_days"]
	allowedRaw := r.Form["schedule_allowed"]
	var out []model.ScheduleWindow
	for i := range starts {
		start := normalizeTime(starts[i], "")
		end := ""
		if i < len(ends) {
			end = normalizeTime(ends[i], "")
		}
		if start == "" || end == "" {
			continue
		}
		window := model.ScheduleWindow{Start: start, End: end}
		if i < len(labels) {
			window.Label = strings.TrimSpace(labels[i])
		}
		if i < len(daysRaw) {
			for _, part := range strings.Split(daysRaw[i], ",") {
				if d, err := strconv.Atoi(strings.TrimSpace(part)); err == nil && d >= 1 && d <= 7 {
					dup := false
					for _, exist := range window.Days {
						if exist == d {
							dup = true
							break
						}
					}
					if !dup {
						window.Days = append(window.Days, d)
					}
				}
			}
		}
		if len(window.Days) == 0 {
			window.Days = []int{1, 2, 3, 4, 5, 6, 7}
		}
		if i < len(allowedRaw) {
			for _, pkg := range strings.Split(allowedRaw[i], ",") {
				pkg = strings.TrimSpace(pkg)
				if pkg != "" && len(window.AllowedPackages) < 200 {
					window.AllowedPackages = append(window.AllowedPackages, pkg)
				}
			}
		}
		if window.AllowedPackages == nil {
			window.AllowedPackages = []string{}
		}
		out = append(out, window)
	}
	return out
}

func (s *Server) actionCommand(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		http.NotFound(w, r)
		return
	}
	_ = r.ParseForm()
	typ := r.FormValue("type")
	switch typ {
	case "lock", "unlock", "sync":
		_ = s.pushCommand(dev, typ, clientIP(r))
	}
	http.Redirect(w, r, path.Join("/devices", dev.ID), http.StatusSeeOther)
}

func atoiDefault(raw string, def int) int {
	v, err := strconv.Atoi(strings.TrimSpace(raw))
	if err != nil {
		return def
	}
	return v
}

// clampInt 把数值夹到合法区间，避免把非法值写进带 min/max 的表单控件。
func clampInt(v, lo, hi int) int {
	if v < lo {
		return lo
	}
	if v > hi {
		return hi
	}
	return v
}

// normalizeTime 把 “9:5” / “9:05” 这类写法统一成 “09:05”，非法值返回默认值。
// <input type="time"> 只认 HH:MM，写进去一个别的格式，整个表单就废了。
func normalizeTime(raw, def string) string {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return def
	}
	parts := strings.Split(raw, ":")
	if len(parts) != 2 {
		return def
	}
	h, err1 := strconv.Atoi(parts[0])
	m, err2 := strconv.Atoi(parts[1])
	if err1 != nil || err2 != nil || h < 0 || h > 23 || m < 0 || m > 59 {
		return def
	}
	return fmt.Sprintf("%02d:%02d", h, m)
}

func orDefault(raw, def string) string {
	if strings.TrimSpace(raw) == "" {
		return def
	}
	return strings.TrimSpace(raw)
}
