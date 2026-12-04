package com.family.guard.parent.ui.apps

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
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.localizedError
import com.family.guard.ui.components.minutesText
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosChip
import com.family.guard.ui.components.IosSwitch

@Composable
fun AppListScreen(
    deviceId: String,
    onBack: () -> Unit,
    viewModel: AppListViewModel = viewModel(factory = AppListViewModel.factory(deviceId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val savedText = stringResource(R.string.parent_apps_saved)
    val failedText = stringResource(R.string.parent_save_failed)

    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(if (current == "ok") savedText else failedText)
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
                        EmptyState(
                            if (current.showSystem) {
                                stringResource(R.string.parent_apps_no_system)
                            } else {
                                stringResource(R.string.parent_apps_no_user)
                            },
                        )
                        return@Column
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(current.visibleApps, key = { it.pkg }) { app ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = app.label,
                                                style = MaterialTheme.typography.bodyMedium,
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
                                            text = app.pkg + if (app.installedLabel.isNotBlank()) " · 装于 ${app.installedLabel}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                    IosSecondaryButton(onClick = { viewModel.cycleLimit(app.pkg) }) {
                                        Text(
                                            if (app.limitMinutes <= 0) {
                                                stringResource(R.string.parent_rule_unlimited)
                                            } else {
                                                minutesText(app.limitMinutes)
                                            }
                                        )
                                    }
                                    Spacer(Modifier.size(8.dp))
                                    IosSwitch(
                                        checked = app.locked,
                                        onCheckedChange = { viewModel.toggleLocked(app.pkg, it) },
                                    )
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
}
