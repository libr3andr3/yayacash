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

        val active = try {
            activeNotifications
        } catch (e: Exception) {
            android.util.Log.w("NotificationListener", "Could not read active notifications", e)
            null
        }

        if (Features.MESSAGING && ::conversationStore.isInitialized) {
            conversationStore.attachListener(this)
            conversationStore.seed(active)
        }

        // Catch up on whatever is already in the shade.
        //
        // onNotificationPosted only fires for notifications that arrive while we
        // are bound. Anything that landed while we were not — during a reboot, an
        // OTA self-update, an app reinstall, or any of the rebinds Android does on
        // its own — is delivered nowhere, and a payment sitting unread in the
        // shade is a machine that never opens. Cost us a real Yape on 2026-08-06.
        //
        // Safe to replay: the dedup on notification-text hash is what stops a
        // payment being counted twice across repeated rebinds.
        if (::notificationRouter.isInitialized && !active.isNullOrEmpty()) {
            android.util.Log.i("NotificationListener", ">>> Replaying ${active.size} notifications already in the shade")
            serviceScope.launch {
                for (sbn in active) {
                    try {
                        notificationRouter.route(sbn, replay = true)
                    } catch (e: Exception) {
                        android.util.Log.e("NotificationListener", "Replay failed for ${sbn.packageName}", e)
                    }
                }
                android.util.Log.i("NotificationListener", ">>> Replay complete")
            }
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
