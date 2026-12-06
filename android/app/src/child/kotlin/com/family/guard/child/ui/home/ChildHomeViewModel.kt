package com.family.guard.child.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.AppUsageItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

sealed interface ChildHomeUiState {
    data object Loading : ChildHomeUiState

    data class Content(
        val deviceName: String,
        val modeLabel: String,
        val paired: Boolean,
        val online: Boolean,
        val serviceRunning: Boolean,
        val activated: Boolean,
        val usedMinutes: Int,
        val limitMinutes: Int,
        val remainingMinutes: Int,
        val totalMinutes: Int = 0,
        val apps: List<AppUsageItem>,
        val lastSyncAt: Long,
        /**
         * 现在是不是宵禁时段。
         * 宵禁期间统计窗口是空的（这期间的用时不记入当天额度），
         * 于是「剩余」永远等于总额度 —— 家长看到「还能玩 2 小时」，
         * 实际上现在根本不许玩。首页必须把这个状态说清楚。
         */
        val inBedtime: Boolean = false,
    ) : ChildHomeUiState

    data object Empty : ChildHomeUiState

    data class Error(val message: String) : ChildHomeUiState
}

private data class HomeSnapshot(
    val deviceName: String,
    val paired: Boolean,
    val usedMinutes: Int,
    val totalMinutes: Int,
    val limitMinutes: Int,
    val apps: List<AppUsageItem>,
    val lastSyncAt: Long,
    val inBedtime: Boolean,
)

class ChildHomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<ChildHomeUiState>(ChildHomeUiState.Loading)
    val state: StateFlow<ChildHomeUiState> = _state

    init {
        observeData()
        observeRuntime()
    }

    private fun observeData() {
        viewModelScope.launch {
            combine(
                repository.policy,
                repository.paired,
                repository.lastSync,
                repository.deviceName,
                repository.usage(),
            ) { policy, paired, lastSync, deviceName, usage ->
                val used = usage.sumOf { it.minutes }
                val apps = usage
                    .sortedByDescending { it.minutes }
                    .take(8)
                    .map {
                        AppUsageItem(
                            pkg = it.packageName,
                            label = it.label.ifBlank { it.packageName },
                            minutes = it.minutes,
                            limitMinutes = policy.ruleFor(it.packageName)?.dailyLimitMinutes ?: 0,
                        )
                    }
                HomeSnapshot(
                    deviceName = deviceName,
                    paired = paired,
                    usedMinutes = used,
                    limitMinutes = policy.dailyLimitMinutes,
                    totalMinutes = runCatching {
                        com.family.guard.child.engine.UsageTracker.snapshot(getApplication(), policy).totalAllMinutes
                    }.getOrDefault(used),
                    apps = apps,
                    lastSyncAt = lastSync,
                    inBedtime = com.family.guard.domain.PolicyEvaluator.isBedtime(
                        policy,
                        java.time.LocalTime.now(),
                    ),
                )
            }.catch { throwable ->
                _state.value = ChildHomeUiState.Error(throwable.message.orEmpty())
            }.collect { snapshot ->
                _state.value = if (!snapshot.paired) {
                    ChildHomeUiState.Empty
                } else {
                    ChildHomeUiState.Content(
                        deviceName = snapshot.deviceName,
                        modeLabel = GuardEnforcer.modeLabel(GuardRuntime.mode.value),
                        paired = true,
                        online = false,
                        serviceRunning = GuardRuntime.serviceRunning.value,
                        activated = GuardRuntime.canEnforce,
                        usedMinutes = snapshot.usedMinutes,
                        limitMinutes = snapshot.limitMinutes,
                        remainingMinutes = (snapshot.limitMinutes - snapshot.usedMinutes).coerceAtLeast(0),
                        totalMinutes = snapshot.totalMinutes,
                        apps = snapshot.apps,
                        lastSyncAt = snapshot.lastSyncAt,
                        inBedtime = snapshot.inBedtime,
                    )
                }
            }
        }
    }

    private fun observeRuntime() {
        viewModelScope.launch {
            while (true) {
                val current = _state.value
                if (current is ChildHomeUiState.Content) {
                    _state.value = current.copy(
                        modeLabel = GuardEnforcer.modeLabel(GuardRuntime.mode.value),
                        serviceRunning = GuardRuntime.serviceRunning.value,
                        activated = GuardRuntime.canEnforce,
                        online = ServiceLocator.policyStore.isOnline(),
                    )
                }
                delay(2_000L)
            }
        }
    }

    fun refresh() {
        if (_state.value is ChildHomeUiState.Empty) return
        viewModelScope.launch {
            val result = repository.refreshPolicy()
            result.onFailure {
                // 断网时保留本地缓存内容，只有首次加载失败才展示错误页
                if (_state.value !is ChildHomeUiState.Content) {
                    _state.value = ChildHomeUiState.Error(it.message.orEmpty())
                }
            }
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { ChildHomeViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
