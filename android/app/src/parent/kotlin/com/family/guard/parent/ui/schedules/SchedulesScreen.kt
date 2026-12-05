package com.family.guard.parent.ui.schedules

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.domain.model.ScheduleWindow
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ConfirmActionDialog
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.localizedError
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosTextField
import com.family.guard.ui.components.IosTimeField
import com.family.guard.ui.components.IosChip

private val DAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")

@Composable
fun SchedulesScreen(
    deviceId: String,
    onBack: () -> Unit,
    viewModel: SchedulesViewModel = viewModel(factory = SchedulesViewModel.factory(deviceId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 有未保存的改动时，返回手势/返回键先问一句，别让编辑内容静默丢失
    var showDiscard by remember { mutableStateOf(false) }
    val dirtyNow = state.dirty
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

    val editing = state.draft != null

    Scaffold(
        topBar = {
            GuardTopBar(
                title = stringResource(
                    if (editing) R.string.parent_schedule_edit else R.string.parent_schedules_title,
                ),
                onBack = { if (editing) viewModel.cancelDraft() else onBack() },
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
            when {
                state.loading -> LoadingState()
                state.error != null -> ErrorState(
                    message = localizedError(state.error.orEmpty()),
                    onRetry = viewModel::refresh,
                )
                editing -> ScheduleEditor(state = state, viewModel = viewModel)
                else -> ScheduleList(state = state, viewModel = viewModel)
            }
        }
    }

    if (state.pickerOpen) {
        AppPickerDialog(
            apps = state.apps,
            selection = state.pickerSelection,
            onToggle = viewModel::togglePicker,
            onDismiss = viewModel::cancelPicker,
            onConfirm = viewModel::confirmPicker,
        )
    }
}

@Composable
private fun ScheduleList(state: SchedulesUiState, viewModel: SchedulesViewModel) {
    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.parent_schedules_desc),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (state.windows.isEmpty()) {
            Box(Modifier.weight(1f)) {
                EmptyState(stringResource(R.string.parent_schedules_empty))
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(state.windows) { index, window ->
                    ScheduleCard(
                        window = window,
                        onEdit = { viewModel.startEdit(index) },
                        onDelete = { viewModel.delete(index) },
                    )
                }
            }
        }
        Column(Modifier.padding(16.dp)) {
            IosSecondaryButton(
                onClick = viewModel::startNew,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
            ) {
                Text(stringResource(R.string.parent_schedules_add))
            }
            Spacer(Modifier.height(8.dp))
            IosPrimaryButton(
                onClick = viewModel::save,
                enabled = !state.saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                if (state.saving) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.parent_schedules_save))
                }
            }
        }
    }
}

@Composable
private fun ScheduleCard(window: ScheduleWindow, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = window.label.ifBlank { window.start + " – " + window.end },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = window.start + " – " + window.end,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = window.days.joinToString(" ") { "周" + DAY_LABELS.getOrElse(it - 1) { "$it" } },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (window.allowedPackages.isEmpty()) {
                    stringResource(R.string.parent_schedule_apps_none)
                } else {
                    stringResource(R.string.parent_schedule_apps, window.allowedPackages.size)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IosSecondaryButton(onClick = onEdit) {
                    Text(stringResource(R.string.parent_edit))
                }
                TextButton(onClick = onDelete) {
                    Text(
                        text = stringResource(R.string.parent_schedule_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleEditor(state: SchedulesUiState, viewModel: SchedulesViewModel) {
    val draft = state.draft ?: return
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IosTextField(
            value = draft.label,
            onValueChange = viewModel::onLabelChange,
            label = { Text(stringResource(R.string.parent_schedule_label)) },
            placeholder = { Text(stringResource(R.string.parent_schedule_label_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = stringResource(R.string.parent_schedule_days),
            style = MaterialTheme.typography.labelMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..7).forEach { day ->
                IosChip(
                    selected = day in draft.days,
                    onClick = { viewModel.toggleDay(day) },
                    label = { Text(DAY_LABELS[day - 1]) },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IosTimeField(
                label = stringResource(R.string.parent_schedule_start),
                value = draft.start,
                onChange = viewModel::onStartChange,
                modifier = Modifier.weight(1f),
            )
            IosTimeField(
                label = stringResource(R.string.parent_schedule_end),
                value = draft.end,
                onChange = viewModel::onEndChange,
                modifier = Modifier.weight(1f),
            )
        }

        IosSecondaryButton(
            onClick = viewModel::openPicker,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
        ) {
            Text(
                if (draft.allowed.isEmpty()) {
                    stringResource(R.string.parent_schedule_pick_apps)
                } else {
                    stringResource(R.string.parent_schedule_apps, draft.allowed.size)
                },
            )
        }
        Text(
            text = stringResource(R.string.parent_schedule_apps_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        state.invalid?.let { code ->
            Text(
                text = when (code) {
                    "time" -> stringResource(R.string.parent_schedule_invalid_time)
                    "days" -> stringResource(R.string.parent_schedule_invalid_days)
                    "same" -> stringResource(R.string.parent_schedule_invalid_same)
                    else -> stringResource(R.string.parent_schedule_invalid_time)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        IosPrimaryButton(
            onClick = viewModel::confirmDraft,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text(stringResource(R.string.action_save))
        }
        IosSecondaryButton(
            onClick = viewModel::cancelDraft,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
        ) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<AppOption>,
    selection: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.parent_schedule_pick_apps)) },
        text = {
            if (apps.isEmpty()) {
                EmptyState(stringResource(R.string.parent_apps_no_user))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    items(apps, key = { it.pkg }) { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = app.pkg in selection,
                                onCheckedChange = { onToggle(app.pkg) },
                            )
                            Column {
                                Text(text = app.label, style = MaterialTheme.typography.bodyMedium)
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
            TextButton(onClick = onConfirm) {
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
