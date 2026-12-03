package com.family.guard.child.ui.quiz

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.guard.data.repository.GuardRepository
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.QuizQuestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface QuizUiState {
    data object Loading : QuizUiState

    data class Content(
        val questions: List<QuizQuestion>,
        val answers: Map<String, Int> = emptyMap(),
        val submitted: Boolean = false,
        val correctCount: Int = 0,
        val passMinutes: Int = 10,
        val granted: Boolean = false,
    ) : QuizUiState {
        val allAnswered: Boolean get() = answers.size == questions.size
        val passed: Boolean get() = questions.isNotEmpty() && correctCount * 2 >= questions.size
    }

    data object Empty : QuizUiState
    data class Error(val message: String) : QuizUiState
}

class QuizViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: GuardRepository = ServiceLocator.repository

    private val _state = MutableStateFlow<QuizUiState>(QuizUiState.Loading)
    val state: StateFlow<QuizUiState> = _state

    private var activePackage: String = ""

    init {
        viewModelScope.launch {
            val policy = repository.cachedPolicy()
            activePackage = com.family.guard.child.engine.GuardRuntime.lockState.value?.pkg.orEmpty()
            _state.value = if (policy.questions.isEmpty()) {
                QuizUiState.Empty
            } else {
                QuizUiState.Content(questions = policy.questions, passMinutes = policy.quizPassMinutes)
            }
        }
    }

    fun select(questionId: String, optionIndex: Int) {
        val current = _state.value as? QuizUiState.Content ?: return
        if (current.submitted) return
        _state.value = current.copy(answers = current.answers + (questionId to optionIndex))
    }

    fun submit(onPassed: suspend (String, Int) -> Unit) {
        val current = _state.value as? QuizUiState.Content ?: return
        if (current.submitted || !current.allAnswered) return
        val correct = current.questions.count { question ->
            current.answers[question.id] == question.answerIndex
        }
        val updated = current.copy(submitted = true, correctCount = correct)
        _state.value = updated
        if (updated.passed) {
            viewModelScope.launch {
                onPassed(activePackage, current.passMinutes)
                _state.value = updated.copy(granted = true)
            }
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { QuizViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!) }
        }
    }
}
