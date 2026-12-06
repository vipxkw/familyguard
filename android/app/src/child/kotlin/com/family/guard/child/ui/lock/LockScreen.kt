package com.family.guard.child.ui.lock

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.child.engine.LockState
import com.family.guard.child.ui.quiz.QuizScreen
import com.family.guard.domain.model.BlockReason
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.minutesText
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosTextField

@Composable
fun LockScreen(
    state: LockState,
    onDismiss: () -> Unit,
    autoQuiz: Boolean = false,
    viewModel: LockViewModel = viewModel(factory = LockViewModel.factory()),
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(state) { viewModel.bind(state) }
    // 从拦截页的「答题」按钮进来：直接出题，别让孩子再点一次
    LaunchedEffect(autoQuiz) { if (autoQuiz) viewModel.openQuiz() }

    val content = uiState as? LockUiState.Content
    if (content?.showQuiz == true) {
        QuizScreen(
            onBack = viewModel::closeQuiz,
            onPassed = { pkg, minutes ->
                viewModel.onQuizPassed(pkg, minutes)
                onDismiss()
            },
        )
        return
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (content == null) {
                LoadingState()
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        // 小屏 / 大字体下必须能滚：否则「确定」「回到桌面」会被裁掉，
                        // 孩子就真的被困在这一页了（这是他唯一的出口）
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = stringResource(R.string.child_lock_title),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = reasonText(content.reason),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (content.label.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.child_lock_app, content.label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (content.reason == BlockReason.DAILY_LIMIT ||
                        content.reason == BlockReason.APP_LIMIT
                    ) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.lock_remaining, minutesText(content.remainingMinutes)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (content.canQuiz) {
                        Spacer(Modifier.height(24.dp))
                        IosPrimaryButton(
                            onClick = viewModel::openQuiz,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            Text(stringResource(R.string.lock_action_quiz, content.passMinutes))
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.lock_pin_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    IosTextField(
                        value = content.pin,
                        onValueChange = viewModel::onPinChange,
                        singleLine = true,
                        isError = content.pinError,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done,
                        ),
                        supportingText = if (content.pinError) {
                            { Text(stringResource(R.string.lock_pin_error)) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    IosPrimaryButton(
                        onClick = viewModel::submitPin,
                        enabled = content.pin.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(stringResource(R.string.action_confirm))
                    }
                    Spacer(Modifier.height(12.dp))
                    IosSecondaryButton(
                        onClick = {
                            onDismiss()
                            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(home) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(stringResource(R.string.lock_action_home))
                    }
                    Spacer(Modifier.height(8.dp))
                    // 这里刻意不提供「关闭」：拦截页必须靠家长密码或答题解除，
                    // 否则孩子点一下就能绕过管控。
                    Text(
                        text = stringResource(
                            R.string.lock_pin_hint,
                            LockViewModel.PIN_GRANT_MINUTES,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun reasonText(reason: BlockReason): String = when (reason) {
    BlockReason.APP_LOCKED -> stringResource(R.string.lock_reason_locked)
    BlockReason.DAILY_LIMIT -> stringResource(R.string.lock_reason_time)
    BlockReason.APP_LIMIT -> stringResource(R.string.lock_reason_app_time)
    BlockReason.BEDTIME -> stringResource(R.string.lock_reason_bedtime)
    BlockReason.LOCKED_BY_PARENT -> stringResource(R.string.lock_reason_parent)
    BlockReason.SCHEDULE -> stringResource(R.string.lock_reason_schedule)
    BlockReason.SYSTEM_PROTECTED -> stringResource(R.string.lock_reason_system)
}
