package store

import (
	"path/filepath"
	"testing"

	"familyguard/server/internal/config"
)

// 配对码：随机生成、配对后能换发新的、旧码立刻失效。
func TestRotatePairCode(t *testing.T) {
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

	if err := st.CreateAdmin("parent", "secret123", "家长"); err != nil {
		t.Fatalf("创建账号失败: %v", err)
	}
	uid, err := st.UserIDByUsername("parent")
	if err != nil {
		t.Fatalf("读账号失败: %v", err)
	}

	first, err := st.PairCode(uid)
	if err != nil {
		t.Fatalf("生成配对码失败: %v", err)
	}
	if len(first) != 6 {
		t.Fatalf("配对码应为 6 位，实际 %q", first)
	}
	// 同一个账号在没有换发之前应当稳定
	if again, _ := st.PairCode(uid); again != first {
		t.Fatalf("配对码不应自己变化: %q -> %q", first, again)
	}

	rotated, err := st.RotatePairCode(uid)
	if err != nil {
		t.Fatalf("换发失败: %v", err)
	}
	if rotated == first {
		t.Fatal("换发后应该是一个新码")
	}
	var uid2 int64
	if err := st.LookupPairCode(first, &uid2); err == nil {
		t.Fatal("旧码换发后应该失效")
	}
	if err := st.LookupPairCode(rotated, &uid2); err != nil || uid2 != uid {
		t.Fatalf("新码应该能查到账号: err=%v uid=%d", err, uid2)
	}
}
