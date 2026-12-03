package com.family.guard.parent.ui.login

import android.app.Application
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

sealed interface LoginUiState {
    data object Loading : LoginUiState

    data class Content(
        val server: String,
        val username: String = "",
        val password: String = "",
        val submitting: Boolean = false,
        val errorMessage: String? = null,
    ) : LoginUiState

    data object Empty : LoginUiState
    data class Error(val message: String) : LoginUiState
}

class LoginViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<LoginUiState>(LoginUiState.Loading)
    val state: StateFlow<LoginUiState> = _state

    init {
        viewModelScope.launch {
            _state.value = LoginUiState.Content(server = repository.currentServer())
        }
    }

    fun onServerChange(value: String) = update { it.copy(server = value) }

    fun onUsernameChange(value: String) = update { it.copy(username = value) }

    fun onPasswordChange(value: String) = update { it.copy(password = value) }

    fun submit(onSuccess: () -> Unit) {
        val current = _state.value as? LoginUiState.Content ?: return
        if (current.server.isBlank() || current.username.isBlank() || current.password.isBlank()) {
            _state.value = current.copy(errorMessage = "empty")
            return
        }
        if (current.submitting) return
        _state.value = current.copy(submitting = true, errorMessage = null)
        viewModelScope.launch {
            repository.login(current.server, current.username, current.password)
                .onSuccess {
                    _state.value = current.copy(submitting = false)
                    onSuccess()
                }
                .onFailure { throwable ->
                    _state.value = current.copy(
                        submitting = false,
                        errorMessage = throwable.message ?: "failed",
                    )
                }
        }
    }

    private fun update(block: (LoginUiState.Content) -> LoginUiState.Content) {
        val current = _state.value
        if (current is LoginUiState.Content) {
            _state.value = block(current)
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { LoginViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
