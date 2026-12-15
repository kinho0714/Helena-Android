package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaReadingTest {
    @Test fun noQuotaIsInferredFromOrdinaryNotifications() {
        val reading = visibleQuota(listOf("Your chat is ready.", "You have a new message."))
        assertNull(reading.limited)
        assertEquals("Saldo não informado pela página", reading.detail)
    }

    @Test fun showsExplicitRemainingMessages() {
        val reading = visibleQuota(listOf("Você tem 3 mensagens restantes."))
        assertEquals(false, reading.limited)
        assertEquals("Você tem 3 mensagens restantes.", reading.detail)
    }

    @Test fun recordsReachedQuotaAndZeroBalance() {
        assertTrue(visibleQuota(listOf("You've reached your daily limit.")).limited == true)
        assertTrue(visibleQuota(listOf("0 credits remaining.")).limited == true)
    }
}
