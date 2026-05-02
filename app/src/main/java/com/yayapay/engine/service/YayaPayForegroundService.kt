package com.yayapay.engine.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import com.yayapay.engine.R
import com.yayapay.engine.data.datastore.SettingsRepository
import com.yayapay.engine.engine.IntentExpirationManager
import com.yayapay.engine.server.EmbeddedServer
import com.yayapay.engine.tunnel.RelayClient
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint(Service::class)
class YayaPayForegroundService : Hilt_YayaPayForegroundService() {

    @Inject lateinit var embeddedServer: EmbeddedServer
    @Inject lateinit var relayClient: RelayClient
    @Inject lateinit var expirationManager: IntentExpirationManager
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var heartbeatManager: HeartbeatManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()

        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_service),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_service_desc)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("YayaPay")
            .setContentText(getString(R.string.notification_service_running, SERVER_PORT))
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setOngoing(true)
            .build()

        startForeground(NOTIFICATION_ID, notification)

        // Partial wake lock keeps CPU live so the embedded server and relay socket
        // survive doze. Foreground service alone is not sufficient on MIUI.
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yayapay:engine").apply {
            setReferenceCounted(false)
            acquire()
        }

        embeddedServer.packageManager = packageManager
        embeddedServer.start(SERVER_PORT)
        expirationManager.start(serviceScope)
        heartbeatManager.start(serviceScope)

        // Connect relay if configured. RelayClient handles its own reconnect/backoff.
        serviceScope.launch {
            val cfg = settings.currentRelayConfig()
            if (cfg.isValid) {
                Log.i(TAG, "Connecting relay: ${cfg.url}")
                relayClient.connect(cfg.url, cfg.deviceId, cfg.apiKey, SERVER_PORT, serviceScope)
            } else {
                Log.i(TAG, "Relay not configured; skipping")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Re-establish self if Android kills us and frees memory.
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        heartbeatManager.stop()
        expirationManager.stop()
        relayClient.disconnect()
        embeddedServer.stop()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "YayaPayService"
        const val CHANNEL_ID = "yayapay_service"
        const val NOTIFICATION_ID = 1
        const val SERVER_PORT = 8080
    }
}
