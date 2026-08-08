package com.yayacash.engine.provisioning

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.yayacash.engine.BuildConfig
import com.yayacash.engine.data.local.db.ApiKeyDao
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.data.model.ApiKeyEntity
import com.yayacash.engine.server.auth.ApiKeyAuth
import com.yayacash.engine.util.IdGenerator
import com.yayacash.engine.yayacash.CapabilityReportRequest
import com.yayacash.engine.yayacash.YayaCashClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone signs itself up.
 *
 * There is no login form anywhere in the app. A terminal is not a person: it has
 * an ANDROID_ID, and that is identity enough to open an account, enroll as a
 * tenant and start forwarding payments. Asking a merchant to invent a username
 * and password before the app would even ask for notification access was the
 * reason a fresh install could sit there deaf — the permission that matters was
 * behind a form nobody wanted to fill in.
 *
 * Everything here is idempotent and safe to call on every service start:
 * already-provisioned phones re-report their capabilities and return.
 */
@Singleton
class DeviceProvisioner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val client: YayaCashClient,
    private val apiKeyDao: ApiKeyDao,
    private val idGenerator: IdGenerator,
) {
    companion object {
        private const val TAG = "DeviceProvisioner"
        const val DEFAULT_URL = "https://yaya.cash"
    }

    data class Provisioned(val tenantId: String, val userId: String)

    /** One at a time: the service and the setup screen both call this. */
    private val lock = Mutex()

    suspend fun ensureProvisioned(): Result<Provisioned> = lock.withLock {
        ensureLocalApiKey()

        val cfg = settings.currentYayaCashConfig()
        val baseUrl = cfg.url.ifBlank { DEFAULT_URL }

        if (cfg.isEnrolled) {
            reportCapabilities(baseUrl, cfg.apiKey)
            return@withLock Result.success(Provisioned(cfg.tenantId, cfg.userId))
        }

        val userId = cfg.userId.ifBlank { deviceUserId() }
        val secret = settings.currentDeviceSecret().ifBlank {
            idGenerator.devicePassword().also { settings.setDeviceSecret(it) }
        }

        // An account may already exist for this handset — a reinstall, a retried
        // setup, a wiped DataStore. Register first, fall back to logging in with
        // the secret we kept. Both paths end with the same API key.
        val apiKey = if (cfg.apiKey.isNotBlank()) {
            cfg.apiKey
        } else {
            val registered = client.register(baseUrl, userId, secret)
            val auth = if (registered.isSuccess) {
                registered.getOrThrow()
            } else {
                Log.i(TAG, "Register refused (${registered.exceptionOrNull()?.message}) — trying login")
                val loggedIn = client.login(baseUrl, userId, secret)
                loggedIn.getOrElse { e ->
                    Log.e(TAG, "Could not provision this device", e)
                    return@withLock Result.failure(e)
                }
            }
            auth.apiKey
        }

        val enrolled = client.enroll(baseUrl, apiKey, deviceId(), deviceName())
        val enrollment = enrolled.getOrElse { e ->
            // Keep the credentials we won — the next attempt only has to enroll.
            settings.setYayaCashConfig(baseUrl, userId, apiKey, "")
            Log.e(TAG, "Enrollment failed", e)
            return@withLock Result.failure(e)
        }

        settings.setYayaCashConfig(baseUrl, userId, apiKey, enrollment.tenantId)
        Log.i(TAG, "Provisioned: userId=$userId tenantId=${enrollment.tenantId}")

        reportCapabilities(baseUrl, apiKey)
        Result.success(Provisioned(enrollment.tenantId, userId))
    }

    /**
     * Tell the backend what this phone can do. Never throws and never blocks
     * provisioning — a fleet report that cannot be delivered is not a reason to
     * stop a terminal from taking payments.
     */
    suspend fun reportCapabilities(
        baseUrl: String? = null,
        apiKey: String? = null,
    ): Boolean {
        val cfg = settings.currentYayaCashConfig()
        val url = baseUrl ?: cfg.url.ifBlank { DEFAULT_URL }
        val key = apiKey ?: cfg.apiKey
        if (key.isBlank()) {
            Log.d(TAG, "Not provisioned yet, skipping capability report")
            return false
        }

        val report = CapabilityReportRequest(
            deviceId = deviceId(),
            deviceName = deviceName(),
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            flavor = BuildConfig.FLAVOR,
            androidSdk = Build.VERSION.SDK_INT,
            permissions = PermissionInventory.report(context),
        )

        val missing = PermissionInventory.missing(context)
        if (missing.isNotEmpty()) Log.w(TAG, "Reporting with missing permissions: $missing")

        return client.reportCapabilities(url, key, report).isSuccess
    }

    /**
     * A local key for the on-device `/v1` API, minted without asking.
     *
     * Setup used to stop and make the merchant press "generate" and copy a
     * string they had nowhere to paste. The key is in Settings whenever anyone
     * actually needs it.
     */
    private suspend fun ensureLocalApiKey() {
        if (apiKeyDao.countActive() > 0) return
        val rawKey = idGenerator.apiKeySecret()
        apiKeyDao.insert(
            ApiKeyEntity(
                id = idGenerator.apiKeyId(),
                name = "Device key",
                keyHash = ApiKeyAuth.hashKey(rawKey),
                keyPrefix = rawKey.take(12) + "...",
            )
        )
        Log.i(TAG, "Minted the local API key for this device")
    }

    /** Stable per install-and-device; the backend keys enrollment on it. */
    fun deviceId(): String {
        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (e: Exception) {
            null
        }
        return androidId?.takeIf { it.isNotBlank() } ?: idGenerator.deviceSuffix()
    }

    fun deviceName(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    /**
     * The account name. The backend allows `[A-Za-z0-9._@-]` up to 32 characters,
     * so anything an OEM puts in ANDROID_ID gets filtered rather than trusted.
     */
    private fun deviceUserId(): String {
        val clean = deviceId().filter { it.isLetterOrDigit() }.take(24)
        return "dev-" + clean.ifBlank { idGenerator.deviceSuffix() }
    }
}
