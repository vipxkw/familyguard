package com.family.guard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
}
