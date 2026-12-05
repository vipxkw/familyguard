package com.family.guard.child.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.family.guard.child.engine.EnforcementState
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.UsageTracker
import com.family.guard.child.ui.home.ChildHomeScreen
import com.family.guard.child.ui.lock.LockScreen
import com.family.guard.child.ui.onboarding.OnboardingScreen
import com.family.guard.child.ui.pair.PairScreen
import com.family.guard.child.ui.setup.SetupScreen
import com.family.guard.di.ServiceLocator
import com.family.guard.ui.components.LoadingState
import kotlinx.coroutines.launch

@Composable
fun ChildApp(launchedFromLock: Boolean = false) {
    val navController = rememberNavController()
    val lockState by GuardRuntime.lockState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var startRoute by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        // 解除管控后不再安排后台上报任务
        if (!EnforcementState.released(context)) {
            com.family.guard.child.worker.SyncWorker.enqueue(context)
        }
        // 未完成设置向导或未配对时，强制先走引导（需要联网上报年龄/年级）
        val profile = ServiceLocator.policyStore.profile()
        val paired = ServiceLocator.repository.deviceToken() != null
        startRoute = if (paired && profile.onboarded) "home" else "onboarding"
    }

    LaunchedEffect(launchedFromLock) {
        if (launchedFromLock && GuardRuntime.lockState.value == null) {
            val pkg = UsageTracker.currentForeground(context)
            if (pkg != null) {
                GuardEnforcer.handleForeground(pkg)
            }
        }
    }

    val route = startRoute
    if (route == null) {
        LoadingState()
        return
    }

    NavHost(navController = navController, startDestination = route) {
        composable("onboarding") {
            OnboardingScreen(
                onDone = {
                    navController.navigate("home") {
                        popUpTo("onboarding") { inclusive = true }
                    }
                },
                onOpenSetup = { navController.navigate("setup") },
            )
        }
        composable("home") {
            ChildHomeScreen(
                onOpenSetup = { navController.navigate("setup") },
                onOpenPair = { navController.navigate("pair") },
            )
        }
        composable("setup") {
            SetupScreen(onBack = { navController.popBackStack() })
        }
        composable("pair") {
            PairScreen(
                onBack = { navController.popBackStack() },
                onPaired = {
                    // 重新配对就是重新开始管控，先摘掉「已解除」标记
                    EnforcementState.setReleased(context, false)
                    GuardRuntime.setReleased(false)
                    scope.launch { GuardEnforcer.releaseAll() }
                    navController.popBackStack()
                },
            )
        }
    }

    val current = lockState
    if (current != null) {
        BackHandler(enabled = true) { /* 拦截返回键，避免绕过拦截页 */ }
        LockScreen(
            state = current,
            onDismiss = { GuardRuntime.clearLock() },
        )
    }

    com.family.guard.ui.update.UpdatePrompt("child")
}
