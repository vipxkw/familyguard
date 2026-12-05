package com.family.guard.child.engine

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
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
                dpm.addUserRestriction(admin, android.os.UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            } else {
                dpm.clearUserRestriction(admin, android.os.UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            }
        }
    }

    fun reboot() {
        runCatching { dpm.reboot(admin) }
    }
}

class RootEngine : EnforcementEngine {

    override val mode: GuardMode = GuardMode.ROOT

    override fun blockApp(pkg: String) {
        RootShell.exec("pm disable-user --user 0 $pkg")
        RootShell.exec("am force-stop $pkg")
    }

    override fun unblockApp(pkg: String) {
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
}

class NoRootEngine : EnforcementEngine {

    override val mode: GuardMode = GuardMode.ACCESSIBILITY

    override fun blockApp(pkg: String) = Unit

    override fun unblockApp(pkg: String) = Unit

    override fun protectFromUninstall(pkg: String, protect: Boolean) = Unit

    override fun lockDevice() = Unit
}

object EngineFactory {

    fun create(context: Context): EnforcementEngine {
        val owner = DeviceOwnerEngine(context)
        if (owner.isDeviceOwner()) return owner
        if (RootShell.cachedAvailable()) return RootEngine()
        return NoRootEngine()
    }
}
