package com.yayacash.engine.wallet.providers.messaging

import com.yayacash.engine.data.model.ChannelConfidence
import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.wallet.ParsedNotification
import com.yayacash.engine.wallet.WalletProvider

/**
 * Base for messenger apps (WhatsApp, Instagram, Telegram…).
 *
 * These notifications carry payment CONFIRMATION CLAIMS from the customer
 * ("ya te pagué 5 soles", "listo el pago") — medium confidence, no bank proof.
 * The engine correlates a claim with the wallet receipt (high confidence) before
 * confirming anything. Omnichannel: customers confirm on whatever app they like,
 * the wallet proves the money moved.
 */
abstract class MessengerConfirmationProvider : WalletProvider {

    abstract override val walletType: WalletType
    abstract override val packageNames: Set<String>

    override val confidence = ChannelConfidence.MEDIUM

    /** Currency is resolved per message; this is only a fallback for display. */
    override val currency: Currency = Currency.USD

    /** Cap on claimed amounts (500k smallest units ≈ $5,000 / S/ 5,000). */
    override val maxAmount: Long = 500_000L

    override fun generatePaymentLink(amountSmallestUnit: Long, recipientId: String): String? = null
    override fun generateQrData(amountSmallestUnit: Long, recipientId: String): String? = null

    override fun parseNotification(text: String): ParsedNotification? {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return null
        // Must contain a payment-confirmation keyword ("pagué", "paid", "listo el pago"…)
        if (!KEYWORDS.any { trimmed.contains(it, ignoreCase = true) }) return null

        var currency: Currency = Currency.USD
        var amountRaw: String? = null
        for ((pattern, cur) in AMOUNT_PATTERNS) {
            val m = pattern.find(trimmed)
            if (m != null) {
                amountRaw = m.groupValues[1]
                currency = cur
                break // first (most specific) currency pattern wins
            }
        }
        if (amountRaw == null) return null

        // "1,500.00" -> "1500.00" (thousands separator); "25,99" stays for parseToSmallestUnit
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
        /** "Name: message" — the notification title from messengers usually carries the sender. */
        private val SENDER_PREFIX = Regex("""^\s*([^:\n]{2,60}?)\s*:\s*(.+)$""")

        private val KEYWORDS = listOf(
            // es
            "pague", "pagué", "pago", "pagado", "pagar", "listo", "hecho", "transferi", "transferí",
            "transferencia", "transferido", "envié", "envie", "enviado", "deposite", "deposité",
            "depositado", "ya te", "te pague", "te pagué", "ya pague", "ya pagué", "pague por",
            // pt
            "paguei", "pagou", "feito", "enviei", "depositei",
            // en
            "paid", "done", "sent", "payment", "transferred",
            // fr
            "payé", "paye", "envoyé", "reglé", "regle"
        )

        /** Currency detection — symbol/word before the amount, then word after. Order matters (S/ before $). */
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
