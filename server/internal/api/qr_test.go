package api

import (
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
)

func TestPairPayloadRoundTrip(t *testing.T) {
	base := "http://192.168.1.10:8080"
	payload := pairPayload(base, "123456")

	if !strings.HasPrefix(payload, PairScheme+"?") {
		t.Fatalf("协议前缀不对: %s", payload)
	}
	u, err := url.Parse(payload)
	if err != nil {
		t.Fatalf("生成的二维码内容不是合法 URI: %v", err)
	}
	// url.Parse 会把自定义 scheme 的 host 当成 "pair"，查询参数仍然可读
	q := u.Query()
	if got := q.Get("server"); got != base {
		t.Fatalf("server 参数 = %q, 期望 %q", got, base)
	}
	if got := q.Get("code"); got != "123456" {
		t.Fatalf("code 参数 = %q, 期望 123456", got)
	}
}

// 服务端地址里带端口和路径时也要能正确往返，避免被 QueryEscape 破坏。
func TestPairPayloadEscapesSpecials(t *testing.T) {
	base := "https://family.example.com:8443/guard"
	payload := pairPayload(base, "000001")
	u, _ := url.Parse(payload)
	if got := u.Query().Get("server"); got != base {
		t.Fatalf("server 参数 = %q, 期望 %q", got, base)
	}
}

func TestRequestBaseURL(t *testing.T) {
	cases := []struct {
		name       string
		host       string
		forwarded  string
		fwdHost    string
		tls        bool
		wantPrefix string
	}{
		{name: "直连", host: "192.168.1.10:8080", wantPrefix: "http://192.168.1.10:8080"},
		{name: "反代 https", host: "127.0.0.1:8080", forwarded: "https", fwdHost: "family.example.com", wantPrefix: "https://family.example.com"},
		{name: "多级反代取第一个", host: "127.0.0.1:8080", forwarded: "https, http", fwdHost: "a.com, b.com", wantPrefix: "https://a.com"},
	}

	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			r := httptest.NewRequest("GET", "http://"+c.host+"/console", nil)
			r.Host = c.host
			if c.forwarded != "" {
				r.Header.Set("X-Forwarded-Proto", c.forwarded)
			}
			if c.fwdHost != "" {
				r.Header.Set("X-Forwarded-Host", c.fwdHost)
			}
			if got := requestBaseURL(r); got != c.wantPrefix {
				t.Fatalf("requestBaseURL = %q, 期望 %q", got, c.wantPrefix)
			}
		})
	}
}
