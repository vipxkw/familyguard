package com.family.guard.child.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.service.ChildScope
import com.family.guard.child.service.GuardService
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.launch

class GuardAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        runCatching {
            GuardEnforcer.init(context)
            GuardEnforcer.refreshActivation(context)
        }
        runCatching { GuardService.start(context) }
        ChildScope.scope.launch {
            ServiceLocator.repository.sendEvent("admin", "", "设备管理员已启用")
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        ChildScope.scope.launch {
            ServiceLocator.repository.sendEvent("admin", "", "设备管理员被关闭")
        }
    }
}
