package api

import (
	"bytes"
	"strings"
	"testing"

	"familyguard/server/internal/model"
)

func TestRenderQuestionsTplPaginated(t *testing.T) {
	data := questionsData{
		Site:       "测试站点",
		User:       "admin",
		Grade:      3,
		GradeLabel: "三年级",
		Subjects:   []string{"语文", "数学"},
		Counts:     map[string]int{"语文": 15, "数学": 30},
		Total:      50,
		Filtered:   45,
		Page:       2,
		Pages:      3,
		PageSize:   20,
		HasPrev:    true,
		HasNext:    true,
		PrevHref:   "/questions?grade=3",
		NextHref:   "/questions?grade=3&page=3",
		Links: []pageLink{
			{Num: 1, Href: "/questions?grade=3"},
			{Num: 2, Href: "/questions?grade=3&page=2", Current: true},
			{Num: 3, Href: "/questions?grade=3&page=3"},
		},
		Sizes: []sizeLink{
			{Value: 20, Href: "/questions?grade=3", Current: true},
			{Value: 50, Href: "/questions?grade=3&size=50"},
		},
		Questions: []model.BankQuestion{
			{ID: 1, Grade: 3, Subject: "数学", Title: "6 × 7 = ?", Options: []string{"42", "36"}, AnswerIndex: 0, Enabled: true},
		},
	}
	tpl := LoadTemplates("测试站点", "../../web/templates")
	var buf bytes.Buffer
	if err := tpl.tpl.ExecuteTemplate(&buf, "questions.html", data); err != nil {
		t.Fatalf("渲染失败: %v", err)
	}
	out := buf.String()
	for _, want := range []string{
		"筛选 45 题", "全库 50 题", "第 2 / 3 页", "上一页", "下一页",
		`href="/questions?grade=3&amp;page=3"`, "每页", "6 × 7 = ?",
	} {
		if !strings.Contains(out, want) {
			t.Fatalf("输出里缺少 %q", want)
		}
	}
	if strings.Contains(out, "当前筛选") {
		t.Fatal("旧的「当前筛选」文案没有替换掉")
	}
}
