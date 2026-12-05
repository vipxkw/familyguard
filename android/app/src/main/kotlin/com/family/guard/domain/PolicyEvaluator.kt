package com.family.guard.domain

import com.family.guard.domain.model.BlockReason
import com.family.guard.domain.model.Decision
import com.family.guard.domain.model.Policy
import com.family.guard.domain.model.UsageSnapshot
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 纯函数形式的管控判定，没有 Android 依赖，方便单元测试与离线执行。
 *
 * 优先级：
 * 时段白名单 > 单应用放行 > 禁用 > 封禁 > 系统设置/安装器保护 > 宵禁 > 全局放行 > 全局限额 > 单应用限额
 *
 * 五点必须记住：
 * 1. 时段白名单排最前，学习时段不能用答题奖励绕开；
 * 2. 「单应用放行」（家长在该应用锁定页输密码）必须早于「禁用 / 封禁」，
 *    否则密码输完下一次判定又被拦回去 —— 页面写着「可输密码打开」却打不开；
 * 3. 「系统设置/安装器保护」必须晚于「单应用放行」、早于「全局放行」：
 *    家长输密码可以进设置，孩子答题换来的时间不行 —— 否则等于用奖励时间拆管控本身；
 * 4. 「宵禁」必须早于「全局放行」：夜里答题不该换来继续玩的时间；
 * 5. 「全局放行」（额度用完答题换来的时间）必须晚于「禁用 / 封禁」，
 *    否则孩子答一道题就能把家长禁掉的应用打开。
 */
object PolicyEvaluator {

    fun parseTime(raw: String, fallback: LocalTime): LocalTime =
        runCatching { LocalTime.parse(raw) }.getOrDefault(fallback)

    fun isBedtime(policy: Policy, now: LocalTime): Boolean {
        // 家长关掉宵禁开关时，服务端把起止时间存成空字符串，这里必须当作「没有宵禁」，
        // 不能落到默认值上，否则关了还在锁屏。
        if (policy.bedtimeStart.isBlank() || policy.bedtimeEnd.isBlank()) return false
        val start = parseTime(policy.bedtimeStart, LocalTime.of(21, 30))
        val end = parseTime(policy.bedtimeEnd, LocalTime.of(7, 0))
        if (start == end) return false
        return if (start.isBefore(end)) {
            !now.isBefore(start) && now.isBefore(end)
        } else {
            !now.isBefore(start) || now.isBefore(end)
        }
    }

    fun remainingDaily(policy: Policy, usage: UsageSnapshot): Int =
        (policy.dailyLimitMinutes - usage.totalMinutes).coerceAtLeast(0)

    fun inWindow(start: String, end: String, now: LocalTime): Boolean {
        val from = parseTime(start, LocalTime.MIDNIGHT)
        val to = parseTime(end, LocalTime.MIDNIGHT)
        if (from == to) return true
        return if (from.isBefore(to)) {
            !now.isBefore(from) && now.isBefore(to)
        } else {
            !now.isBefore(from) || now.isBefore(to)
        }
    }

    fun activeSchedule(policy: Policy, now: LocalDateTime): com.family.guard.domain.model.ScheduleWindow? {
        val day = now.dayOfWeek.value
        val time = now.toLocalTime()
        return policy.schedules.firstOrNull { window ->
            (window.days.isEmpty() || window.days.contains(day)) &&
                window.start.isNotBlank() && window.end.isNotBlank() &&
                inWindow(window.start, window.end, time)
        }
    }

    fun evaluate(
        policy: Policy,
        usage: UsageSnapshot,
        pkg: String,
        now: LocalDateTime,
        passUntilMillis: Long,
        nowMillis: Long,
        globalPassUntilMillis: Long = 0L,
    ): Decision {
        val rule = policy.ruleFor(pkg)
        val label = rule?.label?.takeIf { it.isNotBlank() } ?: pkg
        val remaining = remainingDaily(policy, usage)

        // 时段白名单优先级最高：学习时段不允许用奖励时间绕开
        val schedule = activeSchedule(policy, now)
        if (schedule != null && !schedule.allowedPackages.contains(pkg)) {
            return Decision(true, BlockReason.SCHEDULE, label, remaining, canQuiz = false)
        }
        // 单应用放行（只有家长在本应用的锁定页输密码、或单应用限额答题后才会写）：
        // 必须早于「禁用 / 封禁」，否则密码输完又会被拦回去。
        if (passUntilMillis > nowMillis) {
            return Decision(false, null, label, remaining)
        }
        if (rule != null && rule.locked) {
            return Decision(true, BlockReason.APP_LOCKED, label, remaining)
        }
        if (policy.isBlocked(pkg)) {
            return Decision(true, BlockReason.LOCKED_BY_PARENT, label, remaining)
        }
        // guardSystem：系统设置与安装器只认家长密码，答题换来的时间不顶用。
        // 这一段必须排在「全局放行」之前——
        // 否则孩子答一道算术题拿到 10 分钟，就能打开设置关掉无障碍、或者装应用，
        // 等于用奖励时间把管控本身拆了。
        if (policy.guardSystem && isGuardedSystem(pkg)) {
            return Decision(
                true,
                BlockReason.SYSTEM_PROTECTED,
                if (pkg.contains("settings")) "系统设置" else "应用安装器",
                remaining,
                canQuiz = false,
            )
        }
        // 宵禁排在「全局放行」之前：答题换来的时间是给「白天额度用完了」留的缓冲，
        // 不是深夜里继续玩的通行证。之前放在后面，孩子答一道题就能突破宵禁。
        if (isBedtime(policy, now.toLocalTime())) {
            return Decision(true, BlockReason.BEDTIME, label, remaining, canQuiz = false)
        }
        // 全局放行（额度用完时答题/输密码换来的时间）：
        // 放在「禁用 / 封禁 / 系统保护 / 宵禁」之后，只能用来继续玩普通应用。
        if (globalPassUntilMillis > nowMillis) {
            return Decision(false, null, label, remaining)
        }
        if (policy.dailyLimitMinutes > 0 && remaining <= 0) {
            // 全局限额用完：这是「今天整体没时间了」，答题/密码放行要按**全局**生效，
            // 否则孩子答完题只能继续用刚才那一个应用，换个应用又拦（正是之前的 bug）
            return Decision(true, BlockReason.DAILY_LIMIT, label, 0, canQuiz = policy.quizEnabled)
        }
        val appLimit = rule?.dailyLimitMinutes ?: 0
        if (appLimit > 0) {
            val used = usage.perApp[pkg] ?: 0
            if (used >= appLimit) {
                // 单应用限额：只对这个应用生效
                return Decision(true, BlockReason.APP_LIMIT, label, 0, canQuiz = policy.quizEnabled)
            }
        }
        return Decision(false, null, label, remaining)
    }

    /**
     * 系统设置、各家安装器/商店：guardSystem 打开时不允许绕过。
     *
     * 不能只写 AOSP 的包名：小米/华为/OPPO 这些 ROM 的「设置」入口分散在安全中心、
     * 权限管理里，应用商店也能装 APK。漏掉一个，孩子就能从那条路
     * 关掉无障碍或装个新应用，等于管控被拆。
     */
    private val GUARDED_SYSTEM_PACKAGES = setOf(
        // 设置
        "com.android.settings",
        "com.android.settings.intelligence",
        // 安装器 / 权限弹窗（Android 10+ 的安装确认其实在 permissioncontroller）
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        // 小米
        "com.miui.packageinstaller",
        "com.miui.securitycenter",
        "com.miui.securitymanager",
        "com.miui.permcenter",
        "com.xiaomi.market",
        // 其它商店（能装应用就能绕过管控）
        "com.android.vending",
        "com.huawei.appmarket",
        "com.heytap.market",
        "com.oppo.market",
    )

    fun isGuardedSystem(pkg: String): Boolean {
        if (pkg in GUARDED_SYSTEM_PACKAGES) return true
        val lower = pkg.lowercase()
        return lower.contains("packageinstaller") || lower.contains("installer")
    }

    fun minutesToText(minutes: Int): String {
        if (minutes <= 0) return "0 分钟"
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m 分钟"
            m == 0 -> "$h 小时"
            else -> "$h 小时 $m 分"
        }
    }
}
