package com.family.guard.child.ui.setup

import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.R
import com.family.guard.child.admin.GuardAdminReceiver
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
    val notification: Boolean = false,
    val deviceOwner: Boolean = false,
    val root: Boolean = false,
    val suPresent: Boolean = false,
    val modeLabel: String = "",
    val selectedMode: GuardMode? = null,
)

sealed interface SetupUiState {
    data object Loading : SetupUiState
    data class Content(val permissions: PermissionState) : SetupUiState
    data object Empty : SetupUiState
    data class Error(val message: String) : SetupUiState
}

class SetupViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<SetupUiState>(SetupUiState.Loading)
    val state: StateFlow<SetupUiState> = _state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching {
                val context = getApplication<Application>()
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
                    notification = PermissionChecker.hasNotificationPermission(context),
                    deviceOwner = PermissionChecker.isDeviceOwner(context),
                    root = RootShell.cachedAvailable(),
                    suPresent = withContext(Dispatchers.IO) { RootShell.hasSuBinary() },
                    modeLabel = GuardRuntime.mode.value.name,
                    selectedMode = selected,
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

    /** 家长选定模式后立即落盘，页面按这个模式决定要展示哪些权限。 */
    fun selectMode(mode: GuardMode) {
        viewModelScope.launch {
            runCatching { ServiceLocator.policyStore.saveGuardMode(mode.name) }
            GuardRuntime.setSelectedMode(mode)
            GuardEnforcer.refreshActivation(getApplication())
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

    /** 由家长在确认框里点「确定」后，先申请 root，拿到权限再执行 dpm set-device-owner。 */
    fun activateDeviceOwner(onDone: (Boolean) -> Unit) {
        val context = getApplication<Application>()
        GuardEnforcer.activateDeviceOwnerWithRoot(context) { ok, message ->
            if (!ok) {
                val text = if (message == "NO_ROOT") R.string.root_denied else R.string.owner_activate_failed
                android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
            }
            refresh()
            onDone(ok)
        }
    }

    /**
     * 解除管控：先放开内置的卸载保护，再清设备所有者 / 设备管理员，最后停掉常驻服务。
     * 密码校验与服务端一致：sha256(salt + "|" + pin)。
     */
    fun releaseControl(pin: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val policy = runCatching { ServiceLocator.repository.cachedPolicy() }.getOrNull()
            if (policy != null && !pinMatches(policy, pin)) {
                onDone("家长密码不正确")
                return@launch
            }
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val admin = ComponentName(context, GuardAdminReceiver::class.java)
            runCatching { dpm?.setUninstallBlocked(admin, context.packageName, false) }
            val isOwner = dpm != null &&
                runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
            if (isOwner) {
                runCatching { dpm?.clearDeviceOwnerApp(context.packageName) }
            }
            runCatching {
                if (dpm != null && dpm.isAdminActive(admin)) dpm.removeActiveAdmin(admin)
            }
            GuardService.stop(context)
            GuardRuntime.clearLock()
            runCatching { GuardEnforcer.releaseAll() }
            GuardRuntime.setActivated(false)
            onDone(null)
        }
    }

    private fun pinMatches(policy: Policy, pin: String): Boolean {
        if (policy.appPasswordHash.isNotBlank()) {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest((policy.appPasswordSalt + "|" + pin).toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return hex.equals(policy.appPasswordHash, ignoreCase = true)
        }
        return policy.appPassword.isBlank() || pin == policy.appPassword
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { SetupViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
