package com.family.guard.child.ui.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.family.guard.R
import com.family.guard.domain.model.AppUsageItem
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.SectionCard
import com.family.guard.ui.components.UsageBarRow
import com.family.guard.ui.components.localizedError
import com.family.guard.ui.components.minutesText
import com.family.guard.ui.components.IosCard
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton

@Composable
fun ChildHomeScreen(
    onOpenSetup: () -> Unit,
    onOpenPair: () -> Unit,
    viewModel: ChildHomeViewModel = viewModel(factory = ChildHomeViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            GuardTopBar(
                title = "",
                largeTitle = stringResource(R.string.child_home_title),
                onRefresh = viewModel::refresh,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
        ) {
            when (val current = state) {
                is ChildHomeUiState.Loading -> LoadingState(Modifier.align(Alignment.TopCenter))
                is ChildHomeUiState.Error -> ErrorState(
                    message = localizedError(current.message),
                    onRetry = viewModel::refresh,
                )
                is ChildHomeUiState.Empty -> UnpairedContent(
                    onOpenSetup = onOpenSetup,
                    onOpenPair = onOpenPair,
                )
                is ChildHomeUiState.Content -> ContentList(
                    state = current,
                    onOpenSetup = onOpenSetup,
                    onSync = viewModel::refresh,
                )
            }
        }
    }
}

@Composable
private fun UnpairedContent(onOpenSetup: () -> Unit, onOpenPair: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IosCard(contentPadding = PaddingValues(20.dp)) {
            Column {
                Text(
                    text = stringResource(R.string.child_status_unpaired),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.child_pair_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                IosPrimaryButton(onClick = onOpenPair, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.child_action_pair))
                }
            }
        }
        IosSecondaryButton(onClick = onOpenSetup, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.child_action_permissions))
        }
    }
}

@Composable
private fun ContentList(
    state: ChildHomeUiState.Content,
    onOpenSetup: () -> Unit,
    onSync: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "hero") {
            IosCard(contentPadding = PaddingValues(20.dp)) {
                Column {
                    Text(
                        text = state.deviceName.ifBlank { stringResource(R.string.child_home_title) },
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.child_status_mode) + " · " + state.modeLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.child_today_usage),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = minutesText(state.usedMinutes),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.child_remaining),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                // 宵禁中先说「休息中」：这期间统计窗口为空，剩余永远是满额，
                                // 直接显示「还能玩 2 小时」等于骗人
                                text = when {
                                    state.inBedtime -> stringResource(R.string.child_bedtime_now)
                                    state.limitMinutes <= 0 -> stringResource(R.string.child_no_limit)
                                    else -> minutesText(state.remainingMinutes)
                                },
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    }
                    // 两套时间分开展示：总使用（直观）与计入额度的有效使用（判定依据）
                    Text(
                        text = stringResource(
                            R.string.child_total_usage,
                            minutesText(state.totalMinutes),
                            minutesText(state.usedMinutes),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = {
                            if (state.limitMinutes <= 0) 0f
                            else (state.usedMinutes.toFloat() / state.limitMinutes).coerceIn(0f, 1f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when {
                            state.inBedtime -> stringResource(R.string.child_bedtime_desc)
                            state.limitMinutes <= 0 -> stringResource(R.string.child_used_only, state.usedMinutes)
                            else -> stringResource(R.string.child_used_of_limit, state.usedMinutes, state.limitMinutes)
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    if (state.online) stringResource(R.string.child_status_online)
                                    else stringResource(R.string.child_status_offline)
                                )
                            },
                        )
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    if (state.serviceRunning) stringResource(R.string.child_service_running)
                                    else stringResource(R.string.child_service_stopped)
                                )
                            },
                        )
                    }
                }
            }
        }

        if (!state.activated) {
            item(key = "activation") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.child_not_activated_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.child_not_activated_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(12.dp))
                        IosPrimaryButton(onClick = onOpenSetup, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.child_action_activate))
                        }
                    }
                }
            }
        }

        item(key = "actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IosSecondaryButton(
                    onClick = onOpenSetup,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.child_action_permissions))
                }
                IosPrimaryButton(
                    onClick = onSync,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.action_sync))
                }
            }
        }

        item(key = "usage_title") {
            SectionCard(title = stringResource(R.string.child_top_apps)) {
                if (state.apps.isEmpty()) {
                    EmptyState(stringResource(R.string.child_no_usage))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        val max = state.apps.maxOf { it.minutes }.coerceAtLeast(1)
                        state.apps.forEach { item ->
                            UsageBarRow(
                                label = item.label,
                                minutesText = minutesText(item.minutes),
                                progress = item.minutes.toFloat() / max,
                            )
                        }
                    }
                }
            }
        }

        item(key = "sync") {
            Text(
                text = if (state.lastSyncAt > 0L) {
                    stringResource(R.string.child_last_sync, formatTime(state.lastSyncAt))
                } else {
                    stringResource(R.string.child_last_sync, stringResource(R.string.child_never_synced))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

internal fun formatTime(millis: Long): String {
    if (millis <= 0L) return "--"
    val formatter = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
    return formatter.format(java.util.Date(millis))
}
