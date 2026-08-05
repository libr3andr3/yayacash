package com.yayacash.engine.wallet.providers.usa

import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.wallet.ParsedNotification
import com.yayacash.engine.wallet.WalletProvider
import com.yayacash.engine.wallet.PaymentParser
import javax.inject.Inject

class ZelleProvider @Inject constructor() : WalletProvider {

    override val walletType = WalletType.ZELLE
    override val currency = Currency.USD
    override val packageNames = setOf(
        "com.electronicclearingservice.zelle",
        "com.chase.sig.android",
        "com.bankofamerica.digitalwallet",
        "com.citi.citibank",
        "com.wellsfargo.payments",
        "us.morganstanley.rs.app"
    )
    override val maxAmount = 1_000_000L

    companion object {
        private const val AMOUNT_PATTERN = """\$?([0-9,]+(?:\.[0-9]{1,2})?)"""

        private val PATTERN_EMAIL_SENDER = Regex(
            """([\\w.-]+@[\\w.-]+)\s+s[eé]?nt\s+(?:you|a ti)?\s*\$?\$AMOUNT_PATTERN""",
            RegexOption.IGNORE_CASE
        )
        private val PATTERN_SENT_TO_YOU = Regex(
            """(.+?)\s+s[eé]?nt\s+(?:you|te|a ti)\s+\$?\$AMOUNT_PATTERN""",
            RegexOption.IGNORE_CASE
        )
        private val PATTERN_RECEIVED_FROM = Regex(
            """(?:you received|recibiste)\s+\$?\$AMOUNT_PATTERN\s+(?:from|de)\s+(.+)""",
            RegexOption.IGNORE_CASE
        )
        private val PATTERN_AMOUNT_SENT_BY = Regex(
            """\$\$AMOUNT_PATTERN\s+sent\s+(?:by|por)\s+(.+)""",
            RegexOption.IGNORE_CASE
        )
        private val PATTERN_ZELLE_TRANSFER = Regex(
            """zelle:\s*\$?\$AMOUNT_PATTERN\s+from\s+(.+)""",
            RegexOption.IGNORE_CASE
        )
    }

    private val parsers = listOf(
        { text: String -> PATTERN_EMAIL_SENDER.find(text.trim()) },
        { text: String -> PATTERN_SENT_TO_YOU.find(text.trim()) },
        { text: String -> PATTERN_RECEIVED_FROM.find(text.trim()) },
        { text: String -> PATTERN_AMOUNT_SENT_BY.find(text.trim()) },
        { text: String -> PATTERN_ZELLE_TRANSFER.find(text.trim()) },
    )

    override fun parseNotification(text: String): ParsedNotification? {
        for (parser in parsers) {
            val match = parser(text) ?: continue
            
            val name = match.groupValues.lastOrNull { v ->
                v.isNotEmpty() && v.all { c -> c.isLetterOrDigit() || c == '.' || c == '@' || c == '-' || c == '\'' || c == ' ' }
            }?.trim()
            
            val amountStr = match.groupValues.firstOrNull { v ->
                v.matches(Regex("""[0-9,]+(?:\.[0-9]{1,2})?"""))
            } ?: continue

            if (name.isNullOrBlank()) continue

            val amountInCents = currency.parseToSmallestUnit(amountStr.replace(",", ""))
            if (amountInCents <= 0) continue

            return ParsedNotification(name, amountInCents, text)
        }
        return null
    }

    override fun generatePaymentLink(amountSmallestUnit: Long, recipientId: String): String? {
        val dollars = currency.toDisplayAmount(amountSmallestUnit)
        return "zelle://pay?email=$recipientId&amount=${"$%.2f".format(dollars)}"
    }

    override fun generateQrData(amountSmallestUnit: Long, recipientId: String): String? {
        val dollars = currency.toDisplayAmount(amountSmallestUnit)
        return "zelle:$recipientId:${"$%.2f".format(dollars)}"
    }
}
