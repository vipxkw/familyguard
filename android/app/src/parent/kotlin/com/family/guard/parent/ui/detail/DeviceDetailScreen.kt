package com.family.guard.parent.ui.detail

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.family.guard.ui.components.SectionCard
import com.family.guard.ui.components.UsageBarRow
import com.family.guard.ui.components.localizedError
import com.family.guard.ui.components.minutesText
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton

@Composable
fun DeviceDetailScreen(
    deviceId: String,
    onBack: () -> Unit,
    onOpenRules: (String) -> Unit,
    onOpenApps: (String) -> Unit,
    onOpenPolicy: (String) -> Unit,
    onOpenSchedules: (String) -> Unit,
    onOpenEvents: (String) -> Unit,
    viewModel: DeviceDetailViewModel = viewModel(factory = DeviceDetailViewModel.factory(deviceId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val sentText = stringResource(R.string.parent_command_sent)
    val failedText = stringResource(R.string.parent_command_failed)

    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(if (current.startsWith("ok")) sentText else failedText)
        viewModel.clearMessage()
    }

    Scaffold(
        topBar = {
            GuardTopBar(
                title = stringResource(R.string.parent_device_detail),
                onBack = onBack,
                onRefresh = viewModel::refresh,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
        ) {
            when (val current = state) {
                is DeviceDetailUiState.Loading -> LoadingState()
                is DeviceDetailUiState.Error -> ErrorState(
                    message = localizedError(current.message),
                    onRetry = viewModel::refresh,
                )
                is DeviceDetailUiState.Empty -> EmptyState(stringResource(R.string.state_empty_default))
                is DeviceDetailUiState.Content -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "device") {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        ) {
                            Column(Modifier.padding(20.dp)) {
                                Text(
                                    text = current.device.name.ifBlank { current.device.model },
                                    style = MaterialTheme.typography.displaySmall,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "${current.device.model} · Android ${current.device.sdk} · " +
                                        stringResource(R.string.parent_battery, current.device.battery),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    IosPrimaryButton(
                                        onClick = { viewModel.sendCommand("lock") },
                                        enabled = !current.commandInFlight,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                    ) {
                                        Text(stringResource(R.string.parent_action_lock))
                                    }
                                    IosSecondaryButton(
                                        onClick = { viewModel.sendCommand("unlock") },
                                        enabled = !current.commandInFlight,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                    ) {
                                        Text(stringResource(R.string.parent_action_unlock))
                                    }
                                }
                                if (current.commandInFlight) {
                                    Spacer(Modifier.height(8.dp))
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                IosSecondaryButton(
                                    onClick = { onOpenApps(deviceId) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                ) {
                                    Text(stringResource(R.string.parent_apps_manage))
                                }
                            }
                        }
                    }

                    item(key = "policy") {
                        SectionCard(title = stringResource(R.string.parent_policy_section)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                PolicyRow(
                                    label = stringResource(R.string.parent_daily_limit),
                                    value = minutesText(current.policy.dailyLimitMinutes),
                                )
                                PolicyRow(
                                    label = stringResource(R.string.parent_bedtime),
                                    value = if (current.policy.bedtimeStart.isBlank()) {
                                        stringResource(R.string.parent_bedtime_off)
                                    } else {
                                        stringResource(
                                            R.string.parent_bedtime_value,
                                            current.policy.bedtimeStart,
                                            current.policy.bedtimeEnd,
                                        )
                                    },
                                )
                                PolicyRow(
                                    label = stringResource(R.string.parent_quiz_reward_label),
                                    value = if (current.policy.quizEnabled) {
                                        stringResource(
                                            R.string.parent_rule_minutes_value,
                                            current.policy.quizPassMinutes,
                                        )
                                    } else {
                                        stringResource(R.string.parent_bedtime_off)
                                    },
                                )
                                IosSecondaryButton(
                                    onClick = { onOpenPolicy(deviceId) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.parent_policy_edit))
                                }
                                IosSecondaryButton(
                                    onClick = { viewModel.sendCommand("sync") },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.action_sync))
                                }
                            }
                        }
                    }

                    item(key = "rules") {
                        SectionCard(
                            title = stringResource(R.string.parent_app_rules),
                            trailing = {
                                Text(
                                    text = stringResource(
                                        R.string.parent_rule_count,
                                        current.policy.rules.size,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        ) {
                            IosSecondaryButton(
                                onClick = { onOpenRules(deviceId) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.parent_app_rules))
                            }
                        }
                    }

                    item(key = "schedules") {
                        SectionCard(
                            title = stringResource(R.string.parent_schedules_title),
                            trailing = {
                                Text(
                                    text = "${current.policy.schedules.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        ) {
                            IosSecondaryButton(
                                onClick = { onOpenSchedules(deviceId) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.parent_schedules_title))
                            }
                        }
                    }

                    item(key = "events") {
                        SectionCard(title = stringResource(R.string.parent_events_detail)) {
                            IosSecondaryButton(
                                onClick = { onOpenEvents(deviceId) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.parent_events_title))
                            }
                        }
                    }

                    item(key = "usage") {
                        SectionCard(title = stringResource(R.string.parent_usage_today)) {
                            if (current.usage.isEmpty()) {
                                EmptyState(stringResource(R.string.parent_no_usage))
                            } else {
                                val max = current.usage.maxOf { it.minutes }.coerceAtLeast(1)
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    current.usage.forEach { item ->
                                        UsageBarRow(
                                            label = item.label.ifBlank { item.pkg },
                                            minutesText = minutesText(item.minutes),
                                            progress = item.minutes.toFloat() / max,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PolicyRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
