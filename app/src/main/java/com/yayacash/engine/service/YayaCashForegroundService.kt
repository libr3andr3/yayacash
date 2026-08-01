package com.yayacash.engine.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.yayacash.engine.R
import com.yayacash.engine.engine.IntentExpirationManager
import com.yayacash.engine.server.EmbeddedServer
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import javax.inject.Inject

@AndroidEntryPoint(Service::class)
class YayaCashForegroundService : Hilt_YayaCashForegroundService() {

    @Inject lateinit var embeddedServer: EmbeddedServer
    @Inject lateinit var expirationManager: IntentExpirationManager
    @Inject lateinit var heartbeatManager: HeartbeatManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()

        // NotificationManagerCompat no-ops the channel on API < 26, where
        // channels do not exist.
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.notification_channel_service))
                .setDescription(getString(R.string.notification_channel_service_desc))
                .build()
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("YayaCash")
            .setContentText(getString(R.string.notification_service_running, SERVER_PORT))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        // From API 29 the foreground service type must be passed explicitly;
        // ServiceCompat picks the right overload per version.
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )

        // Partial wake lock keeps CPU live so the embedded server
        // survives doze. Foreground service alone is not sufficient on MIUI.
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yayacash:engine").apply {
            setReferenceCounted(false)
            acquire()
        }

        embeddedServer.packageManager = packageManager
        embeddedServer.start(SERVER_PORT)
        expirationManager.start(serviceScope)
        heartbeatManager.start(serviceScope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Re-establish self if Android kills us and frees memory.
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        heartbeatManager.stop()
        expirationManager.stop()
        embeddedServer.stop()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "YayaCashService"
        const val CHANNEL_ID = "yayacash_service"
        const val NOTIFICATION_ID = 1
        const val SERVER_PORT = 8080
    }
}
