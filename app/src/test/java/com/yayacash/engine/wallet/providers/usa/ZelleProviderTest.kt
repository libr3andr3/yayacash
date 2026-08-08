package com.yayacash.engine.wallet.providers.usa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Zelle had no test, which is how its patterns shipped unable to match anything:
 * they were raw strings written as if backslash escapes applied, so the email
 * pattern matched only literal backslashes and one amount pattern required a
 * backslash in the notification text.
 */
class ZelleProviderTest {

    private val provider = ZelleProvider()

    @Test
    fun `sent you`() {
        val parsed = provider.parseNotification("John Smith sent you $25.00")
        assertNotNull(parsed)
        assertEquals("John Smith", parsed!!.senderName)
        assertEquals(2500L, parsed.amountSmallestUnit)
    }

    @Test
    fun `you received from`() {
        val parsed = provider.parseNotification("You received $150 from Maria Garcia")
        assertNotNull(parsed)
        assertEquals("Maria Garcia", parsed!!.senderName)
        assertEquals(15000L, parsed.amountSmallestUnit)
    }

    @Test
    fun `sent by, amount first`() {
        val parsed = provider.parseNotification("$1,250.50 sent by Acme Corp")
        assertNotNull(parsed)
        assertEquals("Acme Corp", parsed!!.senderName)
        assertEquals(125050L, parsed.amountSmallestUnit)
    }

    @Test
    fun `was sent to you by`() {
        val parsed = provider.parseNotification("$40.00 was sent to you by Bob Lee")
        assertNotNull(parsed)
        assertEquals("Bob Lee", parsed!!.senderName)
        assertEquals(4000L, parsed.amountSmallestUnit)
    }

    /** The case the old `[\\w.-]` class made impossible. */
    @Test
    fun `email address as the sender`() {
        val parsed = provider.parseNotification("Zelle: $40.00 from bob@example.com")
        assertNotNull(parsed)
        assertEquals("bob@example.com", parsed!!.senderName)
        assertEquals(4000L, parsed.amountSmallestUnit)
    }

    @Test
    fun `trailing via Zelle is not part of the name`() {
        val parsed = provider.parseNotification("You received $12.34 from Jane Doe via Zelle")
        assertNotNull(parsed)
        assertEquals("Jane Doe", parsed!!.senderName)
        assertEquals(1234L, parsed.amountSmallestUnit)
    }

    @Test
    fun `cents are not rounded away`() {
        val parsed = provider.parseNotification("Ana sent you $0.99")
        assertNotNull(parsed)
        assertEquals(99L, parsed!!.amountSmallestUnit)
    }

    @Test
    fun `unrelated notification is ignored`() {
        assertNull(provider.parseNotification("Your Amazon order has shipped"))
    }

    @Test
    fun `a debit is not a payment to us`() {
        assertNull(provider.parseNotification("You sent $25.00 to John Smith"))
    }

    @Test
    fun `zero is refused`() {
        assertNull(provider.parseNotification("John Smith sent you $0.00"))
    }
}
