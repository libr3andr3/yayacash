package com.yayacash.engine.wallet.providers.peru

import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.wallet.ParsedNotification
import com.yayacash.engine.wallet.WalletProvider
import javax.inject.Inject

class PlinProvider @Inject constructor() : WalletProvider {

    override val walletType = WalletType.PLIN
    override val currency = Currency.PEN
    override val packageNames = setOf(
        "com.bcp.bcp21",
        "com.interbank.mobilebanking",
        "pe.com.scotiabank.blaze",
        "com.bbva.nxt_peru"
    )
    override val maxAmount = 500_000_00L

    companion object {
        private const val AMOUNT = """S/\.?\s*([0-9,]+\.?[0-9]*)"""

        private val PATTERN_RECIBISTE_PLIN = Regex(
            """[Rr]ecibiste\s+$AMOUNT\s+de\s+(.+?)(?:\s+(?:via|por|mediante)\s+[Pp][Ll][Ii][Nn])?$""",
            RegexOption.IGNORE_CASE
        )
        private val PATTERN_TE_ENVIARON_PLIN = Regex(
            """(.+?)\s+te\s+envio\s+$AMOUNT\s+(?:por|via)\s+[Pp][Ll][Ii][Nn]""",
            RegexOption.IGNORE_CASE
        )
        private val PATTERN_PLIN_RECIBIDO = Regex(
            """[Pp][Ll][Ii][Nn]\s+recibido:?\s+$AMOUNT\s+de\s+(.+)""",
            RegexOption.IGNORE_CASE
        )
        private val PATTERN_GENERIC_PLIN = Regex(
            """(.+?)\s+te\s+(?:envio|hizo|transfiri[oó])\s+$AMOUNT""",
            RegexOption.IGNORE_CASE
        )
    }

    override fun parseNotification(text: String): ParsedNotification? {
        val trimmed = text.trim()
        val looksLikePlin = trimmed.contains("PLIN", ignoreCase = true) ||
            trimmed.contains("plin", ignoreCase = true)

        for (pattern in listOf(PATTERN_RECIBISTE_PLIN, PATTERN_PLIN_RECIBIDO)) {
            pattern.find(trimmed)?.let { match ->
                val amount = parseAmount(match.groupValues[1]) ?: return@let
                val name = match.groupValues[2].trim()
                if (name.isBlank() || amount <= 0) return@let
                return ParsedNotification(name, currency.toSmallestUnit(amount), rawText = trimmed)
            }
        }

        if (looksLikePlin) {
            for (pattern in listOf(PATTERN_TE_ENVIARON_PLIN, PATTERN_GENERIC_PLIN)) {
                pattern.find(trimmed)?.let { match ->
                    val name = match.groupValues[1].trim()
                    val amount = parseAmount(match.groupValues[2]) ?: return@let
                    if (name.isBlank() || amount <= 0) return@let
                    return ParsedNotification(name, currency.toSmallestUnit(amount), rawText = trimmed)
                }
            }
        }

        return null
    }

    private fun parseAmount(raw: String): Double? =
        raw.replace(",", "").toDoubleOrNull()

    override fun generatePaymentLink(amountSmallestUnit: Long, recipientId: String): String? = null

    override fun generateQrData(amountSmallestUnit: Long, recipientId: String): String? = null
}
