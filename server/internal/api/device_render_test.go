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
