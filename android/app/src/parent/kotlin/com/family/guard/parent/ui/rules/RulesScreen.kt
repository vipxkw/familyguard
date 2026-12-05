package com.family.guard.parent.ui.rules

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ConfirmActionDialog
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.localizedError
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosSwitch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.Color

@Composable
fun RulesScreen(
    deviceId: String,
    onBack: () -> Unit,
    viewModel: RulesViewModel = viewModel(factory = RulesViewModel.factory(deviceId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 有未保存的改动时，返回手势/返回键先问一句，别让编辑内容静默丢失
    var showDiscard by remember { mutableStateOf(false) }
    val dirtyNow = (state as? RulesUiState.Content)?.dirty == true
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
    val message by viewModel.savedMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPicker by remember { mutableStateOf(false) }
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
                title = stringResource(R.string.parent_rules_title),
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
                is RulesUiState.Loading -> LoadingState()
                is RulesUiState.Error -> ErrorState(
                    message = localizedError(current.message),
                    onRetry = viewModel::refresh,
                )
                is RulesUiState.Empty -> EmptyState(stringResource(R.string.parent_rules_empty))
                is RulesUiState.Content -> Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.parent_rules_count_hint, current.rules.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IosSecondaryButton(onClick = { showPicker = true }) {
                            Text(stringResource(R.string.parent_rules_add))
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (current.rules.isEmpty()) {
                            item(key = "empty") {
                                EmptyState(stringResource(R.string.parent_rules_empty))
                            }
                        }
                        items(current.rules, key = { it.pkg }) { rule ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(
                                        text = rule.label.ifBlank { rule.pkg },
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = rule.pkg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.parent_rule_minutes),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                            Text(
                                                text = if (rule.dailyLimitMinutes <= 0) {
                                                    stringResource(R.string.parent_rule_unlimited)
                                                } else {
                                                    stringResource(
                                                        R.string.parent_rule_minutes_value,
                                                        rule.dailyLimitMinutes,
                                                    )
                                                },
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                        }
                                        IosSecondaryButton(onClick = { viewModel.changeLimit(rule.pkg, -10) }) {
                                            Text("−10")
                                        }
                                        Spacer(Modifier.size(8.dp))
                                        IosSecondaryButton(onClick = { viewModel.changeLimit(rule.pkg, 10) }) {
                                            Text("+10")
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.parent_rule_locked),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IosSwitch(
                                            checked = rule.locked,
                                            onCheckedChange = { viewModel.toggleLocked(rule.pkg, it) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    IosPrimaryButton(
                        onClick = viewModel::save,
                        enabled = !current.saving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .height(52.dp),
                    ) {
                        if (current.saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        val candidates = (state as? RulesUiState.Content)?.candidates.orEmpty()
        AlertDialog(
            onDismissRequest = { showPicker = false },
            shape = RoundedCornerShape(14.dp),
            title = { Text(stringResource(R.string.parent_rules_add)) },
            text = {
                if (candidates.isEmpty()) {
                    Text(stringResource(R.string.parent_rules_no_candidate))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        items(candidates, key = { it.pkg }) { app ->
                            Surface(
                                onClick = {
                                    viewModel.addRule(app.pkg, app.label)
                                    showPicker = false
                                },
                                color = Color.Transparent,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(vertical = 10.dp)) {
                                    Text(app.label, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = app.pkg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
