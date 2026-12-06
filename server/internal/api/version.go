package api

import (
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"

	"familyguard/server/internal/model"
)

// maxAPKSize 单个安装包上限。够放正常 APK，又不至于一次上传就把磁盘写满。
const maxAPKSize = 200 << 20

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

// versionRow 在版本记录上补一个「是否为外部链接」标记，供页面区分展示。
type versionRow struct {
	model.AppVersion
	External bool
}

type versionsData struct {
	Site     string
	Title    string
	User     string
	Versions []versionRow
	Error    string
	Page     int
	Pages    int
	Total    int
	Links    []pageLink
}

const versionPageSize = 10

func (s *Server) pageAppVersions(w http.ResponseWriter, r *http.Request, uid int64) {
	name, _ := s.Store.User(uid)
	page := atoiDefault(r.URL.Query().Get("page"), 1)
	total, _ := s.Store.AppVersionsCount()
	pages := pageCount(total, versionPageSize)
	page = clampPage(page, pages)
	list, err := s.Store.AppVersionsPage(versionPageSize, (page-1)*versionPageSize)
	if err != nil {
		http.Error(w, "读取版本列表失败", 500)
		return
	}
	rows := make([]versionRow, 0, len(list))
	for _, v := range list {
		rows = append(rows, versionRow{AppVersion: v, External: strings.HasPrefix(v.URL, "http")})
	}
	data := versionsData{
		Site:     fallbackSite(s.Config.SiteName),
		Title:    "App 版本",
		User:     name,
		Versions: rows,
		Error:    r.URL.Query().Get("error"),
		Page:     page,
		Pages:    pages,
		Total:    total,
		Links:    pageLinks(page, pages, func(n int) string { return fmt.Sprintf("/app-versions?page=%d", n) }),
	}
	if err := s.Templates.tpl.ExecuteTemplate(w, "app_versions.html", data); err != nil {
		http.Error(w, err.Error(), 500)
	}
}

// actionPublishVersion 发布一个客户端版本。
// source=upload 时接收 APK 文件并落盘到上传目录；source=link 时直接保存外部下载地址，
// 不占用服务器空间，适合 APK 放在对象存储 / 自有 CDN 的场景。
func (s *Server) actionPublishVersion(w http.ResponseWriter, r *http.Request, uid int64) {
	// 先卡总量再解析：否则一个超大请求就能把磁盘写满（multipart 只限制驻留内存的部分）。
	r.Body = http.MaxBytesReader(w, r.Body, maxAPKSize)
	if err := r.ParseMultipartForm(8 << 20); err != nil {
		http.Redirect(w, r, "/app-versions?error=表单解析失败或文件过大（上限 200MB）", http.StatusSeeOther)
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

	source := r.FormValue("source")
	if source != "link" {
		source = "upload"
	}

	var (
		downloadURL string
		size        int64
	)
	if source == "link" {
		link := strings.TrimSpace(r.FormValue("downloadUrl"))
		if !validDownloadURL(link) {
			http.Redirect(w, r, "/app-versions?error=下载链接需为 http:// 或 https:// 开头的完整地址", http.StatusSeeOther)
			return
		}
		downloadURL = link
	} else {
		file, header, err := r.FormFile("apk")
		if err != nil {
			http.Redirect(w, r, "/app-versions?error=请选择 APK 文件，或切换到「下载链接」方式", http.StatusSeeOther)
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
		dst, err := os.Create(filepath.Join(s.UploadDir, filename))
		if err != nil {
			http.Redirect(w, r, "/app-versions?error=保存文件失败", http.StatusSeeOther)
			return
		}
		size, err = io.Copy(dst, file)
		dst.Close()
		if err != nil {
			http.Redirect(w, r, "/app-versions?error=写入文件失败", http.StatusSeeOther)
			return
		}
		downloadURL = "/uploads/" + filename
	}

	if _, err := s.Store.AddAppVersion(model.AppVersion{
		Channel:     channel,
		VersionCode: versionCode,
		VersionName: versionName,
		URL:         downloadURL,
		Size:        size,
		Changelog:   changelog,
		Force:       force,
		Enabled:     true,
	}); err != nil {
		http.Redirect(w, r, "/app-versions?error=写入数据库失败", http.StatusSeeOther)
		return
	}
	detail := fmt.Sprintf("%s(%d)", versionName, versionCode)
	if source == "link" {
		detail += " 来源=链接 " + downloadURL
	} else {
		detail += " 来源=上传"
	}
	s.Store.Audit("parent", "app_version_publish", channel, detail, clientIP(r))
	http.Redirect(w, r, "/app-versions", http.StatusSeeOther)
}

// validDownloadURL 只接受 http/https 的绝对地址，避免 javascript: 之类的伪协议。
func validDownloadURL(raw string) bool {
	if raw == "" {
		return false
	}
	u, err := url.Parse(raw)
	if err != nil {
		return false
	}
	if u.Scheme != "http" && u.Scheme != "https" {
		return false
	}
	return u.Host != ""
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
