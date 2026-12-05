package com.family.guard.child.engine

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.family.guard.data.remote.InstalledAppDto

/**
 * 读取手机已安装应用并上报，家长端才能按真实包名精准配置规则。
 * 不做任何上传内容的抓取，只有包名/名称/版本这三项。
 */
object InstalledApps {

    /** 本 APK 的首次安装时间，用于服务端展示「孩子端安装于」。 */
    fun appInstalledAt(context: Context): Long = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    }.getOrDefault(0L)

    fun read(context: Context): List<InstalledAppDto> {
        val pm = context.packageManager
        val apps = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
        return apps.asSequence()
            .filter { it.packageName != context.packageName }
            .map { info ->
                val pkgInfo = runCatching {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(info.packageName, 0)
                }.getOrNull()
                InstalledAppDto(
                    pkg = info.packageName,
                    // 与拦截页/首页同一套解析：空名字回退 nonLocalizedLabel，再不行用包名，
                    // 否则服务端会存下空 label，家长端只能显示包名
                    label = AppLabels.of(context, info.packageName),
                    system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    version = pkgInfo?.versionName.orEmpty(),
                    installedAt = pkgInfo?.firstInstallTime ?: 0L,
                )
            }
            .sortedWith(compareBy({ it.system }, { it.label }))
            .take(800)
            .toList()
    }

    fun launcherApps(context: Context): List<InstalledAppDto> {
        val pm = context.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val resolved = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val pkgInfo = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }.getOrNull()
            InstalledAppDto(
                pkg = pkg,
                label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg),
                system = false,
                version = pkgInfo?.versionName.orEmpty(),
                installedAt = pkgInfo?.firstInstallTime ?: 0L,
            )
        }.distinctBy { it.pkg }.sortedBy { it.label }
    }
}
