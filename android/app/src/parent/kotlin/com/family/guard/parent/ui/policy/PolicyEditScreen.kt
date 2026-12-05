package com.family.guard.parent.ui.policy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.ui.components.ConfirmActionDialog
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.SectionCard
import com.family.guard.ui.components.localizedError
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosTextField
import com.family.guard.ui.components.IosSwitch
import com.family.guard.ui.components.IosTimeField

@Composable
fun PolicyEditScreen(
    deviceId: String,
    onBack: () -> Unit,
    viewModel: PolicyEditViewModel = viewModel(factory = PolicyEditViewModel.factory(deviceId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 有未保存的改动时，返回手势/返回键先问一句，别让编辑内容静默丢失
    var showDiscard by remember { mutableStateOf(false) }
    val dirtyNow = (state as? PolicyEditUiState.Content)?.dirty == true
    BackHandler(enabled = dirtyNow) { showDiscard = true }
    if (showDiscard) {
        ConfirmActionDialog(
            title = stringResource(R.string.parent_unsaved_title),
            message = stringResource(R.string.parent_unsaved_desc),
            confirmText = stringResource(R.string.action_discard),
            onConfirm = {
                showDiscard = false
                onBack()
            },
            onDismiss = { showDiscard = false },
        )
    }
    val message by viewModel.message.collectAsStateWithLifecycle()
    var showPinDialog by remember { mutableStateOf(false) }
    var showClearPinConfirm by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val savedText = stringResource(R.string.parent_save_success)
    val dirtyText = stringResource(R.string.parent_unsaved_skip)
    val failedText = stringResource(R.string.parent_save_failed)

    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            when (current) {
                "ok" -> savedText
                // 有未保存的改动时刷新会被拒绝，得说清楚为什么
                "dirty" -> dirtyText
                else -> failedText
            },
        )
        viewModel.clearMessage()
    }

    Scaffold(
        topBar = {
            GuardTopBar(
                title = stringResource(R.string.parent_policy_title),
                onBack = onBack,
                onRefresh = viewModel::refresh,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val current = state) {
                is PolicyEditUiState.Loading -> LoadingState()
                is PolicyEditUiState.Error -> ErrorState(
                    message = localizedError(current.message),
                    onRetry = viewModel::refresh,
                )
                is PolicyEditUiState.Content -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "daily") {
                        SectionCard(title = stringResource(R.string.parent_daily_limit)) {
                            Column {
                                IosTextField(
                                    value = current.dailyLimit,
                                    onValueChange = viewModel::onDailyLimitChange,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.parent_policy_daily_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item(key = "quiz") {
                        SectionCard(title = stringResource(R.string.parent_quiz_reward_label)) {
                            Column {
                                SwitchRow(
                                    desc = stringResource(R.string.parent_quiz_desc),
                                    checked = current.quizEnabled,
                                    onCheckedChange = viewModel::onQuizEnabledChange,
                                )
                                // 开关关掉时连输入框一起收起来，避免误以为还在生效
                                if (current.quizEnabled) {
                                    Spacer(Modifier.height(12.dp))
                                    IosTextField(
                                        value = current.quizMinutes,
                                        onValueChange = viewModel::onQuizMinutesChange,
                                        label = { Text(stringResource(R.string.parent_quiz_minutes_label)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Next,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }

                    item(key = "bedtime") {
                        SectionCard(title = stringResource(R.string.parent_bedtime)) {
                            Column {
                                SwitchRow(
                                    desc = stringResource(R.string.parent_bedtime_desc),
                                    checked = current.bedtimeEnabled,
                                    onCheckedChange = viewModel::onBedtimeEnabledChange,
                                )
                                if (current.bedtimeEnabled) {
                                    Spacer(Modifier.height(12.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        IosTimeField(
                                            label = stringResource(R.string.parent_bedtime_start_label),
                                            value = current.bedtimeStart,
                                            onChange = viewModel::onBedtimeStartChange,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IosTimeField(
                                            label = stringResource(R.string.parent_bedtime_end_label),
                                            value = current.bedtimeEnd,
                                            onChange = viewModel::onBedtimeEndChange,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "other") {
                        SectionCard(title = stringResource(R.string.parent_policy_other)) {
                            Column {
                                ToggleRow(
                                    title = stringResource(R.string.parent_require_password),
                                    desc = "",
                                    checked = current.requirePassword,
                                    onCheckedChange = viewModel::onRequirePasswordChange,
                                )
                                Spacer(Modifier.height(8.dp))
                                ToggleRow(
                                    title = stringResource(R.string.parent_guard_system),
                                    desc = stringResource(R.string.parent_guard_system_desc),
                                    checked = current.guardSystem,
                                    onCheckedChange = viewModel::onGuardSystemChange,
                                )
                            }
                        }
                    }

                    item(key = "pin") {
                        SectionCard(title = stringResource(R.string.parent_pin_title)) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (current.pinSet) {
                                            stringResource(R.string.parent_pin_state_set)
                                        } else {
                                            stringResource(R.string.parent_pin_state_unset)
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IosSecondaryButton(onClick = { showPinDialog = true }) {
                                        Text(
                                            if (current.pinSet) {
                                                stringResource(R.string.parent_pin_change)
                                            } else {
                                                stringResource(R.string.parent_pin_set)
                                            },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.parent_pin_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (current.pinSet) {
                                    TextButton(
                                        // 误触就清空管控密码，孩子从此不用密码进设置——必须确认
                                        onClick = { showClearPinConfirm = true },
                                        contentPadding = PaddingValues(0.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.parent_pin_clear),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    current.invalid?.let { code ->
                        item(key = "invalid") {
                            Text(
                                text = invalidText(code),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    item(key = "save") {
                        IosPrimaryButton(
                            onClick = viewModel::save,
                            enabled = !current.saving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        ) {
                            if (current.saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(stringResource(R.string.parent_apps_save))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        PinDialog(
            onDismiss = { showPinDialog = false },
            onConfirm = { viewModel.setPin(it) },
        )
    }

    if (showClearPinConfirm) {
        ConfirmActionDialog(
            title = stringResource(R.string.parent_pin_clear_title),
            message = stringResource(R.string.parent_pin_clear_desc),
            confirmText = stringResource(R.string.parent_pin_clear),
            onConfirm = {
                showClearPinConfirm = false
                viewModel.setPin("")
            },
            onDismiss = { showClearPinConfirm = false },
        )
    }
}

@Composable
private fun PinDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.parent_pin_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                IosTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(6); error = null },
                    label = { Text(stringResource(R.string.parent_pin_input)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                IosTextField(
                    value = confirm,
                    onValueChange = { confirm = it.filter { ch -> ch.isDigit() }.take(6); error = null },
                    label = { Text(stringResource(R.string.parent_pin_confirm)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { key ->
                    Text(
                        text = stringResource(
                            if (key == "mismatch") R.string.parent_pin_mismatch else R.string.parent_pin_invalid,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val invalidText = if (pin.length !in 4..6) {
                        "invalid"
                    } else if (pin != confirm) {
                        "mismatch"
                    } else {
                        null
                    }
                    if (invalidText != null) {
                        error = invalidText
                    } else {
                        onConfirm(pin)
                        onDismiss()
                    }
                },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** 开关行：只有一行说明文字，标题已经放在卡片头上。 */
@Composable
private fun SwitchRow(
    desc: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = desc,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IosSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    desc: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            if (desc.isNotBlank()) {
                Text(
                    text = desc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IosSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun invalidText(code: String): String = when (code) {
    "dailyLimit" -> stringResource(R.string.parent_policy_invalid_daily)
    "quizMinutes" -> stringResource(R.string.parent_policy_invalid_quiz)
    "bedtimeSame" -> stringResource(R.string.parent_policy_invalid_bedtime_same)
    else -> stringResource(R.string.parent_policy_invalid_bedtime)
}
