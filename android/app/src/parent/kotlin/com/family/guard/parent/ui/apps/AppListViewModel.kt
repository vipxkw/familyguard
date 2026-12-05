package com.family.guard.parent.ui.apps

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

data class AppRow(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val locked: Boolean = false,
    val limitMinutes: Int = 0,
    val installedLabel: String = "",
)

sealed interface AppListUiState {
    data object Loading : AppListUiState
    data class Content(
        val apps: List<AppRow>,
        val saving: Boolean = false,
        /** false = 非系统应用（默认），true = 系统应用。与 Web 控制台的默认行为保持一致。 */
        val showSystem: Boolean = false,
        /** 有未保存的规则改动：刷新前要拦一下。 */
        val dirty: Boolean = false,
    ) : AppListUiState {
        val userApps: List<AppRow> get() = apps.filterNot { it.system }
        val systemApps: List<AppRow> get() = apps.filter { it.system }
        val visibleApps: List<AppRow> get() = if (showSystem) systemApps else userApps
    }

    data object Empty : AppListUiState
    data class Error(val message: String) : AppListUiState
}

class AppListViewModel(
    application: Application,
    private val deviceId: String,
) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<AppListUiState>(AppListUiState.Loading)
    val state: StateFlow<AppListUiState> = _state

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private var policy: Policy = Policy()

    init {
        refresh()
    }

    fun refresh() {
        if ((_state.value as? AppListUiState.Content)?.dirty == true) {
            _message.value = "dirty"
            return
        }
        viewModelScope.launch {
            _state.value = AppListUiState.Loading
            val detail = repository.deviceDetail(deviceId)
            detail.onFailure {
                _state.value = AppListUiState.Error(it.message.orEmpty())
                return@launch
            }
            policy = detail.getOrNull()?.second ?: Policy()
            repository.apps(deviceId)
                .onSuccess { list ->
                    if (list.isEmpty()) {
                        _state.value = AppListUiState.Empty
                        return@launch
                    }
                    val rows = list.map { app ->
                        val rule = policy.ruleFor(app.pkg)
                        AppRow(
                            pkg = app.pkg,
                            label = app.label.ifBlank { app.pkg },
                            system = app.system,
                            locked = rule?.locked ?: false,
                            limitMinutes = rule?.dailyLimitMinutes ?: 0,
                            installedLabel = formatInstalled(app.installedAt),
                        )
                    }
                    _state.value = AppListUiState.Content(rows)
                }
                .onFailure { _state.value = AppListUiState.Error(it.message.orEmpty()) }
        }
    }

    fun setShowSystem(value: Boolean) {
        val current = _state.value as? AppListUiState.Content ?: return
        _state.value = current.copy(showSystem = value)
    }

    fun toggleLocked(pkg: String, locked: Boolean) {
        update { rows -> rows.map { if (it.pkg == pkg) it.copy(locked = locked) else it } }
    }

    /** 直接设定某个应用的每日额度（0 = 不限），供时长选择弹窗调用。 */
    fun setLimit(pkg: String, minutes: Int) {
        update { rows -> rows.map { if (it.pkg == pkg) it.copy(limitMinutes = minutes) else it } }
    }

    fun cycleLimit(pkg: String) {
        val steps = listOf(0, 30, 60, 120)
        update { rows ->
            rows.map {
                if (it.pkg == pkg) {
                    val next = steps[(steps.indexOf(it.limitMinutes).coerceAtLeast(0) + 1) % steps.size]
                    it.copy(limitMinutes = next)
                } else {
                    it
                }
            }
        }
    }

    fun save() {
        val current = _state.value as? AppListUiState.Content ?: return
        if (current.saving) return
        _state.value = current.copy(saving = true)
        val visible = current.apps.map { it.pkg }.toSet()
        val kept = policy.rules.filter { it.pkg !in visible }
        val updated = current.apps
            .filter { it.locked || it.limitMinutes > 0 }
            .map { AppRule(it.pkg, it.label, it.limitMinutes, it.locked) }
        viewModelScope.launch {
            repository.updatePolicy(deviceId, policy.copy(rules = kept + updated))
                .onSuccess {
                    policy = it
                    _message.value = "ok"
                    _state.value = _state.value.let { s ->
                        if (s is AppListUiState.Content) s.copy(dirty = false) else s
                    }
                }
                .onFailure { _message.value = "fail" }
                    // 只把 saving 复位，不要整体回写发请求前的快照：
                    // 这段时间里用户改的开关/时长会被悄悄打回旧值
                    _state.value = _state.value.let { s ->
                        if (s is AppListUiState.Content) s.copy(saving = false) else s
                    }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun formatInstalled(ts: Long): String {
        if (ts <= 0L) return ""
        return runCatching {
            java.time.Instant.ofEpochMilli(ts)
                .atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
        }.getOrDefault("")
    }

    private fun update(block: (List<AppRow>) -> List<AppRow>) {
        val current = _state.value as? AppListUiState.Content ?: return
        _state.value = current.copy(apps = block(current.apps), dirty = true)
    }

    companion object {
        fun factory(deviceId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AppListViewModel(
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!,
                    deviceId,
                )
            }
        }
    }
}
