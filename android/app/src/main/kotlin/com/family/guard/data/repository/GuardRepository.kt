package com.family.guard.data.repository

import com.family.guard.data.local.GuardDatabase
import com.family.guard.data.local.PolicyStore
import com.family.guard.data.local.UsageEntity
import com.family.guard.data.remote.AppsRequest
import com.family.guard.data.remote.CommandDto
import com.family.guard.data.remote.CommandRequest
import com.family.guard.data.remote.DeviceDto
import com.family.guard.data.remote.EventsResponse
import com.family.guard.data.remote.EventRequest
import com.family.guard.data.remote.GuardApi
import com.family.guard.data.remote.InstalledAppDto
import com.family.guard.data.remote.LoginRequest
import com.family.guard.data.remote.PairRequest
import com.family.guard.data.remote.PinRequest
import com.family.guard.data.remote.PinResponse
import com.family.guard.data.remote.ProfileRequest
import com.family.guard.data.remote.UsageItemDto
import com.family.guard.data.remote.UsageReportDto
import com.family.guard.domain.model.ChildProfile
import com.family.guard.domain.model.Policy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * 唯一的数据入口。所有网络失败都以 Result.failure 返回，由 UI 决定文案，避免异常穿透。
 * 读策略优先走本地缓存，保证断网时管控不中断。
 */
class GuardRepository(
    private val api: GuardApi,
    private val db: GuardDatabase,
    private val store: PolicyStore,
) {

    val policy: Flow<Policy> = store.policyFlow
    val rules = db.ruleDao().observeAll()
    val paired: Flow<Boolean> = store.pairedFlow
    val lastSync: Flow<Long> = store.lastSyncFlow
    val serverUrl: Flow<String> = store.serverUrlFlow
    val parentName: Flow<String> = store.parentNameFlow
    val deviceName: Flow<String> = store.deviceNameFlow

    fun usage(date: String = LocalDate.now().toString()): Flow<List<UsageEntity>> =
        db.usageDao().observeByDate(date).map { it }

    /**
     * 判定路径上每跳都会调它。原来每次都读 DataStore（带全局锁），
     * 实测有一次事件到了却拖了 3 秒才判定 —— 就是被 DataStore 的读写锁挡住。
     * 这里缓存 3 秒：家长改完策略最多 3 秒生效，换来的是判定不再等磁盘。
     */
    @Volatile
    private var policyCache: Policy? = null

    @Volatile
    private var policyCacheAt = 0L

    suspend fun cachedPolicy(): Policy {
        val now = System.currentTimeMillis()
        policyCache?.let { if (now - policyCacheAt < 3_000L) return it }
        val fresh = store.policy()
        policyCache = fresh
        policyCacheAt = now
        return fresh
    }

    /** 策略刚被本地或远端改过时清掉缓存，保证下一次判定用新值。 */
    fun invalidatePolicyCache() {
        policyCacheAt = 0L
    }

    suspend fun login(server: String, username: String, password: String): Result<String> =
        runCatching {
            val base = normalizeBase(server)
            val res = api.login("$base/api/login", LoginRequest(username.trim(), password))
            store.saveParent(base, res.token, res.name)
            res.name
        }

    suspend fun pair(
        server: String,
        code: String,
        deviceName: String,
        model: String,
        sdk: Int,
        battery: Int,
        profile: ChildProfile = ChildProfile(),
        installedAt: Long = 0L,
    ): Result<String> = runCatching {
        val base = normalizeBase(server)
        val installId = store.installId()
        val res = api.pair(
            "$base/api/child/pair",
            PairRequest(
                code = code.trim(),
                name = deviceName,
                model = model,
                sdk = sdk,
                battery = battery,
                childName = profile.name,
                age = profile.age,
                grade = profile.grade,
                installedAt = installedAt,
                installId = installId,
            ),
        )
        store.savePair(base, res.deviceId, res.deviceToken, res.deviceName)
        if (profile.name.isNotBlank() || profile.grade > 0) {
            store.saveProfile(profile.copy(onboarded = true))
        }
        res.deviceName
    }

    /** 设置向导第二步：把昵称/年龄/年级同步给服务端，用于按年级下发题目。 */
    suspend fun uploadProfile(profile: ChildProfile, installedAt: Long = 0L): Result<Unit> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.deviceToken() ?: error("device not paired")
        api.uploadProfile(
            "$base/api/child/profile",
            "Bearer $token",
            ProfileRequest(profile.name, profile.age, profile.grade, installedAt),
        )
        store.saveProfile(profile.copy(onboarded = true))
        Unit
    }

    /** 检查客户端是否有新版本；serverUrl 未配置时返回 null。 */
    suspend fun latestVersion(channel: String): com.family.guard.data.remote.AppVersionResponse? = runCatching {
        val base = normalizeBase(store.serverUrl())
        if (base.isBlank()) return@runCatching null
        api.latestVersion("$base/api/app/latest", channel)
    }.getOrNull()

    suspend fun uploadApps(apps: List<InstalledAppDto>): Result<Int> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.deviceToken() ?: error("device not paired")
        api.uploadApps("$base/api/child/apps", "Bearer $token", AppsRequest(apps))
        apps.size
    }

    suspend fun apps(deviceId: String): Result<List<InstalledAppDto>> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        api.deviceApps("$base/api/devices/$deviceId/apps", "Bearer $token").apps
    }

    suspend fun refreshPolicy(): Result<List<CommandDto>> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.deviceToken() ?: error("device not paired")
        val res = api.childPolicy("$base/api/child/policy", "Bearer $token")
        store.savePolicy(res.policy)
        db.ruleDao().replaceAll(
            res.policy.rules.map {
                com.family.guard.data.local.AppRuleEntity(
                    packageName = it.pkg,
                    label = it.label,
                    dailyLimitMinutes = it.dailyLimitMinutes,
                    locked = it.locked,
                )
            }
        )
        store.markSynced()
        res.commands
    }

    suspend fun uploadUsage(items: List<UsageItemDto>, battery: Int, totalMinutes: Int = 0): Result<Unit> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.deviceToken() ?: error("device not paired")
        val date = LocalDate.now().toString()
        api.reportUsage(
            "$base/api/child/usage",
            "Bearer $token",
            UsageReportDto(date, battery, items, totalMinutes),
        )
        store.markSynced()
        Unit
    }

    suspend fun sendEvent(type: String, pkg: String, message: String): Result<Unit> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.deviceToken() ?: error("device not paired")
        api.reportEvent("$base/api/child/events", "Bearer $token", EventRequest(type, pkg, message))
        Unit
    }

    suspend fun acknowledge(commandId: Long): Result<Unit> = runCatching {
        if (commandId <= 0L) return@runCatching Unit
        val base = normalizeBase(store.serverUrl())
        val token = store.deviceToken() ?: error("device not paired")
        api.ackCommand("$base/api/child/commands/$commandId/ack", "Bearer $token")
        Unit
    }

    suspend fun devices(): Result<List<DeviceDto>> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        api.devices("$base/api/devices", "Bearer $token").devices
    }

    suspend fun deviceDetail(id: String): Result<Pair<DeviceDto, Policy>> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        val res = api.deviceDetail("$base/api/devices/$id", "Bearer $token")
        res.device to res.policy
    }

    suspend fun updatePolicy(id: String, policy: Policy): Result<Policy> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        api.savePolicy("$base/api/devices/$id/policy", "Bearer $token", policy).policy
    }

    /** 家长端的设备事件日志，按页拉取（服务端已建 events(device_id,id) 索引）。 */
    suspend fun events(deviceId: String, page: Int, size: Int = 20): Result<EventsResponse> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        api.deviceEvents("$base/api/devices/$deviceId/events?page=$page&size=$size", "Bearer $token")
    }

    /** 设置或清除管控密码（pin 传空串表示清除）。哈希在服务端算，客户端不碰算法。 */
    suspend fun setPin(deviceId: String, pin: String): Result<PinResponse> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        api.setDevicePin("$base/api/devices/$deviceId/pin", "Bearer $token", PinRequest(pin))
    }

    suspend fun sendCommand(id: String, type: String): Result<Unit> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        api.command("$base/api/devices/$id/command", "Bearer $token", CommandRequest(type))
        Unit
    }

    suspend fun usageOf(deviceId: String): Result<Pair<String, List<UsageItemDto>>> = runCatching {
        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        val res = api.usage("$base/api/devices/$deviceId/usage", "Bearer $token")
        res.date to res.items
    }

    suspend fun pairCode(): Result<String> = runCatching {        val base = normalizeBase(store.serverUrl())
        val token = store.parentToken() ?: error("not logged in")
        api.pairCode("$base/api/paircode", "Bearer $token").code
    }

    suspend fun saveLocalUsage(items: List<UsageItemDto>) {
        val date = LocalDate.now().toString()
        // 整天替换而不是逐行合并：否则已不再计入的应用（本应用自身、夜里时段）会留着旧分钟数，
        // 首页「有效使用」把它们也加进去，数字只增不减
        db.usageDao().deleteByDate(date)
        db.usageDao().upsertAll(
            items.map { UsageEntity(date, it.pkg, it.label, it.minutes) }
        )
        db.usageDao().prune(LocalDate.now().minusDays(14).toString())
    }

    suspend fun grantPass(pkg: String, minutes: Int) = store.grantPass(pkg, minutes)

    suspend fun passUntil(pkg: String): Long = store.passUntil(pkg)

    suspend fun currentServer(): String = store.serverUrl()

    suspend fun deviceToken(): String? = store.deviceToken()

    suspend fun markOnline(online: Boolean) = store.setOnline(online)

    companion object {
        fun normalizeBase(raw: String): String {
            var value = raw.trim()
            if (value.isEmpty()) return PolicyStore.DEFAULT_SERVER
            if (!value.startsWith("http://") && !value.startsWith("https://")) {
                value = "http://$value"
            }
            return value.trimEnd('/')
        }
    }
}
