package com.family.guard.parent.ui.rules

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.AppRule
import com.family.guard.domain.model.Policy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface RulesUiState {
    data object Loading : RulesUiState

    data class Content(
        val rules: List<AppRule>,
        val saving: Boolean = false,
    ) : RulesUiState

    data object Empty : RulesUiState
    data class Error(val message: String) : RulesUiState
}

class RulesViewModel(
    application: Application,
    private val deviceId: String,
) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<RulesUiState>(RulesUiState.Loading)
    val state: StateFlow<RulesUiState> = _state

    private var policy: Policy = Policy()
    private val _savedMessage = MutableStateFlow<String?>(null)
    val savedMessage: StateFlow<String?> = _savedMessage

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = RulesUiState.Loading
            repository.deviceDetail(deviceId)
                .onSuccess { (_, loaded) ->
                    policy = loaded
                    _state.value = if (loaded.rules.isEmpty()) {
                        RulesUiState.Empty
                    } else {
                        RulesUiState.Content(loaded.rules)
                    }
                }
                .onFailure { _state.value = RulesUiState.Error(it.message.orEmpty()) }
        }
    }

    fun toggleLocked(pkg: String, locked: Boolean) {
        val current = _state.value as? RulesUiState.Content ?: return
        val updated = current.rules.map { if (it.pkg == pkg) it.copy(locked = locked) else it }
        _state.value = current.copy(rules = updated)
    }

    fun changeLimit(pkg: String, delta: Int) {
        val current = _state.value as? RulesUiState.Content ?: return
        val updated = current.rules.map {
            if (it.pkg == pkg) {
                it.copy(dailyLimitMinutes = (it.dailyLimitMinutes + delta).coerceIn(0, 600))
            } else {
                it
            }
        }
        _state.value = current.copy(rules = updated)
    }

    fun save() {
        val current = _state.value as? RulesUiState.Content ?: return
        if (current.saving) return
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            repository.updatePolicy(deviceId, policy.copy(rules = current.rules))
                .onSuccess { saved ->
                    policy = saved
                    _savedMessage.value = "ok"
                }
                .onFailure { _savedMessage.value = "fail" }
            _state.value = current.copy(saving = false)
        }
    }

    fun clearMessage() {
        _savedMessage.value = null
    }

    companion object {
        fun factory(deviceId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                RulesViewModel(
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!,
                    deviceId,
                )
            }
        }
    }
}
