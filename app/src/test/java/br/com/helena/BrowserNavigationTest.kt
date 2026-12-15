package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserNavigationTest {
    @Test
    fun chatGptSignInIncludesWorkspacePickerAndCallbacks() {
        assertTrue(isChatGptSignInPage("auth.openai.com", "/workspace"))
        assertTrue(isChatGptSignInPage("auth0.openai.com", "/authorize"))
        assertTrue(isChatGptSignInPage("chatgpt.com", "/auth/login"))
        assertTrue(isChatGptSignInPage("chatgpt.com", "/api/auth/callback"))
        assertFalse(isChatGptSignInPage("chatgpt.com", "/c/conversation-id"))
        assertFalse(isChatGptSignInPage("chatgpt.com", "/author"))
        assertFalse(isChatGptSignInPage("claude.ai", "/auth/login"))
    }

    @Test
    fun loginSurvivesTrimmingWhenAnotherTabIsActive() {
        val keep = protectedWebTabs("chat", "chat", "files", "otp", setOf("transfer"))
        val oldestFirst = listOf("otp", "idle", "files", "transfer", "chat")
        assertEquals(listOf("idle"), tabEvictions(oldestFirst, 1, keep))
        assertTrue(tabEvictions(oldestFirst, 1, keep).none { it == "otp" })
    }

    @Test
    fun signInPathsStayOutOfRestoredWebHistory() {
        for (path in listOf("/email-verification", "/log-in", "/sign_in/continue", "/api/auth/callback", "/otp")) {
            assertTrue(isWebSignInPage("chatgpt.com", path))
            assertFalse(canSnapshotWebPage("chatgpt.com", path))
        }
        assertFalse(canSnapshotWebPage("auth.openai.com", "/workspace"))
        assertTrue(canSnapshotWebPage("chatgpt.com", "/c/conversation-id"))
        assertTrue(canSnapshotWebPage("claude.ai", "/chat/author-notes"))
    }

    @Test
    fun backSkipsCompletedSignInAndKeepsEarlierContent() {
        val history = listOf(
            "chatgpt.com" to "/c/previous",
            "chatgpt.com" to "/auth/login",
            "auth.openai.com" to "/workspace",
            "chatgpt.com" to "/c/current"
        )
        val canReopen: (Int) -> Boolean = { index ->
            val (host, path) = history[index]
            !isChatGptSignInPage(host, path)
        }

        assertEquals(-3, previousPageOffset(history.lastIndex, canReopen))
        assertEquals(-1, previousPageOffset(1, canReopen))
        assertNull(previousPageOffset(0, canReopen))
        assertNull(previousPageOffset(2) { false })
    }

    @Test
    fun chatGptTabsUseDifferentInternalProfiles() {
        val personal = newTab(Provider.CHATGPT)
        val work = newTab(Provider.CHATGPT)

        assertTrue(personal.usesInternalBrowser(supportsProfiles = true))
        assertTrue(work.usesInternalBrowser(supportsProfiles = true))
        assertNotEquals(personal.profile, work.profile)
        assertEquals(personal.profile, personal.copy(label = "Pessoal").profile)
    }

    @Test
    fun newChatGptAndClaudeTabsStartAtTheirOwnSignInPages() {
        assertEquals("https://chatgpt.com/auth/login", Provider.CHATGPT.internalLoginPage)
        assertEquals("https://claude.ai/login", Provider.CLAUDE.internalLoginPage)
        assertTrue(newTab(Provider.CLAUDE).usesInternalBrowser(supportsProfiles = true))
    }

    @Test
    fun internalProfilesRequireCompatibleWebViewAndProvider() {
        assertFalse(newTab(Provider.CHATGPT).usesInternalBrowser(supportsProfiles = false))
        assertFalse(newTab(Provider.GEMINI).usesInternalBrowser(supportsProfiles = true))
    }

    @Test
    fun googleSignInIsExcludedFromTheEmbeddedBrowser() {
        assertEquals(
            BrowserRoute.EXTERNAL_SIGN_IN,
            browserRoute(Provider.CHATGPT, "https", "accounts.google.com", -1)
        )
        assertEquals(
            BrowserRoute.INTERNAL,
            browserRoute(Provider.CHATGPT, "https", "auth.openai.com", -1)
        )
    }

    @Test
    fun federatedRedirectSchedulesRecoveryAndIgnoresDuplicateCallbacks() {
        val original = PageState(host = "chatgpt.com", loading = true)

        val interrupted = original.interruptSignIn("accounts.google.com")

        assertEquals(SignInRecovery.SCHEDULED, interrupted.signInRecovery)
        assertEquals("chatgpt.com", interrupted.host)
        assertFalse(interrupted.loading)
        assertTrue(interrupted.notice.orEmpty().contains("Google"))
        assertEquals(null, interrupted.blocked)
        assertSame(interrupted, interrupted.interruptSignIn("accounts.google.com"))
    }

    @Test
    fun secondFederatedRedirectStopsAutomaticRecovery() {
        val returning = PageState(
            host = "chatgpt.com",
            loading = true,
            signInRecovery = SignInRecovery.RETURNING
        )

        val failed = returning.interruptSignIn("accounts.google.com")

        assertEquals(SignInRecovery.FAILED, failed.signInRecovery)
        assertFalse(failed.loading)
        assertSame(failed, failed.interruptSignIn("accounts.google.com"))
    }
}
