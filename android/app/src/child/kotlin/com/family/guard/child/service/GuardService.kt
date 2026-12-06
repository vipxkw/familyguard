package com.family.guard.child.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.family.guard.MainActivity
import com.family.guard.R
import com.family.guard.child.engine.EnforcementState
import com.family.guard.child.engine.GuardEnforcer
import com.family.guard.child.engine.GuardRuntime
import com.family.guard.child.engine.PermissionChecker
import com.family.guard.child.engine.RootShell
import com.family.guard.child.engine.UsageTracker
import com.family.guard.child.overlay.LockOverlay
import com.family.guard.data.remote.CommandDto
import com.family.guard.data.remote.UsageItemDto
import com.family.guard.di.ServiceLocator
import com.family.guard.domain.model.GuardMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 常驻守护服务：每 5 秒评估一次前台应用，定时上报用量、拉取指令。
 * 断网时上报失败不影响本地判定。
 */
class GuardService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastUploadAt = 0L
    private var lastCommandPollAt = 0L
    private var lastSocketCheckAt = 0L
    private var lastAppsReportAt = 0L
    private var lastTamperCheckAt = 0L
    private var lastActivationCheckAt = 0L
    private var lastTamperKey: String? = null
    /** 上一次通知对应的状态（0=正常管控 1=已授权待完成引导 2=未激活），用于判断要不要重绘通知。 */
    private var lastNotifyState = -1
    /** 系统级冻结的同步间隔：策略一变就能在 30 秒内反映到系统上。 */
    private var lastReconcileAt = 0L
    /** 上一次做完整策略判定的时间；同一应用停留期间不必每轮都评估。 */
    private var lastEvalAt = 0L
    /** 上一次宵禁检查的时间：整机规则按 2 秒核一次就够。 */
    private var lastCurfewCheckAt = 0L
    /** 开机后的「图标可见窗口」是否已经收回（只做一次）。 */
    private var bootIconRehidden = false
    /** 「回到桌面」的起始时刻，用于超时兜底。 */
    private var awaitingHomeSince = 0L
    /** 图标可见窗口的起点：服务启动时刻，而不是系统开机时刻。 */
    private var iconWindowStart = 0L
    /** 无障碍是否就绪（每 10 秒在 refreshGates 里刷新），决定轮询频率。 */
    @Volatile
    private var accessibilityReady = false

    override fun onCreate() {
        super.onCreate()
        // 已经解除管控：不再进入管控循环，也别赖在前台通知里
        if (EnforcementState.released(this)) {
            GuardRuntime.setReleased(true)
            createChannel()
            startForegroundCompat()
            stopSelf()
            return
        }
        GuardEnforcer.init(this)
        createChannel()
        startForegroundCompat()
        GuardRuntime.setServiceRunning(true)
        // 开机先把图标露出来 10 分钟：家长如果在「应用信息 → 结束运行」把应用停掉过，
        // 隐藏的图标 + 失效的暗码会让人彻底进不来；重启后这段窗口保证一定能进去。
        iconWindowStart = android.os.SystemClock.elapsedRealtime()
        // 预热当日用量：queryEvents 冷查询可能几秒，别让它出现在第一次拦截的关键路径上
        scope.launch { runCatching { UsageTracker.warmUp(this@GuardService) } }
        scope.launch {
            if (runCatching { ServiceLocator.policyStore.hideIcon() }.getOrDefault(false)) {
                runCatching { GuardEnforcer.applyLauncherIcon(this@GuardService, false) }
            }
        }
        scope.launch { loop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (EnforcementState.released(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        GuardRuntime.setServiceRunning(false)
        CommandSocket.close()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * 从最近任务划掉时调用。MIUI 紧接着会杀掉整个进程（前台服务、START_STICKY 都不一定救得回来），
     * 所以除了立刻再启动一次，还挂一个 1.5 秒后的闹钟：闹钟由系统持有，进程被杀也会把接收器叫起来。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (EnforcementState.released(this)) return
        scheduleRestart(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun loop() {
        while (scope.isActive) {
            runCatching { tick() }
            val interval = loopInterval()
            val sleptAt = android.os.SystemClock.uptimeMillis()
            delay(interval)
            // 进程若被系统冻结（cgroup freezer），唤醒时这段休眠会明显「超时」。
            // 这是最直接的证据：冻结期间无障碍事件堆在队列里，解冻后才被处理。
            val late = android.os.SystemClock.uptimeMillis() - sleptAt - interval
            if (late > 1_500L) {
                Log.w(TAG, "进程被系统暂停(冻结)约 ${late}ms：期间无法处理无障碍事件，拦截会延迟")
            }
        }
    }

    /**
     * 轮询间隔要分情况：
     * - 无障碍服务开着：事件会主动送过来，1.5 秒兜一次就够，最省电；
     * - 没开无障碍、亮屏且在管控：400ms。这是「启动即拦」的下限——一次 queryEvents 只是
     *   几毫秒的 binder 调用，2~3 次/秒几乎不影响电量，而 5 秒的间隔够孩子先玩一会儿；
     * - 息屏 / 未激活 / 已有拦截页在显示：1~5 秒，省电优先。
     */
    private fun loopInterval(): Long {
        if (!GuardRuntime.canEnforce) return 5_000L
        if (!isScreenOn()) return 5_000L
        // 无障碍事件有时会被系统合并/延迟（实测点击到判定能到 3 秒），
        // 轮询不再按 1.5 秒兜，统一 400ms：一次 queryEvents 是几毫秒的 binder 调用。
        if (accessibilityReady) return 400L
        if (GuardRuntime.lockState.value != null) return 800L
        return 400L
    }

    private fun isScreenOn(): Boolean {
        val power = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return true
        return power.isInteractive
    }

    private suspend fun tick() {
        val now = System.currentTimeMillis()

        // 兜底：任何路径下发现已解除管控，立刻停手
        if (EnforcementState.released(this)) {
            GuardRuntime.setReleased(true)
            stopSelf()
            return
        }

        // 权限和引导状态可能随时变化：未就绪时每轮复核，就绪后每 10 秒复核一次
        if (now - lastActivationCheckAt > 10_000L || !GuardRuntime.canEnforce) {
            lastActivationCheckAt = now
            refreshGates()
            refreshNotificationIfNeeded()
        }
        val canEnforce = GuardRuntime.canEnforce

        // 防冻结锚点掉线（或家长刚授予悬浮窗权限）时自动补挂，否则 MIUI 每次启动
        // 普通应用都会把本进程冻结 3 秒，拦截必然慢 3 秒。已挂上时这一步只是一次判空。
        if (!com.family.guard.child.overlay.OverlayAnchor.isAttached) {
            com.family.guard.child.overlay.OverlayAnchor.ensure(this)
        }

        // 宵禁是整机时间规则，跟「现在开着哪个应用」无关：
        // 之前只在识别到前台应用时才判，拿不到前台（没给使用情况权限、无障碍被杀）
        // 就整轮跳过，于是夜里照样能玩。这里独立按时间核一次。
        if (canEnforce && now - lastCurfewCheckAt >= 2_000L) {
            lastCurfewCheckAt = now
            runCatching { GuardEnforcer.enforceCurfew() }
        }

        // 每轮都必须重新问系统「现在前台是谁」。
        // 这里以前写成 `foregroundPackage.value ?: UsageTracker.currentForeground(...)`：
        // 一旦这个 StateFlow 有值，`?:` 右边就永远不会执行。没有无障碍服务时（设备所有者 / Root 模式）
        // 没有任何东西会去更新它，于是守护循环永远盯着第一次看到的那一个包——
        // 那个包每 5 秒被拦一次（表现为「不管在哪都要输密码」），
        // 而孩子真正在玩的游戏从没被判定过（表现为「超时了还能继续玩」）。
        // 查询结果为空时退回上一次的已知前台，避免「刚好看不到事件」就整轮跳过判定。
        // 先主动问系统「当前活动窗口是谁」：服务刚连上那几秒系统不投递窗口事件
        // （实测 3 秒），UsageStats 又本身滞后，只有这条路是即时的。
        val direct = (GuardRuntime.accessibilityService as? com.family.guard.child.service.GuardAccessibilityService)
            ?.activePackage()
        val detected = direct ?: UsageTracker.currentForeground(this) ?: GuardRuntime.foregroundPackage.value
        if (detected == packageName) {
            // 切回我们自己的界面（家长在输密码）：清掉上一次的前台记录，
            // 否则宵禁会拿着那个过期的包名把输入界面盖住 —— 屏幕一直闪烁
            if (GuardRuntime.foregroundPackage.value != null) GuardRuntime.setForeground(null)
        } else if (detected != null) {
            val switched = GuardRuntime.foregroundPackage.value != detected
            GuardRuntime.setForeground(detected)
            // 切到新应用时立刻判定（这是「启动即拦」的关键路径）；
            // 同一个应用停留期间每秒复核一次就够，不必每 400ms 全量评估一遍。
            if (canEnforce && (switched || now - lastEvalAt >= 1_000L)) {
                lastEvalAt = now
                GuardEnforcer.handleForeground(detected)
            }
        }
        // 锁还在、但拦截页已经不在屏幕上了（被划掉 / 被切走 / 被系统回收）→ 重新拉起来
        if (canEnforce) runCatching { GuardEnforcer.reassertLock(this) }
        // 反过来：锁已经解除（点了「回到桌面」、家长在控制台解锁）→ 悬浮层必须撤掉，
        // 否则屏幕上还挂着一个已经无效的拦截页
        if (LockOverlay.isShowing && GuardRuntime.lockState.value == null) {
            runCatching { LockOverlay.hide() }
        }

        if (now - lastReconcileAt > 30_000L) {
            lastReconcileAt = now
            runCatching { GuardEnforcer.reconcileSuspensions() }
        }

        if (now - lastUploadAt > 5 * 60_000L) {
            lastUploadAt = now
            uploadUsage()
        }
        if (now - lastCommandPollAt > 60_000L) {
            lastCommandPollAt = now
            syncCommands()
        }
        if (now - lastSocketCheckAt > 30_000L) {
            lastSocketCheckAt = now
            ensureSocket()
        }
        if (now - lastAppsReportAt > 30 * 60_000L) {
            lastAppsReportAt = now
            reportInstalledApps()
        }
        if (now - lastTamperCheckAt > 60_000L) {
            lastTamperCheckAt = now
            checkTamper()
        }
    }

    /**
     * 同步「引导是否完成 / 家长选的模式 / 是否已激活」三个门禁条件。
     * 未完成引导时一定不拦截，否则家长去系统设置授权时会被自己的拦截页挡住。
     */
    private suspend fun refreshGates() {
        GuardRuntime.setReleased(EnforcementState.released(this))
        accessibilityReady = runCatching { PermissionChecker.isAccessibilityEnabled(this) }.getOrDefault(false)
        runCatching {
            GuardRuntime.setOnboarded(ServiceLocator.policyStore.profile().onboarded)
        }
        runCatching {
            val raw = ServiceLocator.policyStore.guardMode()
            GuardRuntime.setSelectedMode(runCatching { GuardMode.valueOf(raw) }.getOrNull())
        }
        runCatching {
            // 授权状态从偏好里恢复，避免每次启动都去弹 su 授权框
            if (ServiceLocator.policyStore.rootGranted()) RootShell.setCached(true)
            // 设备所有者同理：应用可能在「还不是 DO」的时候启动，引擎会停在无障碍实现，
            // 之后就算 DO 生效也不会自动切回来，导致能判到锁定却冻结不了应用。
            val ownerReady = PermissionChecker.isDeviceOwner(this)
            val engineMode = GuardEnforcer.currentEngine()?.mode
            if (ownerReady && engineMode != GuardMode.DEVICE_OWNER) {
                GuardEnforcer.refreshEngine()
            }
            if (GuardRuntime.selectedMode.value == GuardMode.ROOT &&
                RootShell.cachedAvailable() &&
                engineMode != GuardMode.ROOT
            ) {
                GuardEnforcer.refreshEngine()
            }
        }
        GuardEnforcer.refreshActivation(this)

        // 非设备所有者时试一次阻止卸载：多数系统会拒绝，个别 ROM 允许
        runCatching { GuardEnforcer.ensureUninstallBlock(this) }

        // 这两行是排障用的：家长反馈「没管控住」时，先看这里——
        // 是没激活、引导没完成、被解除过，还是策略里根本没开宵禁/系统保护。
        Log.i(
            TAG,
            "gates canEnforce=${GuardRuntime.canEnforce} activated=${GuardRuntime.activated.value} " +
                "onboarded=${GuardRuntime.onboarded.value} released=${GuardRuntime.released.value} " +
                "a11y=$accessibilityReady a11yRaw=${runCatching {
                    android.provider.Settings.Secure.getString(
                        contentResolver,
                        android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    )
                }.getOrNull()} autoStart=${PermissionChecker.isAutoStartAllowed(this)} usage=${PermissionChecker.hasUsageAccess(this)} " +
                "mode=${GuardRuntime.selectedMode.value}",
        )
        runCatching {
            val p = ServiceLocator.repository.cachedPolicy()
            Log.i(
                TAG,
                "policy daily=${p.dailyLimitMinutes} bedtime='${p.bedtimeStart}'-'${p.bedtimeEnd}' " +
                    "guardSystem=${p.guardSystem} quiz=${p.quizEnabled} " +
                    "rules=${p.rules.size} locked=${p.rules.count { it.locked }} " +
                    "blocked=${p.blockedPackages.size} schedules=${p.schedules.size}",
            )
        }
    }

    /**
     * 权限被关闭是家长最需要知道的事（OpenParental 的 tamper evidence 思路）。
     * 只在状态发生变化时上报一次，避免刷屏。
     */
    private suspend fun checkTamper() {
        if (ServiceLocator.repository.deviceToken() == null) return
        val missing = mutableListOf<String>()
        if (!PermissionChecker.hasUsageAccess(this)) missing.add("使用情况权限")
        if (!PermissionChecker.isAccessibilityEnabled(this)) missing.add("无障碍服务")
        val key = missing.joinToString(",")
        if (key == lastTamperKey) return
        lastTamperKey = key
        if (missing.isNotEmpty()) {
            ServiceLocator.repository.sendEvent(
                "tamper",
                "",
                "检测到被关闭：" + missing.joinToString("、"),
            )
        }
    }

    /** 上报已安装应用清单，供家长端按包名配置规则。 */
    private suspend fun reportInstalledApps() {
        val apps = com.family.guard.child.engine.InstalledApps.read(this)
        if (apps.isEmpty()) return
        ServiceLocator.repository.uploadApps(apps)
    }

    private suspend fun ensureSocket() {
        val token = ServiceLocator.repository.deviceToken() ?: return
        CommandSocket.ensure(ServiceLocator.repository.currentServer(), token) {
            scope.launch { syncCommands() }
        }
    }

    private suspend fun uploadUsage() {
        // 上报的用量也要扣掉宵禁时段，否则家长端看到的「今日用量」会比实际可用时长多
        val policy = ServiceLocator.repository.cachedPolicy()
        val items = UsageTracker.topApps(this, 20, policy).map { UsageItemDto(it.pkg, it.label, it.minutes) }
        ServiceLocator.repository.saveLocalUsage(items)
        val battery = batteryLevel()
        // totalMinutes 是「当天总使用时间」，与计入额度的 items 分开，控制台两套都显示
        val totalMinutes = UsageTracker.snapshot(this, policy).totalAllMinutes
        ServiceLocator.repository.uploadUsage(items, battery, totalMinutes)
            .onSuccess { ServiceLocator.repository.markOnline(true) }
            .onFailure { ServiceLocator.repository.markOnline(false) }
    }

    private suspend fun syncCommands() {
        ServiceLocator.repository.refreshPolicy().onSuccess { commands ->
            ServiceLocator.repository.markOnline(true)
            commands.forEach { command -> applyCommand(command) }
        }.onFailure {
            ServiceLocator.repository.markOnline(false)
        }
    }

    private suspend fun applyCommand(command: CommandDto) {
        when (command.type) {
            "lock" -> GuardEnforcer.lockDeviceByParent()
            "unlock" -> GuardEnforcer.releaseAll()
            "sync" -> Unit
        }
        ServiceLocator.repository.acknowledge(command.id)
    }

    private fun batteryLevel(): Int {
        return try {
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra("level", 0) ?: 0
            val scale = intent?.getIntExtra("scale", 100) ?: 100
            if (scale <= 0) 0 else level * 100 / scale
        } catch (t: Throwable) {
            0
        }
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.child_service_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.description = getString(R.string.child_service_channel_desc)
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * 通知要区分三态，不能只看 canEnforce：
     * 权限都给了但引导没走完时，孩子端已经能管控，只是被闸门挡住，这时说「尚未激活」是错的。
     */
    private fun notifyState(): Int = when {
        // 无障碍被系统/孩子关掉是最常见的一种「突然不管控」：
        // 无 root 时应用自己开不回来，必须让家长一眼看到并点进来重开，
        // 否则通知还写着「未激活」，家长根本不知道要做什么。
        !GuardRuntime.canEnforce &&
            !GuardRuntime.activated.value &&
            !PermissionChecker.isAccessibilityEnabled(this) -> 4
        !GuardRuntime.canEnforce && !GuardRuntime.activated.value -> 2
        !GuardRuntime.canEnforce -> 1
        // 能管控但拿不到前台应用：只能靠冻结兜底，时间限额会失效，必须让家长知道
        !PermissionChecker.hasUsageAccess(this) -> 3
        else -> 0
    }

    private fun refreshNotificationIfNeeded() {
        val state = notifyState()
        if (state == lastNotifyState) return
        startForegroundCompat()
    }

    private fun startForegroundCompat() {
        lastNotifyState = notifyState()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val textRes = when (notifyState()) {
            0 -> R.string.child_service_text
            1 -> R.string.child_service_text_ready
            3 -> R.string.child_service_text_no_usage
            4 -> R.string.child_service_text_lost
            else -> R.string.child_service_text_inactive
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_guard)
            .setContentTitle(getString(R.string.child_service_title))
            .setContentText(getString(textRes))
            .setOngoing(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "guard_service"
        private const val TAG = "GuardService"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            // 家长点过「解除管控」就不再拉起常驻服务，否则刚退出又被拉回来
            if (EnforcementState.released(context)) return
            val intent = Intent(context, GuardService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** 解除管控时停掉常驻服务与 WebSocket，避免刚退出又被拉起来。 */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, GuardService::class.java)) }
        }

        const val ACTION_RESTART = "com.family.guard.child.RESTART"
        private const val RESTART_REQUEST_CODE = 1003

        /**
         * 自复活：先立刻再启动一次服务，再挂一个短闹钟兜底。
         * 闹钟走 BootReceiver（已声明接收器），进程被杀后闹钟仍会把应用拉起来。
         * 注意：小米没开自启动时系统会直接拒绝拉起进程，这一步也会失败 —— 所以权限页必须引导开自启动。
         */
        fun scheduleRestart(context: Context) {
            runCatching {
                start(context)
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val pending = PendingIntent.getBroadcast(
                    context,
                    RESTART_REQUEST_CODE,
                    Intent(context, BootReceiver::class.java).setAction(ACTION_RESTART),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val at = android.os.SystemClock.elapsedRealtime() + 1_500L
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending)
                }
            }
        }
    }
}
