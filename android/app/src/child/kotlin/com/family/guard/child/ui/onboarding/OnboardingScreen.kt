package com.family.guard.child.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.domain.model.GuardMode
import com.family.guard.ui.components.ConfirmActionDialog
import com.family.guard.ui.components.copyToClipboard
import com.family.guard.ui.components.ErrorState
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosSecondaryButton
import com.family.guard.ui.components.IosTextField
import com.family.guard.ui.components.IosChip

@Composable
fun OnboardingScreen(
    onDone: () -> Unit,
    onOpenSetup: () -> Unit,
    viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val grades = stringArrayResource(R.array.grade_names)
    var showOwnerDialog by remember { mutableStateOf(false) }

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

    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermissions()
        onPauseOrDispose { }
    }

    Scaffold(
        topBar = { GuardTopBar(title = stringResource(R.string.onboard_title)) },
    ) { padding ->
        when (val current = state) {
            is OnboardingUiState.Loading -> LoadingState(Modifier.padding(padding))
            is OnboardingUiState.Empty -> LoadingState(Modifier.padding(padding))
            is OnboardingUiState.Error -> ErrorState(
                message = current.message,
                onRetry = { viewModel.refreshPermissions() },
                modifier = Modifier.padding(padding),
            )
            is OnboardingUiState.Content -> Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                color = MaterialTheme.colorScheme.background,
            ) {
                Column(Modifier.fillMaxSize()) {
                    StepIndicator(current.step)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                    ) {
                        when (current.step) {
                            0 -> ModeStep(
                                state = current,
                                onRefresh = viewModel::refreshPermissions,
                                onOpenSetup = onOpenSetup,
                                onSelectMode = viewModel::selectMode,
                                onRequestRoot = viewModel::requestRoot,
                                onActivateOwner = { showOwnerDialog = true },
                            )
                            1 -> ChildInfoStep(
                                state = current,
                                grades = grades,
                                onName = viewModel::onNameChange,
                                onAge = viewModel::onAgeChange,
                                onGrade = viewModel::onGradeChange,
                            )
                            else -> PairStep(
                                state = current,
                                onServer = viewModel::onServerChange,
                                onCode = viewModel::onCodeChange,
                                onDeviceName = viewModel::onDeviceNameChange,
                                onScan = { viewModel.onScan(it) },
                            )
                        }
                    }

                    current.error?.let { code ->
                        Text(
                            text = errorText(code),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (current.step > 0) {
                            IosSecondaryButton(
                                onClick = { viewModel.setStep(current.step - 1) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
                            ) {
                                Text(stringResource(R.string.onboard_prev))
                            }
                        }
                        IosPrimaryButton(
                            onClick = {
                                when (current.step) {
                                    0 -> viewModel.setStep(1)
                                    1 -> {
                                        val error = viewModel.validateChildInfo()
                                        if (error == null) {
                                            viewModel.setStep(2)
                                        } else {
                                            viewModel.showError(error)
                                        }
                                    }
                                    else -> viewModel.submit(onDone)
                                }
                            },
                            enabled = !current.submitting,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                        ) {
                            if (current.submitting) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Text(
                                    if (current.step == 2) stringResource(R.string.onboard_finish)
                                    else stringResource(R.string.onboard_next)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepIndicator(step: Int) {
    val labels = listOf(
        stringResource(R.string.onboard_step1),
        stringResource(R.string.onboard_step2),
        stringResource(R.string.onboard_step3),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val done = index < step
            val active = index == step
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = CircleShape,
                    color = when {
                        done -> MaterialTheme.colorScheme.primary
                        active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (done) "✓" else (index + 1).toString(),
                            style = MaterialTheme.typography.titleSmall,
                            color = when {
                                done -> MaterialTheme.colorScheme.onPrimary
                                active -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        active -> MaterialTheme.colorScheme.primary
                        done -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            if (index < labels.lastIndex) {
                // 连接线：走过的部分用品牌色，未到的保持浅灰
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 0.dp)
                        .height(2.dp),
                ) {
                    Surface(
                        color = if (done) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    ) {}
                }
            }
        }
    }
}

@Composable
private fun ModeStep(
    state: OnboardingUiState.Content,
    onRefresh: () -> Unit,
    onOpenSetup: () -> Unit,
    onSelectMode: (GuardMode) -> Unit,
    onRequestRoot: () -> Unit,
    onActivateOwner: () -> Unit,
) {
    val context = LocalContext.current
    val mode = state.selectedMode
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ModeCard(
            title = stringResource(R.string.mode_accessibility),
            desc = stringResource(R.string.mode_accessibility_desc),
            selected = mode == GuardMode.ACCESSIBILITY,
            onClick = { onSelectMode(GuardMode.ACCESSIBILITY) },
        )
        ModeCard(
            title = stringResource(R.string.mode_device_owner),
            desc = stringResource(R.string.mode_device_owner_desc),
            selected = mode == GuardMode.DEVICE_OWNER,
            onClick = { onSelectMode(GuardMode.DEVICE_OWNER) },
        )
        ModeCard(
            title = stringResource(R.string.mode_root),
            desc = stringResource(R.string.mode_root_desc),
            selected = mode == GuardMode.ROOT,
            onClick = { onSelectMode(GuardMode.ROOT) },
        )

        if (mode == null) {
            Text(
                text = stringResource(R.string.child_setup_mode_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            return@Column
        }

        Spacer(Modifier.height(4.dp))
        PermissionLine(
            title = stringResource(R.string.perm_usage_title),
            granted = state.usageAccess,
            onClick = { PermissionChecker.openUsageAccess(context) },
        )
        if (mode == GuardMode.ACCESSIBILITY) {
            PermissionLine(
                title = stringResource(R.string.perm_accessibility_title),
                granted = state.accessibility,
                onClick = { PermissionChecker.openAccessibility(context) },
            )
            PermissionLine(
                title = stringResource(R.string.perm_overlay_title),
                granted = state.overlay,
                onClick = { PermissionChecker.openOverlay(context) },
            )
        }
        if (mode == GuardMode.DEVICE_OWNER) {
            // 有 root 就一键激活：确认框 → 申请 root → 执行 dpm；没有 root 才复制命令
            val canActivate = state.root || state.suPresent
            PermissionLine(
                title = stringResource(
                    if (canActivate) R.string.perm_owner_title_root else R.string.perm_owner_title
                ),
                granted = state.deviceOwner,
                onClick = {
                    if (canActivate) {
                        onActivateOwner()
                    } else {
                        copyToClipboard(
                            context,
                            context.getString(R.string.owner_command),
                            R.string.owner_copied,
                        )
                    }
                },
                actionText = when {
                    state.deviceOwner -> null
                    canActivate -> stringResource(R.string.perm_open_settings)
                    else -> stringResource(R.string.owner_action_copy)
                },
            )
        }
        if (mode == GuardMode.ROOT) {
            // 点「去授权」才调用 su，root 管理器弹窗确认后生效
            PermissionLine(
                title = stringResource(R.string.perm_root_title),
                granted = state.root,
                onClick = onRequestRoot,
                actionText = if (state.root) null else stringResource(R.string.root_action_grant),
            )
        }
        PermissionLine(
            title = stringResource(R.string.perm_battery_title),
            granted = state.battery,
            onClick = { PermissionChecker.openBatterySettings(context) },
        )
        if (PermissionChecker.isXiaomi()) {
            PermissionLine(
                title = stringResource(R.string.perm_autostart_title),
                granted = state.autoStart,
                onClick = { PermissionChecker.openAutoStart(context) },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IosSecondaryButton(onClick = onRefresh) {
                Text(stringResource(R.string.action_refresh))
            }
            IosSecondaryButton(onClick = onOpenSetup) {
                Text(stringResource(R.string.onboard_open_permissions))
            }
        }
    }
}

@Composable
private fun ModeCard(
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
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
private fun PermissionLine(
    title: String,
    granted: Boolean,
    onClick: () -> Unit,
    actionText: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            text = if (granted) stringResource(R.string.perm_granted) else stringResource(R.string.perm_denied),
            style = MaterialTheme.typography.labelSmall,
            color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.size(8.dp))
        TextButton(onClick = onClick) {
            Text(actionText ?: stringResource(R.string.perm_open_settings))
        }
    }
}

@Composable
private fun ChildInfoStep(
    state: OnboardingUiState.Content,
    grades: Array<String>,
    onName: (String) -> Unit,
    onAge: (String) -> Unit,
    onGrade: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.onboard_network_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IosTextField(
            value = state.name,
            onValueChange = onName,
            label = { Text(stringResource(R.string.onboard_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        IosTextField(
            value = state.age,
            onValueChange = onAge,
            label = { Text(stringResource(R.string.onboard_age)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(text = stringResource(R.string.onboard_grade), style = MaterialTheme.typography.bodyMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(grades.size) { index ->
                val grade = index + 1
                IosChip(
                    selected = state.grade == grade,
                    onClick = { onGrade(grade) },
                    label = { Text(grades[index]) },
                )
            }
        }
    }
}

@Composable
private fun PairStep(
    state: OnboardingUiState.Content,
    onServer: (String) -> Unit,
    onCode: (String) -> Unit,
    onDeviceName: (String) -> Unit,
    onScan: (String) -> Unit,
) {
    val context = LocalContext.current
    // 扫码用的是 zxing 的独立 Activity，相机权限由它自己申请，退出后回调内容。
    // 不要 setOrientationLocked(false)：扫码页在库里声明为 sensorLandscape，
    // 解锁方向后会跟着传感器横过来；默认锁定在当前（竖屏）方向才对
    val scanLauncher = rememberLauncherForActivityResult(contract = ScanContract()) { result ->
        result.contents?.takeIf { it.isNotBlank() }?.let(onScan)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.paired) {
            Text(
                text = stringResource(R.string.child_status_paired),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.onboard_network_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Text(
            text = stringResource(R.string.onboard_pair_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IosPrimaryButton(
            onClick = {
                scanLauncher.launch(
                    ScanOptions().apply {
                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        setPrompt(context.getString(R.string.child_scan_prompt))
                        setBeepEnabled(false)
                        setBarcodeImageEnabled(false)
                    },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.child_scan_action))
        }
        Text(
            text = stringResource(R.string.child_scan_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IosTextField(
            value = state.server,
            onValueChange = onServer,
            label = { Text(stringResource(R.string.child_pair_server)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        IosTextField(
            value = state.code,
            onValueChange = onCode,
            label = { Text(stringResource(R.string.child_pair_code)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        IosTextField(
            value = state.deviceName,
            onValueChange = onDeviceName,
            label = { Text(stringResource(R.string.child_pair_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun errorText(code: String): String = when (code) {
    "name" -> stringResource(R.string.onboard_invalid_name)
    "age" -> stringResource(R.string.onboard_invalid_age)
    "grade" -> stringResource(R.string.onboard_invalid_grade)
    "code" -> stringResource(R.string.onboard_failed)
    "scan" -> stringResource(R.string.child_scan_invalid)
    else -> stringResource(R.string.onboard_failed)
}
