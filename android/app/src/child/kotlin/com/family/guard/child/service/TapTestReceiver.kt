package com.family.guard.child.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.family.guard.child.engine.GuardRuntime

/** 自测专用：通过无障碍手势真实点击屏幕坐标（等价于手指点图标）。 */
class TapTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DUMP_ACTION) {
            val svc = GuardRuntime.accessibilityService as? GuardAccessibilityService
            val pkg = svc?.activePackage()
            Log.i("GuardSecret", "activePackage=$pkg")
            return
        }
        if (intent.action != ACTION) return
        val x = intent.getIntExtra("x", 0)
        val y = intent.getIntExtra("y", 0)
        val service = GuardRuntime.accessibilityService
        Log.i("GuardSecret", "点击测试 x=$x y=$y service=${service != null}")
        (service as? GuardAccessibilityService)?.tapAt(x, y)
    }

    companion object {
        const val ACTION = "com.family.guard.child.TAP_TEST"
        const val DUMP_ACTION = "com.family.guard.child.DUMP_FG"
    }
}
