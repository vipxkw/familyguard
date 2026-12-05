package com.family.guard.child.ui.gate

import android.os.Bundle
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.overlay.LockOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 拦截页（Activity 版）。
 *
 * 为什么需要它：悬浮窗盖不住 MIUI 的启动动画——手指点图标后系统会播一段
 * 「图标放大铺满屏幕」的动画，动画层在悬浮窗之上，所以那几秒画面上是动画/白屏，
 * 悬浮窗其实早就在下面等着了，用户却以为「3 秒后才拦」。
 *
 * Activity 一出现就会打断这段动画，画面直接变拦截页。代价是 MIUI 会限制
 * 「从后台启动 Activity」，需要家长在权限里允许「后台弹出界面」；
 * 起不来时由调用方回退到悬浮窗方案（见 GuardEnforcer.showLockUi）。
 */
class LockGateActivity : android.app.Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = GuardRuntime.lockState.value
        if (state == null) {
            finish()
            return
        }
        GuardRuntime.setLockVisible(true)
        val t0 = android.os.SystemClock.elapsedRealtime()
        val content = LockOverlay.build(this, state)
        val t1 = android.os.SystemClock.elapsedRealtime()
        setContentView(content)
        android.util.Log.i("GuardSecret", "Activity 构建耗时=${t1 - t0}ms")
        // 锁被解除（密码正确 / 家长指令 / 回到桌面）时自动关闭
        scope.launch {
            GuardRuntime.lockState.collect { current ->
                if (current == null) finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        GuardRuntime.setLockVisible(true)
    }

    /**
     * 本页真正上屏（拿到窗口焦点）时撤掉兜底的悬浮层。
     * 启动慢时 showLockUi 在 350ms 后会先用悬浮层顶上，本页随后才建好；
     * 两个拦截页叠着，输入状态各算各的，必须只留一个。
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isFinishing && LockOverlay.isShowing) LockOverlay.hide()
    }

    override fun onPause() {
        GuardRuntime.setLockVisible(false)
        super.onPause()
    }

    @Deprecated("拦截页不提供返回键退出：要么输密码，要么走「回到桌面」按钮")
    override fun onBackPressed() {
        // 返回键退到桌面，而不是放行被拦的应用
        GuardRuntime.awaitingHome = true
        if (!GuardRuntime.goHome()) {
            GuardRuntime.awaitingHome = false
            GuardRuntime.clearLock()
            finish()
        }
    }

    override fun onDestroy() {
        GuardRuntime.setLockVisible(false)
        scope.cancel()
        super.onDestroy()
    }
}
