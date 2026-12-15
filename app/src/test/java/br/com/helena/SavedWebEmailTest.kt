package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedWebEmailTest {
    @Test
    fun earlierTabsKeepTheirProfileAndDoNotRequireAnEmail() {
        val tab = decodeAccountTabs(
            """[{"id":"earlier-id","provider":"CHATGPT","label":"Trabalho","home":"https://chatgpt.com"}]"""
        ).single()

        assertEquals("helena-earlier-id", tab.profile)
        assertNull(tab.email)
    }

    @Test
    fun tabsKeepTheirOwnProfileEvenWhenUsingTheSameSavedEmail() {
        val first = newTab(Provider.CHATGPT, "Projeto A", email = "work@example.com")
        val second = newTab(Provider.CHATGPT, "Projeto B", email = "work@example.com")

        assertEquals(listOf(first, second), decodeAccountTabs(encodeAccountTabs(listOf(first, second))))
        assertNotEquals(first.profile, second.profile)
        assertEquals(first.profile, first.copy(email = null).profile)
    }

    @Test
    fun savedEmailValidationAllowsNonGmailGoogleAccountsAndDeduplicatesByAddress() {
        assertEquals("Work@example.com", webEmailOrNull("  Work@example.com  "))
        assertNull(webEmailOrNull("work @example.com"))
        assertNull(webEmailOrNull("some-password"))
        assertEquals(
            listOf("own@example.net", "Work@example.com"),
            listOf("Work@example.com").withWebEmail("work@example.com").withWebEmail("own@example.net")
        )
    }
}
