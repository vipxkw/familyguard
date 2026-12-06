package com.family.guard.child.engine

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import com.family.guard.MainActivity
import com.family.guard.child.admin.GuardAdminReceiver
import com.family.guard.child.overlay.LockOverlay
import com.family.guard.child.service.CommandSocket
import com.family.guard.child.service.GuardService
import com.family.guard.domain.PolicyEvaluator
import com.family.guard.domain.model.BlockReason
import com.family.guard.domain.model.Decision
import com.family.guard.domain.model.GuardMode
import com.family.guard.di.ServiceLocator
import com.family.guard.child.service.ChildScope
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 管控执行器：把「判定」翻译成「动作」。
 * DeviceOwner/Root 模式先静默冻结应用，再拉起拦截页；无障碍模式只拉起拦截页。
 */
object GuardEnforcer {

    const val EXTRA_LOCK = "extra_lock"

    private const val TAG = "GuardEnforcer"

    /** 「全局放行」的存储键：额度用完时答题/密码给的是整机时间，不是某个应用的时间。 */
    const val GLOBAL_PASS = "*"

    private var appContext: Context? = null
    private var engine: EnforcementEngine? = null
    private var autoOwnerAttempted = false
    private var lastLockLaunchAt = 0L
    private val suspended = mutableSetOf<String>()
    private var blockedLastHour = mutableMapOf<String, Long>()
    /** 非设备所有者时是否已经试过 setUninstallBlocked（只试一次，失败就不必反复调）。 */
    private var uninstallBlockTried = false

    /**
     * 尝试阻止本应用被卸载。
     *
     * Android 规定 `setUninstallBlocked` 只有设备所有者 / 配置文件所有者能调；
     * 无障碍模式在标准 Android 上**没有任何办法真正阻止卸载**，
     * 只能在卸载确认页按返回键干扰一下。少数 ROM 对已激活的设备管理员放宽了限制，
     * 所以这里试一次：成功就等于白捡了防卸载，失败就记日志，不给家长虚假承诺。
     */
    fun ensureUninstallBlock(context: Context) {
        if (uninstallBlockTried) return
        if (PermissionChecker.isDeviceOwner(context)) return
        uninstallBlockTried = true
        val ok = runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.setUninstallBlocked(
                ComponentName(context, GuardAdminReceiver::class.java),
                context.packageName,
                true,
            )
        }.isSuccess
        if (ok) {
            Log.i(TAG, "已阻止卸载（该 ROM 允许设备管理员阻止自身卸载）")
        } else {
            Log.w(TAG, "无法阻止卸载：当前是非设备所有者模式，setUninstallBlocked 被系统拒绝")
        }
    }

    /**
     * 显示 / 隐藏桌面图标。
     *
     * 图标挂在 manifest 的 `LauncherEntry` 别名上，禁用别名即可把入口从桌面
     * 与应用列表里拿掉；**不影响常驻服务、无障碍、拦截功能**。
     * 恢复入口：拨号盘输入 `##管控密码##`（无障碍服务识别）。
     */
    fun applyLauncherIcon(context: Context, hidden: Boolean) {
        // 不能自己拼 "包名.LauncherEntry"：alias 的实际类名用的是 manifest 的 namespace
        // （com.family.guard.LauncherEntry），而 applicationId 是 com.family.guard.child，
        // 拼出来的 ComponentName 根本不存在，切换会静默失败。从系统里查最稳。
        val alias = launcherAlias(context)
        if (alias == null) {
            Log.w(TAG, "没找到 LauncherEntry 别名，跳过图标切换")
            return
        }
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                alias,
                if (hidden) {
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                } else {
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                },
                android.content.pm.PackageManager.DONT_KILL_APP,
            )
            Log.i(TAG, "桌面图标 hidden=$hidden alias=$alias")
        }.onFailure {
            Log.w(TAG, "切换桌面图标失败", it)
        }
    }

    /**
     * 找出桌面别名的真实组件。
     *
     * alias 的类名用的是 manifest 的 namespace（`com.family.guard.LauncherEntry`），
     * 而 applicationId 是 `com.family.guard.child`——两者拼起来不是一回事。
     * 这里按「namespace 全名」「applicationId 全名」两个候选去问系统哪个真实存在，
     * 不猜也不依赖命名规则。
     */
    private fun launcherAlias(context: Context): ComponentName? {
        val pkg = context.packageName
        val candidates = listOf(
            ComponentName(pkg, "com.family.guard.LauncherEntry"),
            ComponentName(pkg, pkg + ".LauncherEntry"),
        )
        return candidates.firstOrNull {
            // 必须带 MATCH_DISABLED_COMPONENTS：图标一旦被隐藏，这个别名就是 disabled 状态，
            // 默认查询查不到它 —— 于是「恢复图标」永远找不到组件，人就再也进不来了。
            runCatching {
                context.packageManager.getActivityInfo(
                    it,
                    android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS,
                )
            }.isSuccess
        }
    }

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        // 解除管控是硬闸门：先同步读标记，已解除就绝不创建执行器、绝不申请系统限制
        GuardRuntime.setReleased(EnforcementState.released(app))
        if (GuardRuntime.released.value) {
            GuardRuntime.setActivated(false)
            return
        }
        // 没被冻结才有「毫秒级拦截」：挂上防冻结锚点（见 OverlayAnchor 的说明）。
        // 没有悬浮窗权限时挂不上，由守护循环在家长授权后自动补挂。
        runCatching { com.family.guard.child.overlay.OverlayAnchor.ensure(app) }
        // 密码输错冻结可能还在计时，进程重启后要接着算
        ChildScope.scope.launch { runCatching { PinLockout.restore(ServiceLocator.policyStore) } }
        if (engine != null) return
        val created = EngineFactory.create(app)
        engine = created
        GuardRuntime.setMode(created.mode)
        refreshActivation(app)
        // 上一轮进程若在「临时冻结」状态里退出，这里先把它们放出来，
        // 再交给守护循环按最新策略重新判定。
        ChildScope.scope.launch { runCatching { clearStaleLockSuspensions() } }
        if (created is DeviceOwnerEngine) {
            created.protectFromUninstall(app.packageName, true)
            created.restrictUnknownSources(true)
        } else if (created.mode == GuardMode.ROOT) {
            // 只应用策略里的装应用限制，绝不自动抢设备所有者：
            // 抢 DO 属于改系统状态，必须由家长在界面上点按钮并确认后才做。
            ChildScope.scope.launch {
                val policy = ServiceLocator.repository.cachedPolicy()
                if (policy.guardSystem) {
                    (engine as? RootEngine)?.restrictInstalls(true)
                }
            }
        }
    }

    /**
     * 由家长在界面上明确确认后调用：用 root 执行 dpm set-device-owner。
     * 不在任何启动流程里自动调用，避免「选了模式就被悄悄改了系统」。
     */
    fun activateDeviceOwnerWithRoot(context: Context, onResult: (Boolean, String) -> Unit) {
        val component = ComponentName(context, GuardAdminReceiver::class.java).flattenToString()
        ChildScope.scope.launch {
            // 先申请 root（此时才会弹授权框），拿到权限再执行 dpm
            if (!RootShell.probe()) {
                onResult(false, "NO_ROOT")
                return@launch
            }
            runCatching { ServiceLocator.policyStore.saveRootGranted(true) }
            val output = RootShell.run("dpm set-device-owner $component")
            val owners = RootShell.run("dpm list-owners")
            val ok = output.contains("Success", ignoreCase = true) ||
                owners.contains("DeviceOwner", ignoreCase = true) ||
                owners.contains("Device Owner", ignoreCase = true)
            if (ok) {
                refreshEngine()
                ServiceLocator.repository.sendEvent("admin", "", "已通过 Root 激活设备所有者")
            } else {
                val reason = output.trim().ifBlank { "命令无输出" }.take(300)
                ServiceLocator.repository.sendEvent("admin", "", "Root 激活设备所有者失败：$reason")
            }
            onResult(ok, output.trim())
        }
    }

    /**
     * 用 root 立刻把本应用的无障碍服务打开，用于「应用一启动就拦截」。
     *
     * 无障碍是唯一能做到毫秒级的通道：轮询 UsageStats 最快也有一两秒延迟，
     * 那几秒足够孩子点开菜单、划两下，所以设备所有者 / Root 模式也必须开它，
     * 只把它当「无障碍模式专用」是错的。
     *
     * 只在用户点按钮时调用，绝不自动改系统设置。
     */
    fun enableAccessibilityWithRoot(context: Context): Boolean {
        if (!RootShell.probe()) return false
        val self = ComponentName(
            context,
            com.family.guard.child.service.GuardAccessibilityService::class.java,
        ).flattenToString()
        val raw = RootShell.run("settings get secure enabled_accessibility_services").trim()
        val current = if (raw == "null") "" else raw
        if (!current.split(':').any { it.equals(self, ignoreCase = true) }) {
            val value = if (current.isBlank()) self else "$current:$self"
            // 值来自系统设置，单引号包一下再交给 shell，避免其中的字符被解释成命令
            RootShell.exec("settings put secure enabled_accessibility_services '${value.replace("'", "")}'")
        }
        RootShell.exec("settings put secure accessibility_enabled 1")
        // 系统侧生效有几十毫秒延迟，稍等一下再回读
        repeat(5) {
            if (PermissionChecker.isAccessibilityEnabled(context)) return true
            Thread.sleep(200)
        }
        return PermissionChecker.isAccessibilityEnabled(context)
    }

    fun refreshEngine() {
        val context = appContext ?: return
        val created = EngineFactory.create(context)
        engine = created
        GuardRuntime.setMode(created.mode)
        // 重新开启管控时，把「防卸载 / 限制未知来源」这类系统级保护一并恢复，
        // 否则解除过一次之后设备所有者还在、保护却没了。
        if (created is DeviceOwnerEngine) {
            created.protectFromUninstall(context.packageName, true)
            created.restrictUnknownSources(true)
        }
        refreshActivation(context)
    }

    fun currentEngine(): EnforcementEngine? = engine

    /**
     * 当前模式是否已经真正具备管控能力。
     * 无障碍模式要求无障碍服务已开启，DeviceOwner 要求已成为设备所有者，Root 要求 su 可用。
     */
    fun isActivated(context: Context): Boolean {
        // 已解除管控就直接算未激活，别让「无障碍还开着」「root 还记着」把它判成在管
        if (EnforcementState.released(context)) return false
        // 先看家长选的模式是否已达成
        val selected = GuardRuntime.selectedMode.value
        if (selected != null && modeReady(context, selected)) return true
        // 再看客观能力：只要有一条管控通道真正生效就算已激活。
        // 典型场景：向导里选了无障碍，但设备上早被 root 激活成了设备所有者——
        // 只按「所选模式」判定会一直显示「尚未激活」，而 DO 其实已经在工作。
        return modeReady(context, GuardMode.DEVICE_OWNER) ||
            modeReady(context, GuardMode.ACCESSIBILITY) ||
            modeReady(context, GuardMode.ROOT)
    }

    /** 某个模式所需的系统能力是否已经具备。 */
    private fun modeReady(context: Context, mode: GuardMode): Boolean = when (mode) {
        GuardMode.DEVICE_OWNER -> PermissionChecker.isDeviceOwner(context)
        GuardMode.ROOT -> RootShell.cachedAvailable()
        GuardMode.ACCESSIBILITY -> PermissionChecker.isAccessibilityEnabled(context)
    }

    /**
     * 刷新激活状态。未激活时不做任何拦截，只保留上报；
     * 从已激活掉回未激活时，顺手放开被冻结的应用和锁屏，避免孩子手机被卡死。
     */
    fun refreshActivation(context: Context): Boolean {
        GuardRuntime.setReleased(EnforcementState.released(context))
        val active = isActivated(context)
        val changed = GuardRuntime.activated.value != active
        GuardRuntime.setActivated(active)
        if (!active && changed) {
            runCatching { releaseAll() }
        }
        return active
    }

    fun modeLabel(mode: GuardMode): String = when (mode) {
        GuardMode.DEVICE_OWNER -> "DeviceOwner"
        GuardMode.ROOT -> "Root"
        GuardMode.ACCESSIBILITY -> "无障碍"
    }

    suspend fun evaluate(pkg: String): Decision {
        val repo = ServiceLocator.repository
        val policy = repo.cachedPolicy()
        val usage = UsageTracker.snapshot(appContext ?: return Decision(false), policy)
        val passUntil = repo.passUntil(pkg)
        val globalPassUntil = repo.passUntil(GLOBAL_PASS)
        val nowMillis = System.currentTimeMillis()
        val decision = PolicyEvaluator.evaluate(
            policy = policy,
            usage = usage,
            pkg = pkg,
            now = LocalDateTime.now(),
            // 单应用放行：只影响这一个应用（禁用/封禁也能用密码打开）
            passUntilMillis = passUntil,
            nowMillis = nowMillis,
            // 全局放行：额度用完时答题换来的整机时间，但打不开家长禁用/封禁的应用
            globalPassUntilMillis = globalPassUntil,
        )
        // 诊断：额度已用完却没拦，只可能是「放行」还在有效期内，把依据打出来
        if (!decision.blocked && decision.remainingMinutes <= 0 && policy.dailyLimitMinutes > 0) {
            Log.i(
                TAG,
                "额度用完但放行中 pkg=$pkg 已用=${usage.totalMinutes} 限额=${policy.dailyLimitMinutes} " +
                    "单应用放行剩余=${(passUntil - nowMillis) / 1000}s 全局放行剩余=${(globalPassUntil - nowMillis) / 1000}s",
            )
        }
        return decision
    }

    suspend fun handleForeground(pkg: String) {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val context = appContext ?: return
        // 未激活、或引导还没走完时只记录前台应用，不拦截、不弹拦截页
        if (!GuardRuntime.canEnforce) {
            if (GuardRuntime.lockState.value != null) GuardRuntime.clearLock()
            return
        }
        val policy = ServiceLocator.repository.cachedPolicy()

        if (isEssential(context, pkg, policy.guardSystem)) {
            // 输入法弹出来只是「在输入」，不是「离开了被拦应用」。
            // 这里若跟着清锁，家长一点密码框页面就消失 —— 表现为一直闪、密码永远输不完。
            if (isInputMethod(context, pkg)) return
            // 回到桌面 / 电话 / 本应用这类必要页面：说明孩子已经离开了被拦的应用，
            // 单应用锁就该解除（重新点开被拦应用时会再拦一次）。
            // 整机锁定（pkg == "*"）不在此列，它必须靠密码或家长指令解除。
            val lock = GuardRuntime.lockState.value
            if (lock != null && lock.pkg != "*") GuardRuntime.clearLock()
            return
        }
        val policyDone = android.os.SystemClock.elapsedRealtime()
        val decision = evaluate(pkg)
        val evalDone = android.os.SystemClock.elapsedRealtime()
        Log.i(TAG, "前台=$pkg blocked=${decision.blocked} reason=${decision.reason} 剩余=${decision.remainingMinutes}")
        // 只有明显异常时才打，避免刷屏；用来定位「事件到了但判定拖了几秒」
        if (evalDone - startedAt > 200) {
            Log.w(
                TAG,
                "判定偏慢 总=${evalDone - startedAt}ms 取策略=${policyDone - startedAt}ms 评估=${evalDone - policyDone}ms pkg=$pkg",
            )
        }
        if (!decision.blocked) {
            val current = GuardRuntime.lockState.value
            if (current != null && current.pkg == pkg) GuardRuntime.clearLock()
            releasePackage(pkg)
            return
        }
        // 这里**不冻结**被拦的应用：冻结会让它从桌面消失、或者点一下直接闪退，
        // 孩子根本看不到锁定页，也就没机会输家长密码。
        // 家长的预期是「点开 → 看到锁定页 → 输密码可以用」，所以拦截页才是主手段；
        // 系统级冻结只在识别不到前台时由 reconcileSuspensions 兜底。
        //
        // 拦截页**正在显示**时才跳过重复拉起；如果它已经被划掉/被覆盖（lockVisible=false），
        // 必须重新拉起来，否则孩子把任务一划就能继续玩。
        val current = GuardRuntime.lockState.value
        if (current != null &&
            current.pkg == pkg &&
            current.reason == decision.reason &&
            isLockUiVisible()
        ) {
            return
        }
        GuardRuntime.lock(
            LockState(
                pkg = pkg,
                // 拦截页上的「应用：」一律用系统里的真实应用名。
                // 判定给的 appLabel 有两种情况不可用：没配规则的只有包名，
                // 系统保护类给的是「应用安装器」这种分类名（应用商店会被写成安装器）。
                label = policy.ruleFor(pkg)?.label?.takeIf { it.isNotBlank() }
                    ?: UsageTracker.labelOf(context, pkg),
                reason = decision.reason ?: BlockReason.LOCKED_BY_PARENT,
                remainingMinutes = decision.remainingMinutes,
                canQuiz = decision.canQuiz,
                passMinutes = policy.quizPassMinutes,
                // 全局限额用完 → 放行要按全局算，否则答完题换个应用又被拦
                globalPass = decision.reason == BlockReason.DAILY_LIMIT,
            )
        )
        // 直接把拦截页盖在被拦应用上面，不再先跳一次桌面：
        // 孩子看到的是「应用刚起来就被盖住」，而不是「应用 → 桌面 → 拦截页」两次跳转。
        showLockUi(context)
        reportBlocked(pkg, decision)
    }

    /**
     * 按策略把「已禁用 / 已封禁」的应用在系统层冻结（需要设备所有者）。
     *
     * 为什么不能只靠前台检测：`UsageTracker.currentForeground` 依赖「使用情况访问」权限，
     * 家长没给这个权限、或厂商 ROM 限制了事件流时，前台识别会一直是 null，
     * 于是「禁用某个应用」完全不生效，但通知还显示正常管控 —— 极难排查。
     * 所以这里用 DO 的 setPackagesSuspended 做兜底：被锁定的应用直接不可启动，
     * 与孩子点了哪个图标无关。
     */
    suspend fun reconcileSuspensions() {
        if (GuardRuntime.released.value) return
        val context = appContext ?: return
        val self = context.packageName
        val policy = ServiceLocator.repository.cachedPolicy()
        val store = ServiceLocator.policyStore
        val current = engine ?: return

        // 只要能看到前台应用，禁用 / 封禁就都由「拦截页」执行：
        // 孩子点开应用先看到锁定页，输家长密码就能临时使用。
        // 系统级冻结只在**完全看不到前台**（没给「使用情况」权限）时兜底——
        // 那种情况下应用会从桌面消失、连输密码的机会都没有，是不得已的取舍。
        val canSeeForeground = PermissionChecker.hasUsageAccess(context)
        val now = System.currentTimeMillis()
        val target = if (canSeeForeground) {
            emptySet()
        } else {
            (policy.rules.filter { it.locked }.map { it.pkg } + policy.blockedPackages)
                .filter { it.isNotBlank() && it != self }
                .filter { ServiceLocator.repository.passUntil(it) <= now }
                .toSet()
        }
        val known = runCatching { store.suspendedPackages() }.getOrDefault(emptySet()) +
            runCatching { store.lockSuspendedPackages() }.getOrDefault(emptySet())

        when (current) {
            // DO 引擎能直接问系统「这个包现在是不是被我挂了」，不必依赖本地记录
            is DeviceOwnerEngine -> for (pkg in target) {
                if (!current.isSuspended(pkg)) current.blockApp(pkg)
            }
            // Root 没有查询接口，只对「新进入锁定列表」的包动手，避免每 30 秒重放一遍命令
            is RootEngine -> for (pkg in target - known) current.blockApp(pkg)
            else -> return
        }
        // 不在目标里的：一律恢复。包括之前误冻结的、以及家长已经改成「不限」的应用
        for (pkg in known - target) {
            if (pkg == self) continue
            current.unblockApp(pkg)
            suspended.remove(pkg)
        }
        if (known != target) {
            runCatching { store.saveSuspended(target) }
            runCatching { store.saveLockSuspended(emptySet()) }
        }
    }

    fun lockDeviceByParent() {
        val context = appContext ?: return
        // 未激活或引导未完成时，家长的「锁屏」指令不执行，否则会锁住一台还没配好权限的手机
        if (!GuardRuntime.canEnforce) return
        GuardRuntime.lock(
            LockState(
                pkg = "*",
                label = "",
                reason = BlockReason.LOCKED_BY_PARENT,
                remainingMinutes = 0,
                canQuiz = false,
            )
        )
        showLockUi(context)
        // 无障碍模式也能真正熄屏（Android 9+），DeviceOwner 走 lockNow
        if (!GuardRuntime.lockScreen()) {
            engine?.lockDevice()
        }
    }

    /**
     * 全部解锁（家长在控制台点「解锁」、答题/密码放行）。
     * 除了内存里记着的，还要把**上次进程**暂停过的应用一起恢复——
     * 否则进程重启后内存集合是空的，被冻结的应用就永远解不开了。
     */
    fun releaseAll() {
        val current = GuardRuntime.lockState.value
        GuardRuntime.clearLock()
        // 悬浮拦截面不归 Activity 生命周期管，必须显式撤掉
        runCatching { LockOverlay.hide() }
        suspended.toList().forEach { releasePackage(it) }
        if (current != null && current.pkg != "*" && current.pkg.isNotBlank()) {
            releasePackage(current.pkg)
        }
        ChildScope.scope.launch { runCatching { restoreSuspendedFromStore() } }
    }

    private suspend fun restoreSuspendedFromStore() {
        val context = appContext ?: return
        val known = runCatching { ServiceLocator.policyStore.suspendedPackages() }.getOrDefault(emptySet()) +
            runCatching { ServiceLocator.policyStore.lockSuspendedPackages() }.getOrDefault(emptySet())
        if (known.isEmpty()) return
        val current = engine ?: EngineFactory.create(context)
        known.forEach { if (it != context.packageName) current.unblockApp(it) }
        suspended.removeAll(known)
        runCatching { ServiceLocator.policyStore.saveSuspended(emptySet()) }
        runCatching { ServiceLocator.policyStore.saveLockSuspended(emptySet()) }
    }

    data class ReleaseReport(
        /** 无障碍服务是否还没关掉（没有 root 就关不了，需要用户手动关）。 */
        val accessibilityStillOn: Boolean,
    )

    /**
     * 解除管控：把手机恢复成「没装过管控」的状态。
     *
     * 顺序是有讲究的：
     * 1. 先落「已解除」标记 —— 关掉一切会重新施加限制的入口（常驻服务、开机广播、无障碍回调）。
     * 2. 再撤系统限制 —— 必须在还是设备所有者 / 还有 root 的时候做，清完 DO 就没权限了。
     * 3. 最后才退出设备所有者、清掉本地记录。
     *
     * 撤不干净的后果很具体：系统「设置」被挂起 → 打不开设置；卸载保护没撤 → 卸不掉应用；
     * 应用被 pm disable-user 掉 → 桌面上再也找不到。所以这里逐项撤，宁多重置不可漏。
     */
    suspend fun releaseEverything(context: Context): ReleaseReport {
        val app = context.applicationContext
        appContext = app

        // 1) 关门
        EnforcementState.setReleased(app, true)
        GuardRuntime.setReleased(true)
        GuardRuntime.setSelectedMode(null)
        GuardRuntime.setActivated(false)
        GuardRuntime.clearLock()
        runCatching { LockOverlay.hide() }
        runCatching { com.family.guard.child.overlay.OverlayAnchor.remove() }
        GuardService.stop(app)
        CommandSocket.close()

        // 2) 撤系统限制（还持有权限时）
        val report = runCatching {
            val target = mutableSetOf<String>()
            target += runCatching { ServiceLocator.policyStore.suspendedPackages() }.getOrDefault(emptySet())
            target += runCatching { ServiceLocator.policyStore.lockSuspendedPackages() }.getOrDefault(emptySet())
            val policy = runCatching { ServiceLocator.repository.cachedPolicy() }.getOrNull()
            if (policy != null) {
                target += policy.rules.filter { it.locked }.map { it.pkg }
                target += policy.blockedPackages
            }
            target.remove(app.packageName)
            val active = EngineFactory.create(app)
            runCatching { active.restoreSystemState(target.filter { it.isNotBlank() }.toSet()) }
            // 家长可能中途换过模式：root 那边留下的「禁止安装」开关也要一起复位，
            // 否则手机装不了任何非市场应用，看起来像「还是被管着」。
            if (RootShell.cachedAvailable()) {
                runCatching { RootEngine().restoreSystemState(target.filter { it.isNotBlank() }.toSet()) }
            }
            val accessibilityOn = PermissionChecker.isAccessibilityEnabled(app)
            if (accessibilityOn && RootShell.cachedAvailable()) {
                disableOwnAccessibility()
            }
            ReleaseReport(accessibilityStillOn = PermissionChecker.isAccessibilityEnabled(app))
        }.getOrElse { ReleaseReport(accessibilityStillOn = PermissionChecker.isAccessibilityEnabled(app)) }

        // 3) 退出设备所有者 / 设备管理员
        val dpm = app.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val admin = ComponentName(app, GuardAdminReceiver::class.java)
        if (dpm != null) {
            runCatching { dpm.setUninstallBlocked(admin, app.packageName, false) }
            if (runCatching { dpm.isDeviceOwnerApp(app.packageName) }.getOrDefault(false)) {
                runCatching { dpm.clearDeviceOwnerApp(app.packageName) }
            }
            runCatching { if (dpm.isAdminActive(admin)) dpm.removeActiveAdmin(admin) }
        }

        // 4) 清本地残留
        suspended.clear()
        engine = null
        RootShell.setCached(false)
        runCatching { ServiceLocator.policyStore.saveSuspended(emptySet()) }
        runCatching { ServiceLocator.policyStore.saveLockSuspended(emptySet()) }
        runCatching { ServiceLocator.policyStore.saveRootGranted(false) }
        return report
    }

    /** 用 root 把本应用从「已启用的无障碍服务」列表里摘掉，免得它继续驻留后台。 */
    private fun disableOwnAccessibility() {
        val context = appContext ?: return
        val self = ComponentName(context, com.family.guard.child.service.GuardAccessibilityService::class.java)
            .flattenToString()
        val raw = RootShell.run("settings get secure enabled_accessibility_services").trim()
        if (raw.isBlank() || raw == "null") return
        val remain = raw.split(':').filter { it.isNotBlank() && !it.equals(self, ignoreCase = true) }
        if (remain.isEmpty()) {
            // 列表里本来就只有我们，直接删掉这一项，别留个字符串 "null" 在系统里
            RootShell.exec("settings delete secure enabled_accessibility_services")
            RootShell.exec("settings put secure accessibility_enabled 0")
        } else {
            val value = remain.joinToString(":").replace("'", "")
            RootShell.exec("settings put secure enabled_accessibility_services '$value'")
        }
    }

    /** 静默冻结应用，并记录状态，避免重复调用系统 API。 */
    fun suspendPackage(pkg: String) {
        if (pkg.isBlank() || pkg == "*") return
        if (suspended.add(pkg)) {
            engine?.blockApp(pkg)
            persistLockSuspended()
        }
    }

    /** 家长密码 / 答题通过后必须解冻，否则应用会一直处于系统「已暂停」状态。 */
    fun releasePackage(pkg: String) {
        if (pkg.isBlank() || pkg == "*") return
        if (suspended.remove(pkg)) {
            engine?.unblockApp(pkg)
            persistLockSuspended()
        }
    }

    /** 把「临时冻结」的清单落盘，供进程重启后解冻。 */
    private fun persistLockSuspended() {
        val snapshot = suspended.toSet()
        ChildScope.scope.launch {
            runCatching { ServiceLocator.policyStore.saveLockSuspended(snapshot) }
        }
    }

    /**
     * 进程重启后的清理：上一轮临时冻结的应用现在可能还挂在系统里。
     * 先全部解冻，交给守护循环按最新策略重新判定——宁可多解一次，也不要留下「应用点不开」。
     */
    suspend fun clearStaleLockSuspensions() {
        val context = appContext ?: return
        val stale = runCatching { ServiceLocator.policyStore.lockSuspendedPackages() }
            .getOrDefault(emptySet())
        if (stale.isEmpty()) return
        val current = engine ?: EngineFactory.create(context)
        for (pkg in stale) {
            if (pkg.isBlank() || pkg == context.packageName) continue
            current.unblockApp(pkg)
        }
        suspended.removeAll(stale)
        runCatching { ServiceLocator.policyStore.saveLockSuspended(emptySet()) }
    }

    fun onPackageAdded(pkg: String) {
        val context = appContext ?: return
        ChildScope.scope.launch {
            // 只上报，不冻结：冻结会让新装的应用从桌面直接消失，家长会以为应用坏了。
            // 要不要限制它，交给前台判定（策略里禁用 / 封禁才是拦的依据）。
            ServiceLocator.repository.sendEvent("install", pkg, UsageTracker.labelOf(context, pkg))
        }
    }

    fun onPackageRemoved(pkg: String) {
        val context = appContext ?: return
        ChildScope.scope.launch {
            ServiceLocator.repository.sendEvent("uninstall", pkg, UsageTracker.labelOf(context, pkg))
        }
    }

    /**
     * 锁还没解除、但拦截页已经不在屏幕上了（被从最近任务划掉、被别的页面盖住、或进程被回收）：
     * 把它重新拉起来。没有这一步，孩子划掉拦截页就能继续用被拦的应用。
     */
    /**
     * 宵禁是「整机时间规则」，必须独立于前台识别。
     *
     * 之前宵禁只在 [handleForeground] 里判：拿不到前台应用时（没给「使用情况访问」、
     * 无障碍服务被系统杀掉、或厂商 ROM 不给事件）整轮就跳过，
     * 于是夜里孩子照样能玩——这正是「宵禁时间还能玩」的原因。
     * 现在由守护循环按时间轮询，跟当前开着什么应用无关。
     */
    suspend fun enforceCurfew() {
        val context = appContext ?: return
        if (!GuardRuntime.canEnforce) return
        val policy = ServiceLocator.repository.cachedPolicy()
        val enabled = policy.bedtimeStart.isNotBlank() && policy.bedtimeEnd.isNotBlank()
        val current = GuardRuntime.lockState.value

        if (!enabled || !PolicyEvaluator.isBedtime(policy, LocalTime.now())) {
            // 宵禁结束（或被家长关掉）：把宵禁造成的锁撤掉，别让孩子一直卡在页面上
            if (current?.reason == BlockReason.BEDTIME) GuardRuntime.clearLock()
            return
        }

        val nowMs = System.currentTimeMillis()
        // 必须用**实时**前台：GuardRuntime.foregroundPackage 可能是几十秒前那个包，
        // 拿它去锁会让家长正在输密码的界面被一个早已关闭的应用名盖住（屏幕一直闪）。
        val live = UsageTracker.currentForeground(context)
        val foreground = live ?: GuardRuntime.foregroundPackage.value

        // 不知道孩子现在开着什么，就别整机盖住：整机锁（pkg="*"）会把桌面一起盖掉，
        // 孩子连图标都点不到、家长点「回到桌面」也立刻被重新锁住 —— 屏幕一直闪。
        if (foreground.isNullOrBlank()) return
        // 在我们自己的界面里（家长正在输密码）绝不弹拦截层，否则永远输不完
        if (foreground == context.packageName) return

        // 桌面 / 电话 / 输入法 / 本应用不算「在玩应用」。宵禁把桌面盖住的话，
        // 正确语义是：桌面可以待着，点开应用才拦。
        if (isEssential(context, foreground, policy.guardSystem)) {
            // 输入法不算离开：否则家长点密码框就会把宵禁锁清掉，界面反复出现/消失
            if (isInputMethod(context, foreground)) return
            if (current?.reason == BlockReason.BEDTIME) GuardRuntime.clearLock()
            return
        }
        // 系统设置/安装器交给 handleForeground 按「系统保护」拦，
        // 这里不要用宵禁的原因覆盖它，否则家长看不到真实原因
        if (policy.guardSystem && PolicyEvaluator.isGuardedSystem(foreground)) return

        val foregroundPass = ServiceLocator.repository.passUntil(foreground)
        val pass = maxOf(foregroundPass, ServiceLocator.repository.passUntil(GLOBAL_PASS))
        if (pass > nowMs) return

        val target = foreground
        if (current != null && current.pkg == target &&
            current.reason == BlockReason.BEDTIME && isLockUiVisible()
        ) {
            return
        }
        GuardRuntime.lock(
            LockState(
                pkg = target,
                label = if (target == GLOBAL_PASS) "整机" else UsageTracker.labelOf(context, target),
                reason = BlockReason.BEDTIME,
                remainingMinutes = 0,
                // 宵禁不给答题入口：这是家长的休息时间决定，不是额度问题
                canQuiz = false,
            )
        )
        showLockUi(context)
        Log.i(TAG, "宵禁生效 target=$target bedtime=${policy.bedtimeStart}-${policy.bedtimeEnd}")
    }

    fun reassertLock(context: Context) {
        if (GuardRuntime.lockState.value == null) return
        if (isLockUiVisible()) return
        // 息屏时不折腾：系统会拒绝后台启动 Activity，反复尝试只浪费电
        val power = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (power != null && !power.isInteractive) return
        showLockUi(context)
    }

    /** 拦截界面是不是真的在屏幕上：系统悬浮层，或者 Activity 版拦截页。 */
    fun isLockUiVisible(): Boolean = LockOverlay.isShowing || GuardRuntime.lockVisible.value

    /**
     * 拉起拦截界面。优先用系统悬浮窗：被拦应用自己的启动流程（隐私协议页、引导页）
     * 会连续弹 Activity，把 Activity 版拦截页顶掉，孩子在那几百毫秒里照样能操作。
     * 悬浮窗在所有应用之上，盖得住、也点不到后面。
     */
    private fun showLockUi(context: Context) {
        val state = GuardRuntime.lockState.value ?: return
        // 先试 Activity：它能打断 MIUI 的启动动画（悬浮窗盖不住动画层）。
        // 起不来（被系统拒绝后台启动）时，350ms 后回退到悬浮窗。
        val throttled = System.currentTimeMillis() - lastLockLaunchAt < 800L
        if (!throttled) {
            lastLockLaunchAt = System.currentTimeMillis()
            val started = runCatching {
                val intent = Intent(context, com.family.guard.child.ui.gate.LockGateActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                }
                context.startActivity(intent)
            }.isSuccess
            if (started) {
                ChildScope.scope.launch {
                    kotlinx.coroutines.delay(350)
                    if (!GuardRuntime.lockVisible.value) {
                        // Activity 没起来：退回悬浮窗
                        LockOverlay.show(context, state)
                    }
                }
                return
            }
        }
        if (LockOverlay.show(context, state)) return
        launchLockActivity(context)
    }

    private fun launchLockActivity(context: Context) {
        // 节流：拦截页被秒划掉时会连续触发，别一秒拉起好几次
        val now = System.currentTimeMillis()
        if (now - lastLockLaunchAt < 800L) return
        lastLockLaunchAt = now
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
        val home = UsageTracker.homePackage(context)
        if (!home.isNullOrBlank() && pkg == home) return true
        // 兜底：解析默认桌面可能返回 null（没有设置默认桌面、或 ROM 的 HOME
        // 用的是动态别名），那时桌面会被当成普通应用锁住——孩子连图标都点不到。
        if (pkg in KNOWN_LAUNCHERS) return true
        // 输入法一弹出就会成为「前台应用」。不排除的话，家长刚点密码框，
        // 拦截层立刻用「输入法」这个名字盖回去，输入框失焦 —— 表现就是一直闪、打不完密码。
        if (isInputMethod(context, pkg)) return true
        if (pkg in ALWAYS_ESSENTIAL) return true
        // 引导没走完（家长正要去授权）时，设置 / 安装器 / 权限控制器必须放行，
        // 否则家长一打开系统设置就被自己的拦截页顶回来，根本没法激活。
        if (!GuardRuntime.onboarded.value && PolicyEvaluator.isGuardedSystem(pkg)) return true
        // 默认把「系统设置 / 安装器」也纳入管控，防止孩子关闭无障碍或装新应用；
        // 家长可用管控密码临时放行。关闭 guardSystem 后它们恢复为系统应用。
        if (!guardSystem) {
            if (PolicyEvaluator.isGuardedSystem(pkg)) return true
        }
        return false
    }

    /** 输入法 / 输入法插件：它们浮在被拦应用之上，是「输入工具」不是「在玩的应用」。 */
    private fun isInputMethod(context: Context, pkg: String): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE)
            as? android.view.inputmethod.InputMethodManager ?: return false
        return runCatching { imm.enabledInputMethodList.any { it.packageName == pkg } }
            .getOrDefault(false)
    }

    /** 常见桌面：default launcher 解析不出来时靠这张表兜住，绝不能把桌面锁住。 */
    private val KNOWN_LAUNCHERS = setOf(
        "com.miui.home",
        "com.android.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.huawei.android.launcher",
        "com.oppo.launcher",
        "com.bbk.launcher2",
        "com.sec.android.app.launcher",
        "com.teslacoilsw.launcher",
        "com.microsoft.launcher",
    )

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
