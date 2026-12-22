package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InternalTabs084Test {
    @Test
    fun newProvidersOpenInternallyOnlyOnExactEntryHosts() {
        val expected = mapOf(
            Provider.GEMINI to "gemini.google.com",
            Provider.COPILOT to "copilot.microsoft.com",
            Provider.MUSE to "muse.ai",
            Provider.GROK to "grok.com",
            Provider.MISTRAL to "chat.mistral.ai",
            Provider.QWEN to "chat.qwen.ai",
            Provider.OPENROUTER to "openrouter.ai"
        )
        for ((provider, host) in expected) {
            val tab = newTab(provider)
            assertTrue(provider.name, tab.usesInternalBrowser(supportsProfiles = true))
            // 0.8.4.1 · 001 · Muse ganhou só o host exato do próprio login (auth.muse.ai); nenhum curinga.
            val extra = if (provider == Provider.MUSE) setOf("auth.muse.ai") else emptySet()
            assertEquals(provider.name, setOf(host) + extra, tab.allowedHosts)
            assertEquals(
                provider.name, BrowserRoute.INTERNAL,
                browserRoute(tab, "https", host, -1)
            )
            assertEquals(
                provider.name, BrowserRoute.EXTERNAL_LINK,
                browserRoute(tab, "https", "www.$host", -1)
            )
            assertEquals(
                provider.name, BrowserRoute.EXTERNAL_LINK,
                browserRoute(tab, "https", "login.$host", -1)
            )
            assertFalse(provider.name, tab.nativeCapabilities)
        }
    }

    @Test
    fun historicalInternalProvidersKeepNativeCapabilities() {
        for (provider in listOf(
            Provider.CHATGPT, Provider.CLAUDE, Provider.PERPLEXITY, Provider.DEEPSEEK
        )) {
            assertTrue(provider.name, newTab(provider).nativeCapabilities)
            assertTrue(provider.name, newTab(provider).usesInternalBrowser(true))
        }
    }

    @Test
    fun customTabAuthorizesOnlyItsOwnExactHost() {
        val tab = newTab(
            Provider.CUSTOM, label = "Minha Muse", home = "https://muse.ai/chat"
        )
        assertTrue(tab.usesInternalBrowser(supportsProfiles = true))
        assertFalse(tab.usesInternalBrowser(supportsProfiles = false))
        assertEquals(setOf("muse.ai"), tab.allowedHosts)
        assertEquals(BrowserRoute.INTERNAL, browserRoute(tab, "https", "muse.ai", 443))
        assertEquals(BrowserRoute.EXTERNAL_LINK, browserRoute(tab, "https", "www.muse.ai", -1))
        assertEquals(BrowserRoute.EXTERNAL_LINK, browserRoute(tab, "https", "api.muse.ai", -1))
        assertEquals(BrowserRoute.UNSUPPORTED, browserRoute(tab, "http", "muse.ai", -1))
        assertEquals(BrowserRoute.UNSUPPORTED, browserRoute(tab, "https", "muse.ai", 8443))
        assertEquals(
            BrowserRoute.UNSUPPORTED,
            browserRoute(tab, "https", "muse.ai", -1, hasUserInfo = true)
        )
        assertFalse(tab.nativeCapabilities)
    }

    @Test
    fun federatedIdentityStaysExternalUnlessUserChoseThatExactCustomHost() {
        assertEquals(
            BrowserRoute.EXTERNAL_SIGN_IN,
            browserRoute(newTab(Provider.GEMINI), "https", "accounts.google.com", -1)
        )
        assertEquals(
            BrowserRoute.EXTERNAL_SIGN_IN,
            browserRoute(newTab(Provider.COPILOT), "https", "login.microsoftonline.com", -1)
        )
        val chosen = newTab(Provider.CUSTOM, home = "https://accounts.google.com")
        assertEquals(
            BrowserRoute.INTERNAL,
            browserRoute(chosen, "https", "accounts.google.com", -1)
        )
    }

    @Test
    fun customAddressValidationMatrix() {
        val valid = listOf(
            "https://example.com",
            "https://chat.example.com.br/caminho?x=1",
            "https://example.com:443/chat",
            "https://8.8.8.8/chat"
        )
        for (address in valid) assertTrue(address, customTabAddress(address) != null)

        val invalid = listOf(
            "",
            "example.com",
            "http://example.com",
            "javascript:alert(1)",
            "data:text/html,oi",
            "file:///etc/passwd",
            "https://user:pass@example.com",
            "https://example.com:8443",
            "https://localhost",
            "https://app.localhost",
            "https://printer.local",
            "https://servidor.internal",
            "https://127.0.0.1",
            "https://10.0.0.5",
            "https://172.16.0.5",
            "https://192.168.0.5",
            "https://169.254.1.1",
            "https://[::1]",
            "https://intranet",
            "https://exa_mple.com",
            "https://-example.com",
            "https://example-.com",
            "https://xn--exmple-cua.com",
            "https://exämple.com",
            "https://example.com\\@evil.com",
            "https://example.com caminho"
        )
        for (address in invalid) assertNull(address, customTabAddress(address))
    }

    @Test
    fun customAddressNormalizationDropsFragmentAndDefaultPort() {
        assertEquals(
            "https://example.com/chat?x=1",
            customTabAddress("https://EXAMPLE.com:443/chat?x=1#secao")
        )
    }

    @Test
    fun existingCustomAndNewProviderTabsSurvivePersistenceWithSameIds() {
        val custom = AccountTab(
            id = "aba-antiga", provider = Provider.CUSTOM, label = "Muse pessoal",
            home = "https://muse.ai", email = "pessoa@example.com"
        )
        val gemini = AccountTab(
            id = "gemini-antiga", provider = Provider.GEMINI,
            label = "Gemini", home = "https://gemini.google.com"
        )
        val restored = decodeAccountTabs(encodeAccountTabs(listOf(custom, gemini)))
        assertEquals(listOf(custom, gemini), restored)
        assertEquals(custom.profile, restored[0].profile)
        assertTrue(restored[0].usesInternalBrowser(supportsProfiles = true))
        assertTrue(restored[1].usesInternalBrowser(supportsProfiles = true))
    }

    @Test
    fun unsafeExistingCustomTabIsPreservedButNotAuthorizedInternally() {
        val tab = AccountTab(
            id = "legada", provider = Provider.CUSTOM, label = "Legada",
            home = "https://192.168.0.10/admin"
        )
        assertEquals(emptySet<String>(), tab.allowedHosts)
        assertFalse(tab.usesInternalBrowser(supportsProfiles = true))
        assertEquals(tab, decodeAccountTabs(encodeAccountTabs(listOf(tab))).single())
    }

    @Test
    fun twoAccountsOfSameProviderKeepSeparateProfiles() {
        val first = newTab(Provider.GEMINI)
        val second = newTab(Provider.GEMINI)
        assertNotEquals(first.id, second.id)
        assertNotEquals(first.profile, second.profile)
    }

    @Test
    fun noProfilesMeansNoInternalBrowserForAnyTab() {
        for (provider in Provider.entries) {
            val tab = if (provider == Provider.CUSTOM) {
                newTab(provider, home = "https://example.com")
            } else {
                newTab(provider)
            }
            assertFalse(provider.name, tab.usesInternalBrowser(supportsProfiles = false))
        }
    }
}
