package com.family.guard.child.overlay

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.family.guard.MainActivity
import com.family.guard.R
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.LockState
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.BlockReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 系统级拦截面。
 *
 * 为什么不用 Activity：拦截页做成 Activity 时，被拦应用自己的启动流程
 * （隐私协议页 → 引导页 → 主界面）每弹一个页面就把拦截页盖掉一次，
 * 孩子在这几百毫秒里照样能点、能操作。实测就是这个现象：
 * 拦截页明明起来了，屏幕上却是计算器的隐私协议页。
 *
 * TYPE_APPLICATION_OVERLAY 是系统窗口，层级在所有应用之上，
 * 应用无法把它盖住，也点不到它后面的内容 —— 只能是家长输密码、或点「回到桌面」。
 *
 * 有 overlay 权限就用它；没有（家长没给）则退回 Activity 方案，至少不会完全不拦。
 */
object LockOverlay {

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    @Volatile
    private var windowManager: WindowManager? = null
    @Volatile
    private var root: View? = null
    @Volatile
    private var bound: LockState? = null
    /**
     * 已经 post 了「要显示」但主线程还没 addView 完成。
     *
     * 守护循环 400ms 一跳、reassertLock 每跳都问「拦截面在不在」；
     * 如果只认 root，这段空窗期会被判成「不在」，于是每跳都再 post 一次 show，
     * 后一次把前一次刚加上的窗口 remove 掉重新加 —— 屏幕上看就是不停闪烁。
     */
    @Volatile
    private var pending = false
    private var scope: CoroutineScope? = null

    val isShowing: Boolean get() = root != null || pending

    /**
     * 显示（或更新）拦截面。返回 false 表示没有悬浮窗权限，调用方应退回 Activity 方案。
     *
     * WindowManager 只能在主线程动，而调用方（守护服务）跑在后台调度器，
     * 所以这里一律 post 到主线程；返回 true 只代表「会显示」。
     */
    fun show(context: Context, state: LockState): Boolean {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        // 拦截原因没变就只更新文字（应用名/剩余时长会随前台变化），
        // 不重建窗口：重建一次就是一次 remove+addView，孩子看到的是闪一下。
        val same = (root != null || pending) && bound?.reason == state.reason
        bound = state
        if (same) {
            main.post { root?.let { applyContent(it, app, state) } }
            return true
        }
        pending = true
        main.post { showInternal(app, state) }
        return true
    }

    private fun showInternal(app: Context, state: LockState) {
        pending = false
        // post 可能排队多次，落地时再判一次，避免重复 addView
        if (root != null && bound?.reason == state.reason) {
            root?.let { applyContent(it, app, state) }
            return
        }
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        root?.let { runCatching { windowManager?.removeViewImmediate(it) } }
        root = null
        val view = build(app, state)
        val added = runCatching { wm.addView(view, layoutParams(app)) }.isSuccess
        if (!added) return
        windowManager = wm
        root = view
        bound = state
        // 孩子停在拦截页上时不该自动息屏
        view.keepScreenOn = true
    }

    fun hide() {
        pending = false
        main.post {
            val view = root ?: return@post
            root = null
            bound = null
            runCatching { windowManager?.removeViewImmediate(view) }
        }
    }

    private fun layoutParams(context: Context): WindowManager.LayoutParams {
        val type = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            type,
            // 刻意不带 NOT_FOCUSABLE 的反面：拦截面**不抢输入焦点**。
            // 密码用自带数字键盘输入，不需要系统输入法；一旦让悬浮窗参与 IME，
            // Android 会反复挂载/卸载输入法（日志里 onCreate/onDestroy 刷屏），
            // 窗口随之反复 resize —— 这就是「输密码一直闪屏」。
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
    }

    internal fun build(context: Context, state: LockState): View {
        val dark = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bg = if (dark) Color.parseColor("#0B1215") else Color.parseColor("#F6F8F8")
        val fg = if (dark) Color.parseColor("#E8F1F0") else Color.parseColor("#0F172A")
        val subtle = if (dark) Color.parseColor("#9FB3B0") else Color.parseColor("#5C6B69")
        val brand = if (dark) Color.parseColor("#2DD4BF") else Color.parseColor("#0D9488")
        val brandText = if (dark) Color.parseColor("#06201C") else Color.WHITE
        val fill = if (dark) Color.parseColor("#151F23") else Color.parseColor("#EEF2F1")
        val border = if (dark) Color.parseColor("#223034") else Color.parseColor("#E2E8E8")

        val holder = FrameLayout(context).apply {
            setBackgroundColor(bg)
            isClickable = true
            isFocusable = true
            // 吞掉所有触摸：拦截面之后的应用收不到任何点击
            setOnTouchListener { _, _ -> true }
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(context, 22), dp(context, 20), dp(context, 22), dp(context, 20))
        }

        // 锁图标
        val icon = TextView(context).apply {
            text = "\uD83D\uDD12"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            setBackground(roundRect(dp(context, 30).toFloat(), dp(context, 60), tint(brand, 0.12f), 0f, 0))
            layoutParams = LinearLayout.LayoutParams(dp(context, 60), dp(context, 60))
        }
        column.addView(icon)

        val title = TextView(context).apply {
            text = context.getString(R.string.child_lock_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(fg)
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 10), 0, 0)
        }
        column.addView(title)

        val reason = TextView(context).apply {
            text = reasonText(context, state.reason)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(subtle)
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 4), 0, 0)
        }
        column.addView(reason)

        val appText = TextView(context).apply {
            text = context.getString(R.string.child_lock_app, state.label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(subtle)
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 2), 0, 0)
        }
        column.addView(appText)

        val remaining = TextView(context).apply {
            text = remainingLine(context, state)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(brand)
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 6), 0, 0)
        }
        column.addView(remaining)

        val pinLabel = TextView(context).apply {
            text = context.getString(R.string.lock_pin_label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(subtle)
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 12), 0, dp(context, 6))
        }
        column.addView(pinLabel)

        // 输入状态必须跟着**这一个**界面走，不能放在 object 字段里：
        // 拦截页 Activity 启动慢时，350ms 后悬浮层会先顶上，随后 Activity 才建好；
        // 之前后建的那个会把共用的 pinValue 覆盖掉，家长在最上面的悬浮层输密码，
        // 点「确定」读到的却是被盖住那层的空密码 —— 表现就是「点了没反应」。
        val pin = StringBuilder()
        val maxDigits = 6
        // 错误提示先建好（位置在键盘下面，见下方 addView），供 refreshPin 就地清空
        val error = TextView(context).apply {
            text = ""
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor(if (dark) "#F87171" else "#DC2626"))
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 4), 0, 0)
        }

        val display = TextView(context).apply {
            text = ""
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(fg)
            letterSpacing = 0.3f
            gravity = Gravity.CENTER
            setBackground(roundRect(dp(context, 12).toFloat(), 0, fill, dp(context, 1).toFloat(), border))
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 46),
            ).apply { topMargin = dp(context, 2) }
        }
        column.addView(display)

        // 自带数字键盘：不依赖系统输入法，也就不会有 IME 反复挂载导致的闪屏
        fun refreshPin() {
            display.text = if (pin.isEmpty()) "" else "●".repeat(pin.length)
            error.text = ""
        }
        fun press(digit: Char) {
            if (pin.length >= maxDigits) return
            pin.append(digit)
            refreshPin()
        }
        fun backspace() {
            if (pin.isNotEmpty()) pin.deleteCharAt(pin.length - 1)
            refreshPin()
        }

        val keypad = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(context, 8) }
        }
        fun keyRow(keys: List<Pair<String, () -> Unit>>) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            keys.forEach { (label, action) ->
                val b = Button(context).apply {
                    text = label
                    isAllCaps = false
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setTextColor(fg)
                    setBackground(roundRect(dp(context, 12).toFloat(), 0, fill, 0f, 0))
                    layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 1f).apply {
                        setMargins(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
                    }
                    setOnClickListener { action() }
                }
                row.addView(b)
            }
            keypad.addView(row)
        }
        listOf('1', '2', '3').let { d -> keyRow(d.map { "$it" to { press(it) } }) }
        listOf('4', '5', '6').let { d -> keyRow(d.map { "$it" to { press(it) } }) }
        listOf('7', '8', '9').let { d -> keyRow(d.map { "$it" to { press(it) } }) }
        keyRow(listOf(
            context.getString(R.string.lock_key_clear) to { pin.clear(); refreshPin() },
            "0" to { press('0') },
            "←" to { backspace() },
        ))
        column.addView(keypad)

        column.addView(error)

        val confirm = Button(context).apply {
            text = context.getString(R.string.action_confirm)
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(brandText)
            setBackground(roundRect(dp(context, 14).toFloat(), 0, brand, 0f, 0))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 46),
            ).apply { topMargin = dp(context, 12) }
            setOnClickListener { submitPin(context, state, pin, error) }
        }
        column.addView(confirm)

        val home = Button(context).apply {
            text = context.getString(R.string.lock_action_home)
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(brand)
            setBackground(roundRect(dp(context, 14).toFloat(), 0, fill, 0f, 0))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 44),
            ).apply { topMargin = dp(context, 8) }
            setOnClickListener {
                // 关键顺序：先回桌面，悬浮层继续盖着。
                // 桌面要 200~500ms 才真正显示，这里若立刻撤层，就会露出被拦的应用闪一下。
                // 无障碍确认前台变成桌面后清锁撤层；tick 里有超时兜底。
                GuardRuntime.awaitingHome = true
                if (!runCatching { GuardRuntime.goHome() }.getOrDefault(false)) {
                    // 无障碍不可用：退回旧行为，至少能退出去
                    GuardRuntime.awaitingHome = false
                    GuardRuntime.clearLock()
                    hide()
                }
            }
        }
        column.addView(home)

        // 答题入口只出现在「今天的时间用完」：禁用/宵禁/系统保护都是家长的硬性决定
        if (state.canQuiz) {
            val quiz = Button(context).apply {
                text = context.getString(R.string.lock_action_quiz, state.passMinutes)
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(brandText)
                setBackground(roundRect(dp(context, 14).toFloat(), 0, Color.parseColor(if (dark) "#FBBF24" else "#F59E0B"), 0f, 0))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(context, 44),
                ).apply { topMargin = dp(context, 8) }
                setOnClickListener { openQuiz(context) }
            }
            column.addView(quiz)
        }

        val hint = TextView(context).apply {
            text = context.getString(R.string.lock_pin_hint, 5)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(subtle)
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 10), 0, 0)
        }
        column.addView(hint)

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        holder.addView(
            scroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        // 状态栏高度补白，避免标题被状态栏压住。
        // 这里不用 WindowInsets：悬浮窗拿到的 inset 在部分 ROM 上是 0。
        val statusBar = statusBarHeight(context)
        column.setPadding(dp(context, 28), dp(context, 32) + statusBar, dp(context, 28), dp(context, 40))
        return holder
    }

    /** 状态变化（剩余时间、原因）时只更新文字，不重建窗口，避免闪烁。 */
    private fun applyContent(view: View, context: Context, state: LockState) {
        val column = ((view as? FrameLayout)?.getChildAt(0) as? ScrollView)?.getChildAt(0) as? LinearLayout
            ?: return
        // 索引：0 图标 1 标题 2 原因 3 应用名 4 剩余时间
        // 只在文字真的变了才 setText：守护循环 400ms 一跳，每跳都重设一次会不停重绘
        fun update(index: Int, value: String) {
            val tv = column.getChildAt(index) as? TextView ?: return
            if (tv.text?.toString() != value) tv.text = value
        }
        update(2, reasonText(context, state.reason))
        update(3, context.getString(R.string.child_lock_app, state.label))
        update(4, remainingLine(context, state))
    }

    private fun submitPin(context: Context, state: LockState, pinInput: StringBuilder, error: TextView?) {
        val pin = pinInput.toString()
        if (pin.isBlank()) return
        if (scope == null) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        }
        scope?.launch {
            val policy = withContext(Dispatchers.IO) {
                runCatching { ServiceLocator.repository.cachedPolicy() }.getOrNull()
            }
            if (policy == null || !policy.pinMatches(pin)) {
                error?.text = context.getString(R.string.lock_pin_error)
                pinInput.clear()
                return@launch
            }
            val key = if (state.globalPass || state.pkg == GuardEnforcer.GLOBAL_PASS) {
                GuardEnforcer.GLOBAL_PASS
            } else {
                state.pkg
            }
            runCatching {
                ServiceLocator.repository.grantPass(key, PIN_GRANT_MINUTES)
                GuardEnforcer.releasePackage(key)
            }
            GuardRuntime.clearLock()
            hide()
        }
    }

    private fun openQuiz(context: Context) {
        hide()
        runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(GuardEnforcer.EXTRA_LOCK, true)
                putExtra("extra_quiz", true)
            }
            context.startActivity(intent)
        }
    }

    private fun reasonText(context: Context, reason: BlockReason): String = when (reason) {
        BlockReason.APP_LOCKED -> context.getString(R.string.lock_reason_locked)
        BlockReason.APP_LIMIT -> context.getString(R.string.lock_reason_app_time)
        BlockReason.DAILY_LIMIT -> context.getString(R.string.lock_reason_time)
        BlockReason.BEDTIME -> context.getString(R.string.lock_reason_bedtime)
        BlockReason.LOCKED_BY_PARENT -> context.getString(R.string.lock_reason_parent)
        BlockReason.SCHEDULE -> context.getString(R.string.lock_reason_schedule)
        BlockReason.SYSTEM_PROTECTED -> context.getString(R.string.lock_reason_system)
    }

    private fun remainingLine(context: Context, state: LockState): String {
        if (state.reason == BlockReason.APP_LOCKED ||
            state.reason == BlockReason.LOCKED_BY_PARENT ||
            state.reason == BlockReason.SYSTEM_PROTECTED ||
            state.reason == BlockReason.BEDTIME
        ) {
            return ""
        }
        return context.getString(R.string.lock_remaining, minutes(state.remainingMinutes))
    }

    private fun minutes(value: Int): String = if (value <= 0) "0 分钟" else "$value 分钟"

    private fun roundRect(radius: Float, size: Int, fill: Int, stroke: Float, strokeColor: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fill)
            if (stroke > 0f) setStroke(stroke.toInt(), strokeColor)
            if (size > 0) setSize(size, size)
        }

    private fun tint(color: Int, alpha: Float): Int =
        Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun statusBarHeight(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else dp(context, 24)
    }

    private const val PIN_GRANT_MINUTES = 5
}
