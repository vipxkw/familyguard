package com.family.guard.child.engine

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import kotlinx.coroutines.launch
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.family.guard.domain.model.AppUsageItem
import com.family.guard.domain.model.UsageSnapshot
import java.time.LocalDate
import java.time.LocalTime
import java.time.LocalDateTime
import com.family.guard.domain.model.Policy
import com.family.guard.domain.PolicyEvaluator
import java.time.ZoneId

/**
 * 基于 UsageEvents 的时间线统计当天每个应用的分钟数。
 * 相比 queryUsageStats 的按自然日分桶，事件流在跨天/跨时区时更准确。
 */
object UsageTracker {

    private const val CACHE_TTL_MS = 30_000L
    @Volatile private var cachedAt = 0L
    @Volatile private var cached: UsageSnapshot? = null
    @Volatile private var lastPolicy: Policy? = null

    private val refreshScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )
    private val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * 取当日用量。
     *
     * `queryEvents` 要扫全天事件，设备一忙这次 binder 调用能拖到 3 秒（实测 2.99s），
     * 而它就在「启动即拦」的关键路径上。所以这里改成 stale-while-revalidate：
     * 缓存过期也**先把旧值返回**，后台线程去刷新，判定路径永远不等这条查询。
     */
    fun snapshot(context: Context, policy: Policy? = null): UsageSnapshot {
        // 没传策略的调用方（启动预热、后台同步）也必须用同一套统计窗口：
        // 曾经预热时 policy=null → 窗口从零点算起，把宵禁时段的使用也算进去，
        // 刚启动的几秒判定「额度用完」，30 秒后按 07:00 起算又变回「没用完」，拦截忽有忽无。
        policy?.let { lastPolicy = it }
        val effectivePolicy = policy ?: lastPolicy
        val now = System.currentTimeMillis()
        val value = cached
        if (value != null) {
            if (now - cachedAt >= CACHE_TTL_MS) refreshAsync(context, effectivePolicy)
            return value
        }
        // 进程刚起来、还没有任何缓存：也**不能**同步算。
        // queryEvents 冷查询实测能到 3 秒，而这一枪正好打在「孩子点开应用」那一刻。
        // 先返回 0（宵禁/禁用/封禁/系统保护这些判定不依赖用量，照常生效），
        // 后台算完的真实值下一个 tick 就用上了 —— 最多额度晚几十秒生效。
        refreshAsync(context, effectivePolicy)
        return UsageSnapshot(java.time.LocalDate.now().toString(), 0, emptyMap())
    }

    /** 后台预热：服务启动时调一次，避免第一次判定踩到冷查询。 */
    fun warmUp(context: Context, policy: Policy? = null) {
        refreshAsync(context, policy)
    }

    private fun refreshAsync(context: Context, policy: Policy?) {
        if (!refreshing.compareAndSet(false, true)) return
        refreshScope.launch {
            try {
                val app = context.applicationContext
                // 调用方没给策略（如启动预热）时自己取一次：统计窗口必须和判定用的一致
                val effective = policy ?: lastPolicy
                    ?: runCatching { com.family.guard.di.ServiceLocator.repository.cachedPolicy() }.getOrNull()
                val fresh = computeSnapshot(app, effective)
                cached = fresh
                cachedAt = System.currentTimeMillis()
            } catch (t: Throwable) {
                // 刷新失败就继续用旧值，下一轮再试
            } finally {
                refreshing.set(false)
            }
        }
    }

    /**
     * 统计区间要扣掉宵禁时段：宵禁期间本来就不允许使用，
     * 如果把这期间的 UsageStats 算进当日额度，孩子第二天一开机就没时间可用。
     */
    private fun computeSnapshot(context: Context, policy: Policy?): UsageSnapshot {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        val (start, end) = usageWindow(policy, now, zone)
        if (end <= start) {
            return UsageSnapshot(now.toLocalDate().toString(), 0, emptyMap())
        }
        // 一次事件扫描同时算两套时间：有效（计入额度，从 start 起算）与总时间（从零点起算）
        val dayStart = now.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val (perApp, totalAll) = aggregate(context, dayStart, end, start)
        return UsageSnapshot(now.toLocalDate().toString(), perApp.values.sum(), perApp, totalAll)
    }

    /**
     * 计算今天「计入额度」的时间窗：
     * - 宵禁是跨零点窗口（如 21:30–07:00）时，凌晨段还没开始计时，晚间段单独截断到宵禁开始；
     * - 白天则从「宵禁结束」或「零点」算起。
     */
    private fun usageWindow(
        policy: Policy?,
        now: LocalDateTime,
        zone: ZoneId,
    ): Pair<Long, Long> {
        val dayStart = now.toLocalDate().atStartOfDay()
        val endMs = now.atZone(zone).toInstant().toEpochMilli()
        if (policy == null || policy.bedtimeStart.isBlank() || policy.bedtimeEnd.isBlank()) {
            return dayStart.atZone(zone).toInstant().toEpochMilli() to endMs
        }
        val startT = PolicyEvaluator.parseTime(policy.bedtimeStart, LocalTime.of(21, 30))
        val endT = PolicyEvaluator.parseTime(policy.bedtimeEnd, LocalTime.of(7, 0))
        val nowT = now.toLocalTime()
        val inBedtime = PolicyEvaluator.isBedtime(policy, nowT)
        val crossMidnight = startT.isAfter(endT)

        if (inBedtime) {
            return if (crossMidnight && nowT.isBefore(endT)) {
                // 凌晨段：今天还没开始计
                endMs to endMs
            } else {
                // 晚间段：只算到宵禁开始
                dayStart.atZone(zone).toInstant().toEpochMilli() to
                    now.toLocalDate().atTime(startT).atZone(zone).toInstant().toEpochMilli()
            }
        }
        if (crossMidnight && nowT.isBefore(startT)) {
            val from = now.toLocalDate().atTime(endT).atZone(zone).toInstant().toEpochMilli()
            return from to endMs
        }
        return dayStart.atZone(zone).toInstant().toEpochMilli() to endMs
    }

    fun topApps(context: Context, limit: Int = 6, policy: Policy? = null): List<AppUsageItem> {
        val snapshot = snapshot(context, policy)
        return snapshot.perApp.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { (pkg, minutes) -> AppUsageItem(pkg, labelOf(context, pkg), minutes) }
    }

    fun currentForeground(context: Context): String? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        // 先只扫最近 3 秒：亮屏时 400ms 轮询一次，这个窗口通常只有 0~2 条事件，最快最省。
        // 扫不到再放宽到 5 分钟——同一个应用一直停留时不会再有新事件，靠这个兜住。
        return lastResumedIn(usm, end - 3_000L, end) ?: lastResumedIn(usm, end - 5 * 60_000L, end)
    }

    /** 返回窗口内最后一次「界面被唤醒」的包名。 */
    private fun lastResumedIn(usm: UsageStatsManager, from: Long, to: Long): String? {
        val events = runCatching { usm.queryEvents(from, to) }.getOrNull() ?: return null
        val event = UsageEvents.Event()
        var lastPackage: String? = null
        var lastTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val resumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            if (resumed && event.timeStamp >= lastTime) {
                lastTime = event.timeStamp
                lastPackage = event.packageName
            }
        }
        return lastPackage
    }

    fun labelOf(context: Context, pkg: String): String = AppLabels.of(context, pkg)

    /**
     * 当前默认桌面包名。
     *
     * 每 400ms 的守护循环都会用到（判断「回到桌面」算不算离开被拦应用），
     * 所以缓存住：解析不到时也缓存，避免每个 tick 都去问 PackageManager。
     */
    @Volatile
    private var cachedHome: String? = null
    @Volatile
    private var homeResolvedAt = 0L

    fun homePackage(context: Context): String? {
        val now = System.currentTimeMillis()
        if (now - homeResolvedAt < 60_000L) return cachedHome
        homeResolvedAt = now
        cachedHome = resolveHome(context)
        return cachedHome
    }

    private fun resolveHome(context: Context): String? {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolve = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolve?.activityInfo?.packageName
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 扫描 [from, end) 的前台事件，返回 (额度窗口内各应用分钟数, 当天总分钟数)。
     * [limitFrom] 是额度窗口的起点；每段前台时间只把 >= limitFrom 的部分计入额度，整段都计入总时间。
     */
    private fun aggregate(context: Context, from: Long, end: Long, limitFrom: Long): Pair<Map<String, Int>, Int> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val totals = mutableMapOf<String, Long>()
        var totalAll = 0L
        val events = try {
            usm.queryEvents(from, end)
        } catch (t: Throwable) {
            return emptyMap<String, Int>() to 0
        }
        val event = UsageEvents.Event()
        var current: String? = null
        var since = from
        // 结算一段前台时间：整段记入总时间，额度只记 limitFrom 之后的部分
        fun settle(pkg: String, fromMs: Long, toMs: Long) {
            if (toMs <= fromMs) return
            totalAll += toMs - fromMs
            val limited = maxOf(fromMs, limitFrom)
            if (toMs > limited) totals[pkg] = (totals[pkg] ?: 0L) + (toMs - limited)
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val resumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            val paused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_PAUSED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
            }
            // 本应用自己的界面（拦截页、答题页）不算孩子的使用时间：
            // 否则孩子盯着拦截页的每一分钟都在扣自己的额度。它出现时把上一个应用的时间结清即可。
            if (event.packageName == context.packageName) {
                val pkg = current
                if (resumed && pkg != null) {
                    settle(pkg, since, event.timeStamp)
                    current = null
                }
                continue
            }
            when {
                resumed -> {
                    val previous = current
                    if (previous != null && previous != event.packageName && event.timeStamp >= since) {
                        settle(previous, since, event.timeStamp)
                    }
                    current = event.packageName
                    since = event.timeStamp
                }
                paused && event.packageName == current && event.timeStamp >= since -> {
                    settle(event.packageName, since, event.timeStamp)
                    current = null
                    since = event.timeStamp
                }
            }
        }
        val last = current
        if (last != null && end > since) settle(last, since, end)
        val perApp: Map<String, Int> = totals.mapValues { (_, ms) -> (ms / 60_000L).toInt() }.filterValues { it > 0 }
        val totalAllMinutes: Int = (totalAll / 60_000L).toInt()
        return Pair(perApp, totalAllMinutes)
    }
}
