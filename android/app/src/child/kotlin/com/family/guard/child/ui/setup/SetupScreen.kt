package com.family.guard.child.ui.setup

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.SectionCard
import com.family.guard.ui.components.localizedError

@Composable
fun SetupScreen(
    onBack: () -> Unit,
    viewModel: SetupViewModel = viewModel(factory = SetupViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { viewModel.refresh() }

    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    Scaffold(
        topBar = {
            GuardTopBar(
                title = stringResource(R.string.child_setup_title),
                onBack = onBack,
                onRefresh = viewModel::refresh,
            )
        },
    ) { padding ->
        when (val current = state) {
            is SetupUiState.Loading -> LoadingState(Modifier.padding(padding))
            is SetupUiState.Error -> ErrorState(
                message = localizedError(current.message),
                onRetry = viewModel::refresh,
                modifier = Modifier.padding(padding),
            )
            is SetupUiState.Empty -> EmptyState(
                message = stringResource(R.string.state_empty_default),
                modifier = Modifier.padding(padding),
            )
            is SetupUiState.Content -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "intro") {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.child_setup_intro),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }

                item(key = "owner") {
                    SectionCard(title = stringResource(R.string.owner_title)) {
                        Column {
                            Text(
                                text = stringResource(R.string.owner_desc),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer {
                                Text(
                                    text = stringResource(R.string.owner_command),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (current.permissions.deviceOwner) {
                                    stringResource(R.string.owner_active)
                                } else {
                                    stringResource(R.string.perm_denied)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (current.permissions.deviceOwner) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }
                }

                item(key = "perm_usage") {
                    PermissionRow(
                        title = stringResource(R.string.perm_usage_title),
                        desc = stringResource(R.string.perm_usage_desc),
                        granted = current.permissions.usageAccess,
                        onOpen = { PermissionChecker.openUsageAccess(context) },
                    )
                }
                item(key = "perm_overlay") {
                    PermissionRow(
                        title = stringResource(R.string.perm_overlay_title),
                        desc = stringResource(R.string.perm_overlay_desc),
                        granted = current.permissions.overlay,
                        onOpen = { PermissionChecker.openOverlay(context) },
                    )
                }
                item(key = "perm_accessibility") {
                    PermissionRow(
                        title = stringResource(R.string.perm_accessibility_title),
                        desc = stringResource(R.string.perm_accessibility_desc),
                        granted = current.permissions.accessibility,
                        onOpen = { PermissionChecker.openAccessibility(context) },
                    )
                }
                item(key = "perm_admin") {
                    PermissionRow(
                        title = stringResource(R.string.perm_admin_title),
                        desc = stringResource(R.string.perm_admin_desc),
                        granted = current.permissions.admin,
                        onOpen = { PermissionChecker.openAdmin(context) },
                    )
                }
                item(key = "perm_battery") {
                    PermissionRow(
                        title = stringResource(R.string.perm_battery_title),
                        desc = stringResource(R.string.perm_battery_desc),
                        granted = current.permissions.battery,
                        onOpen = { PermissionChecker.openBatterySettings(context) },
                    )
                }
                item(key = "perm_notification") {
                    PermissionRow(
                        title = stringResource(R.string.perm_notification_title),
                        desc = stringResource(R.string.perm_notification_desc),
                        granted = current.permissions.notification,
                        onOpen = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !current.permissions.notification
                            ) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    desc: String,
    granted: Boolean,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = granted, onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (granted) stringResource(R.string.perm_granted) else stringResource(R.string.perm_denied),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            TextButton(onClick = onOpen) {
                Text(stringResource(R.string.perm_open_settings))
            }
        }
    }
}
