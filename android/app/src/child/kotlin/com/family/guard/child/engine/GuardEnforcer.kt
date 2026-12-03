package com.family.guard.child.engine

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.family.guard.MainActivity
import com.family.guard.child.admin.GuardAdminReceiver
import com.family.guard.domain.PolicyEvaluator
import com.family.guard.domain.model.BlockReason
import com.family.guard.domain.model.Decision
import com.family.guard.domain.model.GuardMode
import com.family.guard.di.ServiceLocator
import com.family.guard.child.service.ChildScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * 管控执行器：把「判定」翻译成「动作」。
 * DeviceOwner/Root 模式先静默冻结应用，再拉起拦截页；无障碍模式只拉起拦截页。
 */
object GuardEnforcer {

    const val EXTRA_LOCK = "extra_lock"

    private var appContext: Context? = null
    private var engine: EnforcementEngine? = null
    private val suspended = mutableSetOf<String>()
    private var blockedLastHour = mutableMapOf<String, Long>()

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        val created = EngineFactory.create(app)
        engine = created
        GuardRuntime.setMode(created.mode)
        if (created is DeviceOwnerEngine) {
            created.protectFromUninstall(app.packageName, true)
            created.restrictUnknownSources(true)
        } else if (created.mode == GuardMode.ROOT) {
            // Root 模式下尝试自动激活设备所有者，成功后能力等同 DeviceOwner
            tryAutoDeviceOwner(app)
            ChildScope.scope.launch {
                val policy = ServiceLocator.repository.cachedPolicy()
                if (policy.guardSystem) {
                    (engine as? RootEngine)?.restrictInstalls(true)
                }
            }
        }
    }

    /**
     * 参考 OwnDroid 的做法：root shell 直接执行 dpm set-device-owner。
     * 设备上已登录账号或存在多用户时会失败，失败只上报事件，不影响已有 Root 能力。
     */
    private fun tryAutoDeviceOwner(context: Context) {
        val component = ComponentName(context, GuardAdminReceiver::class.java).flattenToString()
        ChildScope.scope.launch {
            val output = RootShell.run("dpm set-device-owner $component")
            val owners = RootShell.run("dpm list-owners")
            if (output.contains("Success", ignoreCase = true) ||
                owners.contains("DeviceOwner", ignoreCase = true) ||
                owners.contains("Device Owner", ignoreCase = true)
            ) {
                refreshEngine()
                ServiceLocator.repository.sendEvent("admin", "", "已通过 Root 自动激活设备所有者")
            } else {
                val reason = output.trim().ifBlank { "命令无输出" }.take(300)
                ServiceLocator.repository.sendEvent("admin", "", "Root 自动激活设备所有者失败：$reason")
            }
        }
    }

    fun refreshEngine() {
        val context = appContext ?: return
        val created = EngineFactory.create(context)
        engine = created
        GuardRuntime.setMode(created.mode)
    }

    fun currentEngine(): EnforcementEngine? = engine

    fun modeLabel(mode: GuardMode): String = when (mode) {
        GuardMode.DEVICE_OWNER -> "DeviceOwner"
        GuardMode.ROOT -> "Root"
        GuardMode.ACCESSIBILITY -> "无障碍"
    }

    suspend fun evaluate(pkg: String): Decision {
        val repo = ServiceLocator.repository
        val policy = repo.cachedPolicy()
        val usage = UsageTracker.snapshot(appContext ?: return Decision(false))
        return PolicyEvaluator.evaluate(
            policy = policy,
            usage = usage,
            pkg = pkg,
            now = LocalDateTime.now(),
            passUntilMillis = repo.passUntil(pkg),
            nowMillis = System.currentTimeMillis(),
        )
    }

    suspend fun handleForeground(pkg: String) {
        val context = appContext ?: return
        val policy = ServiceLocator.repository.cachedPolicy()
        if (isEssential(context, pkg, policy.guardSystem)) {
            if (GuardRuntime.lockState.value?.pkg == pkg) GuardRuntime.clearLock()
            return
        }
        val decision = evaluate(pkg)
        if (!decision.blocked) {
            val current = GuardRuntime.lockState.value
            if (current != null && current.pkg == pkg) GuardRuntime.clearLock()
            releasePackage(pkg)
            return
        }
        val mode = engine?.mode ?: GuardMode.ACCESSIBILITY
        if (mode != GuardMode.ACCESSIBILITY) {
            suspendPackage(pkg)
        }
        GuardRuntime.lock(
            LockState(
                pkg = pkg,
                label = decision.appLabel,
                reason = decision.reason ?: BlockReason.LOCKED_BY_PARENT,
                remainingMinutes = decision.remainingMinutes,
                canQuiz = decision.canQuiz,
                passMinutes = policy.quizPassMinutes,
            )
        )
        // 先弹回桌面，避免孩子停留在被拦应用里；再拉起拦截页
        GuardRuntime.goHome()
        delay(120)
        launchLockScreen(context)
        reportBlocked(pkg, decision)
    }

    fun lockDeviceByParent() {
        val context = appContext ?: return
        GuardRuntime.lock(
            LockState(
                pkg = "*",
                label = "",
                reason = BlockReason.LOCKED_BY_PARENT,
                remainingMinutes = 0,
                canQuiz = false,
            )
        )
        launchLockScreen(context)
        // 无障碍模式也能真正熄屏（Android 9+），DeviceOwner 走 lockNow
        if (!GuardRuntime.lockScreen()) {
            engine?.lockDevice()
        }
    }

    fun releaseAll() {
        val current = GuardRuntime.lockState.value
        GuardRuntime.clearLock()
        suspended.toList().forEach { releasePackage(it) }
        if (current != null && current.pkg != "*" && current.pkg.isNotBlank()) {
            releasePackage(current.pkg)
        }
    }

    /** 静默冻结应用，并记录状态，避免重复调用系统 API。 */
    fun suspendPackage(pkg: String) {
        if (pkg.isBlank() || pkg == "*") return
        if (suspended.add(pkg)) {
            engine?.blockApp(pkg)
        }
    }

    /** 家长密码 / 答题通过后必须解冻，否则应用会一直处于系统「已暂停」状态。 */
    fun releasePackage(pkg: String) {
        if (pkg.isBlank() || pkg == "*") return
        if (suspended.remove(pkg)) {
            engine?.unblockApp(pkg)
        }
    }

    fun onPackageAdded(pkg: String) {
        val context = appContext ?: return
        ChildScope.scope.launch {
            val policy = ServiceLocator.repository.cachedPolicy()
            ServiceLocator.repository.sendEvent("install", pkg, UsageTracker.labelOf(context, pkg))
            if (policy.isBlocked(pkg) || (engine?.mode == GuardMode.DEVICE_OWNER)) {
                suspendPackage(pkg)
            }
        }
    }

    fun onPackageRemoved(pkg: String) {
        val context = appContext ?: return
        ChildScope.scope.launch {
            ServiceLocator.repository.sendEvent("uninstall", pkg, UsageTracker.labelOf(context, pkg))
        }
    }

    private fun launchLockScreen(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_LOCK, true)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun reportBlocked(pkg: String, decision: Decision) {
        val now = System.currentTimeMillis()
        val last = blockedLastHour[pkg] ?: 0L
        if (now - last < 60 * 60 * 1000L) return
        blockedLastHour[pkg] = now
        ChildScope.scope.launch {
            ServiceLocator.repository.sendEvent("blocked", pkg, decision.appLabel)
        }
    }

    private fun isEssential(context: Context, pkg: String, guardSystem: Boolean): Boolean {
        if (pkg == context.packageName) return true
        if (pkg == "com.android.systemui" || pkg == "android") return true
        if (pkg == UsageTracker.homePackage(context)) return true
        if (pkg in ALWAYS_ESSENTIAL) return true
        // 默认把「系统设置 / 安装器」也纳入管控，防止孩子关闭无障碍或装新应用；
        // 家长可用管控密码临时放行。关闭 guardSystem 后它们恢复为系统应用。
        if (!guardSystem) {
            if (PolicyEvaluator.isGuardedSystem(pkg)) return true
        }
        return false
    }

    private val ALWAYS_ESSENTIAL = setOf(
        "com.android.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.contacts",
        "com.android.mms",
        "com.google.android.dialer",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )
}
