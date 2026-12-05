package com.family.guard.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.guard.R

/**
 * 数字密码键盘（圆点显示 + 自带按键）。
 *
 * 不用系统输入法：受控端的拦截面是悬浮窗，Android 不允许悬浮窗和输入法稳定建立
 * 输入连接，输入法会反复挂载/卸载，界面跟着一直闪。这里统一成自带键盘，
 * 拦截页与门禁页共用同一套交互，也省掉了键盘弹出把布局顶上去的问题。
 */
@Composable
fun PinPad(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxDigits: Int = 6,
) {
    val surface = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(surface),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (value.isEmpty()) "" else "●".repeat(value.length),
                fontSize = 20.sp,
                letterSpacing = 6.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(8.dp))


        val clearLabel = stringResource(R.string.lock_key_clear)
        listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
        ).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { digit ->
                    PinKey(digit) {
                        if (value.length < maxDigits) onValueChange(value + digit)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PinKey(clearLabel) { onValueChange("") }
            PinKey("0") { if (value.length < maxDigits) onValueChange(value + "0") }
            PinKey("←") { if (value.isNotEmpty()) onValueChange(value.dropLast(1)) }
        }
    }
}


/** 单个数字键：小屏也要好按，最小 44dp（约 9mm）。 */
@Composable
private fun androidx.compose.foundation.layout.RowScope.PinKey(
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
