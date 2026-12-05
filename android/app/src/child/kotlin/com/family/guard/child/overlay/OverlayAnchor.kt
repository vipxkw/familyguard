package com.family.guard.child.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * 防冻结锚点：一个 1×1 像素、全透明、不可触摸、不可聚焦的悬浮窗，常驻即可。
 *
 * 为什么需要它（真机实测 + 反编译 MIUI 系统代码确认）：
 * MIUI 的省电冻结模块（Greeze / AurogonImmobulusMode）有一个「启动模式」——
 * 每当**普通应用**（uid ≥ 10000，如日历、计算器、游戏）被切到前台，
 * 它就把后台应用整批写进 cgroup freezer **冻结 3 秒**（TIME_LAUNCH_MODE_TIMEOUT = 3000ms），
 * 给被启动的应用让出 CPU。日志特征：
 *
 *   LM FZ [10256] uid = [ ... 10259 ... ]        ← 10256=日历，10259=本应用，被冻结
 *   LM timeout THAW uid = [ ... 10259 ... ]      ← 3 秒后解冻
 *
 * 进程被冻结期间拿不到任何 CPU：无障碍事件堆在队列里、守护轮询停摆、拦截页也起不来；
 * 解冻的一瞬间事件才被处理，于是「点了应用 → 整整 3 秒后才拦」，且每次都恰好 3 秒。
 * 这与事件投递、权限弹窗、判定耗时都无关——判定本身只要十几毫秒。
 *
 * 为什么「设置 / 便签」不受影响：设置的 uid 是 1000，系统对 uid < 10000 的应用
 * 不触发启动模式冻结（notifyResumeTopActivity 里先判 UserHandle.isApp），所以它们很快。
 *
 * 豁免条件（triggerLaunchModeAction 逐个检查）：其中一条是
 * `mOnWindowsAppList` 包含该 uid —— 这个列表由 WindowManagerService.getAppsOnWindowsStatus()
 * 生成，规则是「窗口在屏幕上，**或者**窗口的 appOp 是 SYSTEM_ALERT_WINDOW」。
 * 也就是说：**只要本进程挂着一个 TYPE_APPLICATION_OVERLAY 窗口，无论多小多透明，
 * 就不会被启动模式冻结。** 这里的锚点窗口就是为此存在的，没有任何界面作用。
 *
 * 没有悬浮窗权限时锚点挂不上，此时行为退回到「MIUI 上慢 3 秒」，其余功能不受影响。
 */
object OverlayAnchor {

    private const val TAG = "GuardAnchor"
    private const val RETRY_INTERVAL_MS = 5_000L

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var view: View? = null

    @Volatile
    private var pending = false

    @Volatile
    private var lastAttemptAt = 0L

    /** 锚点窗口是否已经挂上（或马上挂上）。 */
    val isAttached: Boolean get() = view != null

    /** 挂上锚点。幂等，可在任何线程调用；没有悬浮窗权限时什么也不做。 */
    fun ensure(context: Context) {
        if (view != null || pending) return
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return
        // 添加失败时别每 400ms 重试一次刷屏
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastAttemptAt < RETRY_INTERVAL_MS) return
        lastAttemptAt = now
        pending = true
        main.post { attach(app) }
    }

    /** 解除管控时撤掉锚点，别在手机上留任何东西。 */
    fun remove() {
        pending = false
        lastAttemptAt = android.os.SystemClock.uptimeMillis()
        main.post {
            val v = view ?: return@post
            view = null
            runCatching {
                (v.context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                    ?.removeViewImmediate(v)
            }
        }
    }

    private fun attach(app: Context) {
        pending = false
        if (view != null) return
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val anchor = View(app).apply {
            alpha = 0f
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) {
                    // 窗口被系统收走时自动补挂（进程被杀则由下次启动的 init 再挂）
                    if (view === v) {
                        view = null
                        lastAttemptAt = 0L
                        ensure(app)
                    }
                }
            })
        }
        val result = runCatching { wm.addView(anchor, layoutParams()) }
        if (result.isSuccess) {
            view = anchor
            Log.i(TAG, "防冻结锚点已挂上：本进程不再被 MIUI 启动模式冻结")
        } else {
            Log.w(TAG, "防冻结锚点挂载失败", result.exceptionOrNull())
        }
    }

    private fun layoutParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            setTitle("FamilyGuardAnchor")
        }
}
