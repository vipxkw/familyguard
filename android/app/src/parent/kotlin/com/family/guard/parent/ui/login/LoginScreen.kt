package com.family.guard.parent.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosTextField
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.platform.LocalContext
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import android.widget.Toast
import com.family.guard.ui.components.IosSecondaryButton

@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    viewModel: LoginViewModel = viewModel(factory = LoginViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // 扫控制台的配对二维码，只取里面的服务端地址，省得家长手输 IP
    val scanLauncher = rememberLauncherForActivityResult(contract = ScanContract()) { result ->
        val text = result.contents?.trim().orEmpty()
        if (text.isNotEmpty()) {
            val server = parseServerFromScan(text)
            if (server != null) {
                viewModel.onServerChange(server)
                Toast.makeText(context, "已填入服务端地址", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "无法识别二维码内容", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold { padding ->
        when (val current = state) {
            is LoginUiState.Loading -> LoadingState(Modifier.padding(padding))
            is LoginUiState.Empty -> EmptyState(
                message = stringResource(R.string.state_empty_default),
                modifier = Modifier.padding(padding),
            )
            is LoginUiState.Error -> ErrorState(
                message = current.message.ifBlank { stringResource(R.string.state_error_generic) },
                onRetry = { },
                modifier = Modifier.padding(padding),
            )
            is LoginUiState.Content -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // iOS 的大标题（largeTitle）
                Text(
                    text = stringResource(R.string.parent_login_title),
                    style = MaterialTheme.typography.displayMedium,
                )
                Text(
                    text = stringResource(R.string.parent_login_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))

                IosTextField(
                    value = current.server,
                    onValueChange = viewModel::onServerChange,
                    label = { Text(stringResource(R.string.parent_server)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                IosSecondaryButton(
                    onClick = {
                        scanLauncher.launch(
                            ScanOptions().apply {
                                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                setPrompt("对准控制台上的配对二维码")
                                setBeepEnabled(false)
                                // 不要 setOrientationLocked(false)：扫码页在库里声明为 sensorLandscape，
                                // 解锁方向后会跟着传感器横过来；默认锁定在当前（竖屏）方向才对
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.parent_scan_server))
                }
                IosTextField(
                    value = current.username,
                    onValueChange = viewModel::onUsernameChange,
                    label = { Text(stringResource(R.string.parent_username)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                IosTextField(
                    value = current.password,
                    onValueChange = viewModel::onPasswordChange,
                    label = { Text(stringResource(R.string.parent_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (current.errorMessage != null) {
                    Text(
                        text = if (current.errorMessage == "empty") {
                            stringResource(R.string.parent_login_empty)
                        } else {
                            stringResource(R.string.parent_login_failed)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(Modifier.height(8.dp))
                IosPrimaryButton(
                    onClick = { viewModel.submit(onLoggedIn) },
                    enabled = !current.submitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (current.submitting) {
                        CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.parent_login_button))
                    }
                }
            }
        }
    }
}

/**
 * 二维码内容 → 服务端地址。
 * 控制台二维码是 familyguard://pair?server=http%3A%2F%2F...&code=123456，
 * 也兼容直接扫到一个 http/https 地址。
 */
private fun parseServerFromScan(raw: String): String? {
    val text = raw.trim()
    if (text.startsWith("http://") || text.startsWith("https://")) return text
    if (!text.startsWith("familyguard://", ignoreCase = true)) return null
    val uri = runCatching { android.net.Uri.parse(text) }.getOrNull() ?: return null
    return uri.getQueryParameter("server")?.takeIf { it.isNotBlank() }
}
