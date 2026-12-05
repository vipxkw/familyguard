package com.family.guard.child.engine

import android.content.Context
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap

/**
 * 应用名的唯一来源。
 *
 * 之前三处各写一遍（拦截页、首页用量、上报清单），行为不一致：
 * 有的只读 `getApplicationLabel`，取不到就显示包名，家长看到「com.android.mms」；
 * 有的读 `loadLabel`，那可能是某个 Activity 的名字（「扫一扫」而不是「相机」）。
 *
 * 这里统一成一个顺序，并缓存结果（守护循环 400ms 一跳，每次都查包管理器太浪费）：
 * 1. ApplicationInfo 的 label（应用级，不是 Activity 级）
 * 2. nonLocalizedLabel（没做多语言时这里是原始名字）
 * 3. 实在没有就用包名——至少能定位是谁
 */
object AppLabels {

    private val cache = ConcurrentHashMap<String, String>()

    fun of(context: Context, pkg: String): String {
        if (pkg.isBlank()) return pkg
        cache[pkg]?.let { return it }
        val name = resolve(context, pkg)
        // 未安装的包不上缓存：家长可能刚装回来，下次要重新解析
        if (name != pkg) cache[pkg] = name
        return name
    }

    /** 应用被卸载/隐藏时返回 null，便于调用方区分「没名字」和「没这个应用」。 */
    fun orNull(context: Context, pkg: String): String? =
        of(context, pkg).takeIf { it != pkg }

    fun clear() = cache.clear()

    private fun resolve(context: Context, pkg: String): String {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return pkg
        val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrNull()
        if (!label.isNullOrBlank()) return label
        val raw = info.nonLocalizedLabel?.toString()
        if (!raw.isNullOrBlank()) return raw
        // loadLabel 兜底：某些 ROM 的应用只有 Activity 级 label
        val loaded = runCatching { info.loadLabel(pm).toString() }.getOrNull()
        return loaded?.takeIf { it.isNotBlank() } ?: pkg
    }
}
