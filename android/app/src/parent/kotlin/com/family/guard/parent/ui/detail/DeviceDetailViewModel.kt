package com.family.guard.parent.ui.detail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.data.remote.DeviceDto
import com.family.guard.data.remote.UsageItemDto
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.Policy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface DeviceDetailUiState {
    data object Loading : DeviceDetailUiState

    data class Content(
        val device: DeviceDto,
        val policy: Policy,
        val usage: List<UsageItemDto> = emptyList(),
        val commandInFlight: Boolean = false,
    ) : DeviceDetailUiState

    data object Empty : DeviceDetailUiState
    data class Error(val message: String) : DeviceDetailUiState
}

class DeviceDetailViewModel(
    application: Application,
    private val deviceId: String,
) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<DeviceDetailUiState>(DeviceDetailUiState.Loading)
    val state: StateFlow<DeviceDetailUiState> = _state

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            if (_state.value !is DeviceDetailUiState.Content) {
                _state.value = DeviceDetailUiState.Loading
            }
            val detail = repository.deviceDetail(deviceId)
            detail.onSuccess { (device, policy) ->
                // 失败要能看出来：把失败当成空列表，家长会以为孩子今天没玩手机
                val usageResult = repository.usageOf(deviceId)
                val usage = usageResult.getOrNull()?.second.orEmpty()
                _state.value = DeviceDetailUiState.Content(device, policy, usage)
                if (usageResult.isFailure) _message.value = "fail:usage"
            }.onFailure { throwable ->
                if (_state.value !is DeviceDetailUiState.Content) {
                    _state.value = DeviceDetailUiState.Error(throwable.message.orEmpty())
                }
            }
        }
    }

    fun sendCommand(type: String) {
        val current = _state.value as? DeviceDetailUiState.Content ?: return
        if (current.commandInFlight) return
        _state.value = current.copy(commandInFlight = true)
        viewModelScope.launch {
            repository.sendCommand(deviceId, type)
                .onSuccess { _message.value = "ok:$type" }
                .onFailure { _message.value = "fail:$type" }
            _state.value = current.copy(commandInFlight = false)
            refresh()
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    companion object {
        fun factory(deviceId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DeviceDetailViewModel(
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!,
                    deviceId,
                )
            }
        }
    }
}
