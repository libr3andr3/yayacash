package com.yayacash.engine.wallet

import com.yayacash.engine.data.model.ChannelConfidence
import com.yayacash.engine.data.model.Currency

data class ParsedNotification(
    val senderName: String,
    val amountSmallestUnit: Long,
    val rawText: String,
    /** Detected currency — when null the provider's default currency is used. */
    val currency: Currency? = null,
    /** Wallets (bank receipt) = HIGH. Messengers (customer claim) = MEDIUM. */
    val confidence: ChannelConfidence = ChannelConfidence.HIGH
)
