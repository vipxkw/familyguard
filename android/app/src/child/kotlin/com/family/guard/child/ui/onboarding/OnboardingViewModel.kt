package com.family.guard.child.ui.onboarding

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.R
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.ChildProfile
import com.family.guard.domain.model.GuardMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface OnboardingUiState {
    data object Loading : OnboardingUiState

    data class Content(
        val step: Int = 0,
        val usageAccess: Boolean = false,
        val overlay: Boolean = false,
        val accessibility: Boolean = false,
        val admin: Boolean = false,
        val battery: Boolean = false,
        val autoStart: Boolean = false,
        val modeLabel: String = "",
        val name: String = "",
        val age: String = "",
        val grade: Int = 3,
        val paired: Boolean = false,
        val server: String = "",
        val code: String = "",
        val deviceName: String = "",
        val submitting: Boolean = false,
        val error: String? = null,
        val selectedMode: GuardMode? = null,
        val root: Boolean = false,
        val suPresent: Boolean = false,
        val deviceOwner: Boolean = false,
    ) : OnboardingUiState

    data object Empty : OnboardingUiState
    data class Error(val message: String) : OnboardingUiState
}

class OnboardingViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository
    private val store = ServiceLocator.policyStore

    private val _state = MutableStateFlow<OnboardingUiState>(OnboardingUiState.Loading)
    val state: StateFlow<OnboardingUiState> = _state

    /** su 查询是阻塞的，缓存在这里，刷新界面时不再阻塞主线程。 */
    private var rootAvailable = false

    /** 是否存在 su 可执行文件（不弹授权），决定设备所有者那一行显示「去激活」还是「复制命令」。 */
    private var suPresent = false

    init {
        viewModelScope.launch {
            runCatching {
                val profile = store.profile()
                val server = repository.currentServer()
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
                // 先把已保存的模式同步到运行时，页面才知道该展示哪些权限
                runCatching { store.guardMode() }.getOrNull()
                    ?.let { raw -> runCatching { GuardMode.valueOf(raw) }.getOrNull() }
                    ?.let { GuardRuntime.setSelectedMode(it) }
                // 之前授权过 root 就直接沿用，绝不在启动时再弹 su
                if (runCatching { store.rootGranted() }.getOrDefault(false)) {
                    com.family.guard.child.engine.RootShell.setCached(true)
                }
                rootAvailable = com.family.guard.child.engine.RootShell.cachedAvailable()
                suPresent = withContext(Dispatchers.IO) {
                    runCatching { com.family.guard.child.engine.RootShell.hasSuBinary() }.getOrDefault(false)
                }
                refresh(profile, server, deviceName, repository.deviceToken() != null)
            }.onFailure { _state.value = OnboardingUiState.Error(it.message.orEmpty()) }
        }
    }

    private fun refresh(profile: ChildProfile, server: String, deviceName: String, paired: Boolean) {
        val context = getApplication<Application>()
        val current = _state.value as? OnboardingUiState.Content
        _state.value = OnboardingUiState.Content(
            step = current?.step ?: 0,
            usageAccess = PermissionChecker.hasUsageAccess(context),
            overlay = PermissionChecker.canDrawOverlays(context),
            accessibility = PermissionChecker.isAccessibilityEnabled(context),
            admin = PermissionChecker.isAdminActive(context),
            battery = PermissionChecker.isBatteryUnrestricted(context),
            autoStart = PermissionChecker.isAutoStartAllowed(context),
            modeLabel = com.family.guard.child.engine.GuardEnforcer.modeLabel(
                com.family.guard.child.engine.GuardRuntime.mode.value,
            ),
            name = current?.name ?: profile.name,
            age = current?.age ?: profile.age.takeIf { it > 0 }?.toString().orEmpty(),
            grade = current?.grade ?: profile.grade.takeIf { it in 1..12 } ?: 3,
            paired = paired,
            server = current?.server ?: server,
            code = current?.code.orEmpty(),
            deviceName = current?.deviceName ?: deviceName,
            submitting = false,
            error = null,
            selectedMode = GuardRuntime.selectedMode.value,
            root = rootAvailable,
            suPresent = suPresent,
            deviceOwner = PermissionChecker.isDeviceOwner(context),
        )
    }

    /** 家长选定模式：落盘 + 同步运行时，页面随即只展示该模式需要的权限。 */
    fun selectMode(mode: GuardMode) {
        val current = _state.value as? OnboardingUiState.Content ?: return
        GuardRuntime.setSelectedMode(mode)
        _state.value = current.copy(selectedMode = mode)
        viewModelScope.launch {
            runCatching { store.saveGuardMode(mode.name) }
            runCatching { GuardEnforcer.refreshActivation(getApplication()) }
        }
    }

    fun refreshPermissions() {
        val current = _state.value as? OnboardingUiState.Content ?: return
        val context = getApplication<Application>()
        _state.value = current.copy(
            usageAccess = PermissionChecker.hasUsageAccess(context),
            overlay = PermissionChecker.canDrawOverlays(context),
            accessibility = PermissionChecker.isAccessibilityEnabled(context),
            admin = PermissionChecker.isAdminActive(context),
            battery = PermissionChecker.isBatteryUnrestricted(context),
            autoStart = PermissionChecker.isAutoStartAllowed(context),
            deviceOwner = PermissionChecker.isDeviceOwner(context),
            root = rootAvailable,
            suPresent = suPresent,
        )
    }

    /**
     * 申请 Root 权限：点「去授权」才会执行 su，系统/root 管理器弹窗确认后返回。
     */
    fun requestRoot() {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { com.family.guard.child.engine.RootShell.probe() }.getOrDefault(false)
            }
            runCatching { store.saveRootGranted(ok) }
            if (ok) runCatching { GuardEnforcer.refreshEngine() }
            rootAvailable = com.family.guard.child.engine.RootShell.cachedAvailable()
            refreshPermissions()
        }
    }

    /** 家长在确认框点「确定」后，先申请 root，拿到权限再执行 dpm set-device-owner。 */
    fun activateDeviceOwner(onDone: (Boolean) -> Unit) {
        val context = getApplication<Application>()
        GuardEnforcer.activateDeviceOwnerWithRoot(context) { ok, message ->
            if (!ok) {
                val text = if (message == "NO_ROOT") R.string.root_denied else R.string.owner_activate_failed
                android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
            }
            refreshPermissions()
            onDone(ok)
        }
    }

    fun setStep(step: Int) {
        val current = _state.value as? OnboardingUiState.Content ?: return
        _state.value = current.copy(step = step.coerceIn(0, 2), error = null)
    }

    fun showError(code: String) {
        val current = _state.value as? OnboardingUiState.Content ?: return
        _state.value = current.copy(error = code)
    }

    fun onNameChange(value: String) = update { it.copy(name = value, error = null) }

    fun onAgeChange(value: String) = update {
        it.copy(age = value.filter { ch -> ch.isDigit() }.take(2), error = null)
    }

    fun onGradeChange(value: Int) = update { it.copy(grade = value, error = null) }

    fun onServerChange(value: String) = update { it.copy(server = value, error = null) }

    fun onCodeChange(value: String) = update {
        it.copy(code = value.filter { ch -> ch.isDigit() }.take(6), error = null)
    }

    fun onDeviceNameChange(value: String) = update { it.copy(deviceName = value, error = null) }

    /**
     * 处理扫码结果。控制台二维码的内容是 `familyguard://pair?server=...&code=...`，
     * 同时兼容只扫到 6 位配对码、或只扫到服务端地址的情况。
     * 返回 false 表示内容认不出来，由界面提示重新扫描。
     */
    fun onScan(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false

        var server: String? = null
        var code: String? = null

        if (text.startsWith("familyguard://", ignoreCase = true)) {
            runCatching { android.net.Uri.parse(text) }.getOrNull()?.let { uri ->
                server = uri.getQueryParameter("server")
                code = uri.getQueryParameter("code")
            }
        }
        // 只扫到一串 6 位数字：当作配对码
        if (code.isNullOrBlank() && text.length == 6 && text.all { it.isDigit() }) {
            code = text
        }
        // 只扫到一个网址：当作服务端地址
        if (server.isNullOrBlank() && (text.startsWith("http://") || text.startsWith("https://"))) {
            server = text
        }
        if (server.isNullOrBlank() && code.isNullOrBlank()) {
            update { it.copy(error = "scan") }
            return false
        }

        update { current ->
            current.copy(
                server = server?.trim()?.takeIf { it.isNotEmpty() } ?: current.server,
                code = code?.filter { it.isDigit() }?.take(6)?.takeIf { it.length == 6 } ?: current.code,
                error = null,
            )
        }
        return true
    }

    /** 返回 null 表示校验通过，否则返回错误码由 UI 映射文案。 */
    fun validateChildInfo(): String? {
        val current = _state.value as? OnboardingUiState.Content ?: return "invalid"
        if (current.name.isBlank()) return "name"
        val age = current.age.toIntOrNull() ?: 0
        if (age < 3 || age > 18) return "age"
        if (current.grade !in 1..12) return "grade"
        return null
    }

    fun submit(onDone: () -> Unit) {
        val current = _state.value as? OnboardingUiState.Content ?: return
        if (current.submitting) return
        if (!current.paired && current.code.length != 6) {
            _state.value = current.copy(error = "code")
            return
        }
        val age = current.age.toIntOrNull() ?: 0
        val profile = ChildProfile(
            name = current.name.trim(),
            age = age,
            grade = current.grade,
            onboarded = true,
        )
        _state.value = current.copy(submitting = true, error = null)
        val installedAt = com.family.guard.child.engine.InstalledApps.appInstalledAt(getApplication())
        viewModelScope.launch {
            // 已配对的设备（升级场景）只需补报资料，不再重复创建设备
            if (current.paired) {
                repository.uploadProfile(profile, installedAt)
                    .onSuccess {
                        repository.refreshPolicy()
                        markOnboarded()
                        _state.value = current.copy(submitting = false)
                        onDone()
                    }
                    .onFailure {
                        _state.value = current.copy(submitting = false, error = it.message ?: "failed")
                    }
                return@launch
            }
            repository.pair(
                server = current.server,
                code = current.code,
                deviceName = current.deviceName.ifBlank { "孩子的手机" },
                model = Build.MODEL,
                sdk = Build.VERSION.SDK_INT,
                battery = 0,
                profile = profile,
                installedAt = installedAt,
            ).onSuccess {
                repository.uploadProfile(profile, installedAt)
                repository.refreshPolicy()
                repository.uploadApps(com.family.guard.child.engine.InstalledApps.read(getApplication()))
                markOnboarded()
                _state.value = current.copy(submitting = false)
                onDone()
            }.onFailure { throwable ->
                _state.value = current.copy(
                    submitting = false,
                    error = throwable.message ?: "failed",
                )
            }
        }
    }

    /** 引导一结束就打开管控闸门；权限没给全时 refreshActivation 仍会保持未激活。 */
    private fun markOnboarded() {
        GuardRuntime.setOnboarded(true)
        // 先落盘再放行：GuardService 每 10 秒会从偏好里重读这个标记，
        // 只改内存的话下一轮就被覆盖回 false，通知又会变回「尚未激活」。
        viewModelScope.launch {
            runCatching { ServiceLocator.policyStore.setOnboarded(true) }
        }
        runCatching { GuardEnforcer.refreshActivation(getApplication()) }
    }

    private fun update(block: (OnboardingUiState.Content) -> OnboardingUiState.Content) {
        val current = _state.value
        if (current is OnboardingUiState.Content) {
            _state.value = block(current)
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { OnboardingViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
