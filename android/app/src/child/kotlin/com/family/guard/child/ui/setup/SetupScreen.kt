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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.domain.model.GuardMode
import com.family.guard.ui.components.ConfirmActionDialog
import com.family.guard.ui.components.copyToClipboard
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.SectionCard
import com.family.guard.ui.components.localizedError
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosTextField

@Composable
fun SetupScreen(
    onBack: () -> Unit,
    viewModel: SetupViewModel = viewModel(factory = SetupViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showReleaseDialog by remember { mutableStateOf(false) }
    var showOwnerDialog by remember { mutableStateOf(false) }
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

                val mode = current.permissions.selectedMode
                // 只看真的拿到了 root 授权。
                // MIUI 上 /system/bin/su 可能存在但不可用，用「文件存在」判断会让家长
                // 选到一个永远激活不了的模式，走完向导才发现根本没管控。
                val ownerCanActivate = current.permissions.root

                item(key = "mode") {
                    SectionCard(title = stringResource(R.string.child_setup_mode_title)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.child_setup_mode_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ModeOption(
                                title = stringResource(R.string.mode_accessibility),
                                desc = stringResource(R.string.mode_accessibility_desc),
                                selected = mode == GuardMode.ACCESSIBILITY,
                                onClick = { viewModel.selectMode(GuardMode.ACCESSIBILITY) },
                            )
                            ModeOption(
                                title = stringResource(R.string.mode_device_owner),
                                // 没有 root 就装不上设备所有者。之前照样能选中，
                                // 家长一路走完向导才发现「怎么没管控」——这里直接标成不可用。
                                desc = if (ownerCanActivate) {
                                    stringResource(R.string.mode_device_owner_desc)
                                } else {
                                    stringResource(R.string.mode_device_owner_unavailable)
                                },
                                selected = mode == GuardMode.DEVICE_OWNER,
                                enabled = ownerCanActivate,
                                onClick = { viewModel.selectMode(GuardMode.DEVICE_OWNER) },
                            )
                            val rootUsable = current.permissions.root
                            ModeOption(
                                title = stringResource(R.string.mode_root),
                                desc = if (rootUsable) {
                                    stringResource(R.string.mode_root_desc)
                                } else {
                                    stringResource(R.string.mode_root_unavailable)
                                },
                                selected = mode == GuardMode.ROOT,
                                enabled = rootUsable,
                                onClick = { viewModel.selectMode(GuardMode.ROOT) },
                            )
                        }
                    }
                }

                // 入口与外观：隐藏图标后靠拨号暗码进入
                item(key = "entry") {
                    SectionCard(title = stringResource(R.string.child_entry_title)) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.child_hide_icon_title),
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = stringResource(R.string.child_hide_icon_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Switch(
                                    checked = current.permissions.hideIcon,
                                    onCheckedChange = { viewModel.setHideIcon(it) },
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            // 暗码可自定义：manifest 用 sspPrefix 接住所有暗码广播，
                            // 由接收器与这里配置的值比对，所以改数字不用重新打包
                            var codeDraft by remember { mutableStateOf(current.permissions.entryCode) }
                            OutlinedTextField(
                                value = codeDraft,
                                onValueChange = { raw ->
                                    codeDraft = raw.filter { it.isDigit() }.take(8)
                                    viewModel.setEntryCode(codeDraft)
                                },
                                label = { Text(stringResource(R.string.child_entry_code_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done,
                                ),
                                supportingText = {
                                    Text(
                                        stringResource(
                                            R.string.child_entry_code_dial,
                                            "*#*#${codeDraft}#*#*",
                                        ),
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.child_hide_icon_warning),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            if (current.permissions.hideIcon) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.child_hide_icon_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                if (mode == GuardMode.ACCESSIBILITY) {
                    item(key = "a11y_uninstall_note") {
                        Text(
                            text = stringResource(R.string.mode_accessibility_no_uninstall),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (mode == null) {
                    item(key = "mode_hint") {
                        Text(
                            text = stringResource(R.string.child_setup_mode_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (mode == GuardMode.DEVICE_OWNER && !current.permissions.deviceOwner && !ownerCanActivate) {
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
                }

                if (mode == GuardMode.ROOT) {
                    item(key = "perm_root") {
                        PermissionRow(
                            title = stringResource(R.string.perm_root_title),
                            desc = stringResource(R.string.perm_root_desc),
                            granted = current.permissions.root,
                            onOpen = viewModel::requestRoot,
                            actionText = if (current.permissions.root) null
                            else stringResource(R.string.root_action_grant),
                        )
                    }
                }

                if (mode != null) {
                    item(key = "perm_usage") {
                        PermissionRow(
                            title = stringResource(R.string.perm_usage_title),
                            desc = stringResource(R.string.perm_usage_desc),
                            granted = current.permissions.usageAccess,
                            onOpen = { PermissionChecker.openUsageAccess(context) },
                        )
                    }
                }

                if (mode != null) {
                    // 无障碍在**所有模式**下都要提示：设备所有者能冻结应用，但「识别前台」仍然靠轮询，
                    // 中间那一两秒足够孩子操作应用了。开了无障碍才是「一启动就拦」。
                    item(key = "perm_accessibility") {
                        PermissionRow(
                            title = stringResource(R.string.perm_accessibility_fast_title),
                            desc = stringResource(R.string.perm_accessibility_fast_desc),
                            granted = current.permissions.accessibility,
                            onOpen = {
                                if (current.permissions.accessibility) {
                                    PermissionChecker.openAccessibility(context)
                                } else {
                                    viewModel.enableAccessibility()
                                }
                            },
                            actionText = if (current.permissions.accessibility) null
                            else stringResource(R.string.perm_accessibility_fast_action),
                        )
                    }
                }

                if (mode == GuardMode.ACCESSIBILITY) {
                    item(key = "perm_overlay") {
                        PermissionRow(
                            title = stringResource(R.string.perm_overlay_title),
                            desc = stringResource(R.string.perm_overlay_desc),
                            granted = current.permissions.overlay,
                            onOpen = { PermissionChecker.openOverlay(context) },
                        )
                    }
                }

                if (mode == GuardMode.DEVICE_OWNER) {
                    val canActivate = current.permissions.root || current.permissions.suPresent
                    item(key = "perm_owner") {
                        PermissionRow(
                            title = stringResource(
                                if (canActivate) R.string.perm_owner_title_root
                                else R.string.perm_owner_title
                            ),
                            desc = stringResource(
                                if (canActivate) R.string.perm_owner_desc
                                else R.string.perm_owner_desc_no_root
                            ),
                            granted = current.permissions.deviceOwner,
                            onOpen = {
                                if (canActivate) {
                                    showOwnerDialog = true
                                } else {
                                    copyToClipboard(
                                        context,
                                        context.getString(R.string.owner_command),
                                        R.string.owner_copied,
                                    )
                                }
                            },
                            actionText = when {
                                current.permissions.deviceOwner -> null
                                canActivate -> stringResource(R.string.perm_open_settings)
                                else -> stringResource(R.string.owner_action_copy)
                            },
                        )
                    }
                }

                if (mode != null) {
                    item(key = "perm_battery") {
                        PermissionRow(
                            title = stringResource(R.string.perm_battery_title),
                            desc = stringResource(R.string.perm_battery_desc),
                            granted = current.permissions.battery,
                            onOpen = { PermissionChecker.openBatterySettings(context) },
                        )
                    }
                    if (PermissionChecker.isXiaomi()) {
                        item(key = "perm_autostart") {
                            PermissionRow(
                                title = stringResource(R.string.perm_autostart_title),
                                desc = stringResource(R.string.perm_autostart_desc),
                                granted = current.permissions.autoStart,
                                onOpen = { PermissionChecker.openAutoStart(context) },
                            )
                        }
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

                item(key = "release") {
                    val released = current.permissions.released
                    SectionCard(
                        title = stringResource(
                            if (released) R.string.child_released_title else R.string.child_release_title
                        )
                    ) {
                        Column {
                            Text(
                                text = stringResource(
                                    if (released) R.string.child_released_desc else R.string.child_release_desc
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            IosSecondaryButton(
                                onClick = {
                                    if (released) {
                                        viewModel.resumeControl()
                                    } else {
                                        showReleaseDialog = true
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(
                                        if (released) R.string.child_resume_action
                                        else R.string.child_release_action
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showReleaseDialog) {
        ReleaseDialog(
            onDismiss = { showReleaseDialog = false },
            onConfirm = { pin, onResult ->
                viewModel.releaseControl(pin) { error ->
                    if (error == null) showReleaseDialog = false
                    onResult(error)
                }
            },
        )
    }

    val releaseResult by viewModel.releaseResult.collectAsStateWithLifecycle()
    releaseResult?.let { result ->
        ReleasedDialog(
            accessibilityStillOn = result.accessibilityStillOn,
            onOpenAccessibility = { PermissionChecker.openAccessibility(context) },
            onDismiss = viewModel::dismissReleaseResult,
        )
    }

    if (showOwnerDialog) {
        ConfirmActionDialog(
            title = stringResource(R.string.owner_activate_title),
            message = stringResource(R.string.owner_activate_confirm),
            confirmText = stringResource(R.string.owner_activate_action),
            onConfirm = {
                showOwnerDialog = false
                viewModel.activateDeviceOwner { }
            },
            onDismiss = { showOwnerDialog = false },
        )
    }
}

@Composable
private fun ModeOption(
    title: String,
    desc: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .then(
                if (enabled) Modifier.selectable(selected = selected, onClick = onClick)
                else Modifier
            ),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = if (selected) "✓ $title" else title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReleasedDialog(
    accessibilityStillOn: Boolean,
    onOpenAccessibility: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.child_released_dialog_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.child_released_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (accessibilityStillOn) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.child_released_dialog_accessibility),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            if (accessibilityStillOn) {
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenAccessibility()
                    },
                ) {
                    Text(stringResource(R.string.child_released_dialog_open_accessibility))
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.child_released_dialog_ok))
                }
            }
        },
        dismissButton = if (accessibilityStillOn) {
            {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.child_released_dialog_ok))
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun ReleaseDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, (String?) -> Unit) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // 解除管控要撤 DO / 权限，几百毫秒起步；连点会重复执行
    var submitting by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.child_release_confirm_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.child_release_confirm_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                IosTextField(
                    value = pin,
                    onValueChange = { input ->
                        pin = input.filter { it.isDigit() }.take(6)
                        error = null
                    },
                    label = { Text(stringResource(R.string.child_release_pin_label)) },
                    singleLine = true,
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitting,
                onClick = {
                    if (submitting) return@TextButton
                    submitting = true
                    onConfirm(pin) { msg ->
                        submitting = false
                        msg?.let { error = it }
                    }
                },
            ) {
                Text(stringResource(R.string.child_release_confirm_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun PermissionRow(
    title: String,
    desc: String,
    granted: Boolean,
    onOpen: () -> Unit,
    actionText: String? = null,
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
                Text(actionText ?: stringResource(R.string.perm_open_settings))
            }
        }
    }
}
