package com.yayacash.engine.updates

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.yayacash.engine.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service that downloads the update APK, verifies its SHA-256
 * against the manifest, and launches the system installer.
 */
@AndroidEntryPoint(Service::class)
class UpdateDownloadService : Hilt_UpdateDownloadService() {

    @Inject lateinit var updateChecker: UpdateChecker

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        private const val CHANNEL_ID = "yayacash_update_download"
        private const val NOTIFICATION_ID = 4243
        const val ACTION_DOWNLOAD = "com.yayacash.engine.action.DOWNLOAD_UPDATE"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DOWNLOAD) {
            startForeground(NOTIFICATION_ID, buildProgressNotification(0, 0))
            scope.launch {
                val info = updateChecker.checkForUpdate()
                if (info != null && info.available) {
                    val ok = updateChecker.downloadAndInstall(
                        this@UpdateDownloadService,
                        info
                    ) { done, total ->
                        updateProgressNotification(done, total)
                    }
                    if (!ok) {
                        notifyError("No se pudo descargar la actualización. Intenta desde https://yaya.cash/updates")
                    }
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Descarga de actualización",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    private fun buildProgressNotification(done: Long, total: Long): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, com.yayacash.engine.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Descargando actualización de YayaCash…")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun updateProgressNotification(done: Long, total: Long) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Descargando actualización de YayaCash…")
            .setProgress(
                if (total > 0) (100 * done / total).toInt() else 0,
                100,
                total <= 0
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun notifyError(message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Actualización fallida")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID + 1, notification)
    }
}
