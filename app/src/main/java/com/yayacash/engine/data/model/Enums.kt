package com.yayacash.engine.data.model

import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
enum class PaymentIntentStatus {
    CREATED,
    PENDING,
    SUCCEEDED,
    FAILED,
    CANCELED,
    EXPIRED
}

/**
 * The wallets this build can read.
 *
 * Three, on purpose. Nequi, Daviplata, Mercado Pago and the four Pix banks were
 * written against notification formats nobody here has ever seen on a real
 * handset, and the backend's allowlist rejected half of them anyway. The
 * messenger "wallets" — WhatsApp, Instagram, Telegram — read chat messages
 * looking for somebody claiming to have paid, which is not a payment and has no
 * place in a payments terminal.
 *
 * Every name here is on the backend's allowlist, so anything this app can parse
 * is something the backend will accept.
 */
@Serializable
enum class WalletType(val displayName: String, val country: String) {
    YAPE("Yape", "PE"),
    PLIN("Plin", "PE"),
    ZELLE("Zelle", "US");
}

@Serializable
enum class ChannelConfidence {
    HIGH,
    MEDIUM,
    LOW
}

@Serializable
enum class Currency(val code: String, val symbol: String, val smallestUnitFactor: Int) {
    PEN("PEN", "S/", 100),
    COP("COP", "$", 100),
    MXN("MXN", "$", 100),
    BRL("BRL", "R$", 100),
    ARS("ARS", "$", 100),
    CLP("CLP", "$", 1),
    USD("USD", "$", 100);

    fun parseToSmallestUnit(raw: String): Long {
        val cleaned = raw.replace(",", ".").trim()
        return try {
            BigDecimal(cleaned)
                .multiply(BigDecimal(smallestUnitFactor.toLong()))
                .setScale(0, java.math.RoundingMode.HALF_UP)
                .toLong()
        } catch (_: NumberFormatException) {
            0L
        }
    }

    fun toSmallestUnit(displayAmount: Double): Long =
        parseToSmallestUnit(displayAmount.toString())

    fun toDisplayAmount(smallestUnit: Long): Double =
        smallestUnit.toDouble() / smallestUnitFactor

    companion object {
        @JvmStatic
        fun fromCode(code: String): Currency? = values().find { it.code == code.uppercase() }
    }
}

enum class DeliveryStatus {
    PENDING,
    DELIVERED,
    FAILED,
    EXHAUSTED
}
