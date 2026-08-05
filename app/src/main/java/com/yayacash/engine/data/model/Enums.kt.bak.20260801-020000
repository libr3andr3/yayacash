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

@Serializable
enum class WalletType(val displayName: String, val country: String) {
    YAPE("Yape", "PE"),
    PLIN("Plin", "PE"),
    NEQUI("Nequi", "CO"),
    DAVIPLATA("Daviplata", "CO"),
    MERCADOPAGO_MX("Mercado Pago", "MX"),
    CODI_DIMO("CoDi/DiMo", "MX"),
    PIX_NUBANK("PIX (Nubank)", "BR"),
    PIX_ITAU("PIX (Itau)", "BR"),
    PIX_BRADESCO("PIX (Bradesco)", "BR"),
    PIX_INTER("PIX (Inter)", "BR"),
    MERCADOPAGO_AR("Mercado Pago", "AR"),
    MERCADOPAGO_CL("Mercado Pago", "CL"),
    ZELLE("Zelle", "US"),
    WHATSAPP("WhatsApp", "GLOBAL"),
    INSTAGRAM("Instagram", "GLOBAL"),
    TELEGRAM("Telegram", "GLOBAL");

    val isPix: Boolean get() = name.startsWith("PIX_")
    val isMercadoPago: Boolean get() = name.startsWith("MERCADOPAGO_")

    /** Messenger channels carry payment CLAIMS (medium confidence); wallets carry PROOF. */
    val isMessenger: Boolean get() = this == WHATSAPP || this == INSTAGRAM || this == TELEGRAM
}

/** Confidence of a captured payment signal. Wallets = HIGH (bank confirms receipt). */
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

    /** Parse a raw string amount ("25.99" or "25,99") into smallest units without floating-point errors. */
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
