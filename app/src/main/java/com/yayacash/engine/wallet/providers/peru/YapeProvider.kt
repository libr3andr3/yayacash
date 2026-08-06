package com.yayacash.engine.wallet.providers.peru

import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.wallet.ParsedNotification
import com.yayacash.engine.wallet.WalletProvider
import javax.inject.Inject

class YapeProvider @Inject constructor() : WalletProvider {

    override val walletType = WalletType.YAPE
    override val currency = Currency.PEN
    override val packageNames = setOf("com.bcp.innovacxion.yapeapp")
    override val maxAmount = 500_000_00L

    /**
     * Off, deliberately.
     *
     * Yape puts a different security code in every notification, so the text hash
     * already tells two genuine payments apart — which is the only thing dedup is
     * for. Leaving the sender+amount guard on threw away real money: the same
     * customer buying twice from a vending machine inside two minutes, or anyone
     * testing with repeated S/1 payments, silently lost every payment after the
     * first. Observed in the field on 2026-08-06.
     */
    override val dedupSenderAmountWindowMs = 0L

    companion object {
        private const val AMOUNT = """S/\.?\s*([0-9,]+(?:\.[0-9]{1,2})?)"""

        private val PATTERN_TE_ENVIO = Regex("""(.+?)\s+te\s+envio\s+$AMOUNT""", RegexOption.IGNORE_CASE)
        private val PATTERN_RECIBISTE = Regex("""Recibiste\s+de\s+(.+?)\s+por\s+$AMOUNT""", RegexOption.IGNORE_CASE)
        private val PATTERN_TE_HAN_ENVIADO = Regex("""(.+?)\s+te\s+ha[ns]?\s+enviado\s+$AMOUNT""", RegexOption.IGNORE_CASE)
        private val PATTERN_HAS_RECIBIDO = Regex("""Has\s+recibido\s+$AMOUNT\s+de\s+(.+)""", RegexOption.IGNORE_CASE)
        private val PATTERN_TE_YAPEO = Regex("""(.+?)\s+te\s+yapeo\s+$AMOUNT""", RegexOption.IGNORE_CASE)
        private val PATTERN_TE_ENVIO_PAGO = Regex("""(.+?)\s+te\s+envi[oó]\s+un\s+pago\s+por\s+$AMOUNT""", RegexOption.IGNORE_CASE)

        private val NORMAL_PATTERNS = listOf(PATTERN_TE_ENVIO, PATTERN_RECIBISTE, PATTERN_TE_HAN_ENVIADO, PATTERN_TE_YAPEO, PATTERN_TE_ENVIO_PAGO)
        private val SWAPPED_PATTERNS = listOf(PATTERN_HAS_RECIBIDO)
    }

    override fun parseNotification(text: String): ParsedNotification? {
        val trimmed = text.trim()

        for (pattern in NORMAL_PATTERNS) {
            pattern.find(trimmed)?.let { match ->
                return extractNormal(match, trimmed)
            }
        }

        for (pattern in SWAPPED_PATTERNS) {
            pattern.find(trimmed)?.let { match ->
                return extractSwapped(match, trimmed)
            }
        }

        return null
    }

    private fun extractNormal(match: MatchResult, rawText: String): ParsedNotification? {
        val name = match.groupValues[1].trim()
        val amount = parseAmount(match.groupValues[2]) ?: return null
        if (name.isBlank() || amount <= 0) return null
        return ParsedNotification(name, currency.toSmallestUnit(amount), rawText)
    }

    private fun extractSwapped(match: MatchResult, rawText: String): ParsedNotification? {
        val amount = parseAmount(match.groupValues[1]) ?: return null
        val name = match.groupValues[2].trim()
        if (name.isBlank() || amount <= 0) return null
        return ParsedNotification(name, currency.toSmallestUnit(amount), rawText)
    }

    private fun parseAmount(raw: String): Double? =
        raw.replace(",", "").toDoubleOrNull()

    override fun generatePaymentLink(amountSmallestUnit: Long, recipientId: String): String? {
        val soles = currency.toDisplayAmount(amountSmallestUnit)
        return "yape://pay?phone=$recipientId&amount=${"%.2f".format(soles)}"
    }

    override fun generateQrData(amountSmallestUnit: Long, recipientId: String): String? {
        val soles = currency.toDisplayAmount(amountSmallestUnit)
        return "yape:$recipientId:${"%.2f".format(soles)}"
    }
}
