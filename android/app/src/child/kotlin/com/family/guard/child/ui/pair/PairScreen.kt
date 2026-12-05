package com.family.guard.child.ui.pair

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.guard.R
import com.family.guard.ui.components.EmptyState
import com.family.guard.ui.components.ErrorState
import com.family.guard.ui.components.GuardTopBar
import com.family.guard.ui.components.LoadingState
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.IosTextField

@Composable
fun PairScreen(
    onBack: () -> Unit,
    onPaired: () -> Unit,
    viewModel: PairViewModel = viewModel(factory = PairViewModel.factory()),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { GuardTopBar(title = stringResource(R.string.child_pair_title), onBack = onBack) },
    ) { padding ->
        when (val current = state) {
            is PairUiState.Loading -> LoadingState(Modifier.padding(padding))
            is PairUiState.Empty -> EmptyState(
                message = stringResource(R.string.state_empty_default),
                modifier = Modifier.padding(padding),
            )
            is PairUiState.Error -> ErrorState(
                message = current.message.ifBlank { stringResource(R.string.state_error_generic) },
                onRetry = { },
                modifier = Modifier.padding(padding),
            )
            is PairUiState.Content -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    // 键盘弹起后要能滚，不然「完成绑定」会被顶出屏幕
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.child_pair_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IosTextField(
                    value = current.server,
                    onValueChange = viewModel::onServerChange,
                    label = { Text(stringResource(R.string.child_pair_server)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                        capitalization = KeyboardCapitalization.None,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                IosTextField(
                    value = current.code,
                    onValueChange = viewModel::onCodeChange,
                    label = { Text(stringResource(R.string.child_pair_code)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                IosTextField(
                    value = current.deviceName,
                    onValueChange = viewModel::onNameChange,
                    label = { Text(stringResource(R.string.child_pair_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )

                current.errorMessage?.let {
                    Text(
                        text = stringResource(R.string.child_pair_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(Modifier.height(4.dp))
                IosPrimaryButton(
                    onClick = { viewModel.submit(onPaired) },
                    enabled = !current.submitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (current.submitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(stringResource(R.string.child_pair_submit))
                    }
                }
                if (current.paired) {
                    Text(
                        text = stringResource(R.string.child_pair_success),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
