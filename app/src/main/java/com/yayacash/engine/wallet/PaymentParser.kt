package com.yayacash.engine.wallet

import com.yayacash.engine.data.model.Currency
import java.math.BigDecimal

interface PaymentParser {
    fun parse(rawText: String): ParsedNotification?
}

object ParserUtil {

    fun extractSender(text: String, amountMatchIndex: Int = 0): String? {
        val cleaned = text.trim()
        val words = cleaned.split(Regex("\\s+"))
            .filter { it.length > 1 && it.all { c -> c.isLetterOrDigit() || c == '\'' || c == '-' } }
        
        if (words.isEmpty()) return null
        return when {
            words.size >= 2 -> words.takeLast(2).joinToString(" ")
            else -> words.first()
        }
    }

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
