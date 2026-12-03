package com.family.guard.child.ui.onboarding

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.ChildProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface OnboardingUiState {
    data object Loading : OnboardingUiState

    data class Content(
        val step: Int = 0,
        val usageAccess: Boolean = false,
        val overlay: Boolean = false,
        val accessibility: Boolean = false,
        val admin: Boolean = false,
        val battery: Boolean = false,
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
    ) : OnboardingUiState

    data object Empty : OnboardingUiState
    data class Error(val message: String) : OnboardingUiState
}

class OnboardingViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository
    private val store = ServiceLocator.policyStore

    private val _state = MutableStateFlow<OnboardingUiState>(OnboardingUiState.Loading)
    val state: StateFlow<OnboardingUiState> = _state

    init {
        viewModelScope.launch {
            runCatching {
                val profile = store.profile()
                val server = repository.currentServer()
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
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
        )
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
        )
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
