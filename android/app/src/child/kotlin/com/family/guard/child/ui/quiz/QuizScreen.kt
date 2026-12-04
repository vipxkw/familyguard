package com.family.guard.child.ui.quiz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.IosPrimaryButton

@Composable
fun QuizScreen(
    onBack: () -> Unit,
    onPassed: suspend (String, Int) -> Unit,
    viewModel: QuizViewModel = viewModel(factory = QuizViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { GuardTopBar(title = stringResource(R.string.child_quiz_title), onBack = onBack) },
    ) { padding ->
        when (val current = state) {
            is QuizUiState.Loading -> LoadingState(Modifier.padding(padding))
            is QuizUiState.Empty -> EmptyState(
                message = stringResource(R.string.quiz_empty),
                modifier = Modifier.padding(padding),
            )
            is QuizUiState.Error -> ErrorState(
                message = current.message.ifBlank { stringResource(R.string.state_error_generic) },
                onRetry = { },
                modifier = Modifier.padding(padding),
            )
            is QuizUiState.Content -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "summary") {
                    Text(
                        text = if (current.submitted) {
                            if (current.passed) {
                                stringResource(R.string.quiz_pass, current.passMinutes)
                            } else {
                                stringResource(
                                    R.string.quiz_fail,
                                    current.questions.size - current.correctCount,
                                )
                            }
                        } else {
                            stringResource(
                                R.string.quiz_progress,
                                current.answers.size.coerceAtMost(current.questions.size),
                                current.questions.size,
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (current.submitted && !current.passed) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }

                items(current.questions, key = { it.id }) { question ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .selectableGroup(),
                        ) {
                            Text(
                                text = question.title,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            question.options.forEachIndexed { index, option ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .selectable(
                                            selected = current.answers[question.id] == index,
                                            onClick = { viewModel.select(question.id, index) },
                                            enabled = !current.submitted,
                                            role = Role.RadioButton,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = current.answers[question.id] == index,
                                        onClick = null,
                                        enabled = !current.submitted,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(text = option, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }

                item(key = "submit") {
                    if (!current.submitted) {
                        IosPrimaryButton(
                            onClick = { viewModel.submit(onPassed) },
                            enabled = current.allAnswered,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text(stringResource(R.string.quiz_submit))
                        }
                    } else if (!current.passed) {
                        IosPrimaryButton(
                            onClick = onBack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text(stringResource(R.string.quiz_action_back))
                        }
                    }
                }
            }
        }
    }
}
