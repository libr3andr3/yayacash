package com.yayacash.engine.notification

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.yayacash.engine.Features
import com.yayacash.engine.messaging.ConversationStore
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
    @Inject lateinit var conversationStore: ConversationStore

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        android.util.Log.i("NotificationListener", ">>> onNotificationPosted pkg=${sbn?.packageName} id=${sbn?.id}")
        if (sbn == null) return

        // Recorded on the callback thread, not the coroutine: the reply
        // PendingIntent is only usable while this notification is posted, and a
        // caller may ask for it the instant it appears.
        //
        // Yaya.Cash skips this entirely — it reads wallet notifications to
        // capture payments and keeps nothing else.
        if (Features.MESSAGING && ::conversationStore.isInitialized) {
            try {
                conversationStore.record(sbn)
            } catch (e: Exception) {
                android.util.Log.w("NotificationListener", "Failed to record ${sbn.packageName}", e)
            }
        }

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

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null || !::conversationStore.isInitialized) return
        conversationStore.remove(sbn)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        android.util.Log.i("NotificationListener", ">>> LISTENER CONNECTED - ready to receive notifications")
        if (!Features.MESSAGING || !::conversationStore.isInitialized) return
        conversationStore.attachListener(this)
        try {
            conversationStore.seed(activeNotifications)
        } catch (e: Exception) {
            android.util.Log.w("NotificationListener", "Could not read active notifications", e)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        android.util.Log.w("NotificationListener", ">>> LISTENER DISCONNECTED - requesting rebind")
        if (::conversationStore.isInitialized) conversationStore.detachListener()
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
        if (::conversationStore.isInitialized) conversationStore.detachListener()
        serviceScope.cancel()
    }
}
