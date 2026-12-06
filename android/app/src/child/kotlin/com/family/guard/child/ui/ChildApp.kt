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
import com.family.guard.child.ui.gate.ParentGateScreen
import com.family.guard.child.ui.home.ChildHomeScreen
import com.family.guard.child.ui.lock.LockScreen
import com.family.guard.child.ui.onboarding.OnboardingScreen
import com.family.guard.child.ui.pair.PairScreen
import com.family.guard.child.ui.setup.SetupScreen
import com.family.guard.di.ServiceLocator
import com.family.guard.ui.components.LoadingState
import kotlinx.coroutines.launch

@Composable
fun ChildApp(launchedFromLock: Boolean = false, openQuiz: Boolean = false) {
    val lockState by GuardRuntime.lockState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 拦截优先：只要有锁，就只渲染拦截页并立刻返回。
    // 以前的顺序是先建 NavHost、再在 LaunchedEffect 里读 DataStore 决定首页，
    // 那几百毫秒里画面上根本没有拦截页——冷启动时孩子看到的是加载圈甚至应用本身。
    // 现在第一帧就是拦截页，锁一解除再回到正常流程。
    val locked = lockState
    if (locked != null) {
        BackHandler(enabled = true) { /* 返回键不能绕过拦截页 */ }
        LockScreen(
            state = locked,
            onDismiss = { GuardRuntime.clearLock() },
            autoQuiz = openQuiz,
        )
        return
    }

    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    var startRoute by remember { mutableStateOf<String?>(null) }

    // 受控端本身也要门禁：孩子不该能点进来看配置、改规则、解除管控。
    // pinConfigured 为 null 表示还在读策略，先别渲染（否则会闪一下设置页）。
    val parentUnlocked by GuardRuntime.parentUnlocked.collectAsStateWithLifecycle()
    var pinConfigured by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(Unit) {
        pinConfigured = runCatching {
            ServiceLocator.repository.cachedPolicy().pinConfigured
        }.getOrDefault(false)
    }

    val needGate = pinConfigured
    if (needGate == null) {
        LoadingState()
        return
    }
    if (needGate && !parentUnlocked) {
        ParentGateScreen()
        return
    }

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

    com.family.guard.ui.update.UpdatePrompt("child")
}
