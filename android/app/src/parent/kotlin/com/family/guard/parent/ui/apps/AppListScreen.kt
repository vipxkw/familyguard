package com.family.guard.parent.ui.apps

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
import androidx.compose.material3.FilterChip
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
import com.family.guard.ui.components.minutesText
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosCard
import com.family.guard.ui.components.IosChip
import com.family.guard.ui.components.IosSwitch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp

@Composable
fun AppListScreen(
    deviceId: String,
    onBack: () -> Unit,
    viewModel: AppListViewModel = viewModel(factory = AppListViewModel.factory(deviceId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 有未保存的改动时，返回手势/返回键先问一句，别让编辑内容静默丢失
    var showDiscard by remember { mutableStateOf(false) }
    val dirtyNow = (state as? AppListUiState.Content)?.dirty == true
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
    val snackbarHostState = remember { SnackbarHostState() }
    var limitTarget by remember { mutableStateOf<AppRow?>(null) }
    val savedText = stringResource(R.string.parent_apps_saved)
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
                title = stringResource(R.string.parent_apps_title),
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
                is AppListUiState.Loading -> LoadingState()
                is AppListUiState.Error -> ErrorState(
                    message = localizedError(current.message),
                    onRetry = viewModel::refresh,
                )
                is AppListUiState.Empty -> EmptyState(stringResource(R.string.parent_apps_empty))
                is AppListUiState.Content -> Column(Modifier.fillMaxSize()) {
                    // 和 Web 一致：系统应用和非系统应用分开看，默认只看非系统应用
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IosChip(
                            selected = !current.showSystem,
                            onClick = { viewModel.setShowSystem(false) },
                            label = {
                                Text(stringResource(R.string.parent_apps_user_tab, current.userApps.size))
                            },
                        )
                        IosChip(
                            selected = current.showSystem,
                            onClick = { viewModel.setShowSystem(true) },
                            label = {
                                Text(stringResource(R.string.parent_apps_system_tab, current.systemApps.size))
                            },
                        )
                    }
                    if (current.visibleApps.isEmpty()) {
                        // 不 return：下面的保存按钮还要渲染，否则空列表时改了别的页签就再也存不了
                        EmptyState(
                            if (current.showSystem) {
                                stringResource(R.string.parent_apps_no_system)
                            } else {
                                stringResource(R.string.parent_apps_no_user)
                            },
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(current.visibleApps, key = { it.pkg }) { app ->
                            IosCard(contentPadding = PaddingValues(12.dp)) {
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = app.label,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                )
                                                if (app.system) {
                                                    Spacer(Modifier.size(6.dp))
                                                    Text(
                                                        text = stringResource(R.string.parent_apps_system),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = buildString {
                                                    append(app.pkg)
                                                    if (app.installedLabel.isNotBlank()) append(" · 装于 ").append(app.installedLabel)
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                        // 当前状态一眼可见，和 Web 端的徽标口径一致
                                        Text(
                                            text = when {
                                                app.locked -> stringResource(R.string.parent_app_state_locked)
                                                app.limitMinutes > 0 -> stringResource(
                                                    R.string.parent_app_state_limited,
                                                    app.limitMinutes,
                                                )
                                                else -> stringResource(R.string.parent_rule_unlimited)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                app.locked -> MaterialTheme.colorScheme.error
                                                app.limitMinutes > 0 -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    // 两个动作按钮，文字直说做什么，不靠开关猜
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        IosSecondaryButton(
                                            onClick = { viewModel.toggleLocked(app.pkg, !app.locked) },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(
                                                if (app.locked) {
                                                    stringResource(R.string.parent_app_action_enable)
                                                } else {
                                                    stringResource(R.string.parent_app_action_disable)
                                                },
                                                color = if (app.locked) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.error
                                                },
                                            )
                                        }
                                        IosSecondaryButton(
                                            onClick = { limitTarget = app },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(stringResource(R.string.parent_app_action_limit))
                                        }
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
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.parent_apps_save))
                        }
                    }
                }
            }
        }
    }

    limitTarget?.let { target ->
        LimitDialog(
            current = target.limitMinutes,
            onDismiss = { limitTarget = null },
            onPick = { minutes ->
                viewModel.setLimit(target.pkg, minutes)
                limitTarget = null
            },
        )
    }
}

/** 时长选择：不要求家长在输入框里敲数字，点一下就设定。 */
@Composable
private fun LimitDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val options = listOf(0, 15, 30, 60, 120)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(14.dp),
        title = { Text(stringResource(R.string.parent_app_limit_title)) },
        text = {
            Column {
                options.forEach { minutes ->
                    Surface(
                        onClick = { onPick(minutes) },
                        color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (minutes == 0) {
                                    stringResource(R.string.parent_rule_unlimited)
                                } else {
                                    stringResource(R.string.parent_minutes_option, minutes)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (minutes == current) {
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
