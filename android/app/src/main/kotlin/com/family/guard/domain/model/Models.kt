package com.family.guard.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AppRule(
    @SerialName("package") val pkg: String,
    val label: String = "",
    val dailyLimitMinutes: Int = 0,
    val locked: Boolean = false,
)

@Serializable
data class QuizQuestion(
    val id: String,
    val title: String,
    val options: List<String> = emptyList(),
    val answerIndex: Int = 0,
)

/** 与 Service 端一致：days 1=周一 … 7=周日；时间段内只允许 allowedPackages 运行。 */
@Serializable
data class ScheduleWindow(
    val label: String = "",
    val days: List<Int> = emptyList(),
    val start: String = "",
    val end: String = "",
    val allowedPackages: List<String> = emptyList(),
)

@Serializable
data class Policy(
    val version: Int = 0,
    val dailyLimitMinutes: Int = 120,
    val bedtimeStart: String = "21:30",
    val bedtimeEnd: String = "07:00",
    val requirePassword: Boolean = false,
    val appPassword: String = "", // 兼容旧服务端，新策略为空
    val appPasswordHash: String = "",
    val appPasswordSalt: String = "",
    val quizEnabled: Boolean = true,
    val quizPassMinutes: Int = 10,
    val guardSystem: Boolean = true,
    val blockedPackages: List<String> = emptyList(),
    val rules: List<AppRule> = emptyList(),
    val questions: List<QuizQuestion> = emptyList(),
    val schedules: List<ScheduleWindow> = emptyList(),
    val updatedAt: Long = 0L,
) {
    fun ruleFor(pkg: String): AppRule? = rules.firstOrNull { it.pkg == pkg }

    fun isBlocked(pkg: String): Boolean = blockedPackages.contains(pkg)

    /**
     * 校验家长密码，与服务端 model.HashPin 一致：sha256(salt|pin)。
     * 旧数据可能只有明文 appPassword，仍然兼容。
     */
    fun pinMatches(pin: String): Boolean {
        if (appPasswordHash.isNotBlank()) {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest((appPasswordSalt + "|" + pin).toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return hex.equals(appPasswordHash, ignoreCase = true)
        }
        return appPassword.isBlank() || pin == appPassword
    }

    /** 是否设置过家长密码；没设置时不该拦着家长进设置页。 */
    val pinConfigured: Boolean
        get() = appPasswordHash.isNotBlank() || appPassword.isNotBlank()
}

enum class GuardMode { DEVICE_OWNER, ROOT, ACCESSIBILITY }

enum class BlockReason {
    APP_LOCKED,
    DAILY_LIMIT,
    APP_LIMIT,
    BEDTIME,
    LOCKED_BY_PARENT,
    SCHEDULE,
    SYSTEM_PROTECTED,
}

data class UsageSnapshot(
    val date: String,
    /** 有效使用时间：计入每日额度的部分（宵禁结束后起算，不含本应用自身界面）。 */
    val totalMinutes: Int,
    val perApp: Map<String, Int>,
    /** 总使用时间：当天零点起所有应用在前台的时间（含桌面与宵禁时段，不含本应用自身界面）。 */
    val totalAllMinutes: Int = 0,
)

data class Decision(
    val blocked: Boolean,
    val reason: BlockReason? = null,
    val appLabel: String = "",
    val remainingMinutes: Int = 0,
    val canQuiz: Boolean = false,
)

/** 设备侧运行时状态，供被控端界面展示。 */
data class RuntimeStatus(
    val mode: GuardMode = GuardMode.ACCESSIBILITY,
    val modeLabel: String = "",
    val paired: Boolean = false,
    val online: Boolean = false,
    val lastSyncAt: Long = 0L,
    val todayUsedMinutes: Int = 0,
    val dailyLimitMinutes: Int = 0,
    val currentAppLabel: String = "",
    val serviceRunning: Boolean = false,
)

data class AppUsageItem(
    val pkg: String,
    val label: String,
    val minutes: Int,
    val limitMinutes: Int = 0,
)

data class ChildProfile(
    val name: String = "",
    val age: Int = 0,
    val grade: Int = 0,
    val onboarded: Boolean = false,
)
