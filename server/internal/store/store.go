package store

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"database/sql"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"math/big"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	_ "github.com/go-sql-driver/mysql"
	"golang.org/x/crypto/bcrypt"
	_ "modernc.org/sqlite"

	"familyguard/server/internal/config"
	"familyguard/server/internal/model"
)

var ErrNotFound = errors.New("not found")

type Store struct {
	db     *sql.DB
	driver string
}

// Open 按配置连接 SQLite 或 MySQL，并自动建表。
func Open(cfg config.Config) (*Store, error) {
	if cfg.DriverName() == "mysql" {
		if err := ensureMySQLDatabase(cfg.MySQL); err != nil {
			return nil, err
		}
		db, err := sql.Open("mysql", cfg.MySQL.DSN(cfg.MySQL.Database))
		if err != nil {
			return nil, err
		}
		db.SetMaxOpenConns(10)
		db.SetMaxIdleConns(5)
		db.SetConnMaxLifetime(time.Hour)
		if err := db.Ping(); err != nil {
			db.Close()
			return nil, fmt.Errorf("连接 MySQL 失败: %w", err)
		}
		s := &Store{db: db, driver: "mysql"}
		if err := s.migrate(); err != nil {
			return nil, err
		}
		return s, nil
	}

	sqlitePath := cfg.SQLitePath
	if !filepath.IsAbs(sqlitePath) {
		dataDir := cfg.DataDir
		if dataDir == "" {
			dataDir = "."
		}
		if err := os.MkdirAll(dataDir, 0o755); err != nil {
			return nil, err
		}
		sqlitePath = filepath.Join(dataDir, sqlitePath)
	}
	dsn := fmt.Sprintf("file:%s?_pragma=busy_timeout(5000)&_pragma=journal_mode(WAL)&_pragma=foreign_keys(1)", sqlitePath)
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(1)
	if err := db.Ping(); err != nil {
		db.Close()
		return nil, fmt.Errorf("打开 SQLite 失败: %w", err)
	}
	s := &Store{db: db, driver: "sqlite"}
	if err := s.migrate(); err != nil {
		return nil, err
	}
	return s, nil
}

// ensureMySQLDatabase 先连实例（不指定库），不存在时创建，避免用户手动建库。
func ensureMySQLDatabase(m config.MySQL) error {
	db, err := sql.Open("mysql", m.DSN(""))
	if err != nil {
		return err
	}
	defer db.Close()
	if err := db.Ping(); err != nil {
		return fmt.Errorf("无法连接 MySQL: %w", err)
	}
	_, err = db.Exec("CREATE DATABASE IF NOT EXISTS `" + m.Database + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci")
	if err != nil {
		return fmt.Errorf("创建数据库失败（请检查账号权限）: %w", err)
	}
	return nil
}

func (s *Store) Close() error { return s.db.Close() }

func (s *Store) Driver() string { return s.driver }

func (s *Store) autoincrement() string {
	if s.driver == "mysql" {
		return "BIGINT PRIMARY KEY AUTO_INCREMENT"
	}
	return "INTEGER PRIMARY KEY AUTOINCREMENT"
}

func (s *Store) migrate() error {
	schema := []string{
		`CREATE TABLE IF NOT EXISTS users(
			id ` + s.autoincrement() + `,
			username VARCHAR(64) NOT NULL UNIQUE,
			pass_hash VARCHAR(255) NOT NULL,
			display_name VARCHAR(64) NOT NULL,
			pair_code VARCHAR(16) NOT NULL UNIQUE,
			created_at BIGINT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS devices(
			id VARCHAR(32) PRIMARY KEY,
			user_id BIGINT NOT NULL,
			name VARCHAR(128) NOT NULL,
			model VARCHAR(128) NOT NULL,
			sdk INT NOT NULL,
			token VARCHAR(128) NOT NULL UNIQUE,
			last_seen BIGINT NOT NULL,
			battery INT NOT NULL,
			created_at BIGINT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS policies(
			device_id VARCHAR(32) PRIMARY KEY,
			body TEXT NOT NULL,
			updated_at BIGINT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS usage_logs(
			device_id VARCHAR(32) NOT NULL,
			date VARCHAR(16) NOT NULL,
			pkg VARCHAR(255) NOT NULL,
			label VARCHAR(255) NOT NULL,
			minutes INT NOT NULL,
			PRIMARY KEY(device_id, date, pkg))`,
		`CREATE TABLE IF NOT EXISTS events(
			id ` + s.autoincrement() + `,
			device_id VARCHAR(32) NOT NULL,
			type VARCHAR(32) NOT NULL,
			pkg VARCHAR(255) NOT NULL,
			message TEXT NOT NULL,
			at BIGINT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS commands(
			id ` + s.autoincrement() + `,
			device_id VARCHAR(32) NOT NULL,
			command_type VARCHAR(32) NOT NULL,
			payload TEXT NOT NULL,
			created_at BIGINT NOT NULL,
			acked_at BIGINT NOT NULL DEFAULT 0)`,
		`CREATE TABLE IF NOT EXISTS audit_logs(
			id ` + s.autoincrement() + `,
			actor VARCHAR(64) NOT NULL,
			action VARCHAR(64) NOT NULL,
			target VARCHAR(128) NOT NULL,
			detail TEXT NOT NULL,
			ip VARCHAR(64) NOT NULL,
			at BIGINT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS device_apps(
			device_id VARCHAR(32) NOT NULL,
			pkg VARCHAR(255) NOT NULL,
			label VARCHAR(255) NOT NULL,
			is_system INT NOT NULL DEFAULT 0,
			version VARCHAR(64) NOT NULL DEFAULT '',
			installed_at BIGINT NOT NULL DEFAULT 0,
			updated_at BIGINT NOT NULL,
			PRIMARY KEY(device_id, pkg))`,
		`CREATE TABLE IF NOT EXISTS questions(
			id ` + s.autoincrement() + `,
			grade INT NOT NULL,
			subject VARCHAR(16) NOT NULL,
			title TEXT NOT NULL,
			options TEXT NOT NULL,
			answer_index INT NOT NULL,
			enabled INT NOT NULL DEFAULT 1,
			created_at BIGINT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS app_versions(
			id ` + s.autoincrement() + `,
			channel VARCHAR(16) NOT NULL,
			version_code INT NOT NULL,
			version_name VARCHAR(32) NOT NULL,
			url VARCHAR(500) NOT NULL,
			size BIGINT NOT NULL DEFAULT 0,
			changelog TEXT NOT NULL,
			force INT NOT NULL DEFAULT 0,
			enabled INT NOT NULL DEFAULT 1,
			created_at BIGINT NOT NULL)`,
	}
	for _, q := range schema {
		if _, err := s.db.Exec(q); err != nil {
			return err
		}
	}
	// 旧版本升级：为 devices 补齐孩子资料字段
	for _, col := range []struct{ name, ddl string }{
		{"child_name", "VARCHAR(64) NOT NULL DEFAULT ''"},
		{"age", "INT NOT NULL DEFAULT 0"},
		{"grade", "INT NOT NULL DEFAULT 0"},
		{"onboarded", "INT NOT NULL DEFAULT 0"},
		{"app_installed_at", "BIGINT NOT NULL DEFAULT 0"},
		// 安装标识：重装/解绑再绑时用同一台设备，避免控制端出现重复设备
		{"install_id", "VARCHAR(64) NOT NULL DEFAULT ''"},
		// 当天总使用时间（分钟）：受控端上报，和计入额度的用量分开显示
		{"total_minutes", "INT NOT NULL DEFAULT 0"},
	} {
		if err := s.ensureColumn("devices", col.name, col.ddl); err != nil {
			return err
		}
	}
	if err := s.ensureColumn("questions", "edition", "VARCHAR(32) NOT NULL DEFAULT ''"); err != nil {
		return err
	}
	if err := s.ensureColumn("device_apps", "installed_at", "BIGINT NOT NULL DEFAULT 0"); err != nil {
		return err
	}
	// 题库准备扩到数万条，分页查询 / 按年级抽题 / 列表排序都要走索引，否则会全表扫描。
	for _, idx := range []struct{ table, name, cols string }{
		{"questions", "idx_questions_grade_id", "grade, id"},
		{"questions", "idx_questions_subject", "subject"},
		{"questions", "idx_questions_enabled_grade", "enabled, grade"},
		{"events", "idx_events_device_at", "device_id, at"},
		{"events", "idx_events_device_id", "device_id, id"},
		{"audit_logs", "idx_audit_at", "at"},
	} {
		if err := s.ensureIndex(idx.table, idx.name, idx.cols); err != nil {
			return err
		}
	}
	return nil
}

// ensureIndex 幂等建索引：SQLite 用 IF NOT EXISTS，MySQL 先查 information_schema。
func (s *Store) ensureIndex(table, name, columns string) error {
	if s.driver == "mysql" {
		var cnt int
		err := s.db.QueryRow(`SELECT COUNT(1) FROM information_schema.statistics
			WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?`, table, name).Scan(&cnt)
		if err != nil {
			return err
		}
		if cnt > 0 {
			return nil
		}
		_, err = s.db.Exec(`CREATE INDEX ` + name + ` ON ` + table + `(` + columns + `)`)
		return err
	}
	_, err := s.db.Exec(`CREATE INDEX IF NOT EXISTS ` + name + ` ON ` + table + `(` + columns + `)`)
	return err
}

// ensureColumn 在 SQLite / MySQL 下都能安全补列。
func (s *Store) ensureColumn(table, column, ddl string) error {
	var exists bool
	if s.driver == "mysql" {
		var count int
		err := s.db.QueryRow(`SELECT COUNT(1) FROM information_schema.columns
			WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?`, table, column).Scan(&count)
		if err != nil {
			return err
		}
		exists = count > 0
	} else {
		rows, err := s.db.Query("PRAGMA table_info(" + table + ")")
		if err != nil {
			return err
		}
		for rows.Next() {
			var cid, notNull, pk int
			var name, ctype string
			var dflt sql.NullString
			if err := rows.Scan(&cid, &name, &ctype, &notNull, &dflt, &pk); err != nil {
				rows.Close()
				return err
			}
			if name == column {
				exists = true
			}
		}
		rows.Close()
	}
	if exists {
		return nil
	}
	_, err := s.db.Exec("ALTER TABLE " + table + " ADD COLUMN " + column + " " + ddl)
	return err
}

/* ---------------- 用户 ---------------- */

// legacyHash 兼容早期版本的迭代 SHA256，登录成功后自动升级为 bcrypt。
func legacyHash(password, salt string) string {
	sum := sha256.Sum256([]byte(salt + ":" + password))
	for i := 0; i < 60000; i++ {
		sum = sha256.Sum256(sum[:])
	}
	return hex.EncodeToString(sum[:])
}

func hashPassword(password string) (string, error) {
	raw, err := bcrypt.GenerateFromPassword([]byte(password), bcrypt.DefaultCost)
	if err != nil {
		return "", err
	}
	return string(raw), nil
}

func verifyPassword(stored, password, username string) bool {
	if strings.HasPrefix(stored, "$2") {
		return bcrypt.CompareHashAndPassword([]byte(stored), []byte(password)) == nil
	}
	got := legacyHash(password, username)
	return subtle.ConstantTimeCompare([]byte(got), []byte(stored)) == 1
}

func randomHex(n int) string {
	buf := make([]byte, n)
	if _, err := rand.Read(buf); err != nil {
		return strconv.FormatInt(time.Now().UnixNano(), 16)
	}
	return hex.EncodeToString(buf)
}

func (s *Store) CountUsers() (int, error) {
	var count int
	err := s.db.QueryRow(`SELECT COUNT(1) FROM users`).Scan(&count)
	return count, err
}

func (s *Store) CreateAdmin(username, password, displayName string) error {
	hash, err := hashPassword(password)
	if err != nil {
		return err
	}
	_, err = s.db.Exec(`INSERT INTO users(username, pass_hash, display_name, pair_code, created_at)
		VALUES(?,?,?,?,?)`,
		username, hash, displayName, fmt.Sprintf("%06d", time.Now().UnixNano()%1000000), time.Now().Unix())
	return err
}

// EnsureAdmin 用于命令行初始化或老版本升级，已有账号时不做任何事。
func (s *Store) EnsureAdmin(username, password, displayName string) error {
	count, err := s.CountUsers()
	if err != nil {
		return err
	}
	if count > 0 {
		return nil
	}
	return s.CreateAdmin(username, password, displayName)
}

func (s *Store) Authenticate(username, password string) (int64, string, error) {
	var id int64
	var hash, name string
	err := s.db.QueryRow(`SELECT id, pass_hash, display_name FROM users WHERE username = ?`, username).Scan(&id, &hash, &name)
	if err != nil {
		return 0, "", ErrNotFound
	}
	if !verifyPassword(hash, password, username) {
		return 0, "", ErrNotFound
	}
	if !strings.HasPrefix(hash, "$2") {
		if upgraded, err := hashPassword(password); err == nil {
			s.db.Exec(`UPDATE users SET pass_hash = ? WHERE id = ?`, upgraded, id)
		}
	}
	return id, name, nil
}

func (s *Store) User(id int64) (string, error) {
	var name string
	if err := s.db.QueryRow(`SELECT display_name FROM users WHERE id = ?`, id).Scan(&name); err != nil {
		return "", ErrNotFound
	}
	return name, nil
}

func (s *Store) UserIDByUsername(username string) (int64, error) {
	var id int64
	if err := s.db.QueryRow(`SELECT id FROM users WHERE username = ?`, username).Scan(&id); err != nil {
		return 0, ErrNotFound
	}
	return id, nil
}

// PairCode 返回（必要时生成）该账号的 6 位配对码。
func (s *Store) PairCode(userID int64) (string, error) {
	var code string
	if err := s.db.QueryRow(`SELECT pair_code FROM users WHERE id = ?`, userID).Scan(&code); err != nil {
		return "", ErrNotFound
	}
	if code == "000000" || code == "" {
		return s.RotatePairCode(userID)
	}
	return code, nil
}

// RotatePairCode 换发新的配对码：配对成功后调用，防止一条泄露的旧码被反复使用。
// 用 crypto/rand 而不是时间戳取模——后者是可预测的。
func (s *Store) RotatePairCode(userID int64) (string, error) {
	for i := 0; i < 5; i++ {
		code, err := randomPairCode()
		if err != nil {
			return "", err
		}
		// pair_code 有唯一约束，撞码时重试即可
		if _, err := s.db.Exec(`UPDATE users SET pair_code = ? WHERE id = ?`, code, userID); err == nil {
			return code, nil
		}
	}
	return "", errors.New("生成配对码失败")
}

func randomPairCode() (string, error) {
	max := big.NewInt(1000000)
	n, err := rand.Int(rand.Reader, max)
	if err != nil {
		return "", err
	}
	return fmt.Sprintf("%06d", n.Int64()), nil
}

/* ---------------- 设备 ---------------- */

func (s *Store) LookupPairCode(code string, userID *int64) error {
	var id int64
	if err := s.db.QueryRow(`SELECT id FROM users WHERE pair_code = ?`, code).Scan(&id); err != nil {
		return ErrNotFound
	}
	*userID = id
	return nil
}

func (s *Store) CreateDevice(userID int64, name, modelName string, sdk int) (model.Device, string, error) {
	dev := model.Device{
		ID:      randomHex(8),
		Name:    name,
		Model:   modelName,
		SDK:     sdk,
		Created: time.Now().Unix(),
	}
	token := randomHex(24)
	_, err := s.db.Exec(`INSERT INTO devices(id,user_id,name,model,sdk,token,last_seen,battery,created_at)
		VALUES(?,?,?,?,?,?,?,?,?)`,
		dev.ID, userID, dev.Name, dev.Model, dev.SDK, token, dev.Created, 0, dev.Created)
	if err != nil {
		return model.Device{}, "", err
	}
	if err := s.SavePolicy(dev.ID, model.DefaultPolicy()); err != nil {
		return model.Device{}, "", err
	}
	return dev, token, nil
}

// DeviceByInstall 按「安装标识 + 账号」找已存在的设备。
// 控制端解绑后重新绑定、或重装 App 再配对时，用它复用原来那台设备，
// 而不是每次都在列表里多出一台。
func (s *Store) DeviceByInstall(userID int64, installID string) (model.Device, error) {
	return s.scanDevice(s.db.QueryRow(`SELECT id,user_id,name,model,sdk,last_seen,battery,created_at,
		child_name,age,grade,onboarded,app_installed_at,total_minutes FROM devices
		WHERE user_id = ? AND install_id = ? ORDER BY created_at DESC LIMIT 1`, userID, installID))
}

// RebindDevice 复用已有设备：更新名称/机型、换发新令牌、刷新在线时间。
// 策略与历史用量都保留，家长不用重新配一遍。
func (s *Store) RebindDevice(devID, name, modelName string, sdk int) (string, error) {
	token := randomHex(24)
	_, err := s.db.Exec(`UPDATE devices SET name = ?, model = ?, sdk = ?, token = ?, last_seen = ?
		WHERE id = ?`, name, modelName, sdk, token, time.Now().Unix(), devID)
	if err != nil {
		return "", err
	}
	return token, nil
}

func (s *Store) SetInstallID(devID, installID string) error {
	_, err := s.db.Exec(`UPDATE devices SET install_id = ? WHERE id = ?`, installID, devID)
	return err
}

func (s *Store) DeviceByToken(token string) (model.Device, error) {
	return s.scanDevice(s.db.QueryRow(`SELECT id,user_id,name,model,sdk,last_seen,battery,created_at,
		child_name,age,grade,onboarded,app_installed_at,total_minutes FROM devices WHERE token = ?`, token))
}

func (s *Store) Device(id string) (model.Device, error) {
	return s.scanDevice(s.db.QueryRow(`SELECT id,user_id,name,model,sdk,last_seen,battery,created_at,
		child_name,age,grade,onboarded,app_installed_at,total_minutes FROM devices WHERE id = ?`, id))
}

func (s *Store) scanDevice(row *sql.Row) (model.Device, error) {
	var d model.Device
	var onboarded int
	err := row.Scan(&d.ID, &d.UserID, &d.Name, &d.Model, &d.SDK, &d.LastSeen, &d.Battery, &d.Created,
		&d.ChildName, &d.Age, &d.Grade, &onboarded, &d.AppInstalledAt, &d.TotalMinutes)
	if err != nil {
		return model.Device{}, ErrNotFound
	}
	d.Onboarded = onboarded == 1
	d.Online = time.Since(time.Unix(d.LastSeen, 0)) < 3*time.Minute
	return d, nil
}

func (s *Store) ListDevices(userID int64) ([]model.Device, error) {
	rows, err := s.db.Query(`SELECT id,user_id,name,model,sdk,last_seen,battery,created_at,
		child_name,age,grade,onboarded,app_installed_at,total_minutes FROM devices WHERE user_id = ? ORDER BY created_at DESC`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.Device
	for rows.Next() {
		var d model.Device
		var onboarded int
		if err := rows.Scan(&d.ID, &d.UserID, &d.Name, &d.Model, &d.SDK, &d.LastSeen, &d.Battery, &d.Created,
			&d.ChildName, &d.Age, &d.Grade, &onboarded, &d.AppInstalledAt, &d.TotalMinutes); err != nil {
			return nil, err
		}
		d.Onboarded = onboarded == 1
		d.Online = time.Since(time.Unix(d.LastSeen, 0)) < 3*time.Minute
		out = append(out, d)
	}
	return out, rows.Err()
}

// UpdateDeviceProfile 保存孩子端设置向导采集的资料，并标记已完成引导。
func (s *Store) UpdateDeviceProfile(deviceID, childName string, age, grade int) error {
	_, err := s.db.Exec(`UPDATE devices SET child_name = ?, age = ?, grade = ?, onboarded = 1 WHERE id = ?`,
		childName, age, grade, deviceID)
	return err
}

// SetAppInstalledAt 记录孩子端 APK 在本机的首次安装时间。
func (s *Store) SetAppInstalledAt(deviceID string, ts int64) error {
	if ts <= 0 {
		return nil
	}
	_, err := s.db.Exec(`UPDATE devices SET app_installed_at = ? WHERE id = ?`, ts, deviceID)
	return err
}

/* ---------------- 客户端版本 ---------------- */

func (s *Store) AddAppVersion(v model.AppVersion) (int64, error) {
	_, _ = s.db.Exec(`DELETE FROM app_versions WHERE channel = ? AND version_code = ?`, v.Channel, v.VersionCode)
	enabled := 1
	if !v.Enabled {
		enabled = 0
	}
	res, err := s.db.Exec(`INSERT INTO app_versions(channel,version_code,version_name,url,size,changelog,force,enabled,created_at)
		VALUES(?,?,?,?,?,?,?,?,?)`,
		v.Channel, v.VersionCode, v.VersionName, v.URL, v.Size, v.Changelog, boolInt(v.Force), enabled, time.Now().Unix())
	if err != nil {
		return 0, err
	}
	return res.LastInsertId()
}

func boolInt(v bool) int {
	if v {
		return 1
	}
	return 0
}

func (s *Store) AppVersions() ([]model.AppVersion, error) {
	return s.AppVersionsPage(0, 0)
}

// AppVersionsPage 分页读取已发布版本；limit<=0 表示不分页。
func (s *Store) AppVersionsPage(limit, offset int) ([]model.AppVersion, error) {
	q := `SELECT id,channel,version_code,version_name,url,size,changelog,force,enabled,created_at
		FROM app_versions ORDER BY channel ASC, version_code DESC`
	args := []any{}
	if limit > 0 {
		q += ` LIMIT ? OFFSET ?`
		args = append(args, limit, offset)
	}
	rows, err := s.db.Query(q, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.AppVersion
	for rows.Next() {
		var v model.AppVersion
		var force, enabled int
		if err := rows.Scan(&v.ID, &v.Channel, &v.VersionCode, &v.VersionName, &v.URL, &v.Size,
			&v.Changelog, &force, &enabled, &v.CreatedAt); err != nil {
			return nil, err
		}
		v.Force = force == 1
		v.Enabled = enabled == 1
		out = append(out, v)
	}
	return out, rows.Err()
}

func (s *Store) AppVersionsCount() (int, error) {
	var n int
	err := s.db.QueryRow(`SELECT COUNT(1) FROM app_versions`).Scan(&n)
	return n, err
}

func (s *Store) LatestAppVersion(channel string) (model.AppVersion, error) {
	var v model.AppVersion
	var force, enabled int
	err := s.db.QueryRow(`SELECT id,channel,version_code,version_name,url,size,changelog,force,enabled,created_at
		FROM app_versions WHERE channel = ? AND enabled = 1 ORDER BY version_code DESC LIMIT 1`, channel).
		Scan(&v.ID, &v.Channel, &v.VersionCode, &v.VersionName, &v.URL, &v.Size, &v.Changelog, &force, &enabled, &v.CreatedAt)
	if err != nil {
		return model.AppVersion{}, ErrNotFound
	}
	v.Force = force == 1
	v.Enabled = enabled == 1
	return v, nil
}

func (s *Store) DeleteAppVersion(id int64) error {
	_, err := s.db.Exec(`DELETE FROM app_versions WHERE id = ?`, id)
	return err
}

func (s *Store) TouchDevice(deviceID string, battery int) error {
	_, err := s.db.Exec(`UPDATE devices SET last_seen = ?, battery = ? WHERE id = ?`,
		time.Now().Unix(), battery, deviceID)
	return err
}

func (s *Store) RenameDevice(deviceID, name string) error {
	_, err := s.db.Exec(`UPDATE devices SET name = ? WHERE id = ?`, name, deviceID)
	return err
}

/* ---------------- 策略 ---------------- */

func (s *Store) Policy(deviceID string) (model.Policy, error) {
	var body string
	err := s.db.QueryRow(`SELECT body FROM policies WHERE device_id = ?`, deviceID).Scan(&body)
	if err != nil {
		return model.DefaultPolicy(), ErrNotFound
	}
	return decodePolicy(body)
}

func (s *Store) SavePolicy(deviceID string, p model.Policy) error {
	p.UpdatedAt = time.Now().Unix()
	if p.Version < 1 {
		p.Version = 1
	}
	if p.Questions == nil {
		p.Questions = []model.QuizQuestion{}
	}
	if p.Rules == nil {
		p.Rules = []model.AppRule{}
	}
	if p.BlockedPackages == nil {
		p.BlockedPackages = []string{}
	}
	if p.Schedules == nil {
		p.Schedules = []model.ScheduleWindow{}
	}
	body, err := encodePolicy(p)
	if err != nil {
		return err
	}
	query := `INSERT INTO policies(device_id, body, updated_at) VALUES(?,?,?)
		ON CONFLICT(device_id) DO UPDATE SET body = excluded.body, updated_at = excluded.updated_at`
	if s.driver == "mysql" {
		query = `INSERT INTO policies(device_id, body, updated_at) VALUES(?,?,?)
			ON DUPLICATE KEY UPDATE body = VALUES(body), updated_at = VALUES(updated_at)`
	}
	_, err = s.db.Exec(query, deviceID, body, p.UpdatedAt)
	return err
}

/* ---------------- 用量 / 事件 / 命令 ---------------- */

func (s *Store) ReportUsage(deviceID string, rep model.UsageReport) error {
	tx, err := s.db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	query := `INSERT INTO usage_logs(device_id,date,pkg,label,minutes) VALUES(?,?,?,?,?)
		ON CONFLICT(device_id,date,pkg) DO UPDATE SET minutes = excluded.minutes, label = excluded.label`
	if s.driver == "mysql" {
		query = `INSERT INTO usage_logs(device_id,date,pkg,label,minutes) VALUES(?,?,?,?,?)
			ON DUPLICATE KEY UPDATE minutes = VALUES(minutes), label = VALUES(label)`
	}
	// 当天用量整体替换：受控端只上报当前仍计入额度的应用，逐行合并会让不再计入的行
	//（如已排除的本应用自身、宵禁时段）留着旧分钟数，控制台合计只增不减
	if _, err := tx.Exec(`DELETE FROM usage_logs WHERE device_id = ? AND date = ?`, deviceID, rep.Date); err != nil {
		return err
	}
	for _, it := range rep.Items {
		if it.Package == "" {
			continue
		}
		if _, err := tx.Exec(query, deviceID, rep.Date, it.Package, it.Label, it.Minutes); err != nil {
			return err
		}
	}
	// 总使用时间：旧版受控端不带这个字段（为 0），不要用它把已有数据清掉
	if rep.TotalMinutes > 0 {
		if _, err := tx.Exec(`UPDATE devices SET total_minutes = ? WHERE id = ?`, rep.TotalMinutes, deviceID); err != nil {
			return err
		}
	}
	return tx.Commit()
}

func (s *Store) Usage(deviceID, date string) ([]model.UsageItem, error) {
	rows, err := s.db.Query(`SELECT pkg,label,minutes FROM usage_logs WHERE device_id = ? AND date = ?
		ORDER BY minutes DESC`, deviceID, date)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.UsageItem
	for rows.Next() {
		var it model.UsageItem
		if err := rows.Scan(&it.Package, &it.Label, &it.Minutes); err != nil {
			return nil, err
		}
		out = append(out, it)
	}
	return out, rows.Err()
}

func (s *Store) DailyTotals(deviceID string, days int) ([]DailyTotal, error) {
	rows, err := s.db.Query(`SELECT date, CAST(SUM(minutes) AS SIGNED) FROM usage_logs WHERE device_id = ?
		GROUP BY date ORDER BY date DESC LIMIT ?`, deviceID, days)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []DailyTotal
	for rows.Next() {
		var d string
		var m sql.NullInt64
		if err := rows.Scan(&d, &m); err != nil {
			return nil, err
		}
		out = append(out, DailyTotal{Date: d, Minutes: int(m.Int64)})
	}
	return out, rows.Err()
}

type DailyTotal struct {
	Date    string
	Minutes int
}

// AddEvent 集中做长度截断：事件是设备上报的，字段长度完全由客户端决定，
// 不截断的话一条几 MB 的 message 就能把日志表和日志页面撑坏。
func (s *Store) AddEvent(deviceID, typ, pkg, message string) error {
	_, err := s.db.Exec(`INSERT INTO events(device_id,type,pkg,message,at) VALUES(?,?,?,?,?)`,
		deviceID, cut(typ, 32), cut(pkg, 128), cut(message, 500), time.Now().Unix())
	return err
}

// cut 按「字符」而不是字节截断，避免把中文截成半个字。
func cut(s string, n int) string {
	if n <= 0 {
		return ""
	}
	r := []rune(s)
	if len(r) <= n {
		return s
	}
	return string(r[:n])
}

func (s *Store) Events(deviceID string, limit int) ([]model.Event, error) {
	rows, err := s.db.Query(`SELECT id,type,pkg,message,at FROM events WHERE device_id = ?
		ORDER BY id DESC LIMIT ?`, deviceID, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.Event
	for rows.Next() {
		var e model.Event
		if err := rows.Scan(&e.ID, &e.Type, &e.Package, &e.Message, &e.At); err != nil {
			return nil, err
		}
		out = append(out, e)
	}
	return out, rows.Err()
}

// EventsPage 分页读取设备事件，最新的在前。
func (s *Store) EventsPage(deviceID string, limit, offset int) ([]model.Event, error) {
	rows, err := s.db.Query(`SELECT id,type,pkg,message,at FROM events WHERE device_id = ?
		ORDER BY id DESC LIMIT ? OFFSET ?`, deviceID, limit, offset)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.Event
	for rows.Next() {
		var e model.Event
		if err := rows.Scan(&e.ID, &e.Type, &e.Package, &e.Message, &e.At); err != nil {
			return nil, err
		}
		out = append(out, e)
	}
	return out, rows.Err()
}

// EventsCount 统计设备事件总数，用于日志分页。
func (s *Store) EventsCount(deviceID string) (int, error) {
	var n int
	err := s.db.QueryRow(`SELECT COUNT(1) FROM events WHERE device_id = ?`, deviceID).Scan(&n)
	return n, err
}

func (s *Store) PushCommand(deviceID, typ, payload string) error {
	_, err := s.db.Exec(`INSERT INTO commands(device_id,command_type,payload,created_at) VALUES(?,?,?,?)`,
		deviceID, typ, payload, time.Now().Unix())
	return err
}

func (s *Store) PendingCommands(deviceID string) ([]model.Command, error) {
	rows, err := s.db.Query(`SELECT id,command_type,payload,created_at FROM commands
		WHERE device_id = ? AND acked_at = 0 ORDER BY id ASC LIMIT 20`, deviceID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.Command
	for rows.Next() {
		var c model.Command
		if err := rows.Scan(&c.ID, &c.Type, &c.Payload, &c.Created); err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}

// AckCommand 只允许确认属于自己的指令。
// 少了 device_id 这个条件，任何一台已配对设备都能把别人设备上的锁屏指令标记成已执行。
// 返回是否真的命中一行：没命中说明指令不存在或不属于这台设备，调用方应回 404。
func (s *Store) AckCommand(deviceID string, id int64) (bool, error) {
	res, err := s.db.Exec(`UPDATE commands SET acked_at = ? WHERE id = ? AND device_id = ?`,
		time.Now().Unix(), id, deviceID)
	if err != nil {
		return false, err
	}
	n, err := res.RowsAffected()
	return n > 0, err
}

func (s *Store) TokenForDevice(deviceID string) (string, error) {
	var token string
	if err := s.db.QueryRow(`SELECT token FROM devices WHERE id = ?`, deviceID).Scan(&token); err != nil {
		return "", ErrNotFound
	}
	return token, nil
}

/* ---------------- 审计日志 ---------------- */

func (s *Store) Audit(actor, action, target, detail, ip string) {
	_, _ = s.db.Exec(`INSERT INTO audit_logs(actor,action,target,detail,ip,at) VALUES(?,?,?,?,?,?)`,
		actor, action, target, detail, ip, time.Now().Unix())
}

type AuditEntry struct {
	ID     int64
	Actor  string
	Action string
	Target string
	Detail string
	IP     string
	At     int64
}

func (s *Store) AuditLogsPage(limit, offset int) ([]AuditEntry, error) {
	rows, err := s.db.Query(`SELECT id,actor,action,target,detail,ip,at FROM audit_logs
		ORDER BY id DESC LIMIT ? OFFSET ?`, limit, offset)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []AuditEntry
	for rows.Next() {
		var e AuditEntry
		if err := rows.Scan(&e.ID, &e.Actor, &e.Action, &e.Target, &e.Detail, &e.IP, &e.At); err != nil {
			return nil, err
		}
		out = append(out, e)
	}
	return out, rows.Err()
}

func (s *Store) AuditLogsCount() (int, error) {
	var n int
	err := s.db.QueryRow(`SELECT COUNT(1) FROM audit_logs`).Scan(&n)
	return n, err
}

/* ---------------- 设备应用清单 ---------------- */

func (s *Store) ReplaceApps(deviceID string, apps []model.InstalledApp) error {
	// 先取上一版清单，用于比对「新安装的应用」
	old := make(map[string]bool)
	if rows, err := s.db.Query(`SELECT pkg FROM device_apps WHERE device_id = ?`, deviceID); err == nil {
		for rows.Next() {
			var pkg string
			if rows.Scan(&pkg) == nil {
				old[pkg] = true
			}
		}
		rows.Close()
	}

	tx, err := s.db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if _, err := tx.Exec(`DELETE FROM device_apps WHERE device_id = ?`, deviceID); err != nil {
		return err
	}
	now := time.Now().Unix()
	stmt, err := tx.Prepare(`INSERT INTO device_apps(device_id,pkg,label,is_system,version,installed_at,updated_at)
		VALUES(?,?,?,?,?,?,?)`)
	if err != nil {
		return err
	}
	defer stmt.Close()
	for _, app := range apps {
		if app.Package == "" {
			continue
		}
		system := 0
		if app.System {
			system = 1
		}
		installedAt := app.InstalledAt
		if installedAt <= 0 {
			installedAt = now
		}
		// 名字为空就落包名：空 label 会让家长端显示成「---」或者直接空行，
		// 比包名更难排查。设备端解析失败时至少还能靠包名定位。
		label := strings.TrimSpace(app.Label)
		if label == "" {
			label = app.Package
		}
		if _, err := stmt.Exec(deviceID, app.Package, label, system, app.Version, installedAt, now); err != nil {
			return err
		}
	}
	if err := tx.Commit(); err != nil {
		return err
	}

	// 第二次及以后的上报才做差分，避免首次全量上报刷出一堆事件
	if len(old) > 0 {
		for _, app := range apps {
			if app.Package == "" || old[app.Package] {
				continue
			}
			when := app.InstalledAt
			if when <= 0 {
				when = now
			}
			label := app.Label
			if label == "" {
				label = app.Package
			}
			_ = s.AddEvent(deviceID, "app_install", app.Package,
				"新装应用："+label+"（安装于 "+time.Unix(when, 0).Format("01-02 15:04")+"）")
		}
	}
	return nil
}

// AppLabel 取清单里某个包的显示名。规则没带名字时用它补齐。
func (s *Store) AppLabel(deviceID, pkg string) string {
	var label string
	_ = s.db.QueryRow(`SELECT label FROM device_apps WHERE device_id = ? AND pkg = ?`,
		deviceID, pkg).Scan(&label)
	return strings.TrimSpace(label)
}

func (s *Store) Apps(deviceID string) ([]model.InstalledApp, error) {
	order := "label COLLATE NOCASE ASC"
	if s.driver == "mysql" {
		order = "label ASC"
	}
	rows, err := s.db.Query(`SELECT pkg,label,is_system,version,installed_at,updated_at FROM device_apps
		WHERE device_id = ? ORDER BY is_system ASC, `+order, deviceID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.InstalledApp
	for rows.Next() {
		var app model.InstalledApp
		var system int
		if err := rows.Scan(&app.Package, &app.Label, &system, &app.Version, &app.InstalledAt, &app.Reported); err != nil {
			return nil, err
		}
		app.System = system == 1
		out = append(out, app)
	}
	return out, rows.Err()
}

/* ---------------- 题库 ---------------- */

// AppsPage 分页读取应用清单。system 为 true 只看系统应用、false 只看用户应用、nil 表示全部。
func (s *Store) AppsPage(deviceID string, system *bool, limit, offset int) ([]model.InstalledApp, error) {
	order := "label COLLATE NOCASE ASC"
	if s.driver == "mysql" {
		order = "label ASC"
	}
	query := `SELECT pkg,label,is_system,version,installed_at,updated_at FROM device_apps WHERE device_id = ?`
	args := []any{deviceID}
	if system != nil {
		flag := 0
		if *system {
			flag = 1
		}
		query += ` AND is_system = ?`
		args = append(args, flag)
	}
	query += ` ORDER BY ` + order + ` LIMIT ? OFFSET ?`
	args = append(args, limit, offset)

	rows, err := s.db.Query(query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.InstalledApp
	for rows.Next() {
		var app model.InstalledApp
		var sys int
		if err := rows.Scan(&app.Package, &app.Label, &sys, &app.Version, &app.InstalledAt, &app.Reported); err != nil {
			return nil, err
		}
		app.System = sys == 1
		out = append(out, app)
	}
	return out, rows.Err()
}

// AppsCount 统计应用数量，口径与 AppsPage 一致。
func (s *Store) AppsCount(deviceID string, system *bool) (int, error) {
	query := `SELECT COUNT(1) FROM device_apps WHERE device_id = ?`
	args := []any{deviceID}
	if system != nil {
		flag := 0
		if *system {
			flag = 1
		}
		query += ` AND is_system = ?`
		args = append(args, flag)
	}
	var n int
	err := s.db.QueryRow(query, args...).Scan(&n)
	return n, err
}

/* ---------------- 题库 ---------------- */

func (s *Store) QuestionCount() (int, error) {
	var count int
	err := s.db.QueryRow(`SELECT COUNT(1) FROM questions`).Scan(&count)
	return count, err
}

// EnsureSeedQuestions 幂等写入种子题库：已存在的（年级+题干）跳过，
// 因此升级版本新增的题目会自动补充，不会重复。
func (s *Store) EnsureSeedQuestions(items []model.BankQuestion) error {
	rows, err := s.db.Query(`SELECT grade, title FROM questions`)
	if err != nil {
		return err
	}
	existing := make(map[string]bool, 256)
	for rows.Next() {
		var grade int
		var title string
		if err := rows.Scan(&grade, &title); err != nil {
			rows.Close()
			return err
		}
		existing[fmt.Sprintf("%d|%s", grade, title)] = true
	}
	rows.Close()

	for _, q := range items {
		key := fmt.Sprintf("%d|%s", q.Grade, q.Title)
		if existing[key] {
			continue
		}
		if err := s.AddQuestion(q); err != nil {
			return err
		}
		existing[key] = true
	}
	return nil
}

func (s *Store) AddQuestion(q model.BankQuestion) error {
	options, err := json.Marshal(q.Options)
	if err != nil {
		return err
	}
	if q.Subject == "" {
		q.Subject = "综合"
	}
	if q.Edition == "" {
		q.Edition = editionFor(q.Subject)
	}
	if q.Grade < 1 || q.Grade > 12 {
		return errors.New("年级需在 1-12 之间")
	}
	enabled := 1
	_, err = s.db.Exec(`INSERT INTO questions(grade,subject,edition,title,options,answer_index,enabled,created_at)
		VALUES(?,?,?,?,?,?,?,?)`,
		q.Grade, q.Subject, q.Edition, q.Title, string(options), q.AnswerIndex, enabled, time.Now().Unix())
	return err
}

// editionFor 缺省教材版本：语文/历史/政治使用统编版，其余使用人教版。
func editionFor(subject string) string {
	switch subject {
	case "语文", "历史", "政治":
		return "统编版2024"
	default:
		return "人教版2024"
	}
}

func (s *Store) DeleteQuestion(id int64) error {
	_, err := s.db.Exec(`DELETE FROM questions WHERE id = ?`, id)
	return err
}

func (s *Store) SetQuestionEnabled(id int64, enabled bool) error {
	value := 0
	if enabled {
		value = 1
	}
	_, err := s.db.Exec(`UPDATE questions SET enabled = ? WHERE id = ?`, value, id)
	return err
}

// questionFilter 拼出「年级 + 科目」的 WHERE 片段，供分页查询与计数共用。
func questionFilter(grade int, subject string) (string, []any) {
	var conditions []string
	var args []any
	if grade > 0 {
		conditions = append(conditions, "grade = ?")
		args = append(args, grade)
	}
	if subject != "" {
		conditions = append(conditions, "subject = ?")
		args = append(args, subject)
	}
	if len(conditions) == 0 {
		return "", nil
	}
	return " WHERE " + strings.Join(conditions, " AND "), args
}

// QuestionsPage 分页读取题库。题库上万条时必须走这里，避免一次性全量加载。
func (s *Store) QuestionsPage(grade int, subject string, limit, offset int) ([]model.BankQuestion, error) {
	if limit <= 0 {
		limit = 20
	}
	if offset < 0 {
		offset = 0
	}
	where, args := questionFilter(grade, subject)
	query := `SELECT id,grade,subject,edition,title,options,answer_index,enabled,created_at FROM questions` +
		where + ` ORDER BY grade ASC, id DESC LIMIT ? OFFSET ?`
	args = append(args, limit, offset)
	return s.queryQuestions(query, args...)
}

// QuestionsCount 统计当前筛选条件下的题目总数，用于计算总页数。
func (s *Store) QuestionsCount(grade int, subject string) (int, error) {
	where, args := questionFilter(grade, subject)
	var n int
	err := s.db.QueryRow(`SELECT COUNT(1) FROM questions`+where, args...).Scan(&n)
	return n, err
}

// Coverage 返回「年级 → 学科 → 题量」，用于覆盖矩阵。
func (s *Store) Coverage() (map[int]map[string]int, error) {
	rows, err := s.db.Query(`SELECT grade, subject, COUNT(1) FROM questions WHERE enabled = 1 GROUP BY grade, subject`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make(map[int]map[string]int)
	for rows.Next() {
		var grade, count int
		var subject string
		if err := rows.Scan(&grade, &subject, &count); err != nil {
			return nil, err
		}
		if out[grade] == nil {
			out[grade] = make(map[string]int)
		}
		out[grade][subject] = count
	}
	return out, rows.Err()
}

// CoverageCounts 返回「学科→题量」汇总。
func (s *Store) CoverageCounts() (map[string]int, error) {
	return s.SubjectCounts()
}
func (s *Store) SubjectCounts() (map[string]int, error) {
	rows, err := s.db.Query(`SELECT subject, COUNT(1) FROM questions GROUP BY subject ORDER BY subject`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make(map[string]int)
	for rows.Next() {
		var subject string
		var count int
		if err := rows.Scan(&subject, &count); err != nil {
			return nil, err
		}
		out[subject] = count
	}
	return out, rows.Err()
}

// RandomQuestions 按年级随机取题，孩子端每次同步都能拿到新题。
func (s *Store) RandomQuestions(grade, limit int) ([]model.BankQuestion, error) {
	random := "RANDOM()"
	if s.driver == "mysql" {
		random = "RAND()"
	}
	query := `SELECT id,grade,subject,edition,title,options,answer_index,enabled,created_at FROM questions
		WHERE enabled = 1 AND grade = ? ORDER BY ` + random + ` LIMIT ?`
	return s.queryQuestions(query, grade, limit)
}

func (s *Store) queryQuestions(query string, args ...any) ([]model.BankQuestion, error) {
	rows, err := s.db.Query(query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []model.BankQuestion
	for rows.Next() {
		var q model.BankQuestion
		var options string
		var enabled int
		if err := rows.Scan(&q.ID, &q.Grade, &q.Subject, &q.Edition, &q.Title, &options, &q.AnswerIndex, &enabled, &q.CreatedAt); err != nil {
			return nil, err
		}
		q.Enabled = enabled == 1
		_ = json.Unmarshal([]byte(options), &q.Options)
		out = append(out, q)
	}
	return out, rows.Err()
}

/* ---------------- Token ---------------- */

func SignToken(secret string, userID int64, ttl time.Duration) string {
	payload := fmt.Sprintf("%d:%d", userID, time.Now().Add(ttl).Unix())
	mac := hmac.New(sha256.New, []byte(secret))
	mac.Write([]byte(payload))
	return hex.EncodeToString([]byte(payload)) + "." + hex.EncodeToString(mac.Sum(nil))
}

func ParseToken(secret, token string) (int64, bool) {
	parts := strings.Split(token, ".")
	if len(parts) != 2 {
		return 0, false
	}
	raw, err := hex.DecodeString(parts[0])
	if err != nil {
		return 0, false
	}
	mac := hmac.New(sha256.New, []byte(secret))
	mac.Write(raw)
	sig, err := hex.DecodeString(parts[1])
	if err != nil {
		return 0, false
	}
	if !hmac.Equal(sig, mac.Sum(nil)) {
		return 0, false
	}
	fields := strings.Split(string(raw), ":")
	if len(fields) != 2 {
		return 0, false
	}
	uid, err := strconv.ParseInt(fields[0], 10, 64)
	if err != nil {
		return 0, false
	}
	exp, err := strconv.ParseInt(fields[1], 10, 64)
	if err != nil || time.Now().Unix() > exp {
		return 0, false
	}
	return uid, true
}
