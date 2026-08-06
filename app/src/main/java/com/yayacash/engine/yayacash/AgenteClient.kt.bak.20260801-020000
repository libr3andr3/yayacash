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

/**
 * Client for the agente.ceo WhatsApp commerce backend (the autobot).
 * Covers mobile auth (register/login) + the WhatsApp connection control
 * endpoints (status / qr / connect / disconnect / reset).
 *
 * Base URL: https://agente.ceo  (Caddy -> agente-ceo-autobot-1:3000)
 */
@Serializable
data class AgenteLoginRequest(
    val phone: String,
    val password: String,
)

@Serializable
data class AgenteRegisterRequest(
    val phone: String,
    val password: String,
    val businessName: String,
    val name: String? = null,
    val email: String? = null,
)

@Serializable
data class AgenteTenantInfo(
    val id: String,
    val name: String? = null,
    val slug: String? = null,
)

@Serializable
data class AgenteAuthResponse(
    val token: String,
    val refreshToken: String? = null,
    val tenant: AgenteTenantInfo? = null,
    val user: AgenteUserInfo? = null,
)

@Serializable
data class AgenteUserInfo(
    val id: Long? = null,
    val name: String? = null,
    val phone: String? = null,
)

@Serializable
data class AgenteWhatsAppStatus(
    val connectionStatus: String? = null, // 'connected' | 'connecting' | 'disconnected'
    val phoneNumber: String? = null,
    val lastConnectedAt: Long? = null,
    val lastQrAt: Long? = null,
    val reconnectAttempts: Int? = null,
    val errorMessage: String? = null,
    val workerRunning: Boolean? = null,
    val qrAvailable: Boolean? = null,
)

@Serializable
data class AgenteWhatsAppQr(
    val status: String? = null, // 'connected' | 'waiting' | 'disconnected'
    val qr: String? = null,     // data:image/png;base64,...
)

@Serializable
data class AgenteSimpleResponse(
    val ok: Boolean? = null,
    val alreadyRunning: Boolean? = null,
    val error: String? = null,
)

@Singleton
class AgenteClient @Inject constructor() {

    companion object {
        private const val TAG = "AgenteClient"
        const val DEFAULT_BASE_URL = "https://agente.ceo"
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun bearer(token: String) = "Bearer $token"

    /** POST /api/v1/mobile/auth/login */
    suspend fun login(baseUrl: String, phone: String, password: String): Result<AgenteAuthResponse> =
        withContext(Dispatchers.IO) {
            try {
                val body = json.encodeToString(AgenteLoginRequest(phone, password))
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/mobile/auth/login")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
                val resp = client.newCall(req).execute()
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Log.i(TAG, "Login ok: phone=$phone")
                    Result.success(json.decodeFromString<AgenteAuthResponse>(text))
                } else {
                    Log.e(TAG, "Login failed HTTP ${resp.code}: $text")
                    Result.failure(Exception(extractError(text, resp.code)))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Login error", e)
                Result.failure(e)
            }
        }

    /** POST /api/v1/mobile/auth/register — creates tenant + mobile user, returns token. */
    suspend fun register(
        baseUrl: String,
        phone: String,
        password: String,
        businessName: String,
        name: String? = null,
        email: String? = null,
    ): Result<AgenteAuthResponse> = withContext(Dispatchers.IO) {
        try {
            val body = json.encodeToString(
                AgenteRegisterRequest(phone, password, businessName, name, email)
            )
            val req = Request.Builder()
                .url("$baseUrl/api/v1/mobile/auth/register")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val resp = client.newCall(req).execute()
            val text = resp.body?.string() ?: ""
            if (resp.isSuccessful) {
                Log.i(TAG, "Register ok: phone=$phone")
                Result.success(json.decodeFromString<AgenteAuthResponse>(text))
            } else {
                Log.e(TAG, "Register failed HTTP ${resp.code}: $text")
                Result.failure(Exception(extractError(text, resp.code)))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Register error", e)
            Result.failure(e)
        }
    }

    /** GET /api/v1/mobile/whatsapp/status */
    suspend fun whatsappStatus(baseUrl: String, token: String): Result<AgenteWhatsAppStatus> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/mobile/whatsapp/status")
                    .header("Authorization", bearer(token))
                    .get()
                    .build()
                val resp = client.newCall(req).execute()
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Result.success(json.decodeFromString<AgenteWhatsAppStatus>(text))
                } else {
                    Log.e(TAG, "Status failed HTTP ${resp.code}: $text")
                    Result.failure(Exception(extractError(text, resp.code)))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Status error", e)
                Result.failure(e)
            }
        }

    /** GET /api/v1/mobile/whatsapp/qr — returns {status, qr(dataUrl)} */
    suspend fun whatsappQr(baseUrl: String, token: String): Result<AgenteWhatsAppQr> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/mobile/whatsapp/qr")
                    .header("Authorization", bearer(token))
                    .get()
                    .build()
                val resp = client.newCall(req).execute()
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Result.success(json.decodeFromString<AgenteWhatsAppQr>(text))
                } else {
                    Log.e(TAG, "QR failed HTTP ${resp.code}: $text")
                    Result.failure(Exception(extractError(text, resp.code)))
                }
            } catch (e: Exception) {
                Log.e(TAG, "QR error", e)
                Result.failure(e)
            }
        }

    /** POST /api/v1/mobile/whatsapp/connect — starts the Baileys worker (generates QR). */
    suspend fun whatsappConnect(baseUrl: String, token: String): Result<AgenteSimpleResponse> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/mobile/whatsapp/connect")
                    .header("Authorization", bearer(token))
                    .post("{}".toRequestBody("application/json".toMediaType()))
                    .build()
                val resp = client.newCall(req).execute()
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Result.success(json.decodeFromString<AgenteSimpleResponse>(text))
                } else {
                    Log.e(TAG, "Connect failed HTTP ${resp.code}: $text")
                    Result.failure(Exception(extractError(text, resp.code)))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Connect error", e)
                Result.failure(e)
            }
        }

    /** POST /api/v1/mobile/whatsapp/disconnect */
    suspend fun whatsappDisconnect(baseUrl: String, token: String): Result<AgenteSimpleResponse> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/mobile/whatsapp/disconnect")
                    .header("Authorization", bearer(token))
                    .post("{}".toRequestBody("application/json".toMediaType()))
                    .build()
                val resp = client.newCall(req).execute()
                val text = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Result.success(json.decodeFromString<AgenteSimpleResponse>(text))
                } else {
                    Result.failure(Exception(extractError(text, resp.code)))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun extractError(body: String, code: Int): String {
        return try {
            val err = json.decodeFromString<AgenteErrorBody>(body)
            err.error?.takeIf { it.isNotBlank() } ?: "HTTP $code"
        } catch (_: Exception) {
            "HTTP $code"
        }
    }

    @Serializable
    private data class AgenteErrorBody(val error: String? = null)
}
