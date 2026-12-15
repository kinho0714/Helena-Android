package br.com.helena

import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GeminiReviewTest {
    @Test fun deprecatedAliasesFailBeforeGenerationEvenWithPaidConsent() {
        val policy = IntelligencePolicy(allowPaid = true, geminiFreeConfirmed = true)
        for (id in listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-4-argon", "gemini-flash-latest", "gemini-2.0-flash-001")) {
            assertFalse(policy.allowing(Engine.GEMINI, id))
            val error = assertThrows(ApiFailure::class.java) {
                HelenaApi.request(Engine.GEMINI, ApiConnection(id, "test"), "", emptyList(), allowPaid = true)
            }
            assertTrue(error.modelReview)
        }
    }

    @Test fun confirmedFreeProjectStillRequiresAnApprovedFreeModel() {
        val free = IntelligencePolicy(geminiFreeConfirmed = true)
        assertTrue(free.allowing(Engine.GEMINI, DefaultGeminiTextModel))
        assertTrue(free.allowing(Engine.GEMINI, "gemini-3.1-flash-lite"))
        assertTrue(free.allowing(Engine.GEMINI, "gemini-2.5-flash-lite"))
        assertFalse(free.allowing(Engine.GEMINI, "gemini-4-carbon"))
        assertTrue(free.copy(allowPaid = true).allowing(Engine.GEMINI, "gemini-4-carbon"))
        assertFalse(free.copy(allowPaid = true).allowing(Engine.GEMINI, "gemini-transcribe-1"))
    }

    @Test fun genuineMissingGeminiModelStopsFallback() = runBlocking {
        val attempted = mutableListOf<Engine>()
        val failure = runCatching {
            withAuthorizedAlternatives(PlanningEngines) {
                attempted += it
                throw HelenaApi.statusFailure(it, 404)
            }
        }.exceptionOrNull() as ApiFailure
        assertTrue(failure.modelReview)
        assertEquals(listOf(Engine.GEMINI), attempted)
    }

    @Test fun dailyResetUsesPacificTimeIncludingSummerOffset() {
        val cases = listOf("2026-12-14T15:00:00Z" to "2026-12-15T08:00:00Z",
            "2026-07-14T15:00:00Z" to "2026-07-15T07:00:00Z")
        for ((now, reset) in cases) assertEquals(Instant.parse(reset).toEpochMilli(), geminiDailyReset(Instant.parse(now).toEpochMilli()))
    }

    @Test fun usageOnlySumsNumbersReportedByTheProvider() {
        val first = reportedTokens(Engine.GEMINI,
            JSONObject("""{"usageMetadata":{"promptTokenCount":14,"candidatesTokenCount":3,"thoughtsTokenCount":9}}"""))
        val second = reportedTokens(Engine.OPENAI, JSONObject("""{"usage":{"input_tokens":6}}"""))
        val absent = reportedTokens(Engine.OPENROUTER, JSONObject())
        val summary = EmployeeApiUsage(attempts = 4, limits = 1).response(first).response(second).response(absent)
        assertEquals(3L, summary.responses)
        assertEquals(20L, summary.inputTokens)
        assertEquals(3L, summary.outputTokens)
        assertEquals(summary, EmployeeApiUsage.decode(summary.encode()))
        assertNull(EmployeeApiUsage().response(absent).inputTokens)
    }
}
