package com.family.guard.child.ui.pair

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface PairUiState {
    data object Loading : PairUiState

    data class Content(
        val server: String,
        val code: String,
        val deviceName: String,
        val submitting: Boolean = false,
        val errorMessage: String? = null,
        val paired: Boolean = false,
    ) : PairUiState

    data object Empty : PairUiState
    data class Error(val message: String) : PairUiState
}

class PairViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<PairUiState>(PairUiState.Loading)
    val state: StateFlow<PairUiState> = _state

    init {
        viewModelScope.launch {
            val server = repository.currentServer()
            _state.value = PairUiState.Content(
                server = server,
                code = "",
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}",
            )
        }
    }

    fun onServerChange(value: String) = update { it.copy(server = value, errorMessage = null) }

    fun onCodeChange(value: String) = update {
        it.copy(code = value.filter { ch -> ch.isDigit() }.take(6), errorMessage = null)
    }

    fun onNameChange(value: String) = update { it.copy(deviceName = value, errorMessage = null) }

    fun submit(onSuccess: () -> Unit) {
        val current = _state.value as? PairUiState.Content ?: return
        if (current.code.length != 6) {
            _state.value = current.copy(errorMessage = "invalid-code")
            return
        }
        if (current.submitting) return
        _state.value = current.copy(submitting = true, errorMessage = null)
        viewModelScope.launch {
            val result = repository.pair(
                server = current.server,
                code = current.code,
                deviceName = current.deviceName.ifBlank { "孩子的手机" },
                model = Build.MODEL,
                sdk = Build.VERSION.SDK_INT,
                battery = 0,
                installedAt = com.family.guard.child.engine.InstalledApps.appInstalledAt(getApplication()),
            )
            result.onSuccess {
                repository.refreshPolicy()
                _state.value = current.copy(submitting = false, paired = true)
                onSuccess()
            }.onFailure { throwable ->
                _state.value = current.copy(
                    submitting = false,
                    errorMessage = throwable.message ?: "pair-failed",
                )
            }
        }
    }

    private fun update(block: (PairUiState.Content) -> PairUiState.Content) {
        val current = _state.value
        if (current is PairUiState.Content) {
            _state.value = block(current)
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { PairViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
