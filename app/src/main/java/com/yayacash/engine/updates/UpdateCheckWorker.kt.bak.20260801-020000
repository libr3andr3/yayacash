package com.yayacash.engine.updates

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.yayacash.engine.MainActivity
import com.yayacash.engine.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

@HiltWorker
class UpdateCheckWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val updateChecker: UpdateChecker,
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val WORK_NAME = "yayacash-update-check"
        private const val CHANNEL_ID = "yayacash_updates"
        private const val NOTIFICATION_ID = 4242

        /** Schedule a daily background check (idempotent). */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        /** One-shot check from the UI ("Buscar actualizaciones"). */
        fun scheduleOnce(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<UpdateCheckWorker>()
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }

    override suspend fun doWork(): Result {
        val info = updateChecker.checkForUpdate() ?: return Result.retry()
        if (!info.available) return Result.success()

        val posted = withContext(Dispatchers.Main) {
            postUpdateNotification(info)
        }
        return if (posted) Result.success() else Result.retry()
    }

    /** Post a high-visibility notification: "New version available". */
    private suspend fun postUpdateNotification(info: UpdateChecker.UpdateInfo): Boolean {
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Actualizaciones de YayaCash",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }

        // Tap -> open the app (user updates from the in-app banner/settings).
        val contentIntent = PendingIntent.getActivity(
            appContext,
            0,
            Intent(appContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Action -> download + install in the background.
        val installIntent = Intent(appContext, UpdateDownloadService::class.java)
        val installPending = PendingIntent.getService(
            appContext,
            1,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Nueva versión de YayaCash disponible")
            .setContentText(
                "Versión ${info.latestVersionName} — " +
                    info.notes.firstOrNull()?.take(80) ?: "Toca para actualizar"
            )
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(
                        buildString {
                            append("Versión ${info.latestVersionName} disponible.\n")
                            info.notes.take(3).forEach { append("• $it\n") }
                        }
                    )
            )
            .setContentIntent(contentIntent)
            .addAction(
                NotificationCompat.Action(
                    R.drawable.ic_launcher_foreground,
                    "Actualizar ahora",
                    installPending
                )
            )
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED
        ) {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, builder.build())
            return true
        }
        return false
    }
}
