package com.family.guard.parent.ui.profile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class ProfileUiState(
    val name: String = "",
    val server: String = "",
    val version: String = "",
    val loading: Boolean = true,
)

class ProfileViewModel(application: Application) : AndroidViewModel(application) {

    private val store = ServiceLocator.policyStore

    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state

    init {
        viewModelScope.launch {
            val name = runCatching { store.parentName() }.getOrDefault("")
            val server = runCatching { store.serverUrl() }.getOrDefault("")
            val version = runCatching {
                val pm = getApplication<Application>().packageManager
                pm.getPackageInfo(getApplication<Application>().packageName, 0).versionName.orEmpty()
            }.getOrDefault("")
            _state.value = ProfileUiState(name = name, server = server, version = version, loading = false)
        }
    }

    /** 退出登录：清掉账号 token 与昵称，设备配对信息保留。 */
    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { store.clearParent() }
            onDone()
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { ProfileViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
