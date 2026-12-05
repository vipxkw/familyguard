package com.family.guard.parent.ui.policy

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.Policy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface PolicyEditUiState {
    data object Loading : PolicyEditUiState

    data class Content(
        val dailyLimit: String = "120",
        val quizEnabled: Boolean = true,
        val quizMinutes: String = "10",
        val bedtimeEnabled: Boolean = false,
        val bedtimeStart: String = "21:30",
        val bedtimeEnd: String = "07:00",
        val requirePassword: Boolean = false,
        val guardSystem: Boolean = true,
        /** 设备是否已经设置过管控密码，决定按钮显示「设置」还是「修改」。 */
        val pinSet: Boolean = false,
        val saving: Boolean = false,
        /** 客户端校验失败时的文案 key，交给界面映射字符串资源。 */
        val invalid: String? = null,
        /** 有未保存的改动：此时刷新会把用户正在改的内容冲掉，必须先拦一下。 */
        val dirty: Boolean = false,
    ) : PolicyEditUiState

    data class Error(val message: String) : PolicyEditUiState
}

class PolicyEditViewModel(
    application: Application,
    private val deviceId: String,
) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<PolicyEditUiState>(PolicyEditUiState.Loading)
    val state: StateFlow<PolicyEditUiState> = _state

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private var policy: Policy = Policy()

    private val timePattern = Regex("^\\d{1,2}:\\d{2}$")

    init {
        refresh()
    }

    fun refresh() {
        if ((_state.value as? PolicyEditUiState.Content)?.dirty == true) {
            _message.value = "dirty"
            return
        }
        viewModelScope.launch {
            _state.value = PolicyEditUiState.Loading
            repository.deviceDetail(deviceId)
                .onSuccess { (_, loaded) ->
                    policy = loaded
                    _state.value = PolicyEditUiState.Content(
                        dailyLimit = loaded.dailyLimitMinutes.toString(),
                        quizEnabled = loaded.quizEnabled,
                        quizMinutes = loaded.quizPassMinutes.toString(),
                        // 服务端把「关掉宵禁」存成空字符串，这里据此还原开关状态
                        bedtimeEnabled = loaded.bedtimeStart.isNotBlank() && loaded.bedtimeEnd.isNotBlank(),
                        bedtimeStart = loaded.bedtimeStart.ifBlank { "21:30" },
                        bedtimeEnd = loaded.bedtimeEnd.ifBlank { "07:00" },
                        requirePassword = loaded.requirePassword,
                        guardSystem = loaded.guardSystem,
                        pinSet = loaded.appPasswordHash.isNotEmpty(),
                    )
                }
                .onFailure { _state.value = PolicyEditUiState.Error(it.message.orEmpty()) }
        }
    }

    fun onDailyLimitChange(value: String) = update {
        it.copy(dailyLimit = value.filter { ch -> ch.isDigit() }.take(4), invalid = null)
    }

    fun onQuizEnabledChange(value: Boolean) = update { it.copy(quizEnabled = value, invalid = null) }

    fun onQuizMinutesChange(value: String) = update {
        it.copy(quizMinutes = value.filter { ch -> ch.isDigit() }.take(3), invalid = null)
    }

    fun onBedtimeEnabledChange(value: Boolean) = update { it.copy(bedtimeEnabled = value, invalid = null) }

    fun onBedtimeStartChange(value: String) = update {
        it.copy(bedtimeStart = value.take(5), invalid = null)
    }

    fun onBedtimeEndChange(value: String) = update {
        it.copy(bedtimeEnd = value.take(5), invalid = null)
    }

    fun onRequirePasswordChange(value: Boolean) = update { it.copy(requirePassword = value) }

    fun onGuardSystemChange(value: Boolean) = update { it.copy(guardSystem = value) }

    fun save() {
        val current = _state.value as? PolicyEditUiState.Content ?: return
        if (current.saving) return

        val dailyLimit = current.dailyLimit.toIntOrNull()
        if (dailyLimit == null || dailyLimit > 1440) {
            _state.value = current.copy(invalid = "dailyLimit")
            return
        }
        val quizMinutes = current.quizMinutes.toIntOrNull() ?: 10
        if (current.quizEnabled && quizMinutes !in 1..120) {
            _state.value = current.copy(invalid = "quizMinutes")
            return
        }
        if (current.bedtimeEnabled) {
            if (!timePattern.matches(current.bedtimeStart) || !timePattern.matches(current.bedtimeEnd)) {
                _state.value = current.copy(invalid = "bedtime")
                return
            }
            if (current.bedtimeStart == current.bedtimeEnd) {
                _state.value = current.copy(invalid = "bedtimeSame")
                return
            }
        }

        _state.value = current.copy(saving = true, invalid = null)
        val updated = policy.copy(
            dailyLimitMinutes = dailyLimit,
            quizEnabled = current.quizEnabled,
            quizPassMinutes = quizMinutes.coerceIn(1, 120),
            // 关掉宵禁就下发空字符串，被控端据此判定「没有宵禁」
            bedtimeStart = if (current.bedtimeEnabled) current.bedtimeStart else "",
            bedtimeEnd = if (current.bedtimeEnabled) current.bedtimeEnd else "",
            requirePassword = current.requirePassword,
            guardSystem = current.guardSystem,
        )
        viewModelScope.launch {
            repository.updatePolicy(deviceId, updated)
                .onSuccess {
                    policy = it
                    _message.value = "ok"
                    _state.value = PolicyEditUiState.Content(
                        dailyLimit = it.dailyLimitMinutes.toString(),
                        quizEnabled = it.quizEnabled,
                        quizMinutes = it.quizPassMinutes.toString(),
                        bedtimeEnabled = it.bedtimeStart.isNotBlank() && it.bedtimeEnd.isNotBlank(),
                        bedtimeStart = it.bedtimeStart.ifBlank { "21:30" },
                        bedtimeEnd = it.bedtimeEnd.ifBlank { "07:00" },
                        requirePassword = it.requirePassword,
                        guardSystem = it.guardSystem,
                        pinSet = it.appPasswordHash.isNotEmpty(),
                    )
                }
                .onFailure {
                    _message.value = "fail"
                    // 只把 saving 复位，不要整体回写发请求前的快照：
                    // 这段时间里用户改的开关/时长会被悄悄打回旧值
                    _state.value = _state.value.let { s ->
                        if (s is PolicyEditUiState.Content) s.copy(saving = false) else s
                    }
                }
        }
    }

    /**
     * 设置 / 清除管控密码。传空串表示清除。
     * 校验放在界面层做（两次输入是否一致），这里只负责下发并回填状态。
     */
    fun setPin(pin: String) {
        val current = _state.value as? PolicyEditUiState.Content ?: return
        viewModelScope.launch {
            repository.setPin(deviceId, pin)
                .onSuccess { res ->
                    // 用服务端回传的策略覆盖本地副本，否则下次整体保存会把旧哈希写回去
                    res.policy?.let { policy = it }
                    _state.value = current.copy(pinSet = res.pinSet)
                    _message.value = "ok"
                }
                .onFailure { _message.value = "fail" }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun update(block: (PolicyEditUiState.Content) -> PolicyEditUiState.Content) {
        val current = _state.value as? PolicyEditUiState.Content ?: return
        _state.value = block(current).copy(dirty = true)
    }

    companion object {
        fun factory(deviceId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                PolicyEditViewModel(
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!,
                    deviceId,
                )
            }
        }
    }
}
