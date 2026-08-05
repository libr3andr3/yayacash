package com.yayacash.engine.wallet

import com.yayacash.engine.data.model.ChannelConfidence
import com.yayacash.engine.data.model.Currency

data class ParsedNotification(
    val senderName: String,
    val amountSmallestUnit: Long,
    val rawText: String,
    val currency: Currency? = null,
    val confidence: ChannelConfidence = ChannelConfidence.HIGH
)
