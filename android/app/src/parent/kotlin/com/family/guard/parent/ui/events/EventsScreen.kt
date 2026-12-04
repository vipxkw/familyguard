package com.family.guard.parent.ui.events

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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.family.guard.ui.components.IosSecondaryButton

@Composable
fun EventsScreen(
    deviceId: String,
    onBack: () -> Unit,
    viewModel: EventsViewModel = viewModel(factory = EventsViewModel.factory(deviceId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            GuardTopBar(
                title = stringResource(R.string.parent_events_title),
                onBack = onBack,
                onRefresh = viewModel::refresh,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val current = state) {
                is EventsUiState.Loading -> LoadingState()
                is EventsUiState.Error -> ErrorState(
                    message = localizedError(current.message),
                    onRetry = viewModel::refresh,
                )
                is EventsUiState.Empty -> EmptyState(stringResource(R.string.parent_events_empty))
                is EventsUiState.Content -> Column(Modifier.fillMaxSize()) {
                    Text(
                        text = stringResource(
                            R.string.parent_events_total,
                            current.total,
                            current.page,
                            current.pages,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(current.items, key = { it.id }) { event ->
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
                                                text = eventTypeText(event.type),
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                            if (event.pkg.isNotBlank()) {
                                                Spacer(Modifier.size(6.dp))
                                                Text(
                                                    text = event.pkg,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        if (event.message.isNotBlank()) {
                                            Text(
                                                text = event.message,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                            )
                                        }
                                    }
                                    Text(
                                        text = formatAt(event.at),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (current.hasMore) {
                            item(key = "more") {
                                IosSecondaryButton(
                                    onClick = viewModel::loadMore,
                                    enabled = !current.loadingMore,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                ) {
                                    if (current.loadingMore) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Text(stringResource(R.string.parent_events_more))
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
private fun eventTypeText(type: String): String = when (type) {
    "pair" -> stringResource(R.string.event_type_pair)
    "policy" -> stringResource(R.string.event_type_policy)
    "blocked" -> stringResource(R.string.event_type_blocked)
    "install" -> stringResource(R.string.event_type_install)
    "uninstall" -> stringResource(R.string.event_type_uninstall)
    "uninstall_blocked" -> stringResource(R.string.event_type_uninstall_blocked)
    "admin" -> stringResource(R.string.event_type_admin)
    "command" -> stringResource(R.string.event_type_command)
    "profile" -> stringResource(R.string.event_type_profile)
    else -> stringResource(R.string.event_type_other)
}

private fun formatAt(ts: Long): String {
    if (ts <= 0L) return ""
    return runCatching {
        Instant.ofEpochSecond(ts)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    }.getOrDefault("")
}
