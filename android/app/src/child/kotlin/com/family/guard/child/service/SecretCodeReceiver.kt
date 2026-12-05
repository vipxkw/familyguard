package com.family.guard.child.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.family.guard.MainActivity

/**
 * 拨号盘暗码入口，**不依赖无障碍**。
 *
 * 拨号盘输入 `*#*#<code>#*#*` 后，系统会广播 `android.provider.Telephony.SECRET_CODE`，
 * 声明了 `android_secret_code` 的应用就能收到。这是 AOSP 的既有机制，
 * 不需要任何权限，也不需要在无障碍里读屏幕内容。
 *
 * 限制：匹配用的是 manifest 里静态声明的 host，改不了，所以只能是**固定入口码**。
 * 它只代替「桌面图标」这个入口，进入后仍然要输管控密码 —— 认证还是靠密码。
 *
 * 隐藏图标时这是最可靠的入口：即使无障碍被系统关掉，也照样能进来。
 */
class SecretCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SECRET_CODE) return
        runCatching {
            val launch = Intent(context, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                // 从暗码进来：强制重新走一次密码门禁，不要沿用上一次会话的解锁状态
                putExtra(EXTRA_FROM_SECRET_CODE, true)
            }
            context.startActivity(launch)
        }
    }

    companion object {
        const val ACTION_SECRET_CODE = "android.provider.Telephony.SECRET_CODE"
        const val EXTRA_FROM_SECRET_CODE = "extra_from_secret_code"

        /**
         * 入口暗码，和 AndroidManifest 里 `<data android:host="8848">` 必须一致。
         * 换号要同时改两处（manifest 是静态的，运行时改不了）。
         */
        const val ENTRY_CODE = "8848"
        const val DIAL_CODE = "*#*#$ENTRY_CODE#*#*"
    }
}
