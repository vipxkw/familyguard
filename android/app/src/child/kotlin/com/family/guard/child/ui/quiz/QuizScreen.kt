package com.family.guard.child.ui.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.LoadingState

/**
 * 答题页：一屏只放一道题，整页不用滚动。
 *
 * 之前把 3 道题连同 12 个选项竖着排成一列（约 900dp），小屏手机要来回滑动才能看到「提交」；
 * 现在：进度 → 题干 → 4 个选项 → 底部固定「上一题 / 下一题(提交)」，总计约 500dp，5 寸屏一屏放下。
 */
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
            is QuizUiState.Content -> {
                var index by remember(current.questions) { mutableIntStateOf(0) }
                val question = current.questions.getOrNull(index) ?: current.questions.firstOrNull()
                if (question == null) {
                    EmptyState(stringResource(R.string.quiz_empty), Modifier.padding(padding))
                    return@Scaffold
                }
                val last = index >= current.questions.size - 1
                val answeredHere = current.answers.containsKey(question.id)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    if (current.submitted) {
                        // 结果页：只留结论和返回按钮
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = if (current.passed) {
                                stringResource(R.string.quiz_pass, current.passMinutes)
                            } else {
                                stringResource(R.string.quiz_fail, current.questions.size - current.correctCount)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            color = if (current.passed) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.weight(1f))
                        IosPrimaryButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.quiz_action_back))
                        }
                        return@Column
                    }

                    Text(
                        text = stringResource(R.string.quiz_progress, index + 1, current.questions.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = question.title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        question.options.forEachIndexed { optionIndex, option ->
                            val picked = current.answers[question.id] == optionIndex
                            // 选项做成整块可点的大行：孩子单手也点得准
                            Surface(
                                onClick = {
                                    viewModel.select(question.id, optionIndex)
                                    // 选完自动跳下一题，少点一次；最后一题停在原地等「提交」
                                    if (!last) index = index + 1
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (picked) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (picked) 2.dp else 1.dp,
                                    color = if (picked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = ('A' + optionIndex).toString(),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (picked) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = option,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (picked) {
                                        Text(
                                            text = "✓",
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    // 底部固定操作行：不随题目滚动，小屏也不用滑到底才找得到「提交」
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IosSecondaryButton(
                            onClick = { if (index > 0) index = index - 1 },
                            enabled = index > 0,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            Text(stringResource(R.string.quiz_prev))
                        }
                        IosPrimaryButton(
                            onClick = {
                                if (last) {
                                    viewModel.submit(onPassed)
                                } else {
                                    index = index + 1
                                }
                            },
                            // 没选就不能翻页：避免漏题后一路点到「提交」才发现
                            enabled = if (last) current.allAnswered else answeredHere,
                            modifier = Modifier
                                .weight(2f)
                                .height(48.dp),
                        ) {
                            Text(stringResource(if (last) R.string.quiz_submit else R.string.quiz_next))
                        }
                    }
                }
            }
        }
    }
}
