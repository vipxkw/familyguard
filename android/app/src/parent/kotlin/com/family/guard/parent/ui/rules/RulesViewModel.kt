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

/** 可加入规则的应用（尚未配置规则的那些）。 */
data class RuleCandidate(
    val pkg: String,
    val label: String,
    val system: Boolean,
)

sealed interface RulesUiState {
    data object Loading : RulesUiState

    data class Content(
        val rules: List<AppRule>,
        val saving: Boolean = false,
        val candidates: List<RuleCandidate> = emptyList(),
        /** 有未保存的规则改动：刷新前要拦一下。 */
        val dirty: Boolean = false,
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
        if ((_state.value as? RulesUiState.Content)?.dirty == true) {
            _savedMessage.value = "dirty"
            return
        }
        viewModelScope.launch {
            _state.value = RulesUiState.Loading
            repository.deviceDetail(deviceId)
                .onSuccess { (_, loaded) ->
                    policy = loaded
                    _state.value = RulesUiState.Content(loaded.rules)
                    // 已安装应用里挑出还没配规则的，供「添加规则」使用
                    repository.apps(deviceId).onSuccess { apps ->
                        val existing = loaded.rules.map { it.pkg }.toSet()
                        val candidates = apps
                            .filter { it.pkg !in existing }
                            .map { RuleCandidate(it.pkg, it.label.ifBlank { it.pkg }, it.system) }
                        val current = _state.value as? RulesUiState.Content ?: return@onSuccess
                        _state.value = current.copy(candidates = candidates)
                    }
                }
                .onFailure { _state.value = RulesUiState.Error(it.message.orEmpty()) }
        }
    }

    /** 从已安装应用里新增一条规则（默认不限时、未禁用）。 */
    fun addRule(pkg: String, label: String) {
        val current = _state.value as? RulesUiState.Content ?: return
        if (current.rules.any { it.pkg == pkg }) return
        _state.value = current.copy(
            rules = current.rules + AppRule(pkg, label, 0, false),
            candidates = current.candidates.filterNot { it.pkg == pkg },
            dirty = true,
        )
    }

    fun toggleLocked(pkg: String, locked: Boolean) {
        val current = _state.value as? RulesUiState.Content ?: return
        val updated = current.rules.map { if (it.pkg == pkg) it.copy(locked = locked) else it }
        _state.value = current.copy(rules = updated, dirty = true)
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
        _state.value = current.copy(rules = updated, dirty = true)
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
                    // 只把 saving 复位，不要整体回写发请求前的快照：
                    // 这段时间里用户改的开关/时长会被悄悄打回旧值
                    _state.value = _state.value.let { s ->
                        if (s is RulesUiState.Content) s.copy(saving = false) else s
                    }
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
