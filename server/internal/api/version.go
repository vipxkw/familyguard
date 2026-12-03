package api

import (
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"

	"familyguard/server/internal/model"
)

// handleLatestAppVersion 供家长端 / 孩子端检查更新，无需登录。
func (s *Server) handleLatestAppVersion(w http.ResponseWriter, r *http.Request) {
	if !s.ready() {
		writeError(w, 503, "系统尚未初始化")
		return
	}
	channel := r.URL.Query().Get("channel")
	if channel != "parent" {
		channel = "child"
	}
	v, err := s.Store.LatestAppVersion(channel)
	if err != nil {
		writeJSON(w, 200, map[string]any{"hasUpdate": false})
		return
	}
	writeJSON(w, 200, map[string]any{
		"hasUpdate":   true,
		"channel":     v.Channel,
		"versionCode": v.VersionCode,
		"versionName": v.VersionName,
		"url":         v.URL,
		"size":        v.Size,
		"changelog":   v.Changelog,
		"force":       v.Force,
	})
}

type versionsData struct {
	Site     string
	Title    string
	User     string
	Versions []model.AppVersion
	Error    string
}

func (s *Server) pageAppVersions(w http.ResponseWriter, r *http.Request, uid int64) {
	name, _ := s.Store.User(uid)
	list, err := s.Store.AppVersions()
	if err != nil {
		http.Error(w, "读取版本列表失败", 500)
		return
	}
	data := versionsData{
		Site:     fallbackSite(s.Config.SiteName),
		Title:    "App 版本",
		User:     name,
		Versions: list,
		Error:    r.URL.Query().Get("error"),
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "app_versions.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

func (s *Server) actionUploadVersion(w http.ResponseWriter, r *http.Request, uid int64) {
	if err := r.ParseMultipartForm(64 << 20); err != nil {
		http.Redirect(w, r, "/app-versions?error=表单解析失败", http.StatusSeeOther)
		return
	}
	channel := r.FormValue("channel")
	if channel != "parent" {
		channel = "child"
	}
	versionCode := atoiDefault(r.FormValue("versionCode"), 0)
	versionName := strings.TrimSpace(r.FormValue("versionName"))
	changelog := strings.TrimSpace(r.FormValue("changelog"))
	force := r.FormValue("force") == "on"
	if versionCode <= 0 || versionName == "" {
		http.Redirect(w, r, "/app-versions?error=版本号与版本名必填", http.StatusSeeOther)
		return
	}

	file, header, err := r.FormFile("apk")
	if err != nil {
		http.Redirect(w, r, "/app-versions?error=请选择 APK 文件", http.StatusSeeOther)
		return
	}
	defer file.Close()
	if !strings.HasSuffix(strings.ToLower(header.Filename), ".apk") {
		http.Redirect(w, r, "/app-versions?error=只接受 .apk 文件", http.StatusSeeOther)
		return
	}

	if err := os.MkdirAll(s.UploadDir, 0o755); err != nil {
		http.Redirect(w, r, "/app-versions?error=创建上传目录失败", http.StatusSeeOther)
		return
	}
	filename := fmt.Sprintf("%s-%d.apk", channel, versionCode)
	path := filepath.Join(s.UploadDir, filename)
	dst, err := os.Create(path)
	if err != nil {
		http.Redirect(w, r, "/app-versions?error=保存文件失败", http.StatusSeeOther)
		return
	}
	size, copyErr := io.Copy(dst, file)
	dst.Close()
	if copyErr != nil {
		http.Redirect(w, r, "/app-versions?error=写入文件失败", http.StatusSeeOther)
		return
	}

	_, err = s.Store.AddAppVersion(model.AppVersion{
		Channel:     channel,
		VersionCode: versionCode,
		VersionName: versionName,
		URL:         "/uploads/" + filename,
		Size:        size,
		Changelog:   changelog,
		Force:       force,
		Enabled:     true,
	})
	if err != nil {
		http.Redirect(w, r, "/app-versions?error=写入数据库失败", http.StatusSeeOther)
		return
	}
	s.Store.Audit("parent", "app_version_upload", channel, fmt.Sprintf("%s(%d)", versionName, versionCode), clientIP(r))
	http.Redirect(w, r, "/app-versions", http.StatusSeeOther)
}

func (s *Server) actionDeleteVersion(w http.ResponseWriter, r *http.Request, uid int64) {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	_ = s.Store.DeleteAppVersion(id)
	s.Store.Audit("parent", "app_version_delete", strconv.FormatInt(id, 10), "", clientIP(r))
	http.Redirect(w, r, "/app-versions", http.StatusSeeOther)
}
