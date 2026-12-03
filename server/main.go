package main

import (
	"log"
	"net/http"
	"os"
	"path/filepath"
	"time"

	"familyguard/server/internal/api"
	"familyguard/server/internal/config"
	"familyguard/server/internal/store"
)

func env(key, def string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return def
}

func main() {
	addr := env("FG_ADDR", ":8080")
	dataDir := env("FG_DATA_DIR", ".")
	if err := os.MkdirAll(dataDir, 0o755); err != nil {
		log.Fatalf("创建数据目录失败: %v", err)
	}
	configPath := env("FG_CONFIG", filepath.Join(dataDir, "config.json"))
	templatesDir := env("FG_TEMPLATES", "web/templates")
	staticDir := env("FG_STATIC", "web/static")

	cfg, err := config.Load(configPath)
	if err != nil {
		log.Fatalf("读取配置失败: %v", err)
	}
	cfg.DataDir = dataDir
	cfg.EnsureSecret()

	if !cfg.Installed {
		if _, err := os.Stat(configPath + ".lock"); err == nil {
			log.Printf("检测到安装锁 %s.lock：系统已安装过，安装向导已锁定。若配置文件丢失，请恢复 config.json", configPath)
		}
	}

	var st *store.Store
	if cfg.Installed {
		st, err = store.Open(cfg)
		if err != nil {
			log.Printf("数据库连接失败（回到安装向导）: %v", err)
			cfg.Installed = false
			st = nil
		} else if err := st.EnsureSeedQuestions(store.SeedQuestionBank()); err != nil {
			log.Printf("初始化题库失败: %v", err)
		}
	}

	srv := api.New(st, cfg, configPath, dataDir, templatesDir, staticDir)
	httpServer := &http.Server{
		Addr:              addr,
		Handler:           srv.Handler(),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       15 * time.Second,
		WriteTimeout:      30 * time.Second,
	}

	if !cfg.Installed {
		log.Printf("尚未安装，请打开 http://localhost%s/setup 完成初始化", addr)
	} else {
		log.Printf("家庭守护已启动: http://localhost%s （数据库 %s）", addr, cfg.DriverName())
	}
	if err := httpServer.ListenAndServe(); err != nil && err != http.ErrServerClosed {
		log.Fatalf("服务启动失败: %v", err)
	}
}
