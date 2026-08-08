package com.yayacash.engine.wallet.providers.usa

import com.yayacash.engine.data.model.Currency
import com.yayacash.engine.data.model.WalletType
import com.yayacash.engine.wallet.ParsedNotification
import com.yayacash.engine.wallet.WalletProvider
import javax.inject.Inject

/**
 * Zelle, as the sending bank chooses to word it.
 *
 * There is no Zelle notification format — every bank writes its own, so these
 * are the four shapes we have actually seen, ordered most specific first.
 *
 * A note on the patterns, because the previous ones could not match anything:
 * Kotlin raw strings process `$` templates but not backslash escapes, so `\\w`
 * is two literal backslashes rather than a word class, and an escaped `\$`
 * followed by a constant name silently swallowed the constant. Every literal
 * dollar sign below is written `[$]` — a one-character class needs no escape and
 * cannot be read as a template.
 */
class ZelleProvider @Inject constructor() : WalletProvider {

    override val walletType = WalletType.ZELLE
    override val currency = Currency.USD
    override val packageNames = setOf(
        "com.zellepay.zelle",
        "com.chase.sig.android",
        "com.infonow.bofa",
        "com.citi.citimobile",
        "com.wf.wellsfargomobile",
        "com.usaa.mobile.android.usaa",
        "com.konylabs.capitalone",
    )

    /** $10,000 in cents — above any consumer Zelle daily limit. */
    override val maxAmount = 1_000_000L

    companion object {
        /** Digits with optional thousands separators and up to two decimals. */
        private const val AMOUNT = """([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""

        /** "John Smith sent you $25.00" — name first, then amount. */
        private val SENT_YOU = Regex(
            """(.+?)\s+sent\s+you\s+[$]?$AMOUNT""",
            RegexOption.IGNORE_CASE
        )

        /** "You received $25.00 from John Smith" — amount first. */
        private val RECEIVED_FROM = Regex(
            """you\s+received\s+[$]?$AMOUNT\s+from\s+(.+)""",
            RegexOption.IGNORE_CASE
        )

        /** "$25.00 sent by John Smith" / "$25.00 was sent to you by John Smith" */
        private val SENT_BY = Regex(
            """[$]$AMOUNT\s+(?:was\s+)?sent\s+(?:to\s+you\s+)?by\s+(.+)""",
            RegexOption.IGNORE_CASE
        )

        /** "Zelle: $40.00 from bob@example.com" */
        private val ZELLE_FROM = Regex(
            """zelle[^0-9]{0,20}[$]?$AMOUNT\s+from\s+(.+)""",
            RegexOption.IGNORE_CASE
        )

        /** Amount in group 1, sender in group 2. */
        private val AMOUNT_FIRST = listOf(RECEIVED_FROM, SENT_BY, ZELLE_FROM)

        /** Sender in group 1, amount in group 2. */
        private val SENDER_FIRST = listOf(SENT_YOU)

        /** Trailing noise banks append after the name. */
        private val NAME_TAIL = Regex(
            """\s+(?:via|using|on|with|through)\s+zelle.*$|[.!\s]+$""",
            RegexOption.IGNORE_CASE
        )
    }

    override fun parseNotification(text: String): ParsedNotification? {
        val trimmed = text.trim()

        for (pattern in AMOUNT_FIRST) {
            val match = pattern.find(trimmed) ?: continue
            val amount = parseAmount(match.groupValues[1]) ?: continue
            val name = cleanName(match.groupValues[2]) ?: continue
            return ParsedNotification(name, amount, trimmed)
        }

        for (pattern in SENDER_FIRST) {
            val match = pattern.find(trimmed) ?: continue
            val name = cleanName(match.groupValues[1]) ?: continue
            val amount = parseAmount(match.groupValues[2]) ?: continue
            return ParsedNotification(name, amount, trimmed)
        }

        return null
    }

    /** Cents, or null when the text parsed to nothing worth acting on. */
    private fun parseAmount(raw: String): Long? =
        currency.parseToSmallestUnit(raw.replace(",", "")).takeIf { it > 0 }

    private fun cleanName(raw: String): String? =
        raw.replace(NAME_TAIL, "").trim().take(80).takeIf { it.isNotBlank() }

    override fun generatePaymentLink(amountSmallestUnit: Long, recipientId: String): String? {
        val dollars = currency.toDisplayAmount(amountSmallestUnit)
        return "zelle://pay?email=$recipientId&amount=${"%.2f".format(dollars)}"
    }

    override fun generateQrData(amountSmallestUnit: Long, recipientId: String): String? {
        val dollars = currency.toDisplayAmount(amountSmallestUnit)
        return "zelle:$recipientId:${"%.2f".format(dollars)}"
    }
}
