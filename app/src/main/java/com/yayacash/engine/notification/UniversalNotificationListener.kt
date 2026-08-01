package com.yayacash.engine.notification

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint(NotificationListenerService::class)
class UniversalNotificationListener : Hilt_UniversalNotificationListener() {

    @Inject lateinit var notificationRouter: NotificationRouter

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        android.util.Log.i("NotificationListener", ">>> onNotificationPosted pkg=${sbn?.packageName} id=${sbn?.id}")
        if (sbn == null) return
        serviceScope.launch {
            try {
                android.util.Log.i("NotificationListener", ">>> Routing notification from ${sbn.packageName}")
                if (!::notificationRouter.isInitialized) {
                    android.util.Log.e("NotificationListener", ">>> notificationRouter NOT INITIALIZED (Hilt injection failed)")
                    return@launch
                }
                notificationRouter.route(sbn)
                android.util.Log.i("NotificationListener", ">>> Routing complete for ${sbn.packageName}")
            } catch (e: Exception) {
                android.util.Log.e("NotificationListener", "Error routing notification", e)
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        android.util.Log.i("NotificationListener", ">>> LISTENER CONNECTED - ready to receive notifications")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        android.util.Log.w("NotificationListener", ">>> LISTENER DISCONNECTED - requesting rebind")
        // Self-heal after Android revokes binding (memory pressure, OS update, MIUI freeze).
        // Without this the listener stays disconnected and payments are silently dropped.
        // requestRebind landed in API 24; on 23 the platform rebinds on its own.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            try {
                requestRebind(
                    android.content.ComponentName(this, UniversalNotificationListener::class.java)
                )
            } catch (e: Exception) {
                android.util.Log.e("NotificationListener", "requestRebind failed", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
