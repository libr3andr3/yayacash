package com.yayacash.engine.engine

import android.util.Log
import com.yayacash.engine.data.datastore.SettingsRepository
import com.yayacash.engine.data.local.db.PaymentIntentDao
import com.yayacash.engine.data.local.db.WalletNotificationDao
import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.server.dto.WalletPaymentResponse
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
                // The normal case in the field: the machine carries a static
                // printed QR, so nothing created an intent for this customer.
                // The money is still real and the machine still has to open.
                Log.i(TAG, "Unmatched payment (no intent): $walletType amount=$amountSmallestUnit — forwarding anyway")
                announceUnmatched(
                    notificationId, walletType, amountSmallestUnit, currency,
                    reason = "no_intent"
                )
            }
            else -> {
                // Two intents for the same amount. We cannot say which one this
                // pays, so we confirm neither — but we must not swallow it.
                Log.w(TAG, "Ambiguous: ${candidates.size} intents match $walletType amount=$amountSmallestUnit — forwarding unmatched")
                announceUnmatched(
                    notificationId, walletType, amountSmallestUnit, currency,
                    reason = "ambiguous_intents"
                )
            }
        }
    }

    /**
     * Tell the world about a payment no intent claimed: webhook out, and forward
     * to yaya.cash so it can unlock a machine. Same money, same urgency — the
     * only thing missing is a local intent to mark succeeded.
     */
    private suspend fun announceUnmatched(
        notificationId: Long,
        walletType: WalletType,
        amountSmallestUnit: Long,
        currency: Currency,
        reason: String,
    ) {
        val notif = notificationDao.getById(notificationId)

        try {
            webhookDispatcher.dispatchWalletPayment(
                WalletPaymentResponse(
                    notificationId = notificationId,
                    amount = amountSmallestUnit,
                    currency = currency.code,
                    wallet = walletType.name,
                    senderName = notif?.senderName,
                    reason = reason,
                    receivedAt = System.currentTimeMillis(),
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch payment.received webhook", e)
        }

        forwardToYayaCash(
            amount = amountSmallestUnit,
            currency = currency,
            wallet = walletType,
            senderName = notif?.senderName,
            description = null,
            clientReferenceId = null,
        )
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
