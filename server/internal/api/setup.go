package api

import (
	"log"
	"net/http"
	"os"
	"strconv"
	"strings"
	"time"

	"familyguard/server/internal/config"
	"familyguard/server/internal/store"
)

type setupData struct {
	Site      string
	Error     string
	Config    config.Config
	Installed bool
	Locked    bool
}

// installLockPath 与 config.json 同目录，安装成功后写入，用于彻底锁死安装入口。
func (s *Server) installLockPath() string { return s.ConfigPath + ".lock" }

func fileExists(path string) bool {
	info, err := os.Stat(path)
	return err == nil && !info.IsDir()
}

func (s *Server) pageSetup(w http.ResponseWriter, r *http.Request) {
	if s.Config.Installed {
		// 安装完成后，安装入口回到前台官网，而不是登录页
		http.Redirect(w, r, "/", http.StatusSeeOther)
		return
	}
	locked := fileExists(s.installLockPath())
	data := setupData{
		Site:      fallbackSite(s.Config.SiteName),
		Config:    s.Config,
		Installed: s.Config.Installed,
		Locked:    locked,
	}
	if locked {
		data.Error = "本系统已完成安装并锁定，不能重复安装。如确需重装，请手动删除 " + s.installLockPath() + " 与 config.json 后再试。"
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "setup.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

func (s *Server) actionSetup(w http.ResponseWriter, r *http.Request) {
	if s.Config.Installed || fileExists(s.installLockPath()) {
		http.Redirect(w, r, "/", http.StatusSeeOther)
		return
	}
	_ = r.ParseForm()

	cfg := config.Default()
	cfg.DataDir = s.DataDir
	cfg.Driver = orDefault(r.FormValue("driver"), "sqlite")
	cfg.SiteName = orDefault(r.FormValue("siteName"), "家庭守护")
	cfg.SQLitePath = orDefault(r.FormValue("sqlitePath"), "guard.db")
	cfg.MySQL = config.MySQL{
		Host:     orDefault(r.FormValue("mysqlHost"), "127.0.0.1"),
		Port:     atoiDefault(r.FormValue("mysqlPort"), 3306),
		User:     orDefault(r.FormValue("mysqlUser"), "root"),
		Password: r.FormValue("mysqlPassword"),
		Database: orDefault(r.FormValue("mysqlDatabase"), "family_guard"),
	}

	adminUser := strings.TrimSpace(r.FormValue("adminUser"))
	adminPass := r.FormValue("adminPassword")
	adminPass2 := r.FormValue("adminPassword2")

	fail := func(msg string) {
		data := setupData{Site: fallbackSite(cfg.SiteName), Error: msg, Config: cfg}
		w.WriteHeader(http.StatusBadRequest)
		_ = s.Templates.tpl.ExecuteTemplate(w, "setup.html", data)
	}

	if len(adminUser) < 3 {
		fail("管理员账号至少 3 个字符")
		return
	}
	if len(adminPass) < 6 {
		fail("管理员密码至少 6 位")
		return
	}
	if adminPass != adminPass2 {
		fail("两次输入的密码不一致")
		return
	}
	if cfg.Driver == "mysql" && cfg.MySQL.Database == "" {
		fail("请填写 MySQL 数据库名")
		return
	}

	st, err := store.Open(cfg)
	if err != nil {
		fail("数据库连接失败：" + err.Error())
		return
	}

	count, err := st.CountUsers()
	if err != nil {
		st.Close()
		fail("读取账号表失败：" + err.Error())
		return
	}
	if count > 0 {
		st.Close()
		fail("该数据库已经初始化过，请直接登录；如需重装请换一个数据库或清空数据")
		return
	}

	if err := st.CreateAdmin(adminUser, adminPass, "家长"); err != nil {
		st.Close()
		fail("创建管理员失败：" + err.Error())
		return
	}
	if err := st.EnsureSeedQuestions(store.SeedQuestionBank()); err != nil {
		log.Printf("初始化题库失败: %v", err)
	}
	uid, err := st.UserIDByUsername(adminUser)
	if err != nil {
		st.Close()
		fail("读取管理员账号失败：" + err.Error())
		return
	}

	cfg.Installed = true
	cfg.InstalledAt = time.Now().Unix()
	cfg.AdminUser = adminUser
	cfg.EnsureSecret()
	if err := cfg.Save(s.ConfigPath); err != nil {
		st.Close()
		fail("写入配置文件失败：" + err.Error())
		return
	}

	s.Store = st
	s.Config = cfg
	s.Templates = LoadTemplates(cfg.SiteName, s.TemplatesDir)
	s.Store.Audit(adminUser, "install", "", "driver="+cfg.Driver, clientIP(r))

	// 写入安装锁：即使 config.json 被删除，也不能再次进入安装流程
	if err := os.WriteFile(s.installLockPath(), []byte(time.Now().Format(time.RFC3339)+"\n"), 0o600); err != nil {
		log.Printf("写入安装锁失败: %v", err)
	}

	s.setSessionCookie(w, uid)
	http.Redirect(w, r, "/console", http.StatusSeeOther)
}

func fallbackSite(site string) string {
	if strings.TrimSpace(site) == "" {
		return "家庭守护"
	}
	return site
}

func atoiSafe(raw string, def int) int {
	v, err := strconv.Atoi(strings.TrimSpace(raw))
	if err != nil {
		return def
	}
	return v
}
