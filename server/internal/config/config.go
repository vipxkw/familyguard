package config

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
)

// Version 服务端版本号，显示在控制台标题下方与 /healthz。
// 规则：修复问题加最后一位（1.0.x），新增功能加第二位（1.x.0），大版本发布才动第一位。
const Version = "1.2.1"

type MySQL struct {
	Host     string `json:"host"`
	Port     int    `json:"port"`
	User     string `json:"user"`
	Password string `json:"password"`
	Database string `json:"database"`
}

type Config struct {
	Installed   bool   `json:"installed"`
	InstalledAt int64  `json:"installedAt"`
	Driver      string `json:"driver"` // sqlite | mysql
	SQLitePath  string `json:"sqlitePath"`
	MySQL       MySQL  `json:"mysql"`
	Secret      string `json:"secret"`
	AdminUser   string `json:"adminUser"`
	SiteName    string `json:"siteName"`
	BaseURL     string `json:"baseUrl"`

	// 运行期数据目录（不落盘）：config.json、guard.db、uploads 都在这里
	DataDir string `json:"-"`
}

func Default() Config {
	return Config{
		Driver:     "sqlite",
		SQLitePath: "guard.db",
		MySQL:      MySQL{Host: "127.0.0.1", Port: 3306, User: "root", Database: "family_guard"},
		SiteName:   "家庭守护",
	}
}

func Load(path string) (Config, error) {
	cfg := Default()
	raw, err := os.ReadFile(path)
	if err != nil {
		if os.IsNotExist(err) {
			return cfg, nil
		}
		return cfg, err
	}
	if err := json.Unmarshal(raw, &cfg); err != nil {
		return Default(), fmt.Errorf("配置文件格式错误: %w", err)
	}
	// 老版本没有记录安装时间：用安装锁文件的修改时间兜底
	if cfg.Installed && cfg.InstalledAt == 0 {
		if info, err := os.Stat(path + ".lock"); err == nil {
			cfg.InstalledAt = info.ModTime().Unix()
		}
	}
	return cfg, nil
}

func (c *Config) Save(path string) error {
	if err := os.MkdirAll(filepath.Dir(absOrDot(path)), 0o755); err != nil {
		return err
	}
	raw, err := json.MarshalIndent(c, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(path, raw, 0o600)
}

func (c *Config) EnsureSecret() {
	if c.Secret == "" {
		buf := make([]byte, 32)
		if _, err := rand.Read(buf); err == nil {
			c.Secret = hex.EncodeToString(buf)
		}
	}
}

// DSN 生成 go-sql-driver/mysql 连接串；dbName 为空时连接实例本身（用于建库）。
func (m MySQL) DSN(dbName string) string {
	return fmt.Sprintf("%s:%s@tcp(%s:%d)/%s?charset=utf8mb4&parseTime=true&loc=Local&timeout=5s",
		m.User, m.Password, m.Host, m.Port, dbName)
}

func (c Config) DriverName() string {
	switch c.Driver {
	case "mysql":
		return "mysql"
	default:
		return "sqlite"
	}
}

func absOrDot(path string) string {
	if filepath.Dir(path) == "" {
		return "."
	}
	return path
}
