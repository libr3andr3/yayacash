package com.yayacash.engine.wallet.providers.peru

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Lock down Yape notification parsing. If Yape changes their copy and one of these
 * fixtures stops parsing, this test breaks loudly — beats finding out from a customer.
 */
class YapeProviderTest {

    private val provider = YapeProvider()

    @Test
    fun `te envio classic format`() {
        val parsed = provider.parseNotification("Juan Perez te envio S/ 25.50")
        assertNotNull(parsed)
        assertEquals("Juan Perez", parsed!!.senderName)
        assertEquals(2550L, parsed.amountSmallestUnit)
    }

    @Test
    fun `te envio without space after S slash`() {
        val parsed = provider.parseNotification("Maria te envio S/.100.00")
        assertNotNull(parsed)
        assertEquals("Maria", parsed!!.senderName)
        assertEquals(10000L, parsed.amountSmallestUnit)
    }

    @Test
    fun `recibiste de format`() {
        val parsed = provider.parseNotification("Recibiste de Carlos por S/ 15.00")
        assertNotNull(parsed)
        assertEquals("Carlos", parsed!!.senderName)
        assertEquals(1500L, parsed.amountSmallestUnit)
    }

    @Test
    fun `te han enviado plural`() {
        val parsed = provider.parseNotification("Ana te han enviado S/ 50")
        assertNotNull(parsed)
        assertEquals("Ana", parsed!!.senderName)
        assertEquals(5000L, parsed.amountSmallestUnit)
    }

    @Test
    fun `has recibido swapped order`() {
        val parsed = provider.parseNotification("Has recibido S/ 200.00 de Pedro Gomez")
        assertNotNull(parsed)
        assertEquals("Pedro Gomez", parsed!!.senderName)
        assertEquals(20000L, parsed.amountSmallestUnit)
    }

    @Test
    fun `te yapeo format`() {
        val parsed = provider.parseNotification("Luis te yapeo S/ 10")
        assertNotNull(parsed)
        assertEquals("Luis", parsed!!.senderName)
        assertEquals(1000L, parsed.amountSmallestUnit)
    }

    @Test
    fun `te envio un pago por with newer Yape format`() {
        val parsed = provider.parseNotification("Manuel Guz* te envió un pago por S/ 1. El cód…")
        assertNotNull(parsed)
        assertEquals("Manuel Guz*", parsed!!.senderName)
        assertEquals(100L, parsed.amountSmallestUnit)
    }

    @Test
    fun `te envio un pago with accent variant o`() {
        val parsed = provider.parseNotification("Sofia te envio un pago por S/ 99.99")
        assertNotNull(parsed)
        assertEquals("Sofia", parsed!!.senderName)
        assertEquals(9999L, parsed.amountSmallestUnit)
    }

    @Test
    fun `amount with thousands separator`() {
        val parsed = provider.parseNotification("Empresa SAC te envio S/ 1,500.00")
        assertNotNull(parsed)
        assertEquals(150000L, parsed!!.amountSmallestUnit)
    }

    @Test
    fun `unrelated notification returns null`() {
        assertNull(provider.parseNotification("Tu paquete ha sido entregado"))
        assertNull(provider.parseNotification(""))
        assertNull(provider.parseNotification("S/ 10"))
    }

    @Test
    fun `negative or zero amount rejected`() {
        // Provider only accepts positive amounts; "0.00" should fail the >0 check
        assertNull(provider.parseNotification("Juan te envio S/ 0.00"))
    }

    @Test
    fun `payment link generation`() {
        val link = provider.generatePaymentLink(2550L, "51999888777")
        assertEquals("yape://pay?phone=51999888777&amount=25.50", link)
    }

    @Test
    fun `qr data generation`() {
        val qr = provider.generateQrData(10000L, "51900000000")
        assertEquals("yape:51900000000:100.00", qr)
    }
}
