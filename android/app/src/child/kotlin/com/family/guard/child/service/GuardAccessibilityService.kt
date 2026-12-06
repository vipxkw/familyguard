package com.family.guard.child.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.family.guard.MainActivity
import com.family.guard.child.engine.EnforcementState
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.child.engine.PinLockout
import com.family.guard.child.engine.UsageTracker
import com.family.guard.child.overlay.LockOverlay
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 无障碍服务负责识别前台应用并立即跳转拦截页。
 * 无 Root / 无 DeviceOwner 时，这是唯一可靠的前台应用来源。
 */
class GuardAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onServiceConnected() {
        super.onServiceConnected()
        GuardRuntime.accessibilityService = this
        // 解锁控标记要在 init 之前同步读到：解除管控后这个服务可能还挂在系统里，
        // 但它必须什么都不做，否则「设置打不开、应用卸不掉」的死锁会一直存在。
        GuardRuntime.setReleased(EnforcementState.released(this))
        if (GuardRuntime.released.value) return
        GuardEnforcer.init(this)
        // 无障碍服务一开启就立即复核激活状态，不用等下一轮轮询
        GuardEnforcer.refreshActivation(this)
        // onboarded 也是 canEnforce 的一部分。它平时由 10 秒一次的 refreshGates 恢复，
        // 但「装完包/重启后第一次点应用」正好落在这 10 秒里：事件到达时 canEnforce 还是 false，
        // 被直接丢掉，只能等下一轮 —— 实测就是 3 秒才拦。这里同步补一次。
        runCatching {
            kotlinx.coroutines.runBlocking {
                GuardRuntime.setOnboarded(ServiceLocator.policyStore.profile().onboarded)
            }
        }
        runCatching { GuardService.start(this) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // 诊断：确认系统到底有没有把「窗口切换」事件送过来
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            android.util.Log.i(
                "GuardTrace",
                "窗口切换 pkg=${event.packageName} cls=${event.className} canEnforce=${GuardRuntime.canEnforce}",
            )
        }
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            -> onWindowChanged(event)
            // 隐藏图标后，家长从拨号盘输入 ##管控密码## 进来
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> onDialerText(event)
            else -> Unit
        }
    }

    private fun onWindowChanged(event: AccessibilityEvent) {
        // 这里**不能**再判 canEnforce：事件通常比 refreshGates 早到，
        // 之前在这里 return 掉，等于把最快的那条路废了，只能等 1.5 秒轮询。
        // 真正的管控开关在 GuardEnforcer.handleForeground 里还会再判一次。
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        // 节流必须**按包名**，不能只按时间：
        // 桌面隐退（com.miui.home）和目标应用窗口出现（com.miui.calculator）
        // 往往相隔只有十几毫秒，纯按 120ms 时间节流会把真正要拦的那条丢掉，
        // 于是只能等 3 秒后的正式 Activity —— 这就是之前「拦截慢」的根因。
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (pkg == lastWindowPkg && now - lastWindowEventAt < 120) return
            lastWindowEventAt = now
            lastWindowPkg = pkg
        }

        // 卸载确认弹窗：没有 DeviceOwner 时无法阻止卸载，但可以退出卸载页并上报
        val cls = event.className?.toString().orEmpty()
        if (isUninstallUi(pkg, cls)) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            reportUninstallAttempt(pkg)
            return
        }

        // 「回到桌面」的收尾：等桌面真的到前台再撤层，中间不露馅
        if (GuardRuntime.awaitingHome && pkg == UsageTracker.homePackage(this)) {
            GuardRuntime.awaitingHome = false
            GuardRuntime.clearLock()
            LockOverlay.hide()
        }

        GuardRuntime.setForeground(pkg)
        scope.launch {
            runCatching { GuardEnforcer.handleForeground(pkg) }
        }
    }

    /**
     * 拨号盘暗码入口：`##123456##`。
     *
     * 隐藏图标后这是家长唯一的入口，所以**不检查 canEnforce**——
     * 未激活、或家长刚解除管控忘了恢复图标时，也要能进来。
     * 密码对了才放行，并且直接标记本次会话已解锁，省得再输一次。
     */
    private fun onDialerText(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (!isDialer(pkg)) return
        val text = event.text?.joinToString("").orEmpty()
        // 只在含 # 时打日志：拨号盘每按一个键都会触发，全打会刷屏
        if (text.contains("#")) {
            android.util.Log.i("GuardSecret", "拨号输入 pkg=$pkg text=$text")
        }
        val pin = SECRET_CODE.find(text)?.groupValues?.getOrNull(1) ?: return
        android.util.Log.i("GuardSecret", "匹配到 ##密码## 入口，开始校验")

        val now = System.currentTimeMillis()
        if (now - lastSecretAt < 2_000L) return
        lastSecretAt = now

        scope.launch {
            val store = ServiceLocator.policyStore
            if (PinLockout.isLocked()) return@launch
            val policy = runCatching { ServiceLocator.repository.cachedPolicy() }.getOrNull() ?: return@launch
            if (!runCatching { policy.pinMatches(pin) }.getOrDefault(false)) {
                // 输错不提示：不给试探者任何反馈，也免得孩子在拨号盘上乱试时看到线索
                runCatching { PinLockout.onWrong(store) }
                return@launch
            }
            runCatching { PinLockout.reset(store) }
            GuardRuntime.setParentUnlocked(true)
            runCatching {
                val intent = Intent(this@GuardAccessibilityService, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                }
                startActivity(intent)
            }
        }
    }

    /**
     * 主动读当前活动窗口的包名。
     *
     * 系统在服务刚连接那几秒可能不投递 TYPE_WINDOW_STATE_CHANGED（实测 3 秒），
     * 这条不依赖事件，轮询时直接问系统「现在哪个应用窗口是活动的」。
     * 需要 accessibility_config 里 canRetrieveWindowContent + flagRetrieveInteractiveWindows。
     *
     * 注意：进程被系统冻结时（见 OverlayAnchor）主线程停摆，这条也一样问不了，
     * 所以「启动即拦」的快慢不取决于轮询，而取决于进程有没有被冻结。
     */
    fun activePackage(): String? = runCatching {
        windows
            ?.firstOrNull { it.isActive && it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.root?.packageName?.toString()
    }.getOrNull()

    private fun isDialer(pkg: String): Boolean =
        pkg.contains("dialer", ignoreCase = true) ||
            pkg == "com.android.contacts" ||
            pkg == "com.android.phone" ||
            pkg == "com.miui.dialer"

    private var lastSecretAt = 0L
    private var lastWindowEventAt = 0L
    private var lastWindowPkg: String? = null

    private companion object {
        /** ## 6 位数字 ##：4~8 位都收，兼容家长设置的密码长度。 */
        val SECRET_CODE = Regex("##(\\d{4,8})##")
    }

    private fun isUninstallUi(pkg: String, cls: String): Boolean {
        if (GuardRuntime.mode.value == com.family.guard.domain.model.GuardMode.DEVICE_OWNER) return false
        val installerView = pkg.contains("packageinstaller", ignoreCase = true) ||
            pkg.contains("uninstaller", ignoreCase = true) ||
            pkg == "com.android.settings"
        if (!installerView) return false
        return cls.contains("Uninstall", ignoreCase = true) || cls.contains("Delete", ignoreCase = true)
    }

    private var lastUninstallReport = 0L

    private fun reportUninstallAttempt(pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastUninstallReport < 30_000L) return
        lastUninstallReport = now
        scope.launch {
            runCatching {
                ServiceLocator.repository.sendEvent("uninstall_blocked", packageName, "拦截到卸载确认界面，已退出")
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        GuardRuntime.accessibilityService = null
        scope.cancel()
        // 被系统收回（如划掉后台）时安排自复活；家长已解除管控或自己关掉无障碍时不做
        if (!GuardRuntime.released.value && PermissionChecker.isAccessibilityEnabled(this)) {
            GuardService.scheduleRestart(this)
        }
        super.onDestroy()
    }
}
