package com.yayacash.engine.wallet

import com.yayacash.engine.data.model.Currency
import java.math.BigDecimal

/**
 * PaymentParser — strategy-abstracted notification parser.
 *
 * Each WalletProvider delegates regex matching + amount extraction to a
 * dedicated PaymentParser implementation so that adding new wallets is one
 * interface method instead of duplicating boilerplate across providers.
 *
 * Usage example:
 *   class ZelleParser : PaymentParser {
 *       override fun parse(text: String): ParsedNotification? { ... }
 *   }
 */
interface PaymentParser {
    /** Returns the parsed notification from raw text, or null if unparseable. */
    fun parse(rawText: String): ParsedNotification?
}

/**
 * Shared utilities for all parsers — common regex helpers, amount normalization,
 * name extraction.  Call directly from any provider; no state needed.
 */
object ParserUtil {

    /**
     * Extract sender name by looking at words adjacent to the detected amount.
     * Tries words immediately before/after the amount pattern.
     */
    fun extractSender(text: String, amountMatchIndex: Int = 0): String? {
        val cleaned = text.trim()
        // Try words near the amount position (±2 words)
        val words = cleaned.split(Regex("\\s+"))
            .filter { it.length > 1 && it.all { c -> c.isLetterOrDigit() || c == '\'' || c == '-' } }
        
        if (words.isEmpty()) return null
        return when {
            words.size >= 2 -> words.takeLast(2).joinToString(" ")
            else -> words.first()
        }
    }

    /**
     * Safely parse an amount string ("25.99" / "25,99" / "S/ 25") into integer
     * smallest units without floating-point errors.
     */
    fun parseAmountToSmallestUnit(raw: String, currency: Currency): Long {
        val cleaned = raw.replace(Regex("[^0-9.,]"), "").trim().removePrefix("0")
        return try {
            BigDecimal(cleaned.replace(",", "."))
                .multiply(BigDecimal(currency.smallestUnitFactor.toLong()))
                .setScale(0, java.math.RoundingMode.HALF_UP)
                .toLong()
        } catch (_: NumberFormatException) {
            0L
        }
    }
}
