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
    /**
     * 这次拦截是不是「全局限额用完」。是的话，密码 / 答题放行要按全局生效，
     * 否则孩子答完题只能继续用刚才那一个应用，点别的应用又被拦一次。
     */
    val globalPass: Boolean = false,
)

/**
 * 进程内共享的运行时状态，Activity / 服务 / 无障碍服务读取同一份数据，
 * 避免多次 startActivity 造成闪屏。
 */
object GuardRuntime {

    private val _lockState = MutableStateFlow<LockState?>(null)
    val lockState: StateFlow<LockState?> = _lockState

    /**
     * 拦截页此刻是否真的显示在屏幕上。
     *
     * 只靠 [lockState] 不够：孩子把拦截页从最近任务里划掉，锁状态还在内存里，
     * 但界面上已经什么都没有了 —— 底下被拦的应用就又能玩了。
     * 所以由 Activity 的生命周期维护这个标记，服务端据此判断要不要把拦截页重新拉起来。
     */
    private val _lockVisible = MutableStateFlow(false)
    val lockVisible: StateFlow<Boolean> = _lockVisible

    fun setLockVisible(visible: Boolean) {
        _lockVisible.value = visible
    }

    /**
     * 本次前台会话里家长是否已经输过密码。
     * 受控端 App 本身也要挡：孩子不该能随便点进来改规则、看配置。
     * 退出应用（onStop）就重置，下次进来重新输。
     */
    private val _parentUnlocked = MutableStateFlow(false)
    val parentUnlocked: StateFlow<Boolean> = _parentUnlocked

    fun setParentUnlocked(value: Boolean) {
        _parentUnlocked.value = value
    }

    private val _foregroundPackage = MutableStateFlow<String?>(null)
    val foregroundPackage: StateFlow<String?> = _foregroundPackage

    private val _mode = MutableStateFlow(GuardMode.ACCESSIBILITY)
    val mode: StateFlow<GuardMode> = _mode

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning

    /**
     * 管控是否真正生效（无障碍服务已开启 / 已是设备所有者 / Root 可用）。
     * 未激活时只上报状态、不执行任何拦截，避免装完就先把孩子手机锁住。
     */
    private val _activated = MutableStateFlow(false)
    val activated: StateFlow<Boolean> = _activated

    /**
     * 引导是否已完成。没走完引导就执行管控会导致家长在开权限时被自己的拦截页挡住，
     * 所以未完成引导时一律不拦截。
     */
    private val _onboarded = MutableStateFlow(false)
    val onboarded: StateFlow<Boolean> = _onboarded

    /** 家长在引导里选定的模式；null 表示跟随系统自动检测。 */
    private val _selectedMode = MutableStateFlow<GuardMode?>(null)
    val selectedMode: StateFlow<GuardMode?> = _selectedMode

    /**
     * 家长是否已经解除管控。一旦为 true，所有拦截动作立刻停摆，
     * 且常驻服务 / 开机广播都不会再把管控拉起来。
     */
    private val _released = MutableStateFlow(false)
    val released: StateFlow<Boolean> = _released

    fun setReleased(value: Boolean) {
        _released.value = value
    }

    fun setActivated(active: Boolean) {
        _activated.value = active
    }

    fun setOnboarded(value: Boolean) {
        _onboarded.value = value
    }

    fun setSelectedMode(mode: GuardMode?) {
        _selectedMode.value = mode
    }

    /**
     * 只有「已完成引导 + 所选模式已激活 + 没有解除管控」才真正拦截。
     * released 这一项是硬闸门：家长点了退出，哪怕无障碍还开着、设备所有者还没清干净，
     * 也必须立刻停止拦截，否则手机上会出现「关不掉、也卸载不掉」的死锁。
     */
    val canEnforce: Boolean
        get() = _activated.value && _onboarded.value && !_released.value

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
    /**
     * 是否正在等「桌面就位」。
     *
     * 点「回到桌面」时不能立刻撤掉悬浮层：桌面要 200~500ms 才真正显示，
     * 中间会露出被拦的应用一闪。所以先打这个标记，等无障碍确认前台是桌面后
     * 再清锁撤层；tick 里另有超时兜底。
     */
    @Volatile
    var awaitingHome: Boolean = false

    fun goHome(): Boolean =
        accessibilityService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) ?: false

    /** Android 9+ 无障碍可直接锁屏，无需 DeviceOwner。 */
    fun lockScreen(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return accessibilityService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) ?: false
    }
}
