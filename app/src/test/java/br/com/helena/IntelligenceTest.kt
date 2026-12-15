package br.com.helena

import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class IntelligenceTest {
    @Test
    fun providerOrderAndOptInSurviveSerialization() {
        val policy = IntelligencePolicy(order = listOf(Engine.OPENROUTER, Engine.GEMINI, Engine.CLAUDE, Engine.OPENAI),
            disabled = setOf(Engine.CLAUDE), geminiFreeConfirmed = true, fallback = true, dailyLimits = mapOf(Engine.GEMINI to 5))
        assertEquals(policy, IntelligencePolicy.read(policy.toJson()))
        val connected = Engine.entries.toSet()
        assertEquals(listOf(Engine.OPENROUTER, Engine.GEMINI), policy.planners(connected))
        assertEquals(listOf(Engine.OPENROUTER), policy.copy(fallback = false).planners(connected))
        assertEquals(listOf(Engine.GEMINI), policy.copy(disabled = setOf(Engine.OPENROUTER)).planners(connected))
    }

    @Test
    fun paidOffBlocksPaidModelsAndUnconfirmedGemini() {
        val safe = IntelligencePolicy()
        assertFalse(safe.allowing(Engine.OPENROUTER, "openai/gpt-5.4-mini"))
        assertFalse(safe.allowing(Engine.GEMINI, "gemini-3.5-flash-lite"))
        assertFalse(safe.allowing(Engine.OPENAI, "gpt-5.4-mini"))
        assertTrue(safe.allowing(Engine.OPENROUTER, "openrouter/free"))
        assertTrue(safe.copy(geminiFreeConfirmed = true).allowing(Engine.GEMINI, "gemini-3.5-flash-lite"))
        assertTrue(safe.copy(allowPaid = true).allowing(Engine.OPENAI, "gpt-5.4-mini"))
        assertFalse(validModel(Engine.OPENROUTER, "//evil.example/secret"))
        assertFalse(validModel(Engine.GEMINI, "gemini?x=y"))
        assertFalse(HelenaApi.zeroTextPrice(JSONObject("""{"prompt":"0","completion":"0.1"}""")))
        assertTrue(HelenaApi.zeroTextPrice(JSONObject("""{"prompt":"0","completion":"0","request":"0"}""")))
    }

    @Test
    fun routerRequestUsesZeroCapsAndNoAlternateModels() {
        val request = HelenaApi.structuredRequest(
            Engine.OPENROUTER, ApiConnection("openrouter/free", "test-key"), "planeje", "crie imagem", false
        )
        assertEquals("https://openrouter.ai/api/v1/chat/completions", request.endpoint)
        val body = checkNotNull(request.body)
        assertFalse(body.has("models"))
        val provider = body.getJSONObject("provider")
        assertTrue(provider.getBoolean("require_parameters"))
        val cap = provider.getJSONObject("max_price")
        assertTrue(listOf("prompt", "completion", "request", "image").all { cap.getInt(it) == 0 })
        assertEquals("json_schema", body.getJSONObject("response_format").getString("type"))
        assertFalse(body.toString().contains("test-key"))
        assertThrows(ApiFailure::class.java) {
            HelenaApi.structuredRequest(Engine.OPENROUTER, ApiConnection("openai/mini", "test"), "", "", false)
        }
    }

    @Test
    fun geminiKeepsOfficialEndpointAndStructuredOutput() {
        val request = HelenaApi.structuredRequest(
            Engine.GEMINI, ApiConnection("gemini-3.5-flash-lite", "fake-test-key"), "planeje", "crie arte", false
        )
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent", request.endpoint)
        val settings = checkNotNull(request.body).getJSONObject("generationConfig")
        assertEquals("application/json", settings.getString("responseMimeType"))
        assertFalse(settings.getJSONObject("responseJsonSchema").getBoolean("additionalProperties"))
    }

    @Test
    fun fallbackOnlyForAuthorizedCandidatesAndRecoverableIssues() = runBlocking {
        for (issue in listOf(ApiIssue.RATE, ApiIssue.OFFLINE, ApiIssue.TIMEOUT, ApiIssue.SERVER, ApiIssue.MODEL, ApiIssue.INVALID_RESPONSE)) {
            val tried = mutableListOf<Engine>()
            val plan = withAuthorizedAlternatives(PlanningEngines) {
                tried += it
                if (it == Engine.GEMINI) throw ApiFailure("simulado", issue)
                "ok"
            }
            assertEquals("ok", plan)
            assertEquals(PlanningEngines, tried)
        }
        for (issue in listOf(ApiIssue.AUTH, ApiIssue.MANUAL, ApiIssue.BILLING)) {
            val tried = mutableListOf<Engine>()
            assertEquals(issue, (runCatching {
                withAuthorizedAlternatives<Unit>(PlanningEngines) {
                    tried += it
                    throw ApiFailure("simulado", issue)
                }
            }.exceptionOrNull() as ApiFailure).issue)
            assertEquals(listOf(Engine.GEMINI), tried)
        }
        var tries = 0
        runCatching {
            withAuthorizedAlternatives<Unit>(listOf(Engine.GEMINI)) {
                tries++
                throw ApiFailure("simulado", ApiIssue.RATE)
            }
        }
        assertEquals(1, tries)
    }

    @Test
    fun cancellationNeverFallsThroughToSecondPlanner() = runBlocking {
        val tried = mutableListOf<Engine>()
        val failed = runCatching {
            withAuthorizedAlternatives<Unit>(PlanningEngines) {
                tried += it
                throw CancellationException("pause")
            }
        }
        assertTrue(failed.exceptionOrNull() is CancellationException)
        assertEquals(listOf(Engine.GEMINI), tried)
    }

    @Test
    fun cooldownAndProviderFailuresKeepMeaning() {
        assertEquals(121_000L, retryAt("120", 1_000L))
        assertEquals(null, retryAt("-31", 1_000L))
        val rate = HelenaApi.statusFailure(Engine.GEMINI, 429, 121_000L, RateWindow.MINUTE)
        assertEquals(ApiIssue.RATE, rate.issue)
        assertEquals(121_000L, rate.retryAfter)
        assertTrue(rate.message.orEmpty().contains("minuto"))
        assertEquals(ApiIssue.MODEL, HelenaApi.statusFailure(Engine.GEMINI, 410).issue)
        assertEquals(ApiIssue.AUTH, HelenaApi.statusFailure(Engine.GEMINI, 401).issue)
        assertEquals(RateWindow.DAY, rateWindow(JSONObject("""{"error":{"details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerDayPerProject"}]}]}}""")))
    }

    @Test
    fun schemaRejectsInvalidJsonUnknownActionsAndWrongTabs() {
        val tabs = listOf("source", "destination")
        listOf("not-json", payload("run_js", 1, 2), payload("image_to_video", 1, 1),
            payload("image_to_video", 1, 3), payload("image_to_video", 1, 2) + "{}", payload("image_to_video", 1, 0))
            .forEach { raw -> assertThrows(ApiFailure::class.java) { validateMediaAction(raw, tabs, false) } }
        assertThrows(ApiFailure::class.java) { validateMediaAction(payload("image_to_video", 1, 2), tabs, true) }
        assertThrows(ApiFailure::class.java) {
            validateMediaAction(JSONObject(payload("image_to_video", 1, 2)).put("javascript", "alert(1)").toString(), tabs, false)
        }
    }

    @Test
    fun planningRequiresExplicitTabAuthorizationForCrossAccountTransfers() {
        val tabs = listOf("work" to "CanvasLab", "other" to "clipelab", "more" to "CanvasLab 2")
        assertEquals(listOf("work", "other"),
            authorizedMediaTabs("Gere imagem na aba CanvasLab e depois vídeo na aba clipelab.", tabs, wan = false))
        assertEquals(listOf("work", "other"),
            authorizedMediaTabs("Na primeira aba gere a foto. Na segunda aba faça um clipe.", tabs, wan = false))
        assertEquals(listOf("more"), authorizedMediaTabs("Gere imagem na aba CanvasLab 2 e use o Wan.", tabs, wan = true))
        assertThrows(ApiFailure::class.java) {
            authorizedMediaTabs("Crie imagem na aba CanvasLab e leve para uma ferramenta qualquer.", tabs, wan = false)
        }
        assertThrows(ApiFailure::class.java) {
            authorizedMediaTabs("Gere na aba outra e use no Wan.", tabs.take(1), wan = true)
        }
    }

    @Test
    fun taskJournalKeepsIdentityAndDoesNotResubmitOnAmbiguousSend() {
        val draft = PendingMediaRequest(UUID.randomUUID().toString(), "Gere uma imagem da Serra do Mar")
        assertEquals(draft, PendingMediaRequest.read(draft.toJson()))
        val plan = validateMediaAction(payload("image_to_video", 1, 0), listOf("source"), true)
        val job = ImageVideoJob(plan, id = draft.id, planner = Engine.OPENROUTER, plannerModel = "openrouter/free")
        assertTrue(ImageVideoJob.read(job.toJson()).maySubmitWan())
        val ambiguous = job.copy(wanDispatchUnconfirmed = true, step = ImageVideoStep.VIDEO_REQUEST)
        assertFalse(ImageVideoJob.read(ambiguous.toJson()).maySubmitWan())
        val running = ambiguous.copy(wanDispatchUnconfirmed = false, wanEvent = "an-active-event", step = ImageVideoStep.VIDEO_WAIT)
        assertFalse(ImageVideoJob.read(running.toJson()).maySubmitWan())
        assertEquals(running, ImageVideoJob.read(running.toJson()))
        assertTrue(containsCredential("OTP: 123456"))
        assertTrue(containsCredential("senha = exemplo"))
        assertFalse(containsCredential("gere 3 cenas"))
        assertFalse(requestsWan("Faça um vídeo sem usar o Wan"))
    }

    @Test
    fun signedMediaHeaderAndSizeIdentifyActualFileType() {
        val png = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
        assertTrue(matchesTaskMime(png, "image/png"))
        assertFalse(matchesTaskMime(png, "video/mp4"))
        assertTrue(matchesTaskMime(byteArrayOf(0, 0, 0, 20) + "ftypisom".toByteArray(), "video/mp4"))
        val suspect = kotlin.io.path.createTempFile("invalid-flow").toFile()
        try {
            suspect.writeText("<html>redirect</html>")
            assertThrows(ApiFailure::class.java) { checkTaskFile(suspect, "image/png", 1000) }
            suspect.writeBytes(png + ByteArray(24))
            val digest = verifyTaskFile(suspect, "image/png", 1000)
            assertEquals(digest, verifyTaskFile(suspect, "image/png", 1000, digest))
            suspect.writeBytes(png + ByteArray(24) { 1 })
            assertThrows(ApiFailure::class.java) { verifyTaskFile(suspect, "image/png", 1000, digest) }
            assertThrows(ApiFailure::class.java) { checkTaskFile(suspect, "image/png", 10) }
        } finally { suspect.delete() }
    }

    @Test
    fun twentyFourPortugueseCasesWithSimulatedProviderEnvelopes() {
        val cases = checkNotNull(javaClass.getResourceAsStream("/helena-comandos-ptbr.tsv")).bufferedReader().useLines { lines ->
            lines.filterNot { it.isBlank() || it.startsWith("#") }.map { it.split('\t', limit = 3) }.toList()
        }
        assertEquals(24, cases.size)
        for ((expected, target, prompt) in cases) {
            val wan = target == "wan"
            val fixture = if (expected == "auto") payload("image_to_video", 1, if (wan) 0 else 2)
                else payload("manual", 0, 0)
            for (engine in PlanningEngines) {
                val json = org.json.JSONObject.quote(fixture)
                val envelope = if (engine == Engine.GEMINI)
                    JSONObject("""{"candidates":[{"content":{"parts":[{"text":$json}]}}]}""")
                else JSONObject("""{"choices":[{"message":{"content":$json}}]}""")
                val result = runCatching { validateMediaAction(HelenaApi.responseText(engine, envelope), listOf("canvaslab", "clipelab"), wan) }
                if (expected == "auto") {
                    assertEquals(prompt, "canvaslab", result.getOrThrow().source)
                    assertEquals(prompt, if (wan) "" else "clipelab", result.getOrThrow().destination)
                } else assertEquals(prompt, ApiIssue.MANUAL, (result.exceptionOrNull() as ApiFailure).issue)
            }
        }
    }

    private fun payload(action: String, source: Int, destination: Int): String = JSONObject()
        .put("action", action).put("source", source).put("destination", destination)
        .put("image", "Imagem vertical de uma lata").put("video", "Anúncio de 10 segundos")
        .put("reason", "").toString()
}
