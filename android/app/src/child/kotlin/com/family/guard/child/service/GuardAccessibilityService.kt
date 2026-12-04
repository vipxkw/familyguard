package com.family.guard.child.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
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
        GuardEnforcer.init(this)
        // 无障碍服务一开启就立即复核激活状态，不用等下一轮轮询
        GuardEnforcer.refreshActivation(this)
        runCatching { GuardService.start(this) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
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
