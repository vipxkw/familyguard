package com.family.guard.parent.ui.schedules

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.Policy
import com.family.guard.domain.model.ScheduleWindow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class AppOption(
    val pkg: String,
    val label: String,
    val system: Boolean,
)

/** 正在编辑的时段。-1 表示新建。 */
data class ScheduleDraft(
    val index: Int = -1,
    val label: String = "",
    val days: Set<Int> = setOf(1, 2, 3, 4, 5),
    val start: String = "19:00",
    val end: String = "21:00",
    val allowed: Set<String> = emptySet(),
)

data class SchedulesUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val windows: List<ScheduleWindow> = emptyList(),
    val apps: List<AppOption> = emptyList(),
    val draft: ScheduleDraft? = null,
    val saving: Boolean = false,
    val invalid: String? = null,
    /** 应用选择对话框是否打开，以及它自己的临时勾选状态。 */
    val pickerOpen: Boolean = false,
    val pickerSelection: Set<String> = emptySet(),
    /** 有未保存的时段改动：刷新前要拦一下。 */
    val dirty: Boolean = false,
)

class SchedulesViewModel(
    application: Application,
    private val deviceId: String,
) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow(SchedulesUiState())
    val state: StateFlow<SchedulesUiState> = _state

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private var policy: Policy = Policy()

    private val timePattern = Regex("^\\d{1,2}:\\d{2}$")

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.loading.not() && _state.value.dirty) {
            _message.value = "dirty"
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null, dirty = false)
            repository.deviceDetail(deviceId)
                .onSuccess { (_, loaded) ->
                    policy = loaded
                    _state.value = _state.value.copy(
                        loading = false,
                        windows = loaded.schedules,
                        error = null,
                    )
                }
                .onFailure {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = it.message.orEmpty(),
                    )
                }
            // 应用清单只是给白名单选择用，失败不影响时段本身的编辑
            repository.apps(deviceId).onSuccess { list ->
                _state.value = _state.value.copy(
                    apps = list.map {
                        AppOption(it.pkg, it.label.ifBlank { it.pkg }, it.system)
                    },
                )
            }
        }
    }

    fun startNew() {
        _state.value = _state.value.copy(
            draft = ScheduleDraft(),
            invalid = null,
            pickerOpen = false,
        )
    }

    fun startEdit(index: Int) {
        val w = _state.value.windows.getOrNull(index) ?: return
        _state.value = _state.value.copy(
            draft = ScheduleDraft(
                index = index,
                label = w.label,
                days = w.days.toSet(),
                start = w.start,
                end = w.end,
                allowed = w.allowedPackages.toSet(),
            ),
            invalid = null,
            pickerOpen = false,
        )
    }

    fun cancelDraft() {
        _state.value = _state.value.copy(draft = null, invalid = null, pickerOpen = false)
    }

    fun onLabelChange(value: String) = updateDraft { it.copy(label = value) }

    fun toggleDay(day: Int) = updateDraft {
        val days = if (day in it.days) it.days - day else it.days + day
        it.copy(days = days)
    }

    fun onStartChange(value: String) = updateDraft { it.copy(start = value.take(5)) }

    fun onEndChange(value: String) = updateDraft { it.copy(end = value.take(5)) }

    fun openPicker() {
        val draft = _state.value.draft ?: return
        _state.value = _state.value.copy(pickerOpen = true, pickerSelection = draft.allowed)
    }

    fun togglePicker(pkg: String) {
        val current = _state.value
        val next = if (pkg in current.pickerSelection) {
            current.pickerSelection - pkg
        } else {
            current.pickerSelection + pkg
        }
        _state.value = current.copy(pickerSelection = next)
    }

    fun cancelPicker() {
        _state.value = _state.value.copy(pickerOpen = false)
    }

    fun confirmPicker() {
        val selection = _state.value.pickerSelection
        _state.value = _state.value.copy(pickerOpen = false)
        updateDraft { it.copy(allowed = selection) }
    }

    /** 把草稿写回列表（还没下发），随后由「保存并下发」统一提交。 */
    fun confirmDraft() {
        val current = _state.value
        val draft = current.draft ?: return
        if (!timePattern.matches(draft.start) || !timePattern.matches(draft.end)) {
            _state.value = current.copy(invalid = "time")
            return
        }
        if (draft.start == draft.end) {
            _state.value = current.copy(invalid = "same")
            return
        }
        if (draft.days.isEmpty()) {
            _state.value = current.copy(invalid = "days")
            return
        }
        val window = ScheduleWindow(
            label = draft.label.trim(),
            days = draft.days.sorted(),
            start = draft.start,
            end = draft.end,
            allowedPackages = draft.allowed.toList(),
        )
        val windows = current.windows.toMutableList()
        if (draft.index in windows.indices) {
            windows[draft.index] = window
        } else {
            windows.add(window)
        }
        _state.value = current.copy(windows = windows, draft = null, invalid = null)
    }

    fun delete(index: Int) {
        val current = _state.value
        if (index !in current.windows.indices) return
        val windows = current.windows.toMutableList().apply { removeAt(index) }
        _state.value = current.copy(windows = windows)
    }

    fun save() {
        val current = _state.value
        if (current.saving) return
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            repository.updatePolicy(deviceId, policy.copy(schedules = current.windows))
                .onSuccess {
                    policy = it
                    _message.value = "ok"
                    _state.value = _state.value.copy(windows = it.schedules, saving = false, dirty = false)
                }
                .onFailure {
                    _message.value = "fail"
                    _state.value = _state.value.copy(saving = false)
                }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun updateDraft(block: (ScheduleDraft) -> ScheduleDraft) {
        val current = _state.value
        val draft = current.draft ?: return
        _state.value = current.copy(draft = block(draft), invalid = null, dirty = true)
    }

    companion object {
        fun factory(deviceId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SchedulesViewModel(
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!,
                    deviceId,
                )
            }
        }
    }
}
