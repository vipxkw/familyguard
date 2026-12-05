package com.family.guard.domain

import com.family.guard.domain.model.AppRule
import com.family.guard.domain.model.BlockReason
import com.family.guard.domain.model.Policy
import com.family.guard.domain.model.ScheduleWindow
import com.family.guard.domain.model.UsageSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 判定顺序的回归测试。
 *
 * 这段逻辑这两天改了三次、错了两次（答题放行顺序、系统设置保护顺序），
 * 每次都是靠真机复现才发现。下面每条用例对应一次踩过的坑，改顺序时必须跑。
 */
class PolicyEvaluatorTest {

    private val now = LocalDateTime.of(2026, 12, 5, 20, 0)
    private val nowMillis = 1_000_000L

    private fun policy(
        daily: Int = 0,
        quizEnabled: Boolean = true,
        guardSystem: Boolean = true,
        bedtime: Pair<String, String>? = null,
        rules: List<AppRule> = emptyList(),
        blocked: List<String> = emptyList(),
        schedules: List<ScheduleWindow> = emptyList(),
    ) = Policy(
        dailyLimitMinutes = daily,
        bedtimeStart = bedtime?.first.orEmpty(),
        bedtimeEnd = bedtime?.second.orEmpty(),
        quizEnabled = quizEnabled,
        guardSystem = guardSystem,
        rules = rules,
        blockedPackages = blocked,
        schedules = schedules,
    )

    private fun usage(total: Int, perApp: Map<String, Int> = emptyMap()) =
        UsageSnapshot("2026-12-05", total, perApp)

    private fun evaluate(
        p: Policy,
        pkg: String,
        u: UsageSnapshot = usage(0),
        appPass: Long = 0L,
        globalPass: Long = 0L,
        at: LocalDateTime = now,
    ) = PolicyEvaluator.evaluate(p, u, pkg, at, appPass, nowMillis, globalPass)

    @Test
    fun `禁用的应用默认拦住且不给答题入口`() {
        val p = policy(rules = listOf(AppRule("com.game", locked = true)))
        val d = evaluate(p, "com.game")
        assertTrue(d.blocked)
        assertEquals(BlockReason.APP_LOCKED, d.reason)
        assertFalse(d.canQuiz)
    }

    @Test
    fun `禁用的应用可以用家长密码放行`() {
        val p = policy(rules = listOf(AppRule("com.game", locked = true)))
        val d = evaluate(p, "com.game", appPass = nowMillis + 60_000)
        assertFalse(d.blocked)
    }

    @Test
    fun `答题换来的全局放行打不开被禁用的应用`() {
        val p = policy(rules = listOf(AppRule("com.game", locked = true)))
        val d = evaluate(p, "com.game", globalPass = nowMillis + 600_000)
        assertTrue(d.blocked)
        assertEquals(BlockReason.APP_LOCKED, d.reason)
    }

    @Test
    fun `封禁的包被拦住`() {
        val p = policy(blocked = listOf("com.bad"))
        val d = evaluate(p, "com.bad")
        assertEquals(BlockReason.LOCKED_BY_PARENT, d.reason)
    }

    @Test
    fun `系统设置即使有全局放行也照样拦`() {
        // 这正是 21:50 那次线上问题的回归点：答题 10 分钟把设置一起放开了
        val p = policy(guardSystem = true)
        val d = evaluate(p, "com.android.settings", globalPass = nowMillis + 600_000)
        assertTrue(d.blocked)
        assertEquals(BlockReason.SYSTEM_PROTECTED, d.reason)
        assertFalse(d.canQuiz)
    }

    @Test
    fun `系统设置可以用家长密码放行`() {
        val p = policy(guardSystem = true)
        val d = evaluate(p, "com.android.settings", appPass = nowMillis + 300_000)
        assertFalse(d.blocked)
    }

    @Test
    fun `关闭系统保护后设置不再被拦`() {
        val p = policy(guardSystem = false)
        assertFalse(evaluate(p, "com.android.settings").blocked)
    }

    @Test
    fun `全局放行期间普通应用可以用`() {
        val p = policy(daily = 5)
        val d = evaluate(p, "com.video", usage(10), globalPass = nowMillis + 600_000)
        assertFalse(d.blocked)
    }

    @Test
    fun `额度用完后普通应用被拦且可以答题`() {
        val p = policy(daily = 5, quizEnabled = true)
        val d = evaluate(p, "com.video", usage(10))
        assertEquals(BlockReason.DAILY_LIMIT, d.reason)
        assertTrue(d.canQuiz)
    }

    @Test
    fun `关闭答题时额度用完不给答题入口`() {
        val p = policy(daily = 5, quizEnabled = false)
        assertFalse(evaluate(p, "com.video", usage(10)).canQuiz)
    }

    @Test
    fun `单应用限额只拦那一个应用`() {
        val p = policy(rules = listOf(AppRule("com.video", dailyLimitMinutes = 30)))
        val u = usage(0, mapOf("com.video" to 30))
        assertEquals(BlockReason.APP_LIMIT, evaluate(p, "com.video", u).reason)
        assertFalse(evaluate(p, "com.chat", u).blocked)
    }

    @Test
    fun `时段白名单之外的应用被拦且不能答题`() {
        val p = policy(
            schedules = listOf(
                ScheduleWindow(start = "19:00", end = "21:00", allowedPackages = listOf("com.class")),
            ),
        )
        val d = evaluate(p, "com.game", at = LocalDateTime.of(2026, 12, 5, 20, 0))
        assertEquals(BlockReason.SCHEDULE, d.reason)
        assertFalse(d.canQuiz)
    }

    @Test
    fun `时段白名单之内的应用放行`() {
        val p = policy(
            schedules = listOf(
                ScheduleWindow(start = "19:00", end = "21:00", allowedPackages = listOf("com.class")),
            ),
        )
        assertFalse(evaluate(p, "com.class", at = LocalDateTime.of(2026, 12, 5, 20, 0)).blocked)
    }

    @Test
    fun `宵禁时间存空串表示没有宵禁`() {
        // 关掉宵禁开关时服务端存空串，这里必须当作不生效，否则会一直锁着
        val p = policy(bedtime = null)
        assertFalse(evaluate(p, "com.video", at = LocalDateTime.of(2026, 12, 5, 1, 0)).blocked)
    }

    @Test
    fun `宵禁跨零点时凌晨被拦住`() {
        val p = policy(bedtime = "23:00" to "07:00")
        val d = evaluate(p, "com.video", at = LocalDateTime.of(2026, 12, 5, 1, 0))
        assertEquals(BlockReason.BEDTIME, d.reason)
        assertFalse(d.canQuiz)
    }

    @Test
    fun `宵禁期间答题换来的全局放行无效`() {
        // 宵禁是家长的休息时间决定，白天额度用完的奖励不能当深夜通行证
        val p = policy(bedtime = "21:30" to "07:00")
        val d = evaluate(
            p, "com.video",
            at = LocalDateTime.of(2026, 12, 5, 23, 0),
            globalPass = nowMillis + 10 * 60_000L,
        )
        assertEquals(BlockReason.BEDTIME, d.reason)
    }

    @Test
    fun `宵禁期间家长密码仍然可以放行`() {
        val p = policy(bedtime = "21:30" to "07:00")
        val d = evaluate(
            p, "com.video",
            at = LocalDateTime.of(2026, 12, 5, 23, 0),
            appPass = nowMillis + 5 * 60_000L,
        )
        assertFalse(d.blocked)
    }
}
