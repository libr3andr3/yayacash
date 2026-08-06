package com.yayacash.engine.notification

import android.app.Notification
import android.service.notification.StatusBarNotification
import android.util.Log
import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.data.model.WalletNotificationEntity
import com.yayacash.engine.engine.PaymentMatchingEngine
import com.yayacash.engine.hooks.AutoHookManager
import com.yayacash.engine.wallet.WalletRegistry
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationRouter @Inject constructor(
    private val walletRegistry: WalletRegistry,
    private val deduplicationManager: DeduplicationManager,
    private val walletNotificationDao: WalletNotificationDao,
    private val paymentMatchingEngine: PaymentMatchingEngine,
    private val hookManager: AutoHookManager,
) {
    companion object { private const val TAG = "NotificationRouter" }

    /**
     * @param replay true when this notification was read out of the shade on
     *   listener connect rather than delivered fresh. Those can be replayed many
     *   times over a notification's life, so the duplicate check ignores its time
     *   window and asks whether we ever handled this text before.
     */
    suspend fun route(sbn: StatusBarNotification, replay: Boolean = false) {
        // Always process hooks — notifications with or without wallet providers
        try { hookManager.processNotification(sbn) } catch (e: Exception) { Log.w(TAG, "Hook error", e) }

        val providers = walletRegistry.getByPackage(sbn.packageName)
        if (providers.isEmpty()) { Log.d(TAG, "No providers for ${sbn.packageName}"); return }

        val extras = sbn.notification.extras ?: return
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: run {
                Log.w(TAG, "DROPPED ${sbn.packageName}: wallet notification carried no text")
                return
            }

        Log.i(TAG, ">>> Text from ${sbn.packageName}: $text")

        // Every exit below used to be a silent `continue`. When a real Yape went
        // missing in the field there was no way to tell which filter ate it, so
        // each one now says so by name.
        for (provider in providers) {
            val parsed = provider.parseNotification(text) ?: run {
                Log.w(TAG, "DROPPED ${provider.walletType}: no pattern matched '$text'")
                null
            } ?: continue

            if (parsed.amountSmallestUnit > provider.maxAmount) {
                Log.w(TAG, "DROPPED ${provider.walletType}: amount ${parsed.amountSmallestUnit} over max ${provider.maxAmount}")
                continue
            }
            val hashWindow =
                if (replay) DeduplicationManager.FOREVER else provider.dedupHashWindowMs
            if (deduplicationManager.isDuplicate(text, hashWindow)) {
                Log.w(TAG, "DROPPED ${provider.walletType}: identical text already handled" +
                    if (replay) " (replay of a notification still in the shade)"
                    else " within ${provider.dedupHashWindowMs}ms — a repost, not a new payment")
                continue
            }
            if (deduplicationManager.isDuplicatePayment(parsed.senderName, parsed.amountSmallestUnit, provider.walletType, provider.dedupSenderAmountWindowMs)) {
                Log.w(TAG, "DROPPED ${provider.walletType}: ${parsed.senderName} already paid ${parsed.amountSmallestUnit} within ${provider.dedupSenderAmountWindowMs}ms")
                continue
            }

            val hash = deduplicationManager.computeHash(text)
            val notifId = walletNotificationDao.insert(WalletNotificationEntity(
                walletType = provider.walletType, packageName = sbn.packageName,
                senderName = parsed.senderName.take(200), amount = parsed.amountSmallestUnit,
                currency = provider.currency, rawNotification = parsed.rawText.take(500),
                notificationHash = hash
            ))
            paymentMatchingEngine.attemptMatch(notifId, provider.walletType, parsed.amountSmallestUnit, provider.currency)
            return
        }
    }
}
