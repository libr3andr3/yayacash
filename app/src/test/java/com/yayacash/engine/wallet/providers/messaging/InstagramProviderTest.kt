package com.yayacash.engine.wallet.providers.messaging

import com.yayacash.engine.data.model.ChannelConfidence
import com.yayacash.engine.data.model.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InstagramProviderTest {

    private val provider = InstagramProvider()

    @Test
    fun `dm confirmation with soles`() {
        val parsed = provider.parseNotification("juanperez: listo, ya te deposité 20 soles")
        assertNotNull(parsed)
        assertEquals("juanperez", parsed!!.senderName)
        assertEquals(2000L, parsed.amountSmallestUnit)
        assertEquals(Currency.PEN, parsed.currency)
    }

    @Test
    fun `dm with dollar amount`() {
        val parsed = provider.parseNotification("carlos_us: done, paid $45")
        assertNotNull(parsed)
        assertEquals("carlos_us", parsed!!.senderName)
        assertEquals(4500L, parsed.amountSmallestUnit)
        assertEquals(Currency.USD, parsed.currency)
    }

    @Test
    fun `non payment dm returns null`() {
        assertNull(provider.parseNotification("juanperez: mira esta foto"))
        assertNull(provider.parseNotification("hola"))
    }

    @Test
    fun `confidence is medium`() {
        assertEquals(ChannelConfidence.MEDIUM, provider.confidence)
        assertEquals(setOf("com.instagram.android"), provider.packageNames)
    }
}
