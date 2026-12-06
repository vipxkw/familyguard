package com.family.guard.child.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.family.guard.child.engine.EnforcementState

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 解除管控后开机不再自动拉起，用户重启手机也不会被重新管住
        if (EnforcementState.released(context)) return
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, GuardService.ACTION_RESTART -> runCatching { GuardService.start(context) }
        }
    }
}
