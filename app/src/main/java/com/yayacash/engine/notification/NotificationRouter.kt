package com.yayacash.engine.notification

import android.app.Notification
import android.service.notification.StatusBarNotification
import android.util.Log
import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.data.model.WalletNotificationEntity
import com.yayacash.engine.engine.PaymentMatchingEngine
import com.yayacash.engine.wallet.WalletRegistry
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationRouter @Inject constructor(
    private val walletRegistry: WalletRegistry,
    private val deduplicationManager: DeduplicationManager,
    private val walletNotificationDao: WalletNotificationDao,
    private val paymentMatchingEngine: PaymentMatchingEngine
) {
    companion object {
        private const val TAG = "NotificationRouter"
    }

    suspend fun route(sbn: StatusBarNotification) {
        val providers = walletRegistry.getByPackage(sbn.packageName)
        if (providers.isEmpty()) {
            Log.d(TAG, "No providers for ${sbn.packageName}")
            return
        }

        val extras = sbn.notification.extras ?: return
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: return

        Log.i(TAG, ">>> Text from ${sbn.packageName}: $text")

        for (provider in providers) {
            val parsed = provider.parseNotification(text)
            if (parsed == null) {
                Log.w(TAG, ">>> Provider ${provider.walletType} could NOT parse: $text")
                continue
            }
            Log.i(TAG, ">>> PARSED: sender=${parsed.senderName} amount=${parsed.amountSmallestUnit}")
            if (parsed.amountSmallestUnit > provider.maxAmount) {
                Log.w(TAG, "Rejecting ${provider.walletType}: amount exceeds max")
                continue
            }

            if (deduplicationManager.isDuplicate(text, provider.dedupHashWindowMs)) {
                Log.d(TAG, "Duplicate notification (hash), skipping")
                continue
            }
            if (deduplicationManager.isDuplicatePayment(
                    parsed.senderName, parsed.amountSmallestUnit,
                    provider.walletType, provider.dedupSenderAmountWindowMs
                )) {
                Log.d(TAG, "Duplicate payment (sender+amount), skipping")
                continue
            }

            val hash = deduplicationManager.computeHash(text)
            val notification = WalletNotificationEntity(
                walletType = provider.walletType,
                packageName = sbn.packageName,
                senderName = parsed.senderName.take(200),
                amount = parsed.amountSmallestUnit,
                currency = provider.currency,
                rawNotification = parsed.rawText.take(500),
                notificationHash = hash
            )

            val notifId = walletNotificationDao.insert(notification)
            Log.d(TAG, "Notification saved: ${provider.walletType} id=$notifId")

            paymentMatchingEngine.attemptMatch(
                notifId, provider.walletType, parsed.amountSmallestUnit, provider.currency
            )
            return // First successful parse wins
        }
    }
}
