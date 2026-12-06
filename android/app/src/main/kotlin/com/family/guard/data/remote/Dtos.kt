package com.family.guard.data.remote

import com.family.guard.domain.model.Policy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class LoginResponse(val token: String, val name: String)

@Serializable
data class PairRequest(
    val code: String,
    val name: String,
    val model: String,
    val sdk: Int,
    val battery: Int,
    val childName: String = "",
    val age: Int = 0,
    val grade: Int = 0,
    val installedAt: Long = 0L,
    /** 设备端稳定安装标识：解绑后重新绑定时服务端据此复用原设备。 */
    val installId: String = "",
)

@Serializable
data class PairResponse(
    val deviceId: String,
    val deviceToken: String,
    val deviceName: String,
)

@Serializable
data class PairCodeResponse(val code: String)

@Serializable
data class DeviceDto(
    val id: String,
    val name: String,
    val model: String = "",
    val sdk: Int = 0,
    val lastSeen: Long = 0L,
    val battery: Int = 0,
    val online: Boolean = false,
    val childName: String = "",
    val age: Int = 0,
    val grade: Int = 0,
    val onboarded: Boolean = false,
    /** 当天总使用时间（分钟，自零点起、含桌面）；旧版服务端不返回，为 0。 */
    val totalMinutes: Int = 0,
)

@Serializable
data class DevicesResponse(val devices: List<DeviceDto> = emptyList())

@Serializable
data class DeviceDetailResponse(
    val device: DeviceDto,
    val policy: Policy = Policy(),
)

@Serializable
data class CommandDto(
    val id: Long = 0,
    val type: String = "",
    val payload: String = "",
    val createdAt: Long = 0,
)

@Serializable
data class PolicyEnvelope(
    val policy: Policy = Policy(),
    val commands: List<CommandDto> = emptyList(),
    val serverNow: Long = 0,
    val deviceName: String = "",
)

@Serializable
data class CommandsResponse(val commands: List<CommandDto> = emptyList())

@Serializable
data class CommandRequest(val type: String, val payload: String = "")

@Serializable
data class OkResponse(val ok: Boolean = true)

@Serializable
data class UsageItemDto(
    @SerialName("package") val pkg: String,
    val label: String = "",
    val minutes: Int = 0,
)

@Serializable
data class UsageReportDto(
    val date: String,
    val battery: Int,
    val items: List<UsageItemDto> = emptyList(),
    /** 当天总使用时间（分钟）；旧版服务端会忽略。 */
    val totalMinutes: Int = 0,
)

@Serializable
data class UsageResponse(
    val date: String = "",
    val items: List<UsageItemDto> = emptyList(),
)

@Serializable
data class EventRequest(
    val type: String,
    @SerialName("package") val pkg: String = "",
    val message: String = "",
)

@Serializable
data class ProfileRequest(
    val childName: String,
    val age: Int,
    val grade: Int,
    val installedAt: Long = 0L,
)

@Serializable
data class InstalledAppDto(
    @SerialName("package") val pkg: String,
    val label: String = "",
    val system: Boolean = false,
    val version: String = "",
    val installedAt: Long = 0L,
    val reportedAt: Long = 0L,
)

@Serializable
data class AppsRequest(val apps: List<InstalledAppDto> = emptyList())

@Serializable
data class AppsResponse(
    val apps: List<InstalledAppDto> = emptyList(),
    val grade: Int = 0,
)

@Serializable
data class AppVersionResponse(
    val hasUpdate: Boolean = false,
    val channel: String = "",
    val versionCode: Int = 0,
    val versionName: String = "",
    val url: String = "",
    val size: Long = 0,
    val changelog: String = "",
    val force: Boolean = false,
)

/** 家长端事件日志的一条记录，字段与服务端 model.Event 对齐。 */
@Serializable
data class EventDto(
    val id: Long = 0L,
    val type: String = "",
    @SerialName("package") val pkg: String = "",
    val message: String = "",
    val at: Long = 0L,
)

@Serializable
data class EventsResponse(
    val events: List<EventDto> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val pages: Int = 1,
    val size: Int = 20,
)

/** 设置管控密码：传明文 PIN，加盐哈希由服务端算；传空串表示清除。 */
@Serializable
data class PinRequest(val pin: String)

@Serializable
data class PinResponse(
    val ok: Boolean = false,
    val pinSet: Boolean = false,
    val policy: com.family.guard.domain.model.Policy? = null,
)
