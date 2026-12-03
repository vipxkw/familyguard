package com.family.guard.child.engine

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.family.guard.domain.model.AppUsageItem
import com.family.guard.domain.model.UsageSnapshot
import java.time.LocalDate
import java.time.ZoneId

/**
 * 基于 UsageEvents 的时间线统计当天每个应用的分钟数。
 * 相比 queryUsageStats 的按自然日分桶，事件流在跨天/跨时区时更准确。
 */
object UsageTracker {

    private const val CACHE_TTL_MS = 30_000L
    @Volatile private var cachedAt = 0L
    @Volatile private var cached: UsageSnapshot? = null

    /** 扫描全天事件较重，30 秒内复用结果，避免守护轮询造成耗电。 */
    fun snapshot(context: Context): UsageSnapshot {
        val now = System.currentTimeMillis()
        val value = cached
        if (value != null && now - cachedAt < CACHE_TTL_MS) return value
        val fresh = computeSnapshot(context)
        cached = fresh
        cachedAt = now
        return fresh
    }

    private fun computeSnapshot(context: Context): UsageSnapshot {
        val zone = ZoneId.systemDefault()
        val start = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
        val end = System.currentTimeMillis()
        val perApp = aggregate(context, start, end)
        return UsageSnapshot(LocalDate.now().toString(), perApp.values.sum(), perApp)
    }

    fun topApps(context: Context, limit: Int = 6): List<AppUsageItem> {
        val snapshot = snapshot(context)
        return snapshot.perApp.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { (pkg, minutes) -> AppUsageItem(pkg, labelOf(context, pkg), minutes) }
    }

    fun currentForeground(context: Context): String? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - 60_000L, end)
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

    fun labelOf(context: Context, pkg: String): String {
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        } catch (t: Throwable) {
            pkg
        }
    }

    fun homePackage(context: Context): String? {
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

    private fun aggregate(context: Context, start: Long, end: Long): Map<String, Int> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val totals = mutableMapOf<String, Long>()
        val events = try {
            usm.queryEvents(start, end)
        } catch (t: Throwable) {
            return emptyMap()
        }
        val event = UsageEvents.Event()
        var current: String? = null
        var since = start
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
            when {
                resumed -> {
                    val previous = current
                    if (previous != null && previous != event.packageName && event.timeStamp >= since) {
                        totals[previous] = (totals[previous] ?: 0L) + (event.timeStamp - since)
                    }
                    current = event.packageName
                    since = event.timeStamp
                }
                paused && event.packageName == current && event.timeStamp >= since -> {
                    totals[event.packageName] = (totals[event.packageName] ?: 0L) + (event.timeStamp - since)
                    current = null
                    since = event.timeStamp
                }
            }
        }
        val last = current
        if (last != null && end > since) {
            totals[last] = (totals[last] ?: 0L) + (end - since)
        }
        return totals.mapValues { (_, ms) -> (ms / 60_000L).toInt() }
            .filterValues { it > 0 }
    }
}
