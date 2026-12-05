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
                    // 取不到就留空，界面上显示「获取失败，点击重试」，别把 ------ 当成码让人抄
                    val code = repository.pairCode().getOrNull().orEmpty()
                    _state.value = DevicesUiState.Empty(code)
                } else {
                    val code = repository.pairCode().getOrNull().orEmpty()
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
