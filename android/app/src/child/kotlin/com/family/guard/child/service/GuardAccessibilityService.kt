package com.family.guard.child.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.family.guard.child.engine.EnforcementState
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 无障碍服务负责识别前台应用并立即跳转拦截页。
 * 无 Root / 无 DeviceOwner 时，这是唯一可靠的前台应用来源。
 */
class GuardAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onServiceConnected() {
        super.onServiceConnected()
        GuardRuntime.accessibilityService = this
        // 解锁控标记要在 init 之前同步读到：解除管控后这个服务可能还挂在系统里，
        // 但它必须什么都不做，否则「设置打不开、应用卸不掉」的死锁会一直存在。
        GuardRuntime.setReleased(EnforcementState.released(this))
        if (GuardRuntime.released.value) return
        GuardEnforcer.init(this)
        // 无障碍服务一开启就立即复核激活状态，不用等下一轮轮询
        GuardEnforcer.refreshActivation(this)
        runCatching { GuardService.start(this) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // 只有真正在管控时才动作。未激活 / 引导未完成 / 已解除管控时，
        // 连「退出卸载页」这种小动作也不能做，否则用户既关不掉也卸不掉。
        if (!GuardRuntime.canEnforce) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        // 卸载确认弹窗：没有 DeviceOwner 时无法阻止卸载，但可以退出卸载页并上报
        val cls = event.className?.toString().orEmpty()
        if (isUninstallUi(pkg, cls)) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            reportUninstallAttempt(pkg)
            return
        }

        GuardRuntime.setForeground(pkg)
        scope.launch {
            runCatching { GuardEnforcer.handleForeground(pkg) }
        }
    }

    private fun isUninstallUi(pkg: String, cls: String): Boolean {
        if (GuardRuntime.mode.value == com.family.guard.domain.model.GuardMode.DEVICE_OWNER) return false
        val installerView = pkg.contains("packageinstaller", ignoreCase = true) ||
            pkg.contains("uninstaller", ignoreCase = true) ||
            pkg == "com.android.settings"
        if (!installerView) return false
        return cls.contains("Uninstall", ignoreCase = true) || cls.contains("Delete", ignoreCase = true)
    }

    private var lastUninstallReport = 0L

    private fun reportUninstallAttempt(pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastUninstallReport < 30_000L) return
        lastUninstallReport = now
        scope.launch {
            runCatching {
                ServiceLocator.repository.sendEvent("uninstall_blocked", packageName, "拦截到卸载确认界面，已退出")
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        GuardRuntime.accessibilityService = null
        scope.cancel()
        super.onDestroy()
    }
}
