package com.family.guard.child.engine

import android.accessibilityservice.AccessibilityService
import android.os.Build
import com.family.guard.domain.model.BlockReason
import com.family.guard.domain.model.GuardMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class LockState(
    val pkg: String,
    val label: String,
    val reason: BlockReason,
    val remainingMinutes: Int,
    val canQuiz: Boolean,
    val passMinutes: Int = 10,
)

/**
 * 进程内共享的运行时状态，Activity / 服务 / 无障碍服务读取同一份数据，
 * 避免多次 startActivity 造成闪屏。
 */
object GuardRuntime {

    private val _lockState = MutableStateFlow<LockState?>(null)
    val lockState: StateFlow<LockState?> = _lockState

    private val _foregroundPackage = MutableStateFlow<String?>(null)
    val foregroundPackage: StateFlow<String?> = _foregroundPackage

    private val _mode = MutableStateFlow(GuardMode.ACCESSIBILITY)
    val mode: StateFlow<GuardMode> = _mode

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning

    fun setForeground(pkg: String?) {
        _foregroundPackage.value = pkg
    }

    fun setMode(mode: GuardMode) {
        _mode.value = mode
    }

    fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
    }

    fun lock(state: LockState) {
        val current = _lockState.value
        if (current != null && current.pkg == state.pkg && current.reason == state.reason) return
        _lockState.value = state
    }

    fun clearLock() {
        _lockState.value = null
    }

    /** 无障碍服务实例：用于「回桌面」「锁屏」这类无设备所有者也能执行的动作。 */
    @Volatile
    var accessibilityService: AccessibilityService? = null

    /** 拦截时先把孩子弹回桌面，避免停留在被拦应用里继续操作。 */
    fun goHome(): Boolean =
        accessibilityService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) ?: false

    /** Android 9+ 无障碍可直接锁屏，无需 DeviceOwner。 */
    fun lockScreen(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return accessibilityService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) ?: false
    }
}
