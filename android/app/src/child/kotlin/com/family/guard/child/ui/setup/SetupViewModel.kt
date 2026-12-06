package com.family.guard.child.ui.setup

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.R
import com.family.guard.child.engine.EnforcementState
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.child.engine.RootShell
import com.family.guard.child.service.GuardService
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.GuardMode
import com.family.guard.domain.model.Policy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PermissionState(
    val usageAccess: Boolean = false,
    val overlay: Boolean = false,
    val accessibility: Boolean = false,
    val admin: Boolean = false,
    val battery: Boolean = false,
    val autoStart: Boolean = false,
    val notification: Boolean = false,
    val deviceOwner: Boolean = false,
    val root: Boolean = false,
    val suPresent: Boolean = false,
    val modeLabel: String = "",
    val selectedMode: GuardMode? = null,
    /** 家长是否已经解除管控：界面据此显示「已关闭」，而不是装作还在正常管控。 */
    val released: Boolean = false,
    /** 是否隐藏桌面图标（入口改为拨号暗码）。 */
    val hideIcon: Boolean = false,
    /** 拨号入口暗码，家长可自定义（4~8 位数字）。 */
    val entryCode: String = "8848",
)

/** 解除管控后的结果，用来告诉用户还有哪一步需要手动做。 */
data class ReleaseResult(val accessibilityStillOn: Boolean)

sealed interface SetupUiState {
    data object Loading : SetupUiState
    data class Content(val permissions: PermissionState) : SetupUiState
    data object Empty : SetupUiState
    data class Error(val message: String) : SetupUiState
}

class SetupViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<SetupUiState>(SetupUiState.Loading)
    val state: StateFlow<SetupUiState> = _state

    /** 解除管控完成后的提示，null 表示没有待展示的结果。 */
    private val _releaseResult = MutableStateFlow<ReleaseResult?>(null)
    val releaseResult: StateFlow<ReleaseResult?> = _releaseResult

    init {
        refresh()
    }

    fun dismissReleaseResult() {
        _releaseResult.value = null
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching {
                val context = getApplication<Application>()
                val released = EnforcementState.released(context)
                GuardRuntime.setReleased(released)
                val saved = runCatching { ServiceLocator.policyStore.guardMode() }.getOrNull().orEmpty()
                val selected = runCatching { GuardMode.valueOf(saved) }.getOrNull()
                GuardRuntime.setSelectedMode(selected)
                // 之前授权过 root 就直接恢复状态，不再触发 su 弹窗
                if (runCatching { ServiceLocator.policyStore.rootGranted() }.getOrDefault(false)) {
                    RootShell.setCached(true)
                }
                GuardEnforcer.refreshActivation(context)
                PermissionState(
                    usageAccess = PermissionChecker.hasUsageAccess(context),
                    overlay = PermissionChecker.canDrawOverlays(context),
                    accessibility = PermissionChecker.isAccessibilityEnabled(context),
                    admin = PermissionChecker.isAdminActive(context),
                    battery = PermissionChecker.isBatteryUnrestricted(context),
                    autoStart = PermissionChecker.isAutoStartAllowed(context),
                    notification = PermissionChecker.hasNotificationPermission(context),
                    deviceOwner = PermissionChecker.isDeviceOwner(context),
                    root = RootShell.cachedAvailable(),
                    suPresent = withContext(Dispatchers.IO) { RootShell.hasSuBinary() },
                    modeLabel = GuardRuntime.mode.value.name,
                    hideIcon = runCatching { ServiceLocator.policyStore.hideIcon() }.getOrDefault(false),
                    entryCode = runCatching { ServiceLocator.policyStore.entryCode() }.getOrDefault("8848"),
                    selectedMode = selected,
                    released = released,
                )
            }.onSuccess { permissions ->
                _state.value = if (permissions.modeLabel.isBlank()) {
                    SetupUiState.Empty
                } else {
                    SetupUiState.Content(permissions)
                }
            }.onFailure { throwable ->
                _state.value = SetupUiState.Error(throwable.message.orEmpty())
            }
        }
    }

    /**
     * 修改拨号入口暗码。只收 4~8 位数字（太短容易被撞，太长不好记），
     * 不足 4 位不落盘，避免把入口改成用不了的码。
     */
    fun setEntryCode(raw: String) {
        val code = raw.filter { it.isDigit() }.take(8)
        if (code.length < 4) return
        viewModelScope.launch {
            runCatching { ServiceLocator.policyStore.saveEntryCode(code) }
        }
    }

    /** 隐藏 / 恢复桌面图标。隐藏后入口是拨号盘 ##管控密码## 或 *#*#暗码#*#*。 */
    fun setHideIcon(hidden: Boolean) {
        viewModelScope.launch {
            runCatching { ServiceLocator.policyStore.saveHideIcon(hidden) }
            GuardEnforcer.applyLauncherIcon(getApplication(), hidden)
            refresh()
        }
    }

    /** 家长选定模式后立即落盘，页面按这个模式决定要展示哪些权限。 */
    fun selectMode(mode: GuardMode) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            // 选模式 = 重新开始管控，先把「已解除」的标记摘掉，否则永远激活不了
            runCatching { EnforcementState.setReleased(context, false) }
            GuardRuntime.setReleased(false)
            runCatching { ServiceLocator.policyStore.saveGuardMode(mode.name) }
            GuardRuntime.setSelectedMode(mode)
            GuardEnforcer.refreshEngine()
            GuardEnforcer.refreshActivation(context)
            refresh()
        }
    }

    /**
     * 申请 Root 权限：su 会弹出授权框，用户确认后才返回 true。
     * 只由「去授权」按钮触发，不在启动流程里偷偷调用。
     */
    fun requestRoot() {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { RootShell.probe() }.getOrDefault(false) }
            runCatching { ServiceLocator.policyStore.saveRootGranted(ok) }
            if (ok) runCatching { GuardEnforcer.refreshEngine() }
            refresh()
        }
    }

    /**
     * 开启无障碍服务：有 root 就直接写系统设置（一次点击即可生效），
     * 没有 root 就跳到系统无障碍页让用户手动开。
     */
    fun enableAccessibility() {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val ok = withContext(Dispatchers.IO) {
                runCatching { GuardEnforcer.enableAccessibilityWithRoot(context) }.getOrDefault(false)
            }
            if (!ok) PermissionChecker.openAccessibility(context)
            refresh()
        }
    }

    /** 由家长在确认框里点「确定」后，先申请 root，拿到权限再执行 dpm set-device-owner。 */
    fun activateDeviceOwner(onDone: (Boolean) -> Unit) {
        val context = getApplication<Application>()
        // 重新激活前先摘掉「已解除」，并保存当前模式，否则服务起来还会被闸门挡住
        runCatching { EnforcementState.setReleased(context, false) }
        GuardRuntime.setReleased(false)
        viewModelScope.launch { runCatching { ServiceLocator.policyStore.saveGuardMode(GuardMode.DEVICE_OWNER.name) } }
        GuardEnforcer.activateDeviceOwnerWithRoot(context) { ok, message ->
            if (!ok) {
                val text = if (message == "NO_ROOT") R.string.root_denied else R.string.owner_activate_failed
                android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
            } else {
                runCatching { GuardService.start(context) }
            }
            refresh()
            onDone(ok)
        }
    }

    /**
     * 解除管控：把系统恢复成「没装过管控」的状态，然后才允许卸载。
     * 密码校验与服务端一致：sha256(salt + "|" + pin)。
     *
     * 这里刻意不自己拼 dpm 调用，全部交给 [GuardEnforcer.releaseEverything]：
     * 撤限制的顺序错了（先退设备所有者、再想撤限制）就会因为没权限而半途而废，
     * 结果就是「设置打不开、应用卸不掉」。
     */
    fun releaseControl(pin: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            // 策略没读出来时不能直接放行：那样等于不校验密码就能解除管控。
            val policy = runCatching { ServiceLocator.repository.cachedPolicy() }.getOrNull()
            if (policy == null) {
                onDone("策略尚未同步，请联网后重试")
                return@launch
            }
            if (!policy.pinMatches(pin)) {
                onDone("管控密码不正确")
                return@launch
            }
            val report = withContext(Dispatchers.IO) { GuardEnforcer.releaseEverything(context) }
            _releaseResult.value = ReleaseResult(report.accessibilityStillOn)
            refresh()
            onDone(null)
        }
    }

    /**
     * 从「已解除管控」恢复到可被管控：只把闸门重新打开，不替家长重新授权。
     * 授权仍然要走引导里的确认步骤。
     */
    fun resumeControl() {
        viewModelScope.launch {
            val context = getApplication<Application>()
            runCatching { EnforcementState.setReleased(context, false) }
            GuardRuntime.setReleased(false)
            GuardEnforcer.refreshEngine()
            GuardEnforcer.refreshActivation(context)
            GuardService.start(context)
            refresh()
        }
    }

    private fun pinMatches(policy: Policy, pin: String): Boolean = policy.pinMatches(pin)

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { SetupViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
