package com.family.guard.child.ui.setup

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.PermissionChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class PermissionState(
    val usageAccess: Boolean = false,
    val overlay: Boolean = false,
    val accessibility: Boolean = false,
    val admin: Boolean = false,
    val battery: Boolean = false,
    val notification: Boolean = false,
    val deviceOwner: Boolean = false,
    val modeLabel: String = "",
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
                PermissionState(
                    usageAccess = PermissionChecker.hasUsageAccess(context),
                    overlay = PermissionChecker.canDrawOverlays(context),
                    accessibility = PermissionChecker.isAccessibilityEnabled(context),
                    admin = PermissionChecker.isAdminActive(context),
                    battery = PermissionChecker.isBatteryUnrestricted(context),
                    notification = PermissionChecker.hasNotificationPermission(context),
                    deviceOwner = PermissionChecker.isDeviceOwner(context),
                    modeLabel = GuardRuntime.mode.value.name,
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

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { SetupViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
