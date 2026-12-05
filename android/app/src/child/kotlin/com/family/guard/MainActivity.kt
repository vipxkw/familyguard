package com.family.guard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.service.GuardService
import com.family.guard.child.ui.ChildApp
import com.family.guard.ui.theme.FamilyGuardTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        runCatching { GuardService.start(this) }
        setContent {
            FamilyGuardTheme {
                ChildApp(launchedFromLock = intent.getBooleanExtra("extra_lock", false))
            }
        }
    }

    // 拦截页就是这个 Activity 里的一个 composable，所以它的可见性等于 Activity 的可见性。
    // 孩子把任务从最近任务里划掉时这里会变成 false，常驻服务据此把拦截页重新拉起来；
    // 只记 lockState 是不够的——界面没了，底下被拦的应用就又露出来了。
    override fun onResume() {
        super.onResume()
        GuardRuntime.setLockVisible(true)
    }

    override fun onPause() {
        GuardRuntime.setLockVisible(false)
        super.onPause()
    }

    override fun onDestroy() {
        GuardRuntime.setLockVisible(false)
        super.onDestroy()
    }
}
