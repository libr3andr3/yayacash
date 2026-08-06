package com.yayacash.engine.yayacash

import android.util.Log
import com.yayacash.engine.data.model.onboarding.ApiError
import com.yayacash.engine.data.model.onboarding.BusinessDto
import com.yayacash.engine.data.model.onboarding.DeliveryDto
import com.yayacash.engine.data.model.onboarding.LocationDto
import com.yayacash.engine.data.model.onboarding.OnboardingStatusDto
import com.yayacash.engine.data.model.onboarding.PlanActivateDto
import com.yayacash.engine.data.model.onboarding.PlanActivateResponse
import com.yayacash.engine.data.model.onboarding.ProductDto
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
 * Onboarding API client — the app's business wizard posts here (contract from
 * the infra agent, ENTRY 009). All calls Bearer mobile-JWT, tenant-scoped.
 */
@Serializable
data class OtcRequestDto(val phone: String)

@Serializable
data class OtcRequestResponse(val ok: Boolean, val devCode: String? = null, val message: String? = null)

@Serializable
data class OtcVerifyDto(val phone: String, val code: String)

@Singleton
class OnboardingClient @Inject constructor() {

    companion object {
        private const val TAG = "OnboardingClient"
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun post(base: String, token: String, path: String, body: String): String? =
        try {
            val req = Request.Builder()
                .url("$base$path")
                .header("Authorization", "Bearer $token")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    Log.e(TAG, "$path HTTP ${resp.code}: $text")
                    null
                } else text
            }
        } catch (e: Exception) {
            Log.e(TAG, "$path error", e)
            null
        }

    private fun put(base: String, token: String, path: String, body: String): String? =
        try {
            val req = Request.Builder()
                .url("$base$path")
                .header("Authorization", "Bearer $token")
                .put(body.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    Log.e(TAG, "$path HTTP ${resp.code}: $text")
                    null
                } else text
            }
        } catch (e: Exception) {
            Log.e(TAG, "$path error", e)
            null
        }

    private fun delete(base: String, token: String, path: String): Boolean =
        try {
            val req = Request.Builder()
                .url("$base$path")
                .header("Authorization", "Bearer $token")
                .delete()
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (e: Exception) {
            Log.e(TAG, "$path error", e)
            false
        }

    suspend fun saveBusiness(base: String, token: String, dto: BusinessDto): Boolean =
        withContext(Dispatchers.IO) {
            post(base, token, "/api/v1/onboarding/business", json.encodeToString(dto)) != null
        }

    suspend fun saveLocation(base: String, token: String, dto: LocationDto): Boolean =
        withContext(Dispatchers.IO) {
            post(base, token, "/api/v1/onboarding/location", json.encodeToString(dto)) != null
        }

    suspend fun saveProduct(base: String, token: String, dto: ProductDto): Boolean =
        withContext(Dispatchers.IO) {
            post(base, token, "/api/v1/onboarding/products", json.encodeToString(dto)) != null
        }

    suspend fun updateProduct(base: String, token: String, id: String, dto: ProductDto): Boolean =
        withContext(Dispatchers.IO) {
            put(base, token, "/api/v1/onboarding/products/$id", json.encodeToString(dto)) != null
        }

    suspend fun deleteProduct(base: String, token: String, id: String): Boolean =
        withContext(Dispatchers.IO) {
            delete(base, token, "/api/v1/onboarding/products/$id")
        }

    suspend fun saveDelivery(base: String, token: String, dto: DeliveryDto): Boolean =
        withContext(Dispatchers.IO) {
            post(base, token, "/api/v1/onboarding/delivery", json.encodeToString(dto)) != null
        }

    suspend fun activatePlan(base: String, token: String, dto: PlanActivateDto): PlanActivateResponse? =
        withContext(Dispatchers.IO) {
            val raw = post(base, token, "/api/v1/onboarding/plan", json.encodeToString(dto))
            raw?.let { runCatching { json.decodeFromString<PlanActivateResponse>(it) }.getOrNull() }
        }

    suspend fun getStatus(base: String, token: String): OnboardingStatusDto? =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("$base/api/v1/onboarding/status")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val text = resp.body?.string() ?: return@use null
                        runCatching { json.decodeFromString<OnboardingStatusDto>(text) }.getOrNull()
                    } else null
                }
            } catch (e: Exception) {
                Log.e(TAG, "status error", e)
                null
            }
        }

    /** OTC: request a one-time code (delivered via WhatsApp by the agent). */
    suspend fun otcRequest(base: String, phone: String): Result<OtcRequestResponse> =
        withContext(Dispatchers.IO) {
            try {
                val body = json.encodeToString(OtcRequestDto(phone))
                val req = Request.Builder()
                    .url("$base/api/v1/mobile/otc/request")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string() ?: ""
                    if (resp.isSuccessful) {
                        Result.success(json.decodeFromString<OtcRequestResponse>(text))
                    } else {
                        Result.failure(Exception(extractOtcError(text, resp.code)))
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "otcRequest error", e)
                Result.failure(e)
            }
        }

    /** OTC: verify the code → token + tenant + user. */
    suspend fun otcVerify(base: String, phone: String, code: String): Result<AgenteAuthResponse> =
        withContext(Dispatchers.IO) {
            try {
                val body = json.encodeToString(OtcVerifyDto(phone, code))
                val req = Request.Builder()
                    .url("$base/api/v1/mobile/otc/verify")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string() ?: ""
                    if (resp.isSuccessful) {
                        Result.success(json.decodeFromString<AgenteAuthResponse>(text))
                    } else {
                        Result.failure(Exception(extractOtcError(text, resp.code)))
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "otcVerify error", e)
                Result.failure(e)
            }
        }

    private fun extractOtcError(body: String, code: Int): String {
        return try {
            val err = json.decodeFromString<ApiError>(body)
            err.error ?: "HTTP $code"
        } catch (_: Exception) {
            "HTTP $code"
        }
    }
}
