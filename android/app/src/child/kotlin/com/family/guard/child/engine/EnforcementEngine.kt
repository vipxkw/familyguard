package com.family.guard.child.engine

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.UserManager
import com.family.guard.child.admin.GuardAdminReceiver
import com.family.guard.domain.model.GuardMode

/**
 * 三种模式的统一能力接口。调用方不关心底层是 DevicePolicyManager、su 还是纯无障碍，
 * 只关心「这个包现在能不能用」。
 */
interface EnforcementEngine {
    val mode: GuardMode

    /** 静默暂停应用；无系统权限时为空实现，由拦截页负责阻断。 */
    fun blockApp(pkg: String)

    fun unblockApp(pkg: String)

    /** 防止孩子直接卸载被控端。 */
    fun protectFromUninstall(pkg: String, protect: Boolean)

    fun lockDevice()

    /**
     * 解除管控时把本引擎加过的系统限制**全部**撤掉（幂等，可重复调用）：
     * 卸载保护、来源限制、被冻结的应用。少撤一项，孩子的手机上就还留着
     * 「设置打不开 / 应用卸不掉」的痕迹。
     */
    fun restoreSystemState(pkgs: Set<String>)
}

class DeviceOwnerEngine(private val context: Context) : EnforcementEngine {

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val admin = ComponentName(context, GuardAdminReceiver::class.java)

    override val mode: GuardMode = GuardMode.DEVICE_OWNER

    fun isDeviceOwner(): Boolean = runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)

    override fun blockApp(pkg: String) {
        runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), true) }
    }

    /** 该包当前是否已被我们暂停，用于增量同步，避免每次全量调用。 */
    fun isSuspended(pkg: String): Boolean =
        runCatching { dpm.isPackageSuspended(admin, pkg) }.getOrDefault(false)

    override fun unblockApp(pkg: String) {
        runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), false) }
    }

    override fun protectFromUninstall(pkg: String, protect: Boolean) {
        runCatching { dpm.setUninstallBlocked(admin, pkg, protect) }
    }

    override fun lockDevice() {
        runCatching { dpm.lockNow() }
    }

    /** 禁止安装未知来源应用，配合 PackageReceiver 的二次校验。 */
    fun restrictUnknownSources(restrict: Boolean) {
        runCatching {
            if (restrict) {
                dpm.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            } else {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            }
        }
    }

    override fun restoreSystemState(pkgs: Set<String>) {
        // 1) 卸载保护：不清掉这一项，应用信息页的「卸载」永远是灰的
        runCatching { dpm.setUninstallBlocked(admin, context.packageName, false) }
        // 2) 用户限制：只清我们可能加过的，别动厂商自己的策略
        for (restriction in RESTRICTIONS) {
            runCatching { dpm.clearUserRestriction(admin, restriction) }
        }
        // 3) 被挂起的应用：先按记录恢复，再兜底扫一遍已安装应用
        val targets = pkgs.toMutableSet()
        targets += installedPackages()
        for (pkg in targets) {
            if (pkg.isBlank() || pkg == context.packageName) continue
            if (isSuspendedAnywhere(pkg)) {
                runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), false) }
            }
        }
    }

    /** 任意来源挂起的都算：本地记录可能丢，系统状态才是真的。 */
    private fun isSuspendedAnywhere(pkg: String): Boolean {
        val bySystem = runCatching { context.packageManager.isPackageSuspended(pkg) }.getOrDefault(false)
        return bySystem || isSuspended(pkg)
    }

    private fun installedPackages(): List<String> = runCatching {
        context.packageManager.getInstalledApplications(0).map { it.packageName }
    }.getOrDefault(emptyList())

    fun isSystemApp(pkg: String): Boolean = runCatching {
        val info = context.packageManager.getApplicationInfo(pkg, 0)
        (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
    }.getOrDefault(false)

    fun reboot() {
        runCatching { dpm.reboot(admin) }
    }

    private companion object {
        /** 本项目可能加过的用户限制。解除管控时逐条撤掉，恢复成出厂行为。 */
        val RESTRICTIONS = listOf(
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            UserManager.DISALLOW_UNINSTALL_APPS,
            UserManager.DISALLOW_APPS_CONTROL,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_FACTORY_RESET,
        )
    }
}

class RootEngine : EnforcementEngine {

    override val mode: GuardMode = GuardMode.ROOT

    /**
     * 用 `pm suspend` 而不是 `pm disable-user`：
     * disable-user 是持久的，会把应用从桌面抹掉，一旦解除管控时漏掉恢复，
     * 用户就再也找不到「设置」这类系统应用了。suspend 同样是系统级冻结，
     * 但语义上就是「临时挂起」，恢复路径明确，也不会改动应用的启用状态。
     */
    override fun blockApp(pkg: String) {
        if (!safe(pkg)) return
        RootShell.exec("pm suspend --user 0 $pkg")
        RootShell.exec("am force-stop $pkg")
    }

    override fun unblockApp(pkg: String) {
        if (!safe(pkg)) return
        RootShell.exec("pm unsuspend --user 0 $pkg")
        // 兼容旧版本用 disable-user 留下的禁用状态
        RootShell.exec("pm enable --user 0 $pkg")
    }

    override fun protectFromUninstall(pkg: String, protect: Boolean) {
        // Root 模式下通过冻结卸载器无法完全阻止，改为监控 + 事件上报。
    }

    override fun lockDevice() {
        // Root 下用 KEYCODE_SLEEP 真正熄屏；失败时回退电源键
        if (!RootShell.exec("input keyevent 223")) {
            RootShell.exec("input keyevent 26")
        }
    }

    override fun restoreSystemState(pkgs: Set<String>) {
        for (pkg in pkgs) {
            if (!safe(pkg)) continue
            RootShell.exec("pm unsuspend --user 0 $pkg")
            RootShell.exec("pm enable --user 0 $pkg")
        }
        RootShell.exec("pm set-user-restriction no_install_apps 0")
        RootShell.exec("settings put global install_non_market_apps 1")
    }

    /**
     * Root 下关闭「未知来源安装」。不同 ROM 支持度不同，失败不影响其他能力。
     * 配合 guardSystem：受限时段即使绕过界面也无法装应用。
     */
    fun restrictInstalls(restrict: Boolean) {
        val value = if (restrict) "0" else "1"
        RootShell.exec("settings put global install_non_market_apps $value")
        if (restrict) {
            RootShell.exec("pm set-user-restriction no_install_apps 1")
        } else {
            RootShell.exec("pm set-user-restriction no_install_apps 0")
        }
    }

    /** 包名只允许字母数字下划线点，避免策略里的脏字符串被拼进 shell。 */
    private fun safe(pkg: String): Boolean =
        pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+"))
}

class NoRootEngine : EnforcementEngine {

    override val mode: GuardMode = GuardMode.ACCESSIBILITY

    override fun blockApp(pkg: String) = Unit

    override fun unblockApp(pkg: String) = Unit

    override fun protectFromUninstall(pkg: String, protect: Boolean) = Unit

    override fun lockDevice() = Unit

    override fun restoreSystemState(pkgs: Set<String>) = Unit
}

object EngineFactory {

    fun create(context: Context): EnforcementEngine {
        val owner = DeviceOwnerEngine(context)
        if (owner.isDeviceOwner()) return owner
        if (RootShell.cachedAvailable()) return RootEngine()
        return NoRootEngine()
    }
}
