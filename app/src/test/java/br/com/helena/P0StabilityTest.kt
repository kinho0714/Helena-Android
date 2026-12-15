package br.com.helena

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class P0StabilityTest {
    @Test
    fun trimNeverEvictsTheActiveTabFilePickerOrBlobReader() {
        val order = listOf("blob", "cold", "picker", "recent", "active")
        val pinned = setOf("active", "blob", "picker")
        assertEquals(listOf("cold", "recent"), tabEvictions(order, 1, pinned))
        assertEquals(listOf("cold"), tabEvictions(order, 4, pinned))
        assertTrue(tabEvictions(order, 5, pinned).isEmpty())
        assertEquals(listOf("blob", "picker"), tabEvictions(listOf("blob", "picker", "active"), 1, setOf("active")))
    }

    @Test
    fun durableFallbackKeepsProviderConversationWithoutSecrets() {
        assertEquals("https://chat.openai.com/c/conversation-1",
            durableConversationAddress(Provider.CHATGPT, "https://chat.openai.com/c/conversation-1?token=secret#otp"))
        assertEquals("https://www.perplexity.ai/search/exemplo-123",
            durableConversationAddress(Provider.PERPLEXITY, "https://www.perplexity.ai/search/exemplo-123?source=chat"))
        assertEquals("https://claude.ai/chat/session-123",
            durableConversationAddress(Provider.CLAUDE, "https://claude.ai/chat/session-123"))
        listOf(
            "https://auth.openai.com/c/conversation-1",
            "https://chatgpt.com/auth/callback?code=secret",
            "https://chatgpt.com.evil.example/c/conversation-1",
            "http://chatgpt.com/c/conversation-1",
            "https://chatgpt.com:8443/c/conversation-1",
            "https://chatgpt.com/c/%2Fconversation-1"
        ).forEach { assertNull(durableConversationAddress(Provider.CHATGPT, it)) }
    }

    @Test
    fun authenticationPageIsExcludedFromNewSnapshots() {
        assertFalse(canSnapshotWebPage("auth.openai.com", "/email-verification"))
        assertFalse(canSnapshotWebPage("claude.ai", "/login"))
        assertFalse(canSnapshotWebPage("claude.ai", "/api/auth/callback"))
        assertTrue(canSnapshotWebPage("claude.ai", "/chat/session-123"))
    }

    @Test
    fun byteCopyChecksKnownLengthsAndAllowsUnknownLength() = runBlocking {
        val data = ByteArray(20_000) { it.toByte() }
        for (size in listOf(-1L, data.size.toLong())) {
            val output = ByteArrayOutputStream()
            assertEquals(data.size.toLong(), data.inputStream().copyDownloadTo(output, size) { _, _ -> })
            assertArrayEquals(data, output.toByteArray())
        }
        assertTrue(runCatching {
            ByteArrayInputStream(data).copyDownloadTo(ByteArrayOutputStream(), data.size.toLong() + 1) { _, _ -> }
        }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun interruptedNetworkTransferAndCancellationAreFailures() = runBlocking {
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("simulated connection loss")
        }
        assertTrue(runCatching {
            broken.copyDownloadTo(ByteArrayOutputStream(), -1) { _, _ -> }
        }.exceptionOrNull() is IOException)
        val data = ByteArray(20_000)
        val result = runCatching {
            kotlinx.coroutines.withContext(Job()) {
                val context = kotlin.coroutines.coroutineContext
                data.inputStream().copyDownloadTo(ByteArrayOutputStream(), data.size.toLong()) { _, _ ->
                    context[Job]?.cancel()
                }
            }
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    @Test
    fun importedImageRequiresExplicitSourceAndPendingImageStep() {
        val pending = ImageVideoJob(ImageVideoPlan("source", "", "Lata", "Zoom", wan = true))
        assertTrue(pending.acceptsDownloadedImage("source", "image/png"))
        assertFalse(pending.acceptsDownloadedImage("other", "image/png"))
        assertFalse(pending.acceptsDownloadedImage("source", "video/mp4"))
        assertFalse(pending.copy(step = ImageVideoStep.VIDEO_WAIT).acceptsDownloadedImage("source", "image/png"))
    }

    @Test
    fun apiErrorMessagesClassifySimulatedResponsesWithoutMakingRequests() {
        val engine = Engine.GEMINI
        assertTrue(HelenaApi.httpMessage(engine, 429).contains("limite"))
        assertTrue(HelenaApi.httpMessage(engine, 401).contains("permissões"))
        assertTrue(HelenaApi.httpMessage(engine, 503).contains("indisponível"))
    }
}
