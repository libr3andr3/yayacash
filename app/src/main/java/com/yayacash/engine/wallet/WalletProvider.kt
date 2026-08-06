package com.yayacash.engine.wallet

import com.yayacash.engine.data.model.ChannelConfidence
import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletType

interface WalletProvider {
    val walletType: WalletType
    val currency: Currency
    val packageNames: Set<String>
    val maxAmount: Long

    val dedupHashWindowMs: Long get() = 60_000L
    val dedupSenderAmountWindowMs: Long get() = 120_000L

    val confidence: ChannelConfidence get() = ChannelConfidence.HIGH

    fun parseNotification(text: String): ParsedNotification?
    fun generatePaymentLink(amountSmallestUnit: Long, recipientId: String): String?
    fun generateQrData(amountSmallestUnit: Long, recipientId: String): String?
}
