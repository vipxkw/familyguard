package api

import "testing"

// 配对码 / 登录口令都只有几位，限速是唯一的防线：
// 这里守住「够次数就拦、别的 IP 不受影响、成功后清零、过窗口自动解禁」四条。
func TestFailLimiter(t *testing.T) {
	const limit = 10
	l := newFailLimiter(limit)
	const ip = "1.2.3.4"
	now := int64(1_000_000)

	for i := 0; i < limit; i++ {
		if l.blocked(ip, now) {
			t.Fatalf("第 %d 次尝试就被拦了，上限应该是 %d", i+1, limit)
		}
		l.fail(ip, now)
	}
	if !l.blocked(ip, now) {
		t.Fatalf("失败 %d 次之后应该拦截", limit)
	}
	if l.blocked("5.6.7.8", now) {
		t.Fatal("别的 IP 不该被牵连")
	}

	l.reset(ip)
	if l.blocked(ip, now) {
		t.Fatal("reset 之后应该恢复")
	}

	l.fail(ip, now)
	if l.blocked(ip, now+l.window+1) {
		t.Fatal("超过时间窗口后应该自动解禁")
	}
}
