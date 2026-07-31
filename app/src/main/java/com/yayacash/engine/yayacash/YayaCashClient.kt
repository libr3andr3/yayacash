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

// ── DTOs ──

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

// ── Client ──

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

    /** Create a new user account on yaya.cash. Returns userId + apiKey. */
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

    /** Login to get an API key. */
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

    /** Enroll this device as a tenant under the authenticated user. */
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

    /** Forward a detected payment to yaya.cash. */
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
