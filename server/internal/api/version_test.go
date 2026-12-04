package api

import (
	"bytes"
	"strings"
	"testing"

	"familyguard/server/internal/model"
)

func TestValidDownloadURL(t *testing.T) {
	cases := []struct {
		url  string
		want bool
	}{
		{"https://cdn.example.com/parent-3.apk", true},
		{"http://192.168.1.10:8080/uploads/child-2.apk", true},
		{"https://example.com/download?id=3", true},
		{"", false},
		{"  ", false},
		{"cdn.example.com/a.apk", false},
		{"ftp://example.com/a.apk", false},
		{"javascript:alert(1)", false},
		{"file:///C:/a.apk", false},
		{"https://", false},
	}
	for _, c := range cases {
		if got := validDownloadURL(c.url); got != c.want {
			t.Errorf("validDownloadURL(%q) = %v, 期望 %v", c.url, got, c.want)
		}
	}
}

// 用假数据渲染版本页，确保模板字段、来源切换与内建函数都正常。
func TestRenderAppVersionsTpl(t *testing.T) {
	data := versionsData{
		Site:  "测试站点",
		Title: "App 版本",
		User:  "admin",
		Versions: []versionRow{
			{AppVersion: model.AppVersion{
				ID: 1, Channel: "child", VersionCode: 2, VersionName: "1.1.0",
				URL: "/uploads/child-2.apk", Size: 13631488, Force: true, CreatedAt: 1733300000,
			}},
			{AppVersion: model.AppVersion{
				ID: 2, Channel: "parent", VersionCode: 3, VersionName: "1.2.0",
				URL: "https://cdn.example.com/parent-3.apk", CreatedAt: 1733300100,
			}, External: true},
		},
	}
	tpl := LoadTemplates("测试站点", "../../web/templates")
	var buf bytes.Buffer
	if err := tpl.tpl.ExecuteTemplate(&buf, "app_versions.html", data); err != nil {
		t.Fatalf("渲染失败: %v", err)
	}
	out := buf.String()
	for _, want := range []string{
		`id="dropzone"`, `name="source"`, `/app-versions/publish`,
		`id="downloadUrl"`, "外链", "本站", "拖拽 APK 到这里",
	} {
		if !strings.Contains(out, want) {
			t.Fatalf("输出里缺少 %q", want)
		}
	}
}
