package com.yayacash.engine.wallet.providers.peru

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Strings captured off a real handset, verbatim.
 *
 * Every synthetic case in [YapeProviderTest] passed while a real payment was
 * being missed in the field, so anything Yape actually sent belongs here rather
 * than paraphrased. Note what the real format carries that the invented ones did
 * not: an accented "envió", a truncated sender ending in `*`, a whole-soles
 * amount whose trailing "." is sentence punctuation rather than a decimal point,
 * and a trailing security code that differs on every payment.
 */
class YapeProviderRealWorldTest {

    private val provider = YapeProvider()

    @Test
    fun `real notification with security code suffix`() {
        val parsed = provider.parseNotification(
            "Yafhers Men* te envió un pago por S/ 1. El cód. de seguridad es: 243"
        )
        assertNotNull("did not parse the real Yape notification", parsed)
        assertEquals("Yafhers Men*", parsed!!.senderName)
        assertEquals(100L, parsed.amountSmallestUnit)
    }

    @Test
    fun `security code digits are not mistaken for the amount`() {
        val parsed = provider.parseNotification(
            "Ana Lopez* te envió un pago por S/ 2. El cód. de seguridad es: 981"
        )
        assertNotNull(parsed)
        assertEquals(200L, parsed!!.amountSmallestUnit)
    }

    @Test
    fun `decimal amount with security code`() {
        val parsed = provider.parseNotification(
            "Carlos R* te envió un pago por S/ 3.50. El cód. de seguridad es: 007"
        )
        assertNotNull(parsed)
        assertEquals("Carlos R*", parsed!!.senderName)
        assertEquals(350L, parsed.amountSmallestUnit)
    }

    /**
     * The security code makes each genuine payment unique, which is exactly why
     * Yape turns the sender+amount dedup off — two of these are two payments.
     */
    @Test
    fun `same sender and amount differ by security code`() {
        val first = provider.parseNotification(
            "Yafhers Men* te envió un pago por S/ 1. El cód. de seguridad es: 243"
        )
        val second = provider.parseNotification(
            "Yafhers Men* te envió un pago por S/ 1. El cód. de seguridad es: 512"
        )
        assertNotNull(first); assertNotNull(second)
        assertEquals(first!!.amountSmallestUnit, second!!.amountSmallestUnit)
        assertEquals(0L, provider.dedupSenderAmountWindowMs)
    }
}
