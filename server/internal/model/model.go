package model

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
)

// Policy 是下发到被控端的完整策略。字段名与 Android 端 kotlinx.serialization 模型一一对应。
type Policy struct {
	Version           int              `json:"version"`
	DailyLimitMinutes int              `json:"dailyLimitMinutes"`
	BedtimeStart      string           `json:"bedtimeStart"`
	BedtimeEnd        string           `json:"bedtimeEnd"`
	RequirePassword   bool             `json:"requirePassword"`
	AppPassword       string           `json:"appPassword"`     // 仅兼容旧数据，新策略使用哈希
	AppPasswordHash   string           `json:"appPasswordHash"` // sha256(salt|pin)
	AppPasswordSalt   string           `json:"appPasswordSalt"`
	QuizEnabled       bool             `json:"quizEnabled"`
	QuizPassMinutes   int              `json:"quizPassMinutes"`
	GuardSystem       bool             `json:"guardSystem"` // 连系统设置/安装器一起纳入管控，防止关闭无障碍
	BlockedPackages   []string         `json:"blockedPackages"`
	Rules             []AppRule        `json:"rules"`
	Questions         []QuizQuestion   `json:"questions"`
	Schedules         []ScheduleWindow `json:"schedules"`
	UpdatedAt         int64            `json:"updatedAt"`
}

type AppRule struct {
	Package           string `json:"package"`
	Label             string `json:"label"`
	DailyLimitMinutes int    `json:"dailyLimitMinutes"`
	Locked            bool   `json:"locked"`
}

// ScheduleWindow 是「按星期 + 多时段」的白名单窗口：
// 在 days 指定的星期、start~end 时间段内，只有 allowedPackages 里的应用可以使用。
type ScheduleWindow struct {
	Label           string   `json:"label"`
	Days            []int    `json:"days"`  // 1=周一 … 7=周日
	Start           string   `json:"start"` // HH:mm
	End             string   `json:"end"`
	AllowedPackages []string `json:"allowedPackages"`
}

// HashPin 与 Android 端保持一致：sha256(salt + "|" + pin) 的十六进制。
func HashPin(salt, pin string) string {
	sum := sha256.Sum256([]byte(salt + "|" + pin))
	return hex.EncodeToString(sum[:])
}

func RandomSalt() string {
	buf := make([]byte, 8)
	if _, err := rand.Read(buf); err != nil {
		return "familysalt"
	}
	return hex.EncodeToString(buf)
}

type QuizQuestion struct {
	ID          string   `json:"id"`
	Title       string   `json:"title"`
	Options     []string `json:"options"`
	AnswerIndex int      `json:"answerIndex"`
}

type Device struct {
	ID       string `json:"id"`
	UserID   int64  `json:"-"`
	Name     string `json:"name"`
	Model    string `json:"model"`
	SDK      int    `json:"sdk"`
	LastSeen int64  `json:"lastSeen"`
	Battery  int    `json:"battery"`
	// 当天总使用时间（分钟，自零点起、含桌面），由受控端随用量上报；0 表示旧版受控端未上报
	TotalMinutes int    `json:"totalMinutes"`
	Online       bool   `json:"online"`
	Created      int64  `json:"createdAt"`
	ChildName    string `json:"childName"`
	Age          int    `json:"age"`
	Grade        int    `json:"grade"` // 1-12，对应一年级到高三
	Onboarded    bool   `json:"onboarded"`

	// 孩子端 APK 在本机的首次安装时间（PackageManager.firstInstallTime）
	AppInstalledAt int64 `json:"appInstalledAt"`
}

// InstalledApp 由孩子端上报，用于家长按真实安装情况配置规则。
type InstalledApp struct {
	Package     string `json:"package"`
	Label       string `json:"label"`
	System      bool   `json:"system"`
	Version     string `json:"version"`
	InstalledAt int64  `json:"installedAt"` // 该应用在本机的首次安装时间
	Reported    int64  `json:"reportedAt"`
}

// BankQuestion 是服务端统一题库，按年级/科目组织，可手动增删与批量导入。
type BankQuestion struct {
	ID          int64    `json:"id"`
	Grade       int      `json:"grade"`
	Subject     string   `json:"subject"`
	Edition     string   `json:"edition"`
	Title       string   `json:"title"`
	Options     []string `json:"options"`
	AnswerIndex int      `json:"answerIndex"`
	Enabled     bool     `json:"enabled"`
	CreatedAt   int64    `json:"createdAt"`
}

// AppVersion 是家长端 / 孩子端的升级包记录，支持强制升级。
type AppVersion struct {
	ID          int64  `json:"id"`
	Channel     string `json:"channel"` // child | parent
	VersionCode int    `json:"versionCode"`
	VersionName string `json:"versionName"`
	URL         string `json:"url"`
	Size        int64  `json:"size"`
	Changelog   string `json:"changelog"`
	Force       bool   `json:"force"`
	Enabled     bool   `json:"enabled"`
	CreatedAt   int64  `json:"createdAt"`
}

type UsageItem struct {
	Package string `json:"package"`
	Label   string `json:"label"`
	Minutes int    `json:"minutes"`
}

type UsageReport struct {
	Date         string      `json:"date"`
	Battery      int         `json:"battery"`
	Items        []UsageItem `json:"items"`
	TotalMinutes int         `json:"totalMinutes"` // 当天总使用时间，与计入额度的 items 分开
}

type Event struct {
	ID      int64  `json:"id"`
	Type    string `json:"type"`
	Package string `json:"package"`
	Message string `json:"message"`
	At      int64  `json:"at"`
}

type Command struct {
	ID      int64  `json:"id"`
	Type    string `json:"type"`
	Payload string `json:"payload"`
	Created int64  `json:"createdAt"`
}

// DefaultPolicy 新设备首次上线时的默认值：每天 2 小时、21:30-07:00 宵禁、答题可续 10 分钟。
func DefaultPolicy() Policy {
	salt := RandomSalt()
	return Policy{
		Version:           1,
		DailyLimitMinutes: 120,
		BedtimeStart:      "21:30",
		BedtimeEnd:        "07:00",
		RequirePassword:   true,
		AppPasswordHash:   HashPin(salt, "1234"),
		AppPasswordSalt:   salt,
		QuizEnabled:       true,
		QuizPassMinutes:   10,
		GuardSystem:       true,
		BlockedPackages:   []string{},
		Rules:             []AppRule{},
		Schedules:         []ScheduleWindow{},
		Questions: []QuizQuestion{
			{ID: "q1", Title: "12 × 8 = ?", Options: []string{"86", "96", "108", "112"}, AnswerIndex: 1},
			{ID: "q2", Title: "“床前明月光”的下一句是？", Options: []string{"疑是地上霜", "低头思故乡", "举头望明月", "白发三千丈"}, AnswerIndex: 0},
			{ID: "q3", Title: "一个正方形有几条对称轴？", Options: []string{"2", "3", "4", "6"}, AnswerIndex: 2},
		},
		UpdatedAt: nowUnix(),
	}
}

func nowUnix() int64 {
	return timeNow().Unix()
}
