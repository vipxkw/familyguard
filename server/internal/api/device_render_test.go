package api

import (
	"bytes"
	"strings"
	"testing"

	"familyguard/server/internal/model"
)

// 设备页改成标签结构后，确认模板能渲染、页码链接与分页文案正确。
func TestRenderDeviceTplTabsAndPaging(t *testing.T) {
	dev := model.Device{ID: "dev1", Name: "小明的手机", Grade: 3}
	data := pageData{
		Site:     "测试站点",
		User:     "admin",
		Device:   dev,
		Policy:   model.DefaultPolicy(),
		Today:    "2026-12-04",
		Tab:      "apps",
		AppType:  "user",
		AppPage:  2,
		AppPages: 5,
		AppTotal: 43,
		AppLinks: pageLinks(2, 5, func(n int) string { return "/devices/dev1?tab=apps&appPage=" + itoa(n) }),
		LogPage:  1,
		LogPages: 3,
		LogTotal: 55,
		LogLinks: pageLinks(1, 3, func(n int) string { return "/devices/dev1?tab=logs&logPage=" + itoa(n) }),
		Apps: []model.InstalledApp{
			{Package: "com.tencent.mm", Label: "微信"},
		},
		Events: []eventView{
			{Type: "blocked", Package: "com.tencent.mm", Message: "拦截", At: 1733300000},
		},
	}
	tpl := LoadTemplates("测试站点", "../../web/templates")
	var buf bytes.Buffer
	if err := tpl.tpl.ExecuteTemplate(&buf, "device.html", data); err != nil {
		t.Fatalf("渲染失败: %v", err)
	}
	out := buf.String()
	for _, want := range []string{
		`data-tab="apps"`, `data-tab="rules"`, `data-tab="apprules"`,
		`data-tab="schedules"`, `data-tab="usage"`, `data-tab="logs"`,
		`data-panel="logs"`, "第 2 / 5 页 · 共 43 个 · 每页 10 个",
		"/devices/dev1?tab=apps&amp;appPage=3", "/devices/dev1?tab=apps&amp;appPage=1",
		"第 1 / 3 页 · 每页 20 条", "com.tencent.mm",
		`name="quizEnabled"`, `data-toggle="quizField"`, `id="quizField"`,
		`name="bedtimeEnabled"`, `data-toggle="bedtimeField"`, `id="bedtimeField"`,
	} {
		if !strings.Contains(out, want) {
			t.Fatalf("输出里缺少 %q", want)
		}
	}
}

// 「禁用」规则当初存的是 -1，直接写进 <input type="number" min="0"> 会让浏览器判为非法；
// 控件又在隐藏面板里，于是提交时报 "An invalid form control ... is not focusable" 且静默失败。
// 这里守住三条：不再渲染 -1、数值落在 min/max 内、时间控件不会是非法串。
func TestRenderDeviceFormControlsAreValid(t *testing.T) {
	p := model.DefaultPolicy()
	p.DailyLimitMinutes = -1
	p.QuizPassMinutes = 0
	p.BedtimeStart = "9:5"
	p.BedtimeEnd = "25:00"
	p.Rules = []model.AppRule{
		{Package: "com.tencent.mm", Label: "微信", DailyLimitMinutes: -1, Locked: true},
		{Package: "com.taobao.taobao", Label: "淘宝", DailyLimitMinutes: 9999},
	}
	p.Schedules = []model.ScheduleWindow{
		{Label: "写作业", Days: []int{1, 2}, Start: "19:00:00", End: "20:30"},
	}
	data := pageData{
		Site:   "测试站点",
		User:   "admin",
		Device: model.Device{ID: "dev1", Name: "手机", Grade: 3},
		Policy: p,
		Tab:    "apps",
	}
	tpl := LoadTemplates("测试站点", "../../web/templates")
	var buf bytes.Buffer
	if err := tpl.tpl.ExecuteTemplate(&buf, "device.html", data); err != nil {
		t.Fatalf("渲染失败: %v", err)
	}
	out := buf.String()
	for _, bad := range []string{`value="-1"`, `value="9999"`, `value="0" min="1"`} {
		if strings.Contains(out, bad) {
			t.Fatalf("输出里仍有非法控件值 %s", bad)
		}
	}
	for _, want := range []string{
		`name="dailyLimit" type="number" min="0" max="1440" value="0"`,
		`name="quizPassMinutes" type="number" min="1" max="120" value="1"`,
		`name="bedtimeStart" type="time" value="21:30"`,
		`name="bedtimeEnd" type="time" value="07:00"`,
		`name="schedule_start" value=""`,
		`name="rule_minutes" type="number" min="0" max="1440"`,
	} {
		if !strings.Contains(out, want) {
			t.Fatalf("输出里缺少 %q", want)
		}
	}
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	neg := n < 0
	if neg {
		n = -n
	}
	var b []byte
	for n > 0 {
		b = append([]byte{byte('0' + n%10)}, b...)
		n /= 10
	}
	if neg {
		return "-" + string(b)
	}
	return string(b)
}
