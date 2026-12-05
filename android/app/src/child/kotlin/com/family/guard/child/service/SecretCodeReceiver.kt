package com.family.guard.child.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.family.guard.MainActivity
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 拨号盘暗码入口，**不依赖无障碍**。
 *
 * 拨号盘输入 `*#*#<code>#*#*` 后，系统会广播 `android.provider.Telephony.SECRET_CODE`。
 * 这是 AOSP 既有机制，不需要任何权限。
 *
 * 数字可自定义：manifest 里用 `sspPrefix="//"` 接住所有暗码广播，
 * 这里再拿号码与家长配置的 `entryCode` 比对 —— 没配的码一律忽略，
 * 所以不会干扰系统自带暗码（如 `*#*#4636#*#*`）。
 *
 * 暗码只是入口，进入后仍然要输管控密码；认证始终靠密码。
 */
class SecretCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SECRET_CODE) return
        val code = intent.data?.schemeSpecificPart?.removePrefix("//").orEmpty()
        android.util.Log.i("GuardSecret", "收到 SECRET_CODE 广播 code=$code")
        if (code.isBlank()) return

        // 读配置是挂起操作，用 goAsync 把接收器的生命周期撑到读完之后
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val expected = runCatching {
                    ServiceLocator.policyStore.entryCode()
                }.getOrNull() ?: DEFAULT_ENTRY_CODE
                android.util.Log.i("GuardSecret", "暗码比对 code=$code expected=$expected")
                if (code != expected) return@launch
                val launch = Intent(context, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                    // 从暗码进来：强制重走密码门禁，不沿用上一次会话的解锁状态
                    putExtra(EXTRA_FROM_SECRET_CODE, true)
                }
                context.startActivity(launch)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }

    companion object {
        const val ACTION_SECRET_CODE = "android.provider.Telephony.SECRET_CODE"
        const val EXTRA_FROM_SECRET_CODE = "extra_from_secret_code"

        /** 没配置过时的默认入口暗码。 */
        const val DEFAULT_ENTRY_CODE = "8848"

        /** 界面展示用：*#*#8848#*#* */
        fun dialCode(code: String): String = "*#*#$code#*#*"
    }
}
