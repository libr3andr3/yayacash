package com.yayacash.engine.wallet.providers.messaging

import com.yayacash.engine.data.model.ChannelConfidence
import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.wallet.ParsedNotification
import com.yayacash.engine.wallet.WalletProvider

abstract class MessengerConfirmationProvider : WalletProvider {

    abstract override val walletType: WalletType
    abstract override val packageNames: Set<String>

    override val confidence = ChannelConfidence.MEDIUM

    override val currency: Currency = Currency.USD

    override val maxAmount: Long = 500_000L

    override fun generatePaymentLink(amountSmallestUnit: Long, recipientId: String): String? = null
    override fun generateQrData(amountSmallestUnit: Long, recipientId: String): String? = null

    override fun parseNotification(text: String): ParsedNotification? {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return null
        if (!KEYWORDS.any { trimmed.contains(it, ignoreCase = true) }) return null

        var currency: Currency = Currency.USD
        var amountRaw: String? = null
        for ((pattern, cur) in AMOUNT_PATTERNS) {
            val m = pattern.find(trimmed)
            if (m != null) {
                amountRaw = m.groupValues[1]
                currency = cur
                break
            }
        }
        if (amountRaw == null) return null

        val normalized = if (amountRaw.contains(",") && amountRaw.contains(".")) {
            amountRaw.replace(",", "")
        } else amountRaw
        val amount = currency.parseToSmallestUnit(normalized)
        if (amount <= 0) return null

        val sender = SENDER_PREFIX.find(trimmed)?.groupValues?.get(1)?.trim()?.take(80) ?: "Mensaje"

        return ParsedNotification(
            senderName = sender,
            amountSmallestUnit = amount,
            rawText = trimmed,
            currency = currency,
            confidence = ChannelConfidence.MEDIUM
        )
    }

    companion object {
        private val SENDER_PREFIX = Regex("""^\s*([^:\n]{2,60}?)\s*:\s*(.+)$""")

        private val KEYWORDS = listOf(
            "pague", "pagué", "pago", "pagado", "pagar", "listo", "hecho", "transferi", "transferí",
            "transferencia", "transferido", "envié", "envie", "enviado", "deposite", "deposité",
            "depositado", "ya te", "te pague", "te pagué", "ya pague", "ya pagué", "pague por",
            "paguei", "pagou", "feito", "enviei", "depositei",
            "paid", "done", "sent", "payment", "transferred",
            "payé", "paye", "envoyé", "reglé", "regle"
        )

        private val AMOUNT_PATTERNS = listOf(
            Regex("""S/\s*([0-9][0-9.,]*)""") to Currency.PEN,
            Regex("""S\.\s*([0-9][0-9.,]*)""") to Currency.PEN,
            Regex("""([0-9][0-9.,]*)\s*soles""", RegexOption.IGNORE_CASE) to Currency.PEN,
            Regex("""R\$\s*([0-9][0-9.,]*)""") to Currency.BRL,
            Regex("""([0-9][0-9.,]*)\s*reais""", RegexOption.IGNORE_CASE) to Currency.BRL,
            Regex("""\$\s*([0-9][0-9.,]*)""") to Currency.USD,
            Regex("""([0-9][0-9.,]*)\s*(dólares|dolares|dollars|usd)""", RegexOption.IGNORE_CASE) to Currency.USD,
        )
    }
}
