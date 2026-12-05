package com.family.guard.child.ui.lock

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.LockState
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.BlockReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface LockUiState {
    data object Loading : LockUiState

    data class Content(
        val pkg: String,
        val label: String,
        val reason: BlockReason,
        val remainingMinutes: Int,
        val canQuiz: Boolean,
        val passMinutes: Int,
        val pin: String = "",
        val pinError: Boolean = false,
        val showQuiz: Boolean = false,
    ) : LockUiState

    data object Empty : LockUiState
    data class Error(val message: String) : LockUiState
}

class LockViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<LockUiState>(LockUiState.Loading)
    val state: StateFlow<LockUiState> = _state

    /** 当前绑定的锁；放行时据此决定是「只放这一个应用」还是「全局放行」。 */
    private var bound: LockState? = null

    init {
        bind(GuardRuntime.lockState.value)
    }

    fun bind(lock: LockState?) {
        bound = lock
        if (lock == null) {
            _state.value = LockUiState.Empty
            return
        }
        val content = (_state.value as? LockUiState.Content)
        _state.value = LockUiState.Content(
            pkg = lock.pkg,
            label = lock.label,
            reason = lock.reason,
            remainingMinutes = lock.remainingMinutes,
            canQuiz = lock.canQuiz,
            passMinutes = lock.passMinutes,
            pin = content?.pin.orEmpty(),
            pinError = content?.pinError ?: false,
            showQuiz = content?.showQuiz ?: false,
        )
    }

    /** 放行写到哪里：额度用完是全局，禁用/封禁/单应用限额只放这一个应用。 */
    private fun passKey(fallbackPkg: String = ""): String {
        val lock = bound
        val pkg = lock?.pkg ?: fallbackPkg
        return if (lock?.globalPass == true) GuardEnforcer.GLOBAL_PASS else pkg
    }

    fun onPinChange(value: String) {
        val current = _state.value as? LockUiState.Content ?: return
        _state.value = current.copy(pin = value.filter { it.isDigit() }.take(6), pinError = false)
    }

    fun submitPin() {
        val current = _state.value as? LockUiState.Content ?: return
        viewModelScope.launch {
            val policy = repository.cachedPolicy()
            if (matches(policy.appPasswordHash, policy.appPasswordSalt, policy.appPassword, current.pin)) {
                val key = passKey(current.pkg)
                repository.grantPass(key, PIN_GRANT_MINUTES)
                GuardEnforcer.releasePackage(key)
                GuardRuntime.clearLock()
                _state.value = LockUiState.Empty
            } else {
                _state.value = current.copy(pinError = true)
            }
        }
    }

    /** 与服务端 model.HashPin 一致：sha256(salt + "|" + pin)。 */
    private fun matches(hash: String, salt: String, plain: String, pin: String): Boolean {
        if (hash.isNotBlank()) {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest((salt + "|" + pin).toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return hex.equals(hash, ignoreCase = true)
        }
        return plain.isBlank() || pin == plain
    }

    fun openQuiz() {
        val current = _state.value as? LockUiState.Content ?: return
        _state.value = current.copy(showQuiz = true)
    }

    fun closeQuiz() {
        val current = _state.value as? LockUiState.Content ?: return
        _state.value = current.copy(showQuiz = false)
    }

    /** 答题通过后由 Quiz 页面回调。 */
    suspend fun onQuizPassed(pkg: String, minutes: Int) {
        val key = passKey(pkg)
        repository.grantPass(key, minutes)
        GuardEnforcer.releasePackage(key)
        GuardRuntime.clearLock()
        _state.value = LockUiState.Empty
    }

    companion object {
        const val PIN_GRANT_MINUTES = 5

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { LockViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
