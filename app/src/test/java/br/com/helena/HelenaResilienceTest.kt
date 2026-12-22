package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HelenaResilienceTest {
    private fun node(id: String, title: String, body: String, kind: BrainKind = BrainKind.KNOWLEDGE,
        origin: BrainOrigin = BrainOrigin.USER, updated: Long = 10) =
        BrainNode(id, title, body, kind, origin, "Teste", 1, updated)

    @Test fun alternativesSkipFailedEngineAndNonSwitchableIssues() {
        val authorized = listOf(Engine.GEMINI, Engine.OPENROUTER)
        assertEquals(listOf(Engine.OPENROUTER), chatAlternatives(Engine.GEMINI, ApiIssue.RATE, authorized))
        assertEquals(listOf(Engine.OPENROUTER), chatAlternatives(Engine.GEMINI, ApiIssue.SERVER, authorized))
        assertTrue(chatAlternatives(Engine.GEMINI, ApiIssue.AUTH, authorized).isEmpty())
        assertTrue(chatAlternatives(Engine.GEMINI, ApiIssue.BILLING, authorized).isEmpty())
        assertTrue(chatAlternatives(Engine.GEMINI, ApiIssue.CONFIGURATION, authorized).isEmpty())
        assertTrue(chatAlternatives(Engine.OPENROUTER, ApiIssue.RATE, listOf(Engine.OPENROUTER)).isEmpty())
    }

    @Test fun automaticSwitchNeedsUserAuthorizationAndUndeliveredRequest() {
        assertFalse(autoSwitchAllowed(ApiIssue.RATE, fallbackAuthorized = false))
        assertTrue(autoSwitchAllowed(ApiIssue.RATE, fallbackAuthorized = true))
        assertTrue(autoSwitchAllowed(ApiIssue.LOCAL_LIMIT, fallbackAuthorized = true))
        // Rede e tempo podem ter chegado ao provedor: a decisão fica com o usuário.
        assertFalse(autoSwitchAllowed(ApiIssue.TIMEOUT, fallbackAuthorized = true))
        assertFalse(autoSwitchAllowed(ApiIssue.OFFLINE, fallbackAuthorized = true))
        val notice = alternativeNotice(Engine.GEMINI, Engine.OPENROUTER, ApiIssue.RATE)
        assertTrue("Gemini" in notice && "OpenRouter" in notice && "limite" in notice)
    }

    @Test fun recallIgnoresStopWordsAndPartialWordsButAcceptsInflections() {
        val graph = BrainGraph(nodes = listOf(
            node("a", "Casamento da prima", "Festa em junho"),
            node("b", "Casa de praia", "Reforma do telhado em março"),
            node("c", "Para fazer", "Lista genérica sem relação")
        ))
        val hits = recallBrainNodes(graph, "Como está a reforma da casa?", null)
        assertEquals(listOf("b"), hits.map(MemoryReference::nodeId))
        // "para" e "como" são palavras vazias e não trazem o nó "Para fazer".
        assertTrue(recallBrainNodes(graph, "para como", null).isEmpty())
        // Radical: "reformas" encontra "Reforma".
        assertEquals("b", recallBrainNodes(graph, "reformas pendentes", null).first().nodeId)
    }

    @Test fun recallUsesBodyPrefersTitleAndActiveProject() {
        val graph = BrainGraph(
            nodes = listOf(
                node("p", "Projeto Pomar", "Plantio orgânico", BrainKind.PROJECT),
                node("d", "Irrigação", "Gotejamento no pomar a partir de abril", BrainKind.DECISION),
                node("x", "Irrigação da horta", "Aspersor no quintal")
            ),
            edges = listOf(BrainEdge("e", "p", "d", "decisão", "fonte", false, 1))
        )
        val ranked = recallBrainNodes(graph, "irrigação", "p")
        assertEquals("d", ranked.first().nodeId)
        assertEquals(setOf("d", "x"), ranked.map(MemoryReference::nodeId).toSet())
        assertEquals("d", recallBrainNodes(graph, "gotejamento", null).single().nodeId)
    }

    @Test fun recallExcludesDocumentsSectionsCredentialsAndEmptyBodies() {
        val graph = BrainGraph(nodes = listOf(
            node("doc", "Pomar.md", "Arquivo original", BrainKind.DOCUMENT),
            node("sec", "Pomar seção", "Texto bruto", origin = BrainOrigin.SECTION),
            node("otp", "Pomar acesso", "OTP: 123456"),
            node("vazio", "Pomar", ""),
            node("ok", "Pomar", "Colheita em setembro", BrainKind.GOAL)
        ))
        assertEquals(listOf("ok"), recallBrainNodes(graph, "pomar", null).map(MemoryReference::nodeId))
        assertFalse("123456" in approvedContext(graph, "pomar", null))
    }

    @Test fun referenceBlockShowsNatureAndOriginWithinBudget() {
        val refs = listOf(MemoryReference("a", "Pomar", "Colheita em setembro", BrainKind.GOAL, "Markdown Pomar.md", 5),
            MemoryReference("b", "Irrigação", "Gotejamento", BrainKind.DECISION, "Manual", 3))
        val block = memoryReferenceBlock(refs, 900)
        assertTrue("[Objetivo] Pomar" in block && "origem: Markdown Pomar.md" in block && "[Decisão] Irrigação" in block)
        val short = memoryReferenceBlock(refs, 80)
        assertTrue(short.length <= 80 && "Pomar" in short)
        assertFalse("Irrigação" in short)
        assertEquals("", memoryReferenceBlock(emptyList(), 900))
    }

    @Test fun localBudgetShrinksWithHeatAndEconomyAndTrimKeepsSurrogates() {
        val normal = localBudget(economy = false, thermal = 0)
        val eco = localBudget(economy = true, thermal = 0)
        val warm = localBudget(economy = false, thermal = 2)
        assertTrue(normal.genesisChars > eco.genesisChars && eco.genesisChars > warm.genesisChars)
        assertTrue(normal.memoryChars > eco.memoryChars && eco.memoryChars > warm.memoryChars)
        assertEquals(1550, normal.genesisChars)
        val emoji = "abc😀def"
        val cut = trimToBudget(emoji, 4)
        assertFalse(cut.last().isHighSurrogate())
        assertEquals("linha 1", trimToBudget("linha 1\nlinha 2 longa", 12))
    }

    @Test fun threadsDropUnderModerateHeat() {
        assertEquals(3, modelThreads(false, 8, 0))
        assertEquals(2, modelThreads(false, 8, 2))
        assertEquals(2, modelThreads(true, 8, null))
        assertEquals(1, modelThreads(false, 1, 3))
    }

    @Test fun timeoutWithTextBecomesContinuablePartialOnlyInChat() {
        val packet = "Tresposta pela metade".toByteArray()
        val partial = decodeLocalAnswer(packet, LocalModel.LFM, 90_000, plan = false, partialOnTimeout = true,
            timeoutMessage = "x")
        assertTrue(partial.incomplete && partial.timedOut)
        assertEquals("resposta pela metade", partial.text)
        // Sem autorização (laboratório) ou em planos, o comportamento anterior é mantido.
        assertThrows(ApiFailure::class.java) { decodeLocalAnswer(packet, LocalModel.LFM, 90_000, plan = false) }
        assertThrows(ApiFailure::class.java) {
            decodeLocalAnswer(packet, LocalModel.LFM, 90_000, plan = true, partialOnTimeout = true)
        }
        val empty = assertThrows(ApiFailure::class.java) {
            decodeLocalAnswer("T".toByteArray(), LocalModel.LFM, 90_000, plan = false, partialOnTimeout = true,
                timeoutMessage = localStopMessage(LocalStop.TIMEOUT_BEFORE_ANSWER, 90_200, 2600, true))
        }
        assertTrue("90 s" in empty.message.orEmpty() && "2600 caracteres" in empty.message.orEmpty())
    }

    @Test fun stopMessagesExplainWhatHappened() {
        assertEquals("Geração local cancelada.", localStopMessage(LocalStop.CANCELLED, 1, 1, false))
        assertTrue("Continuar" in localStopMessage(LocalStop.TIMEOUT_DURING_ANSWER, 90_000, 900, false))
        assertTrue("modo econômico" in localStopMessage(LocalStop.TIMEOUT_BEFORE_ANSWER, 90_000, 900, true))
    }

    @Test fun orphanedRunningRecordsAreDetected() {
        val rows = listOf(WorkRecord("lab:LFM", "Lab", WorkKind.COMPUTE, WorkStatus.RUNNING, "x"),
            WorkRecord("chat", "Chat", WorkKind.TRANSFER, WorkStatus.RUNNING, "x"),
            WorkRecord("done", "Feito", WorkKind.COMPUTE, WorkStatus.DONE, "x"))
        assertEquals(listOf("lab:LFM"), orphanedRecords(rows, setOf("chat")).map(WorkRecord::id))
    }

    @Test fun benchmarkBlockReasonNamesTheActivity() {
        assertNull(labBlockedBy(false, emptyList()))
        assertTrue("Memória · Importador nativo offline" in labBlockedBy(false, listOf("Memória · Importador nativo offline")).orEmpty())
        assertTrue("Helena Local" in labBlockedBy(true, emptyList()).orEmpty())
    }

    @Test fun labClassifiesCurrentEngineTimeoutMessage() {
        val row = JSONObject().put("case", 1).put("area", localLabCases[0].group).put("command", localLabCases[0].command)
            .put("output", JSONObject.NULL).put("error", "Timeout no modelo local. Tente uma solicitação mais curta.")
            .put("operational", false).put("executionFailed", true).put("totalMs", 90_000)
        val run = parseLabRun("LFM", "LFM3", JSONObject().put("results", JSONArray().put(row)))
        assertEquals(LabOutcome.TIMEOUT, run.rows.single().outcome)
        assertEquals(1, run.timeouts)
    }
}
