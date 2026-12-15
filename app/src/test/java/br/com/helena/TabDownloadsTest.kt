package br.com.helena

import org.junit.Assert.*
import org.junit.Test

class TabDownloadsTest {
    @Test
    fun downloadPercentUsesRealSizeAndLeavesUnknownLengthIndeterminate() {
        assertNull(tabDownloadPercent(12, -1))
        assertNull(tabDownloadPercent(0, 0))
        assertEquals(0, tabDownloadPercent(0, 500))
        assertEquals(25, tabDownloadPercent(125, 500))
        assertEquals(100, tabDownloadPercent(500, 500))
        assertEquals(100, tabDownloadPercent(501, 500))
    }

    @Test
    fun attachmentNamePreservesExtensionsAndUnicode() {
        assertEquals("sprítes+2026.zip", attachmentFilename(
            "attachment; filename=fallback.zip; filename*=UTF-8''spr%C3%ADtes+2026.zip"
        ))
        assertEquals("build; debug.apk", attachmentFilename("attachment; filename=\"build; debug.apk\""))
        assertEquals("Cyberfield.apk", safeDownloadName("../folder\\Cyberfield.apk", "bin"))
        assertEquals("arquivo.zip", safeDownloadName("...", "zip"))
        assertEquals("sprite.png", safeDownloadName("sprite\u202E", "png"))
    }

    @Test
    fun directDownloadLinksRequireSecureUrlsAndExpectedMediaHosts() {
        val page = downloadAddress("https://chatgpt.com/c/work")!!
        assertEquals("https://chatgpt.com", downloadOrigin(downloadAddress("https://chatgpt.com:443/download")!!))
        assertNull(downloadAddress("http://chatgpt.com/download"))
        assertNull(downloadAddress("https://chatgpt.com@other.example/download"))
        assertNull(downloadAddress("https://chatgpt.com:8443/download"))
        assertTrue(chatGptDownloadLink(downloadAddress("https://files.oaiusercontent.com/sprite.png")!!, page))
        assertTrue(chatGptDownloadLink(downloadAddress("https://chatgpt.com/backend-api/estuary/content?id=1")!!, page))
        assertFalse(chatGptDownloadLink(downloadAddress("https://oaiusercontent.com.example/")!!, page))
        assertFalse(chatGptDownloadLink(downloadAddress("https://www.chatgpt.com/backend-api/estuary/content?id=1")!!, page))
    }
}
