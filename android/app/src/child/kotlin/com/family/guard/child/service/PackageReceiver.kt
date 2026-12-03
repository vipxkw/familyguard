package com.family.guard.child.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.family.guard.child.engine.GuardEnforcer

/** 监控应用安装 / 卸载：DeviceOwner 模式下新装应用默认被暂停，等待家长放行。 */
class PackageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GuardEnforcer.init(context)
        val pkg = intent.data?.schemeSpecificPart ?: return
        when (intent.action) {
            Intent.ACTION_PACKAGE_ADDED -> {
                if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                    GuardEnforcer.onPackageAdded(pkg)
                    // 立即同步一次：把新应用的包名 + 安装时间上报（无需等 15 分钟周期任务）
                    com.family.guard.child.worker.SyncWorker.runNow(context)
                }
            }
            Intent.ACTION_PACKAGE_FULLY_REMOVED -> {
                GuardEnforcer.onPackageRemoved(pkg)
                com.family.guard.child.worker.SyncWorker.runNow(context)
            }
        }
    }
}
