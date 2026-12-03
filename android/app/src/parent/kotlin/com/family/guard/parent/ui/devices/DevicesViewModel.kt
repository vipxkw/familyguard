package com.family.guard.parent.ui.devices

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.data.remote.DeviceDto
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface DevicesUiState {
    data object Loading : DevicesUiState

    data class Content(
        val devices: List<DeviceDto>,
        val pairCode: String,
    ) : DevicesUiState

    data class Empty(val pairCode: String) : DevicesUiState
    data class Error(val message: String) : DevicesUiState
}

class DevicesViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<DevicesUiState>(DevicesUiState.Loading)
    val state: StateFlow<DevicesUiState> = _state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = DevicesUiState.Loading
            val result = repository.devices()
            result.onSuccess { devices ->
                if (devices.isEmpty()) {
                    val code = repository.pairCode().getOrDefault("------")
                    _state.value = DevicesUiState.Empty(code)
                } else {
                    val code = repository.pairCode().getOrDefault("------")
                    _state.value = DevicesUiState.Content(devices, code)
                }
            }.onFailure { throwable ->
                _state.value = DevicesUiState.Error(throwable.message.orEmpty())
            }
        }
    }

    fun pairCode(onResult: (String) -> Unit) {
        viewModelScope.launch {
            repository.pairCode().onSuccess(onResult)
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { DevicesViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
