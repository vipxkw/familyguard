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
                // MIUI 会在系统层 Abort 掉「后台启动 Activity」（即使已有悬浮窗权限），
                // 所以同时挂一条可点通知：点通知属于用户主动操作，一定不被拦。
                runCatching { notifyEntry(context, launch) }
                runCatching { context.startActivity(launch) }
                android.util.Log.i("GuardSecret", "暗码通过，已通知并尝试打开")
            } finally {
                runCatching { pending.finish() }
            }
        }
    }

    /**
     * 兜底通知：MIUI 拒掉后台 Activity 时，用户点这条通知照样能进。
     * 用独立的 id（1002），不要覆盖前台服务的常驻通知（1001）。
     */
    private fun notifyEntry(context: Context, launch: Intent) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val pending = android.app.PendingIntent.getActivity(
            context,
            11,
            launch,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = androidx.core.app.NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.family.guard.R.drawable.ic_guard)
            .setContentTitle("家庭守护")
            .setContentText("点这里进入（拨号暗码已识别）")
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        androidx.core.app.NotificationManagerCompat.from(context).notify(ENTRY_NOTIFICATION_ID, notification)
    }

    companion object {
        const val ACTION_SECRET_CODE = "android.provider.Telephony.SECRET_CODE"
        const val EXTRA_FROM_SECRET_CODE = "extra_from_secret_code"

        /** 没配置过时的默认入口暗码。 */
        const val DEFAULT_ENTRY_CODE = "8848"

        /** 与 GuardService 的前台通知共用一个 channel，避免多建一条通知渠道。 */
        private const val CHANNEL_ID = "guard_service"
        private const val ENTRY_NOTIFICATION_ID = 1002

        /** 界面展示用：*#*#8848#*#* */
        fun dialCode(code: String): String = "*#*#$code#*#*"
    }
}
