package api

import (
	"net/http"
	"net/url"
	"strconv"
	"strings"

	qrcode "github.com/skip2/go-qrcode"
)

// PairScheme 是被控端识别的扫码协议前缀。
const PairScheme = "familyguard://pair"

// pairPayload 把「服务端地址 + 配对码」编码成被控端可解析的一串文本。
// 用 URI 而不是纯配对码，是为了让被控端连服务端地址都不用手输。
func pairPayload(base, code string) string {
	return PairScheme + "?server=" + url.QueryEscape(base) + "&code=" + url.QueryEscape(code)
}

// requestBaseURL 推断浏览器当前访问的对外地址。
// 反向代理（Nginx/Caddy）下 r.Host 可能不是公网域名，所以优先看 X-Forwarded-*。
//
// 注意：这几个头是客户端可伪造的，控制台展示的配对地址因此可能被指向别处。
// 部署时把 config.json 的 baseUrl 填上，就会优先用它（见 baseURL）。
func requestBaseURL(r *http.Request) string {
	scheme := "http"
	if r.TLS != nil {
		scheme = "https"
	}
	if p := firstHeaderValue(r.Header.Get("X-Forwarded-Proto")); p != "" {
		scheme = strings.ToLower(p)
	}
	host := r.Host
	if h := firstHeaderValue(r.Header.Get("X-Forwarded-Host")); h != "" {
		host = h
	}
	return scheme + "://" + host
}

func firstHeaderValue(v string) string {
	if v == "" {
		return ""
	}
	return strings.TrimSpace(strings.Split(v, ",")[0])
}

// baseURL 优先用配置里的 baseUrl：这样即使有人伪造 Host / X-Forwarded-Host，
// 控制台展示和二维码里也不会出现攻击者的域名（防止诱导家长配到钓鱼服务器）。
func (s *Server) baseURL(r *http.Request) string {
	if u := strings.TrimSpace(s.Config.BaseURL); u != "" {
		return strings.TrimRight(u, "/")
	}
	return requestBaseURL(r)
}

// handlePairQR 输出配对二维码 PNG，供控制台弹窗展示。
// 尺寸取 480px：手机扫码在 30cm 内都能识别，同时页面不至于太大。
func (s *Server) handlePairQR(w http.ResponseWriter, r *http.Request, uid int64) {
	code, err := s.Store.PairCode(uid)
	if err != nil {
		http.Error(w, "生成配对码失败", http.StatusInternalServerError)
		return
	}
	png, err := qrcode.Encode(pairPayload(s.baseURL(r), code), qrcode.Medium, 480)
	if err != nil {
		http.Error(w, "生成二维码失败", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "image/png")
	// 配对码可能被重置，且图片随请求 Host 变化，不缓存。
	w.Header().Set("Cache-Control", "no-store, max-age=0")
	w.Header().Set("Content-Length", strconv.Itoa(len(png)))
	_, _ = w.Write(png)
}
