package com.family.guard.child.ui.gate

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.guard.R
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.di.ServiceLocator
import com.family.guard.ui.components.IosPrimaryButton
import com.family.guard.ui.components.PinPad
import kotlinx.coroutines.launch

/**
 * 受控端自己的门禁。
 *
 * 孩子手机上的「家庭守护」里能看到剩余时间、管控开关、解除管控入口，
 * 这些不能让孩子随便点进去看和改，所以设了家长密码就必须先输密码。
 * 校验通过只放行本次会话，退到后台（MainActivity.onStop）就重新锁上。
 *
 * 布局刻意做紧凑（没有系统键盘）：小屏手机上也要一屏放得下，
 * 键盘和拦截页共用 [PinPad]，交互一致。
 */
@Composable
fun ParentGateScreen() {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.gate_title),
                fontSize = 20.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.gate_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            PinPad(
                value = pin,
                onValueChange = {
                    pin = it
                    error = false
                },
            )
            if (error) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.lock_pin_error),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(12.dp))
            IosPrimaryButton(
                onClick = {
                    scope.launch {
                        val policy = ServiceLocator.repository.cachedPolicy()
                        if (policy.pinMatches(pin)) {
                            GuardRuntime.setParentUnlocked(true)
                        } else {
                            error = true
                            pin = ""
                        }
                    }
                },
                enabled = pin.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Text(stringResource(R.string.action_confirm))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.gate_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
