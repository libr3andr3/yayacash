package com.yayacash.engine.engine

import android.util.Log
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.data.local.db.PaymentIntentDao
import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.PaymentIntentStatus
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.data.model.WebhookEventType
import com.yayacash.engine.webhook.WebhookDispatcher
import com.yayacash.engine.yayacash.YayaCashClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PaymentMatchingEngine @Inject constructor(
    private val intentDao: PaymentIntentDao,
    private val notificationDao: WalletNotificationDao,
    private val webhookDispatcher: WebhookDispatcher,
    private val yayaCashClient: YayaCashClient,
    private val settings: SettingsRepository,
) {
    companion object {
        private const val TAG = "PaymentMatchingEngine"
    }

    /**
     * Attempts to match a captured wallet notification against pending payment intents.
     *
     * Strategy (from yape-matcher.ts):
     * - Filter intents by: walletType + amount + status in (CREATED, PENDING) + not expired
     * - Single match -> auto-confirm
     * - Zero matches -> notification stays unmatched
     * - Multiple matches -> ambiguous, leave as pending
     */
    suspend fun attemptMatch(
        notificationId: Long,
        walletType: WalletType,
        amountSmallestUnit: Long,
        currency: Currency
    ) {
        val now = System.currentTimeMillis()
        val candidates = intentDao.findMatchingIntents(
            walletType = walletType,
            amount = amountSmallestUnit,
            now = now
        )

        when (candidates.size) {
            1 -> {
                val intent = candidates[0]
                val notif = notificationDao.getById(notificationId)

                intentDao.confirmIntent(
                    id = intent.id,
                    notificationId = notificationId,
                    senderName = notif?.senderName,
                    succeededAt = now
                )
                notificationDao.markMatched(notificationId, intent.id)

                Log.i(TAG, "Payment matched: intent=${intent.id} notification=$notificationId")

                webhookDispatcher.dispatch(
                    WebhookEventType.PAYMENT_INTENT_SUCCEEDED,
                    intent.copy(
                        status = PaymentIntentStatus.SUCCEEDED,
                        matchedNotificationId = notificationId,
                        senderName = notif?.senderName,
                        succeededAt = now,
                        updatedAt = now
                    )
                )

                // Forward to yaya.cash if enrolled
                forwardToYayaCash(
                    amount = amountSmallestUnit,
                    currency = currency,
                    wallet = walletType,
                    senderName = notif?.senderName,
                    description = intent.description,
                    clientReferenceId = intent.clientReferenceId
                )
            }
            0 -> {
                Log.d(TAG, "No matching intent for $walletType amount=$amountSmallestUnit")
            }
            else -> {
                Log.w(TAG, "Ambiguous: ${candidates.size} intents match $walletType amount=$amountSmallestUnit")
            }
        }
    }

    private fun forwardToYayaCash(
        amount: Long,
        currency: Currency,
        wallet: WalletType,
        senderName: String?,
        description: String?,
        clientReferenceId: String?,
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val cfg = settings.currentYayaCashConfig()
                if (!cfg.isEnrolled) {
                    Log.d(TAG, "Not enrolled with yaya.cash, skipping forward")
                    return@launch
                }
                val result = yayaCashClient.notifyPayment(
                    baseUrl = cfg.url,
                    apiKey = cfg.apiKey,
                    amount = amount,
                    currency = currency.code,
                    wallet = wallet.name,
                    senderName = senderName,
                    description = description,
                    clientReferenceId = clientReferenceId,
                )
                result.onSuccess { resp ->
                    Log.i(TAG, "Forwarded to yaya.cash: paymentId=${resp.id} status=${resp.status}" +
                        if (resp.session != null) " session=${resp.session.id}" else "")
                }.onFailure { e ->
                    Log.e(TAG, "Failed to forward payment to yaya.cash", e)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error forwarding to yaya.cash", e)
            }
        }
    }
}
