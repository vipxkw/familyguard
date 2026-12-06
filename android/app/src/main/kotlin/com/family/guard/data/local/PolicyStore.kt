package com.family.guard.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.family.guard.domain.model.AppRule
import com.family.guard.domain.model.ChildProfile
import com.family.guard.domain.model.Policy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "guard_prefs")

/**
 * 本地策略与凭据存储。策略以 JSON 缓存，断网时被控端完全依赖这份缓存执行管控。
 */
class PolicyStore(context: Context) {

    private val appContext = context.applicationContext

    val serverUrlFlow: Flow<String> = appContext.dataStore.data.map { it[KEY_SERVER] ?: DEFAULT_SERVER }
    val policyFlow: Flow<Policy> = appContext.dataStore.data.map { decodePolicy(it[KEY_POLICY]) }
    val deviceTokenFlow: Flow<String?> = appContext.dataStore.data.map { it[KEY_DEVICE_TOKEN] }

    /** 家长令牌：界面据此判断是否已登录（401 清理后会自动退回登录页）。 */
    val parentTokenFlow: Flow<String?> = appContext.dataStore.data.map { it[KEY_PARENT_TOKEN] }
    val pairedFlow: Flow<Boolean> = appContext.dataStore.data.map { !it[KEY_DEVICE_TOKEN].isNullOrBlank() }
    val lastSyncFlow: Flow<Long> = appContext.dataStore.data.map { it[KEY_LAST_SYNC] ?: 0L }
    val parentNameFlow: Flow<String> = appContext.dataStore.data.map { it[KEY_PARENT_NAME] ?: "" }
    val deviceNameFlow: Flow<String> = appContext.dataStore.data.map { it[KEY_DEVICE_NAME] ?: "" }
    val profileFlow: Flow<ChildProfile> = appContext.dataStore.data.map { prefs ->
        ChildProfile(
            name = prefs[KEY_CHILD_NAME] ?: "",
            age = prefs[KEY_CHILD_AGE] ?: 0,
            grade = prefs[KEY_CHILD_GRADE] ?: 0,
            onboarded = prefs[KEY_ONBOARDED] ?: false,
        )
    }

    suspend fun profile(): ChildProfile = profileFlow.first()

    /** 家长在引导里选的管控模式（ACCESSIBILITY / DEVICE_OWNER / ROOT），空串表示未选。 */
    suspend fun guardMode(): String = appContext.dataStore.data.first()[KEY_CHILD_MODE].orEmpty()

    suspend fun saveGuardMode(mode: String) {
        appContext.dataStore.edit { it[KEY_CHILD_MODE] = mode }
    }

    /**
     * 是否隐藏桌面图标。
     *
     * 隐藏后入口改成「拨号盘输入 ##管控密码##」，由无障碍服务识别。
     * 这个值要和组件状态一起看：偏好是"家长的意愿"，组件状态是"实际有没有隐藏"。
     */
    suspend fun hideIcon(): Boolean = appContext.dataStore.data.first()[KEY_HIDE_ICON] ?: false

    suspend fun saveHideIcon(hidden: Boolean) {
        appContext.dataStore.edit { it[KEY_HIDE_ICON] = hidden }
    }

    /** 隐藏图标后使用的拨号入口暗码（4~8 位数字）。默认 8848，家长可改。 */
    suspend fun entryCode(): String =
        (appContext.dataStore.data.first()[KEY_ENTRY_CODE] ?: DEFAULT_ENTRY_CODE)

    suspend fun saveEntryCode(code: String) {
        appContext.dataStore.edit { it[KEY_ENTRY_CODE] = code }
    }

    /** 用户是否给过 root 授权：记住它，重启后不必再弹一次 su 授权框。 */
    suspend fun rootGranted(): Boolean = appContext.dataStore.data.first()[KEY_ROOT_GRANTED] ?: false

    suspend fun saveRootGranted(granted: Boolean) {
        appContext.dataStore.edit { it[KEY_ROOT_GRANTED] = granted }
    }

    /**
     * 只写引导完成标记。引导完成不该依赖网络：上传资料失败时也要记住已经走完流程，
     * 否则常驻服务下一次读偏好会把状态改回「未完成引导」，管控随之停摆。
     */
    /**
     * 设备安装标识：优先用系统 ANDROID_ID（同一台机重装后仍然相同），
     * 取不到时退化为随机 UUID。持久化在 DataStore，配对时随请求上报。
     */
    suspend fun installId(): String {
        val existing = appContext.dataStore.data.first()[KEY_INSTALL_ID]
        if (!existing.isNullOrBlank()) return existing
        val androidId = runCatching {
            android.provider.Settings.Secure.getString(
                appContext.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID,
            )
        }.getOrNull()
        val value = if (!androidId.isNullOrBlank()) {
            "a-" + androidId
        } else {
            "r-" + java.util.UUID.randomUUID().toString()
        }
        appContext.dataStore.edit { it[KEY_INSTALL_ID] = value }
        return value
    }

    suspend fun suspendedPackages(): Set<String> =
        appContext.dataStore.data.first()[KEY_SUSPENDED].orEmpty()

    suspend fun saveSuspended(pkgs: Set<String>) {
        appContext.dataStore.edit { it[KEY_SUSPENDED] = pkgs }
    }

    /**
     * 因为「前台拦截」而临时冻结的包（限时到点、被家长锁住的应用）。
     * 必须单独记一份：进程被杀 / 手机重启后，这些包还挂在系统里，
     * 只有记下来才能在下次启动时解冻，否则孩子手机上会出现「应用点不开」。
     */
    suspend fun lockSuspendedPackages(): Set<String> =
        appContext.dataStore.data.first()[KEY_LOCK_SUSPENDED].orEmpty()

    suspend fun saveLockSuspended(pkgs: Set<String>) {
        appContext.dataStore.edit { it[KEY_LOCK_SUSPENDED] = pkgs }
    }

    suspend fun setOnboarded(value: Boolean) {
        appContext.dataStore.edit { it[KEY_ONBOARDED] = value }
    }

    suspend fun saveProfile(profile: ChildProfile) {
        appContext.dataStore.edit {
            it[KEY_CHILD_NAME] = profile.name
            it[KEY_CHILD_AGE] = profile.age
            it[KEY_CHILD_GRADE] = profile.grade
            it[KEY_ONBOARDED] = profile.onboarded
        }
    }

    suspend fun serverUrl(): String = serverUrlFlow.first()

    suspend fun policy(): Policy = decodePolicy(appContext.dataStore.data.first()[KEY_POLICY])

    suspend fun deviceToken(): String? = deviceTokenFlow.first()

    suspend fun parentToken(): String? = appContext.dataStore.data.first()[KEY_PARENT_TOKEN]

    suspend fun parentName(): String = parentNameFlow.first()

    suspend fun deviceName(): String = deviceNameFlow.first()

    /** 退出登录：只清账号信息，不动设备配对与服务端地址。 */
    suspend fun clearParent() {
        appContext.dataStore.edit {
            it.remove(KEY_PARENT_TOKEN)
            it.remove(KEY_PARENT_NAME)
        }
    }

    suspend fun saveParent(serverUrl: String, token: String, name: String) {
        appContext.dataStore.edit {
            it[KEY_SERVER] = serverUrl
            it[KEY_PARENT_TOKEN] = token
            it[KEY_PARENT_NAME] = name
        }
    }

    suspend fun savePair(serverUrl: String, deviceId: String, token: String, name: String) {
        appContext.dataStore.edit {
            it[KEY_SERVER] = serverUrl
            it[KEY_DEVICE_ID] = deviceId
            it[KEY_DEVICE_TOKEN] = token
            it[KEY_DEVICE_NAME] = name
            it[KEY_LAST_SYNC] = System.currentTimeMillis()
        }
    }

    suspend fun savePolicy(policy: Policy) {
        appContext.dataStore.edit {
            it[KEY_POLICY] = json.encodeToString(Policy.serializer(), policy)
            it[KEY_LAST_SYNC] = System.currentTimeMillis()
        }
    }

    suspend fun markSynced() {
        appContext.dataStore.edit { it[KEY_LAST_SYNC] = System.currentTimeMillis() }
    }

    suspend fun passUntil(pkg: String): Long =
        appContext.dataStore.data.first()[stringPreferencesKey("pass_$pkg")]?.toLongOrNull() ?: 0L

    suspend fun grantPass(pkg: String, minutes: Int) {
        appContext.dataStore.edit {
            it[stringPreferencesKey("pass_$pkg")] = (System.currentTimeMillis() + minutes * 60_000L).toString()
        }
    }

    /** 拦截页密码输错状态：(连续输错次数, 已冻结轮次, 冻结截止时间)。 */
    suspend fun pinLock(): Triple<Int, Int, Long> {
        val prefs = appContext.dataStore.data.first()
        return Triple(prefs[KEY_PIN_FAILS] ?: 0, prefs[KEY_PIN_LOCKOUTS] ?: 0, prefs[KEY_PIN_LOCK_UNTIL] ?: 0L)
    }

    suspend fun savePinLock(fails: Int, lockouts: Int, until: Long) {
        appContext.dataStore.edit {
            it[KEY_PIN_FAILS] = fails
            it[KEY_PIN_LOCKOUTS] = lockouts
            it[KEY_PIN_LOCK_UNTIL] = until
        }
    }

    suspend fun setOnline(online: Boolean) {
        appContext.dataStore.edit { it[KEY_ONLINE] = online }
    }

    suspend fun isOnline(): Boolean = appContext.dataStore.data.first()[KEY_ONLINE] ?: false

    private fun decodePolicy(raw: String?): Policy {
        if (raw.isNullOrBlank()) return Policy()
        return runCatching { json.decodeFromString(Policy.serializer(), raw) }.getOrDefault(Policy())
    }

    companion object {
        const val DEFAULT_SERVER = "http://10.0.2.2:8080"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val KEY_SERVER = stringPreferencesKey("server_url")
        private val KEY_DEVICE_TOKEN = stringPreferencesKey("device_token")
        private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
        private val KEY_DEVICE_NAME = stringPreferencesKey("device_name")
        private val KEY_PARENT_TOKEN = stringPreferencesKey("parent_token")
        private val KEY_PARENT_NAME = stringPreferencesKey("parent_name")
        private val KEY_POLICY = stringPreferencesKey("policy_json")
        private val KEY_LAST_SYNC = longPreferencesKey("last_sync")
        private val KEY_ONLINE = booleanPreferencesKey("online")
        private val KEY_CHILD_NAME = stringPreferencesKey("child_name")
        private val KEY_CHILD_AGE = intPreferencesKey("child_age")
        private val KEY_CHILD_GRADE = intPreferencesKey("child_grade")
        private val KEY_ONBOARDED = booleanPreferencesKey("onboarded")
        private val KEY_INSTALL_ID = stringPreferencesKey("install_id")
        private val KEY_CHILD_MODE = stringPreferencesKey("child_mode")
        private val KEY_ROOT_GRANTED = booleanPreferencesKey("root_granted")
        private val KEY_HIDE_ICON = booleanPreferencesKey("hide_icon")
        private val KEY_ENTRY_CODE = stringPreferencesKey("entry_code")
        const val DEFAULT_ENTRY_CODE = "8848"

        /** 记录我们主动暂停过的包名，解锁时据此恢复，避免误伤其他应用。 */
        private val KEY_SUSPENDED = stringSetPreferencesKey("suspended_pkgs")

        /** 临时冻结（前台拦截）的包名，启动时先全部解冻再重新判定。 */
        private val KEY_LOCK_SUSPENDED = stringSetPreferencesKey("lock_suspended_pkgs")
        private val KEY_PIN_FAILS = intPreferencesKey("pin_fails")
        private val KEY_PIN_LOCKOUTS = intPreferencesKey("pin_lockouts")
        private val KEY_PIN_LOCK_UNTIL = longPreferencesKey("pin_lock_until")
    }
}
