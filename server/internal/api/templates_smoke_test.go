package api

import (
	"bytes"
	"testing"
)

// 冒烟测试：所有页面模板在空数据下都必须能渲染。
// 模板语法错误、字段名写错、partial 未定义，都会在这里直接失败，
// 不用等到线上点开页面才发现。
func TestAllTemplatesRender(t *testing.T) {
	tpl := LoadTemplates("测试站点", "../../web/templates")

	base := pageData{
		Site:     "测试站点",
		Title:    "测试",
		User:     "admin",
		PairCode: "123456",
		PairBase: "http://127.0.0.1:8080",
	}

	cases := []struct {
		name string
		data any
	}{
		{"landing.html", base},
		{"login.html", base},
		{"index.html", base},
		{"device.html", base},
		{"audit.html", base},
		{"setup.html", setupData{}},
		{"questions.html", questionsData{}},
		{"coverage.html", coverageData{}},
		{"app_versions.html", versionsData{}},
	}

	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var buf bytes.Buffer
			if err := tpl.tpl.ExecuteTemplate(&buf, c.name, c.data); err != nil {
				t.Fatalf("%s 渲染失败: %v", c.name, err)
			}
			if buf.Len() == 0 {
				t.Fatalf("%s 输出为空", c.name)
			}
		})
	}
}
