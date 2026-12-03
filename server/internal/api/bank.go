package api

import (
	"encoding/csv"
	"encoding/json"
	"net/http"
	"strconv"
	"strings"

	"familyguard/server/internal/model"
)

// gradeName 1=一年级 … 12=高三
func gradeName(grade int) string {
	names := []string{"", "一年级", "二年级", "三年级", "四年级", "五年级", "六年级",
		"初一", "初二", "初三", "高一", "高二", "高三"}
	if grade < 1 || grade > len(names)-1 {
		return "未设置"
	}
	return names[grade]
}

type questionsData struct {
	Site       string
	Title      string
	User       string
	Grade      int
	GradeLabel string
	Subject    string
	Subjects   []string
	Counts     map[string]int
	Total      int
	Questions  []model.BankQuestion
	Error      string
}

type coverageData struct {
	Site       string
	Title      string
	User       string
	Grades     []int
	Subjects   []string
	Matrix     map[int]map[string]int
	Totals     map[string]int
	Target     int
	GrandTotal int
}

func (s *Server) pageCoverage(w http.ResponseWriter, r *http.Request, uid int64) {
	name, _ := s.Store.User(uid)
	matrix, err := s.Store.Coverage()
	if err != nil {
		http.Error(w, "读取覆盖数据失败", 500)
		return
	}
	totals, _ := s.Store.SubjectCounts()
	total, _ := s.Store.QuestionCount()
	data := coverageData{
		Site:       fallbackSite(s.Config.SiteName),
		Title:      "题库覆盖",
		User:       name,
		Grades:     []int{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12},
		Subjects:   []string{"语文", "数学", "英语", "历史", "地理", "物理", "化学", "生物", "政治"},
		Matrix:     matrix,
		Totals:     totals,
		Target:     200,
		GrandTotal: total,
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "coverage.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

func (s *Server) pageQuestions(w http.ResponseWriter, r *http.Request, uid int64) {
	name, _ := s.Store.User(uid)
	grade := atoiDefault(r.URL.Query().Get("grade"), 0)
	subject := strings.TrimSpace(r.URL.Query().Get("subject"))
	list, err := s.Store.Questions(grade, subject)
	if err != nil {
		http.Error(w, "读取题库失败", 500)
		return
	}
	total, _ := s.Store.QuestionCount()
	counts, _ := s.Store.SubjectCounts()
	label := "全部年级"
	if grade > 0 {
		label = gradeName(grade)
	}
	if subject != "" {
		label += " · " + subject
	}
	data := questionsData{
		Site:       fallbackSite(s.Config.SiteName),
		Title:      "题库",
		User:       name,
		Grade:      grade,
		GradeLabel: label,
		Subject:    subject,
		Subjects:   []string{"语文", "数学", "英语", "历史", "地理", "物理", "化学", "生物", "政治"},
		Counts:     counts,
		Total:      total,
		Questions:  list,
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "questions.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

func (s *Server) actionAddQuestion(w http.ResponseWriter, r *http.Request, uid int64) {
	_ = r.ParseForm()
	grade := atoiDefault(r.FormValue("grade"), 6)
	var options []string
	for _, key := range []string{"option1", "option2", "option3", "option4"} {
		if v := strings.TrimSpace(r.FormValue(key)); v != "" {
			options = append(options, v)
		}
	}
	title := strings.TrimSpace(r.FormValue("title"))
	if title == "" || len(options) < 2 {
		http.Redirect(w, r, "/questions?grade="+strconv.Itoa(grade)+"&error=1", http.StatusSeeOther)
		return
	}
	answer := atoiDefault(r.FormValue("answer"), 0)
	if answer < 0 || answer >= len(options) {
		answer = 0
	}
	q := model.BankQuestion{
		Grade:       grade,
		Subject:     orDefault(r.FormValue("subject"), "综合"),
		Title:       title,
		Options:     options,
		AnswerIndex: answer,
	}
	if err := s.Store.AddQuestion(q); err != nil {
		http.Error(w, "添加失败："+err.Error(), 500)
		return
	}
	s.Store.Audit("parent", "question_add", gradeName(grade), title, clientIP(r))
	s.Hub.Broadcast(map[string]any{"type": "sync"})
	http.Redirect(w, r, "/questions?grade="+strconv.Itoa(grade), http.StatusSeeOther)
}

func (s *Server) actionImportQuestions(w http.ResponseWriter, r *http.Request, uid int64) {
	_ = r.ParseForm()
	raw := strings.TrimSpace(r.FormValue("json"))
	if raw == "" {
		http.Redirect(w, r, "/questions", http.StatusSeeOther)
		return
	}
	var items []model.BankQuestion
	if strings.HasPrefix(raw, "[") {
		if err := json.Unmarshal([]byte(raw), &items); err != nil {
			http.Error(w, "JSON 解析失败："+err.Error(), 400)
			return
		}
	} else {
		parsed, err := parseQuestionCSV(raw)
		if err != nil {
			http.Error(w, "CSV 解析失败："+err.Error(), 400)
			return
		}
		items = parsed
	}
	added := 0
	for _, q := range items {
		if q.Title == "" || len(q.Options) < 2 || q.Grade < 1 || q.Grade > 12 {
			continue
		}
		if q.AnswerIndex < 0 || q.AnswerIndex >= len(q.Options) {
			q.AnswerIndex = 0
		}
		if q.Subject == "" {
			q.Subject = "综合"
		}
		if err := s.Store.AddQuestion(q); err == nil {
			added++
		}
	}
	s.Store.Audit("parent", "question_import", "", "导入 "+strconv.Itoa(added)+" 题", clientIP(r))
	s.Hub.Broadcast(map[string]any{"type": "sync"})
	http.Redirect(w, r, "/questions", http.StatusSeeOther)
}

// parseQuestionCSV 支持 Excel 导出的 CSV：
// grade,subject,edition,title,option1,option2,option3,option4,answerIndex
func parseQuestionCSV(raw string) ([]model.BankQuestion, error) {
	reader := csv.NewReader(strings.NewReader(raw))
	reader.FieldsPerRecord = -1
	records, err := reader.ReadAll()
	if err != nil {
		return nil, err
	}
	var out []model.BankQuestion
	for i, row := range records {
		if len(row) < 9 {
			continue
		}
		if i == 0 {
			first := strings.TrimSpace(strings.ToLower(row[0]))
			if first == "grade" || first == "年级" {
				continue
			}
		}
		grade, err := strconv.Atoi(strings.TrimSpace(row[0]))
		if err != nil {
			continue
		}
		answer, err := strconv.Atoi(strings.TrimSpace(row[8]))
		if err != nil {
			continue
		}
		var options []string
		for _, cell := range row[4:8] {
			if v := strings.TrimSpace(cell); v != "" {
				options = append(options, v)
			}
		}
		out = append(out, model.BankQuestion{
			Grade:       grade,
			Subject:     strings.TrimSpace(row[1]),
			Edition:     strings.TrimSpace(row[2]),
			Title:       strings.TrimSpace(row[3]),
			Options:     options,
			AnswerIndex: answer,
		})
	}
	return out, nil
}

// downloadQuestionTemplate 下载 CSV 模板，方便按教材批量整理后导入。
func (s *Server) downloadQuestionTemplate(w http.ResponseWriter, r *http.Request, uid int64) {
	w.Header().Set("Content-Type", "text/csv; charset=utf-8")
	w.Header().Set("Content-Disposition", "attachment; filename=question-template.csv")
	_, _ = w.Write([]byte("\ufeffgrade,subject,edition,title,option1,option2,option3,option4,answerIndex\n" +
		"3,数学,人教版2024,6 × 7 = ?,42,36,48,54,0\n" +
		"3,语文,统编版2024,“春”的部首是？,日,三,人,大,0\n"))
}

func (s *Server) actionDeleteQuestion(w http.ResponseWriter, r *http.Request, uid int64) {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	_ = r.ParseForm()
	_ = s.Store.DeleteQuestion(id)
	s.Store.Audit("parent", "question_delete", strconv.FormatInt(id, 10), "", clientIP(r))
	s.Hub.Broadcast(map[string]any{"type": "sync"})
	http.Redirect(w, r, "/questions?grade="+r.FormValue("grade"), http.StatusSeeOther)
}

func (s *Server) actionToggleQuestion(w http.ResponseWriter, r *http.Request, uid int64) {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	_ = r.ParseForm()
	enabled := r.FormValue("enabled") == "1"
	_ = s.Store.SetQuestionEnabled(id, enabled)
	s.Hub.Broadcast(map[string]any{"type": "sync"})
	http.Redirect(w, r, "/questions?grade="+r.FormValue("grade"), http.StatusSeeOther)
}

// actionAppRule 从「已安装应用」列表一键生成规则，避免手抄包名。
func (s *Server) actionAppRule(w http.ResponseWriter, r *http.Request, uid int64) {
	dev, err := s.Store.Device(r.PathValue("id"))
	if err != nil || dev.UserID != uid {
		http.NotFound(w, r)
		return
	}
	_ = r.ParseForm()
	pkg := strings.TrimSpace(r.FormValue("pkg"))
	label := strings.TrimSpace(r.FormValue("label"))
	action := r.FormValue("action")
	if pkg == "" {
		http.Redirect(w, r, "/devices/"+dev.ID+"#apps", http.StatusSeeOther)
		return
	}
	policy, _ := s.Store.Policy(dev.ID)

	removeBlocked := func() {
		var kept []string
		for _, p := range policy.BlockedPackages {
			if p != pkg {
				kept = append(kept, p)
			}
		}
		policy.BlockedPackages = kept
	}
	upsertRule := func(locked bool, minutes int) {
		found := false
		for i := range policy.Rules {
			if policy.Rules[i].Package == pkg {
				policy.Rules[i].Locked = locked
				if minutes >= 0 {
					policy.Rules[i].DailyLimitMinutes = minutes
				}
				if label != "" {
					policy.Rules[i].Label = label
				}
				found = true
			}
		}
		if !found {
			policy.Rules = append(policy.Rules, model.AppRule{
				Package:           pkg,
				Label:             label,
				DailyLimitMinutes: minutes,
				Locked:            locked,
			})
		}
	}

	switch action {
	case "block":
		removeBlocked()
		policy.BlockedPackages = append(policy.BlockedPackages, pkg)
	case "lock":
		removeBlocked()
		upsertRule(true, -1)
	case "limit30":
		removeBlocked()
		upsertRule(false, 30)
	case "clear":
		removeBlocked()
		var kept []model.AppRule
		for _, rule := range policy.Rules {
			if rule.Package != pkg {
				kept = append(kept, rule)
			}
		}
		policy.Rules = kept
	}
	policy.Version++
	if err := s.Store.SavePolicy(dev.ID, policy); err != nil {
		http.Error(w, "保存失败", 500)
		return
	}
	s.Store.AddEvent(dev.ID, "policy", pkg, "应用规则变更："+action)
	s.Store.Audit("parent", "app_rule:"+action, dev.Name, pkg, clientIP(r))
	s.Hub.Publish(dev.ID, map[string]any{"type": "sync"})
	http.Redirect(w, r, "/devices/"+dev.ID+"#apps", http.StatusSeeOther)
}
