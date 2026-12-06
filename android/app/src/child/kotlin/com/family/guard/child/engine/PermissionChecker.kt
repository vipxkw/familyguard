package com.family.guard.child.engine

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.family.guard.child.admin.GuardAdminReceiver
import com.family.guard.child.service.GuardAccessibilityService

/** 一次性检查所有依赖的系统权限，供「权限与模式」页展示与跳转。 */
object PermissionChecker {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    /**
     * 无障碍服务是否已开启。
     *
     * 之前只拿「包名/完整类名」去和系统设置项逐字比对，一旦 ROM 把类名存成相对形式
     * （`包名/.child.service.GuardAccessibilityService`）、或设置项读不到，就会误报「未开启」。
     * 这里按可靠程度依次判断：服务已连上 → 系统的无障碍管理器 → 设置项（按组件解析后比较）。
     */
    fun isAccessibilityEnabled(context: Context): Boolean {
        if (GuardRuntime.accessibilityService != null) return true
        val serviceClass = GuardAccessibilityService::class.java.name
        val viaManager = runCatching {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { info ->
                    info.resolveInfo.serviceInfo.packageName == context.packageName &&
                        info.resolveInfo.serviceInfo.name == serviceClass
                } == true
        }.getOrDefault(false)
        if (viaManager) return true
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val expected = ComponentName(context, GuardAccessibilityService::class.java)
        return enabled.split(':').any { entry ->
            val name = entry.trim()
            ComponentName.unflattenFromString(name)?.equals(expected) == true ||
                name.equals(expected.flattenToString(), ignoreCase = true)
        }
    }

    fun isAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return runCatching {
            dpm.isAdminActive(ComponentName(context, GuardAdminReceiver::class.java))
        }.getOrDefault(false)
    }

    fun isDeviceOwner(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
    }

    fun isBatteryUnrestricted(context: Context): Boolean {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun openUsageAccess(context: Context) = safeStart(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    fun openOverlay(context: Context) = safeStart(
        context,
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ),
    )

    fun openAccessibility(context: Context) = safeStart(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    /**
     * 小米 / 红米的「自启动」是否已允许。
     *
     * 实测（HyperOS 1）：没开自启动时，应用进程一旦被划掉，系统要为无障碍服务重新拉起进程，
     * 会被 MIUI 直接拒绝（`appops` 里 MIUIOP(10008)=ignore，并留下 rejectTime），
     * 所以怎么重启服务都救不回来。这是小米上「划掉后不复活」的根本原因。
     */
    fun isAutoStartAllowed(context: Context): Boolean {
        if (!isXiaomi()) return true
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            // 按「操作号」检查的版本是隐藏接口（SDK 里只有按名称的），只能反射调用
            val check = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
            )
            check.invoke(appOps, MIUI_OP_AUTO_START, android.os.Process.myUid(), context.packageName) ==
                AppOpsManager.MODE_ALLOWED
        }.getOrDefault(true)
    }

    fun isXiaomi(): Boolean = Build.MANUFACTURER.equals("xiaomi", ignoreCase = true) ||
        Build.BRAND.equals("redmi", ignoreCase = true) || Build.BRAND.equals("xiaomi", ignoreCase = true)

    fun openAutoStart(context: Context) {
        // MIUI 的自启动管理页；其它 ROM 没有这个页面时退回应用信息页
        val intent = runCatching {
            Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        }.getOrNull()
        if (intent == null || !startForResult(context, intent)) {
            safeStart(
                context,
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
            )
        }
    }

    private fun startForResult(context: Context, intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun openAdmin(context: Context) {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                ComponentName(context, GuardAdminReceiver::class.java),
            )
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "启用后可防止被控端被直接卸载")
        }
        safeStart(context, intent)
    }

    fun openBatterySettings(context: Context) = safeStart(
        context,
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        ),
    )

    private fun safeStart(context: Context, intent: Intent) {
        runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** MIUI 自定义的 AppOps 操作号：自启动。 */
    private const val MIUI_OP_AUTO_START = 10008
}
