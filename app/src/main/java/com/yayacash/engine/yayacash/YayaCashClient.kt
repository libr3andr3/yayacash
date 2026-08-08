package com.yayacash.engine.yayacash

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton


@Serializable
data class RegisterRequest(
    val userId: String,
    val password: String,
    val email: String? = null,
)

@Serializable
data class LoginRequest(
    val userId: String,
    val password: String,
)

@Serializable
data class AuthResponse(
    val userId: String,
    val apiKey: String,
    val message: String? = null,
    val email: String? = null,
)

@Serializable
data class EnrollRequest(
    val deviceId: String,
    val deviceName: String,
)

@Serializable
data class EnrollResponse(
    val tenantId: String,
    val userId: String,
    val deviceId: String,
    val deviceName: String?,
    val message: String,
)

@Serializable
data class PaymentNotifyRequest(
    val amount: Long,
    val currency: String,
    val wallet: String,
    val senderName: String? = null,
    val description: String? = null,
    val clientReferenceId: String? = null,
)

@Serializable
data class PaymentNotifyResponse(
    val id: String,
    val amount: Long,
    val currency: String,
    val wallet: String,
    val status: String,
    val session: SessionInfo? = null,
    val createdAt: Long,
)

@Serializable
data class SessionInfo(
    val id: String,
    val status: String,
)

/**
 * What this handset can currently do, as the backend sees it.
 *
 * Sent on every provisioning run and every service start, so a terminal that was
 * granted notification access and then had it revoked — an OEM cleanup, a factory
 * reset, a curious merchant — shows up as deaf in the fleet instead of looking
 * healthy right up until a payment goes missing.
 */
@Serializable
data class CapabilityReportRequest(
    val deviceId: String,
    val deviceName: String,
    val appVersion: String,
    val versionCode: Int,
    val flavor: String,
    val androidSdk: Int,
    val permissions: Map<String, Boolean>,
)

@Serializable
data class CapabilityReportResponse(
    val ok: Boolean = false,
    val tenantId: String? = null,
    val operational: Boolean = false,
    val missing: List<String> = emptyList(),
)


@Singleton
class YayaCashClient @Inject constructor() {

    companion object {
        private const val TAG = "YayaCashClient"
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun register(
        baseUrl: String,
        userId: String,
        password: String,
        email: String? = null,
    ): Result<AuthResponse> = withContext(Dispatchers.IO) {
        try {
            val body = json.encodeToString(RegisterRequest(userId, password, email))
            val req = Request.Builder()
                .url("$baseUrl/api/auth/register")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""

            if (resp.isSuccessful) {
                val data = json.decodeFromString<AuthResponse>(text)
                Log.i(TAG, "Registered: userId=${data.userId}")
                Result.success(data)
            } else {
                Log.e(TAG, "Register failed HTTP ${resp.code}: $text")
                Result.failure(Exception(extractError(text, resp.code)))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Register error", e)
            Result.failure(e)
        }
    }

    suspend fun login(
        baseUrl: String,
        userId: String,
        password: String,
    ): Result<AuthResponse> = withContext(Dispatchers.IO) {
        try {
            val body = json.encodeToString(LoginRequest(userId, password))
            val req = Request.Builder()
                .url("$baseUrl/api/auth/login")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""

            if (resp.isSuccessful) {
                val data = json.decodeFromString<AuthResponse>(text)
                Log.i(TAG, "Logged in: userId=${data.userId}")
                Result.success(data)
            } else {
                Log.e(TAG, "Login failed HTTP ${resp.code}: $text")
                Result.failure(Exception(extractError(text, resp.code)))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Login error", e)
            Result.failure(e)
        }
    }

    suspend fun enroll(
        baseUrl: String,
        apiKey: String,
        deviceId: String,
        deviceName: String,
    ): Result<EnrollResponse> = withContext(Dispatchers.IO) {
        try {
            val body = json.encodeToString(EnrollRequest(deviceId, deviceName))
            val req = Request.Builder()
                .url("$baseUrl/api/tenants/enroll")
                .header("Authorization", "Bearer $apiKey")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""

            if (resp.isSuccessful) {
                val data = json.decodeFromString<EnrollResponse>(text)
                Log.i(TAG, "Enrolled: tenantId=${data.tenantId}")
                Result.success(data)
            } else {
                Log.e(TAG, "Enroll failed HTTP ${resp.code}: $text")
                Result.failure(Exception(extractError(text, resp.code)))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Enroll error", e)
            Result.failure(e)
        }
    }

    suspend fun notifyPayment(
        baseUrl: String,
        apiKey: String,
        amount: Long,
        currency: String,
        wallet: String,
        senderName: String? = null,
        description: String? = null,
        clientReferenceId: String? = null,
    ): Result<PaymentNotifyResponse> = withContext(Dispatchers.IO) {
        try {
            val body = json.encodeToString(PaymentNotifyRequest(
                amount, currency, wallet, senderName, description, clientReferenceId
            ))
            val req = Request.Builder()
                .url("$baseUrl/api/payments")
                .header("Authorization", "Bearer $apiKey")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""

            if (resp.isSuccessful) {
                val data = json.decodeFromString<PaymentNotifyResponse>(text)
                Log.i(TAG, "Payment notified: ${data.id} status=${data.status}")
                Result.success(data)
            } else {
                Log.e(TAG, "Notify failed HTTP ${resp.code}: $text")
                Result.failure(Exception(extractError(text, resp.code)))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Notify payment error", e)
            Result.failure(e)
        }
    }

    suspend fun reportCapabilities(
        baseUrl: String,
        apiKey: String,
        report: CapabilityReportRequest,
    ): Result<CapabilityReportResponse> = withContext(Dispatchers.IO) {
        try {
            val body = json.encodeToString(report)
            val req = Request.Builder()
                .url("$baseUrl/api/devices/capabilities")
                .header("Authorization", "Bearer $apiKey")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    val data = json.decodeFromString<CapabilityReportResponse>(text)
                    Log.i(TAG, "Capabilities reported: operational=${data.operational}" +
                        if (data.missing.isEmpty()) "" else " missing=${data.missing}")
                    Result.success(data)
                } else {
                    Log.w(TAG, "Capability report failed HTTP ${resp.code}: $text")
                    Result.failure(Exception(extractError(text, resp.code)))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Capability report error", e)
            Result.failure(e)
        }
    }

    private fun extractError(body: String, code: Int): String {
        return try {
            val err = json.decodeFromString<ErrorBody>(body)
            err.error?.message ?: "HTTP $code"
        } catch (_: Exception) {
            "HTTP $code"
        }
    }

    @Serializable
    private data class ErrorBody(val error: ErrorDetail? = null)

    @Serializable
    private data class ErrorDetail(val type: String? = null, val message: String? = null)
}
