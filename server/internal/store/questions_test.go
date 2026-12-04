package store

import (
	"path/filepath"
	"testing"

	"familyguard/server/internal/config"
	"familyguard/server/internal/model"
)

// 题库分页是后续扩到上万题的前提，这里验证计数、翻页、科目过滤和索引都正常。
func TestQuestionsPagination(t *testing.T) {
	dir := t.TempDir()
	cfg := config.Default()
	cfg.Driver = "sqlite"
	cfg.SQLitePath = filepath.Join(dir, "test.db")
	cfg.DataDir = dir
	st, err := Open(cfg)
	if err != nil {
		t.Fatalf("打开数据库失败: %v", err)
	}
	defer st.Close()

	// 三年级 45 题（数学 30 / 语文 15），四年级 5 题
	for i := 0; i < 30; i++ {
		if err := st.AddQuestion(model.BankQuestion{
			Grade: 3, Subject: "数学", Title: "三年级数学题", Options: []string{"A", "B"}, AnswerIndex: 0,
		}); err != nil {
			t.Fatalf("写入失败: %v", err)
		}
	}
	for i := 0; i < 15; i++ {
		if err := st.AddQuestion(model.BankQuestion{
			Grade: 3, Subject: "语文", Title: "三年级语文题", Options: []string{"A", "B"}, AnswerIndex: 0,
		}); err != nil {
			t.Fatalf("写入失败: %v", err)
		}
	}
	for i := 0; i < 5; i++ {
		if err := st.AddQuestion(model.BankQuestion{
			Grade: 4, Subject: "数学", Title: "四年级数学题", Options: []string{"A", "B"}, AnswerIndex: 0,
		}); err != nil {
			t.Fatalf("写入失败: %v", err)
		}
	}

	if n, err := st.QuestionsCount(3, ""); err != nil || n != 45 {
		t.Fatalf("三年级总数 = %d, err = %v，期望 45", n, err)
	}
	if n, _ := st.QuestionsCount(3, "数学"); n != 30 {
		t.Fatalf("三年级数学 = %d，期望 30", n)
	}
	if n, _ := st.QuestionsCount(0, ""); n != 50 {
		t.Fatalf("全库 = %d，期望 50", n)
	}

	first, err := st.QuestionsPage(3, "", 20, 0)
	if err != nil || len(first) != 20 {
		t.Fatalf("第 1 页 = %d 条, err = %v，期望 20", len(first), err)
	}
	last, err := st.QuestionsPage(3, "", 20, 40)
	if err != nil || len(last) != 5 {
		t.Fatalf("第 3 页 = %d 条, err = %v，期望 5", len(last), err)
	}
	beyond, err := st.QuestionsPage(3, "", 20, 60)
	if err != nil || len(beyond) != 0 {
		t.Fatalf("越界页 = %d 条, err = %v，期望 0", len(beyond), err)
	}

	// 分页之间不应重复
	seen := map[int64]bool{}
	for _, q := range first {
		seen[q.ID] = true
	}
	for _, q := range last {
		if seen[q.ID] {
			t.Fatalf("题目 %d 在第 1 页和第 3 页重复出现", q.ID)
		}
	}

	// 按年级随机抽题必须只返回该年级
	for _, q := range mustRandom(t, st, 3) {
		if q.Grade != 3 {
			t.Fatalf("抽到非三年级题目：grade=%d", q.Grade)
		}
	}

	// 索引应当已建立
	var idx int
	if err := st.db.QueryRow(`SELECT COUNT(1) FROM sqlite_master WHERE type='index' AND name='idx_questions_grade_id'`).Scan(&idx); err != nil || idx != 1 {
		t.Fatalf("索引 idx_questions_grade_id 未建立，count=%d err=%v", idx, err)
	}
}

func mustRandom(t *testing.T, st *Store, grade int) []model.BankQuestion {
	t.Helper()
	got, err := st.RandomQuestions(grade, 3)
	if err != nil {
		t.Fatalf("随机抽题失败: %v", err)
	}
	if len(got) != 3 {
		t.Fatalf("随机抽题返回 %d 条，期望 3", len(got))
	}
	return got
}
