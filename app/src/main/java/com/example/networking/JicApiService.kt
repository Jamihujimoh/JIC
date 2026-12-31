package com.example.networking

import com.example.models.ActiveSessionInfo
import com.example.models.ConnectionRequestItem
import com.example.models.DeviceInfo
import com.example.models.TunnelInfo
import com.example.models.UsageSummary
import com.example.models.UserProfile
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class AuthRegisterRequest(val email: String, val password: String, val displayName: String)

@JsonClass(generateAdapter = true)
data class AuthLoginRequest(val email: String, val password: String)

@JsonClass(generateAdapter = true)
data class ForgotPasswordRequest(val email: String)

@JsonClass(generateAdapter = true)
data class AuthResponse(
    val token: String,
    val user: UserProfile,
    val device: DeviceInfo? = null
)

@JsonClass(generateAdapter = true)
data class DeviceRegisterRequest(
    val deviceName: String,
    val model: String,
    val publicKey: String,
    val keyFingerprint: String,
    val osVersion: String
)

@JsonClass(generateAdapter = true)
data class DeviceSharingRequest(val isSharing: Boolean, val stunEndpoint: String? = null)

@JsonClass(generateAdapter = true)
data class DeviceStatusResponse(
    val device: DeviceInfo,
    val available: Boolean,
    val message: String = ""
)

@JsonClass(generateAdapter = true)
data class ConnectionRequestPayload(
    val providerDeviceCode: String,
    val receiverDeviceId: String,
    val receiverPublicKey: String,
    val nonce: String
)

@JsonClass(generateAdapter = true)
data class ApproveConnectionPayload(
    val maxBytesLimit: Long = 0L,
    val maxDurationSeconds: Int = 0
)

@JsonClass(generateAdapter = true)
data class ConnectionActionResponse(
    val status: String,
    val request: ConnectionRequestItem? = null,
    val session: ActiveSessionInfo? = null,
    val tunnel: TunnelInfo? = null,
    val message: String = ""
)

@JsonClass(generateAdapter = true)
data class ActiveSessionsResponse(
    val sessions: List<ActiveSessionInfo> = emptyList(),
    val pendingRequests: List<ConnectionRequestItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ConnectionHistoryResponse(
    val history: List<ActiveSessionInfo> = emptyList()
)

@JsonClass(generateAdapter = true)
data class UsageResponse(
    val summary: UsageSummary,
    val devices: List<DeviceInfo> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SimpleMessageResponse(val ok: Boolean = true, val message: String = "")

@JsonClass(generateAdapter = true)
data class HealthResponse(val status: String = "ok", val service: String = "jic-backend", val version: String = "1.0.0")

interface JicApiService {
    @GET("health")
    suspend fun health(): Response<HealthResponse>

    @POST("api/auth/register")
    suspend fun register(@Body body: AuthRegisterRequest): Response<AuthResponse>

    @POST("api/auth/login")
    suspend fun login(@Body body: AuthLoginRequest): Response<AuthResponse>

    @POST("api/auth/forgot-password")
    suspend fun forgotPassword(@Body body: ForgotPasswordRequest): Response<SimpleMessageResponse>

    @POST("api/devices/register")
    suspend fun registerDevice(@Body body: DeviceRegisterRequest): Response<DeviceInfo>

    @GET("api/devices/me")
    suspend fun getMyDevice(): Response<DeviceInfo>

    @POST("api/devices/me/sharing")
    suspend fun updateSharing(@Body body: DeviceSharingRequest): Response<DeviceInfo>

    @GET("api/devices/{id}/status")
    suspend fun getDeviceStatus(@Path("id") deviceCodeOrId: String): Response<DeviceStatusResponse>

    @POST("api/devices/{id}/revoke")
    suspend fun revokeDevice(@Path("id") deviceId: String): Response<SimpleMessageResponse>

    @POST("api/connections/request")
    suspend fun requestConnection(@Body body: ConnectionRequestPayload): Response<ConnectionActionResponse>

    @POST("api/connections/{id}/approve")
    suspend fun approveConnection(
        @Path("id") requestId: String,
        @Body body: ApproveConnectionPayload
    ): Response<ConnectionActionResponse>

    @POST("api/connections/{id}/reject")
    suspend fun rejectConnection(@Path("id") requestId: String): Response<ConnectionActionResponse>

    @POST("api/connections/{id}/disconnect")
    suspend fun disconnectSession(@Path("id") sessionId: String): Response<SimpleMessageResponse>

    @GET("api/connections/active")
    suspend fun getActiveConnections(): Response<ActiveSessionsResponse>

    @GET("api/connections/history")
    suspend fun getConnectionHistory(): Response<ConnectionHistoryResponse>

    @GET("api/usage")
    suspend fun getUsage(): Response<UsageResponse>
}

object JicApiFactory {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun createOkHttpClient(tokenProvider: () -> String?, timeoutSeconds: Long = 20L): OkHttpClient {
        val authInterceptor = Interceptor { chain ->
            val token = tokenProvider()
            val req = if (!token.isNullOrBlank()) {
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $token")
                    .header("X-JIC-Client", "android/1.0.0")
                    .build()
            } else {
                chain.request().newBuilder()
                    .header("X-JIC-Client", "android/1.0.0")
                    .build()
            }
            chain.proceed(req)
        }
        val logger = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization")
        }
        return OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .addInterceptor(logger)
            .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }

    fun createService(baseUrl: String, client: OkHttpClient): JicApiService? {
        val normalized = baseUrl.trim().trimEnd('/')
        if (normalized.isEmpty()) return null
        if (!normalized.startsWith("https://") && !normalized.startsWith("http://")) return null
        return runCatching {
            Retrofit.Builder()
                .baseUrl("$normalized/")
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(JicApiService::class.java)
        }.getOrNull()
    }
}
