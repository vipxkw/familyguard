package com.family.guard.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query
import retrofit2.http.Url

/**
 * 所有请求都使用绝对 URL（@Url），因为服务端地址由家长在运行时填写，
 * 不能在编译期固定 baseUrl。
 */
interface GuardApi {

    @POST
    suspend fun login(@Url url: String, @Body body: LoginRequest): LoginResponse

    @GET
    suspend fun devices(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): DevicesResponse

    @GET
    suspend fun deviceDetail(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): DeviceDetailResponse

    @PUT
    suspend fun savePolicy(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: com.family.guard.domain.model.Policy,
    ): PolicyEnvelope

    @POST
    suspend fun command(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: CommandRequest,
    ): OkResponse

    @GET
    suspend fun usage(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): UsageResponse

    @GET
    suspend fun deviceEvents(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): EventsResponse

    @POST
    suspend fun setDevicePin(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: PinRequest,
    ): PinResponse

    @GET
    suspend fun pairCode(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): PairCodeResponse

    @POST
    suspend fun pair(@Url url: String, @Body body: PairRequest): PairResponse

    @GET
    suspend fun childPolicy(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): PolicyEnvelope

    @POST
    suspend fun reportUsage(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: UsageReportDto,
    ): OkResponse

    @POST
    suspend fun reportEvent(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: EventRequest,
    ): OkResponse

    @POST
    suspend fun uploadProfile(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: ProfileRequest,
    ): OkResponse

    @POST
    suspend fun uploadApps(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: AppsRequest,
    ): OkResponse

    @GET
    suspend fun latestVersion(
        @Url url: String,
        @Query("channel") channel: String,
    ): AppVersionResponse

    @GET
    suspend fun deviceApps(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): AppsResponse

    @GET
    suspend fun commands(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): CommandsResponse

    @POST
    suspend fun ackCommand(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): OkResponse
}
