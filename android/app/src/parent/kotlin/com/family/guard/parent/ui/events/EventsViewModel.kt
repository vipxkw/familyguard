package com.family.guard.parent.ui.events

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

data class EventRow(
    val id: Long,
    val type: String,
    val pkg: String,
    val message: String,
    val at: Long,
)

sealed interface EventsUiState {
    data object Loading : EventsUiState

    data class Content(
        val items: List<EventRow>,
        val total: Int,
        val page: Int,
        val pages: Int,
        val loadingMore: Boolean = false,
    ) : EventsUiState {
        val hasMore: Boolean get() = page < pages
    }

    data object Empty : EventsUiState
    data class Error(val message: String) : EventsUiState
}

class EventsViewModel(
    application: Application,
    private val deviceId: String,
) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<EventsUiState>(EventsUiState.Loading)
    val state: StateFlow<EventsUiState> = _state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = EventsUiState.Loading
            load(page = 1, append = false)
        }
    }

    fun loadMore() {
        val current = _state.value as? EventsUiState.Content ?: return
        if (current.loadingMore || !current.hasMore) return
        _state.value = current.copy(loadingMore = true)
        viewModelScope.launch { load(page = current.page + 1, append = true) }
    }

    private suspend fun load(page: Int, append: Boolean) {
        repository.events(deviceId, page)
            .onSuccess { res ->
                val rows = res.events.map {
                    EventRow(
                        id = it.id,
                        type = it.type,
                        pkg = it.pkg,
                        message = it.message,
                        at = it.at,
                    )
                }
                if (!append && rows.isEmpty()) {
                    _state.value = EventsUiState.Empty
                    return@onSuccess
                }
                val merged = if (append) {
                    // 服务端按 id 倒序做偏移分页：拉第二页时如果有新事件插到表头，
                    // 第一页最后一条会被再返回一次，LazyColumn 的 key 重复会直接崩。
                    (((_state.value as? EventsUiState.Content)?.items ?: emptyList()) + rows)
                        .distinctBy { it.id }
                } else {
                    rows
                }
                _state.value = EventsUiState.Content(
                    items = merged,
                    total = res.total,
                    page = res.page,
                    pages = res.pages,
                )
            }
            .onFailure {
                if (append) {
                    // 追加失败时保留已有列表，只把 loadingMore 复位
                    val current = _state.value as? EventsUiState.Content
                    if (current != null) _state.value = current.copy(loadingMore = false)
                } else {
                    _state.value = EventsUiState.Error(it.message.orEmpty())
                }
            }
    }

    companion object {
        fun factory(deviceId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EventsViewModel(
                    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!,
                    deviceId,
                )
            }
        }
    }
}
