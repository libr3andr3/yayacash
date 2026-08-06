package com.yayacash.engine.wallet.providers.messaging

import com.yayacash.engine.data.model.ChannelConfidence
import com.yayacash.engine.data.model.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WhatsAppProviderTest {

    private val provider = WhatsAppProvider()

    @Test
    fun `pague con soles - es`() {
        val parsed = provider.parseNotification("Juan Perez: ya te pagué 5 soles ✅")
        assertNotNull(parsed)
        assertEquals("Juan Perez", parsed!!.senderName)
        assertEquals(500L, parsed.amountSmallestUnit)
        assertEquals(Currency.PEN, parsed.currency)
        assertEquals(ChannelConfidence.MEDIUM, parsed.confidence)
    }

    @Test
    fun `listo el pago con S slash`() {
        val parsed = provider.parseNotification("Maria Gomez: listo el pago por S/ 25.50")
        assertNotNull(parsed)
        assertEquals("Maria Gomez", parsed!!.senderName)
        assertEquals(2550L, parsed.amountSmallestUnit)
        assertEquals(Currency.PEN, parsed.currency)
    }

    @Test
    fun `paid in dollars`() {
        val parsed = provider.parseNotification("Carlos: I paid $12.50")
        assertNotNull(parsed)
        assertEquals("Carlos", parsed!!.senderName)
        assertEquals(1250L, parsed.amountSmallestUnit)
        assertEquals(Currency.USD, parsed.currency)
    }

    @Test
    fun `paid in reais`() {
        val parsed = provider.parseNotification("Ana: paguei R$ 30,00")
        assertNotNull(parsed)
        assertEquals(3000L, parsed!!.amountSmallestUnit)
        assertEquals(Currency.BRL, parsed.currency)
    }

    @Test
    fun `soles after the number`() {
        val parsed = provider.parseNotification("Pedro: transferí 10 soles, listo")
        assertNotNull(parsed)
        assertEquals(1000L, parsed!!.amountSmallestUnit)
        assertEquals(Currency.PEN, parsed.currency)
    }

    @Test
    fun `business whatsapp message without colon sender falls back`() {
        val parsed = provider.parseNotification("Ya te pague 5 soles")
        assertNotNull(parsed)
        assertEquals("Mensaje", parsed!!.senderName)
        assertEquals(500L, parsed.amountSmallestUnit)
    }

    @Test
    fun `non payment message returns null`() {
        assertNull(provider.parseNotification("Juan: te veo mañana en la tienda"))
        assertNull(provider.parseNotification("S/ 10"))
        assertNull(provider.parseNotification(""))
    }

    @Test
    fun `zero or negative rejected`() {
        assertNull(provider.parseNotification("Juan: te pagué 0 soles"))
    }

    @Test
    fun `package names`() {
        assertEquals(
            setOf("com.whatsapp", "com.whatsapp.w4b", "com.whatsapp.business"),
            provider.packageNames
        )
        assertEquals(ChannelConfidence.MEDIUM, provider.confidence)
    }
}
