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
 * 优先级：时段白名单 > 密码放行 > 家长禁用 > 家长封禁 > 系统设置/安装器 > 宵禁 > 全局限额 > 单应用限额。
 *
 * 两点必须记住：
 * 1. 时段白名单排在最前，学习时段不能用答题奖励绕开；
 * 2. 「密码放行」必须排在「禁用 / 封禁」之前，否则家长在拦截页输入密码后
 *    下一次判定又会立刻被拦回去 —— 页面上明明写着「可输密码打开」，实际却打不开。
 *    孩子拿不到这两种情况的答题入口（canQuiz=false），所以这里放开密码不会成为漏洞。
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
    ): Decision {
        val rule = policy.ruleFor(pkg)
        val label = rule?.label?.takeIf { it.isNotBlank() } ?: pkg
        val remaining = remainingDaily(policy, usage)

        // 时段白名单优先级最高：学习时段不允许用奖励时间绕开
        val schedule = activeSchedule(policy, now)
        if (schedule != null && !schedule.allowedPackages.contains(pkg)) {
            return Decision(true, BlockReason.SCHEDULE, label, remaining, canQuiz = false)
        }
        // 家长密码放行：必须早于「禁用 / 封禁」，否则密码输完又会被拦回去
        if (passUntilMillis > nowMillis) {
            return Decision(false, null, label, remaining)
        }
        if (rule != null && rule.locked) {
            return Decision(true, BlockReason.APP_LOCKED, label, remaining)
        }
        if (policy.isBlocked(pkg)) {
            return Decision(true, BlockReason.LOCKED_BY_PARENT, label, remaining)
        }
        // guardSystem：除密码/答题放行外，系统设置与安装器始终拦截，防止关闭无障碍或偷装应用
        if (policy.guardSystem && isGuardedSystem(pkg)) {
            return Decision(
                true,
                BlockReason.SYSTEM_PROTECTED,
                if (pkg.contains("settings")) "系统设置" else "应用安装器",
                remaining,
                canQuiz = false,
            )
        }
        if (isBedtime(policy, now.toLocalTime())) {
            return Decision(true, BlockReason.BEDTIME, label, remaining, canQuiz = false)
        }
        if (policy.dailyLimitMinutes > 0 && remaining <= 0) {
            return Decision(true, BlockReason.DAILY_LIMIT, label, 0, canQuiz = policy.quizEnabled)
        }
        val appLimit = rule?.dailyLimitMinutes ?: 0
        if (appLimit > 0) {
            val used = usage.perApp[pkg] ?: 0
            if (used >= appLimit) {
                return Decision(true, BlockReason.DAILY_LIMIT, label, 0, canQuiz = policy.quizEnabled)
            }
        }
        return Decision(false, null, label, remaining)
    }

    /** 系统设置、各家安装器：guardSystem 打开时不允许绕过。 */
    fun isGuardedSystem(pkg: String): Boolean {
        if (pkg in setOf(
                "com.android.settings",
                "com.android.settings.intelligence",
            )
        ) return true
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
