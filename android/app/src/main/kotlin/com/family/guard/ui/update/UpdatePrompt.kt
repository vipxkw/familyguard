package com.family.guard.ui.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.family.guard.R
import kotlinx.coroutines.launch
import com.family.guard.ui.components.IosPrimaryButton

/**
 * 启动时检查版本。服务端标记 force 时弹窗不可关闭，下载完成后直接调起系统安装页。
 */
@Composable
fun UpdatePrompt(channel: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var visible by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(channel) {
        val found = UpdateManager.check(context, channel)
        if (found != null) {
            info = found
            visible = true
        }
    }

    val current = info ?: return
    if (!visible) return

    AlertDialog(
        onDismissRequest = { if (!current.force && !downloading) visible = false },
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            Column {
                Text(stringResource(R.string.update_message, current.versionName))
                if (current.changelog.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.update_changelog),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(text = current.changelog, style = MaterialTheme.typography.bodySmall)
                }
                if (current.force) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.update_force),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (downloading) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.update_downloading, progress))
                }
                if (failed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.update_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            IosPrimaryButton(
                enabled = !downloading,
                onClick = {
                    scope.launch {
                        downloading = true
                        failed = false
                        progress = 0
                        val file = UpdateManager.download(context, current) { progress = it }
                        downloading = false
                        if (file != null) {
                            UpdateManager.install(context, file)
                        } else {
                            failed = true
                        }
                    }
                },
            ) {
                Text(
                    if (downloading) stringResource(R.string.update_downloading, progress)
                    else stringResource(R.string.update_now)
                )
            }
        },
        dismissButton = if (!current.force && !downloading) {
            {
                TextButton(onClick = { visible = false }) {
                    Text(stringResource(R.string.update_later))
                }
            }
        } else {
            null
        },
    )
}
