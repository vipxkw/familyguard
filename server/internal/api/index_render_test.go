package api

import (
	"bytes"
	"strings"
	"testing"
)

// 控制台首页要能弹出配对二维码：确认按钮、弹窗、图片地址都在。
func TestRenderIndexPairQR(t *testing.T) {
	data := pageData{
		Site:     "测试站点",
		Title:    "设备",
		User:     "admin",
		PairCode: "123456",
		PairBase: "http://192.168.1.10:8080",
	}
	tpl := LoadTemplates("测试站点", "../../web/templates")
	var buf bytes.Buffer
	if err := tpl.tpl.ExecuteTemplate(&buf, "index.html", data); err != nil {
		t.Fatalf("渲染失败: %v", err)
	}
	out := buf.String()
	for _, want := range []string{
		`id="qr-open"`, `id="qr-modal"`, `id="qr-img"`,
		"/api/paircode/qr", "123456", "http://192.168.1.10:8080",
		"扫码配对",
	} {
		if !strings.Contains(out, want) {
			t.Fatalf("输出里缺少 %q", want)
		}
	}
}
