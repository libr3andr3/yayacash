package com.yayapay.engine.service

import android.content.Context
import android.util.Log
import com.yayapay.engine.data.datastore.SettingsRepository
import com.yayapay.engine.data.local.db.PaymentIntentDao
import com.yayapay.engine.tunnel.RelayClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Posts a status payload every PERIOD_MS to a configurable monitor URL.
 * Supports any endpoint that accepts JSON POST: a custom backend, healthchecks.io,
 * BetterStack, etc. Without this, silent failures are invisible.
 */
@Singleton
class HeartbeatManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val relayClient: RelayClient,
    private val paymentIntentDao: PaymentIntentDao,
) {
    companion object {
        private const val TAG = "Heartbeat"
        private const val PERIOD_MS = 60_000L
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                try {
                    tick()
                } catch (e: Exception) {
                    Log.e(TAG, "Heartbeat tick failed", e)
                }
                delay(PERIOD_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun tick() {
        val cfg = settings.currentHeartbeatConfig()
        if (!cfg.isValid) return

        val notifAccess = isNotificationListenerEnabled()
        val pending = runCatching { paymentIntentDao.countPendingNow() }.getOrDefault(-1)

        val body = JSONObject().apply {
            put("ts", System.currentTimeMillis())
            put("listener_enabled", notifAccess)
            put("relay_connected", relayClient.isConnected)
            put("pending_intents", pending)
            put("version", "0.1.0")
        }.toString()

        val req = Request.Builder()
            .url(cfg.url)
            .apply { if (cfg.token.isNotBlank()) header("Authorization", "Bearer ${cfg.token}") }
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "Heartbeat non-2xx: ${resp.code}")
            }
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = android.provider.Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(context.packageName)
    }
}
