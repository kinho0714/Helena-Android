package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.6 PRE R4 · Estado da Revisão coerente com a análise. Estados fictícios. */
class R4UiReviewTest {
    private fun lines(n: Int, vararg special: Pair<Int, String>): List<String> =
        (1..n).map { i -> "$i. " + (special.toMap()[i] ?: "Aguardando") }

    // Cenário do teste físico: Gemini 503 na parte 1 de 9, seis partes pendentes, nenhuma proposta.
    private val gemini503 = BrainAnalysisState(completed = 0, parts = 9, consideredByModel = 0, added = 0, rejected = 0,
        analyzedTotal = 0, canContinue = true, pending = 6, batch = "abcdef0123-GEMINI",
        partStatus = lines(9, 1 to "Serviço indisponível · HTTP 503 · Gemini API · Introdução"))

    @Test fun falha503NaoViraTudoRevisado() {
        val s = r4ReviewStatus(0, gemini503, running = false)
        assertEquals(R4ReviewPhase.FAILED, s.phase)
        assertNotEquals("Tudo revisado", s.title)
        assertEquals("A análise parou na parte 1 de 9", s.title)
        assertTrue(s.detail, s.detail.contains("Serviço indisponível · HTTP 503"))
        assertTrue(s.detail, s.detail.contains("0 de 9 partes concluídas"))
        assertTrue(s.detail, s.detail.contains("9 partes por analisar"))
        assertTrue(s.resumable)
        assertEquals(Visual086Tone.FAILED, s.tone)
    }

    @Test fun emAndamentoNuncaRetomavel() {
        val s = r4ReviewStatus(3, gemini503.copy(completed = 4, added = 3, partStatus = lines(9, 5 to "Em análise · Gemini API · x")), running = true)
        assertEquals(R4ReviewPhase.RUNNING, s.phase)
        assertFalse(s.resumable)
        assertTrue(s.detail, s.detail.contains("4 de 9 partes concluídas"))
        assertTrue(s.detail, s.detail.contains("3 propostas aguardam"))
    }

    @Test fun interrompidaPeloUsuario() {
        val st = gemini503.copy(completed = 3, pending = 1, partStatus = lines(9, 1 to "OK", 2 to "OK", 3 to "OK", 4 to "Pausada · Helena Local · x"))
        val s = r4ReviewStatus(2, st, running = false)
        assertEquals(R4ReviewPhase.PAUSED, s.phase)
        assertEquals("Análise interrompida na parte 4 de 9", s.title)
        assertTrue(s.resumable)
        assertTrue(s.detail.contains("O que já foi analisado está salvo"))
    }

    @Test fun parcialComTrechosParaRefazer() {
        val st = gemini503.copy(completed = 8, pending = 1, partStatus = lines(9, *((1..9).map { it to (if (it == 2) "Revisar · Nativo · x" else "OK") }.toTypedArray())))
        val s = r4ReviewStatus(0, st, running = false)
        assertEquals(R4ReviewPhase.PARTIAL, s.phase)
        assertTrue(s.resumable)
        assertTrue(s.detail, s.detail.contains("1 parte com trechos para refazer"))
    }

    @Test fun concluidaComESemPropostas() {
        val st = gemini503.copy(completed = 9, pending = 0, partStatus = lines(9, *((1..9).map { it to "OK" }.toTypedArray())))
        assertEquals(R4ReviewPhase.DONE, r4ReviewStatus(4, st, false).phase)
        val empty = r4ReviewStatus(0, st, false)
        assertEquals(R4ReviewPhase.ALL_REVIEWED, empty.phase)
        assertTrue(empty.detail.contains("9 de 9"))
        assertFalse(empty.resumable)
    }

    @Test fun estadosVaziosSemAnalise() {
        assertEquals(R4ReviewPhase.ALL_REVIEWED, r4ReviewStatus(0, null, false).phase)
        assertEquals(R4ReviewPhase.WAITING_DECISION, r4ReviewStatus(5, null, false).phase)
        val saved = listOf(R4SavedAnalysis("d1", "Dossiê fictício.md", MemoryEngine.GEMINI, 6))
        val s = r4ReviewStatus(0, null, false, saved)
        assertEquals(R4ReviewPhase.SAVED_INCOMPLETE, s.phase)
        assertTrue(s.detail, s.detail.startsWith("6 partes pendentes em 1 documento"))
        assertTrue(s.resumable)
        assertEquals(R4ReviewPhase.ALL_REVIEWED, r4ReviewStatus(0, null, false, listOf(saved[0].copy(pendingParts = 0))).phase)
    }

    @Test fun parteComFalhaPrevaleceSobreInterrupcao() {
        val st = gemini503.copy(partStatus = lines(3, 1 to "Pausada · x", 2 to "Limite de uso · aguarde o provedor · Gemini API · y"))
        val issue = r4PartIssue(st, running = false)!!
        assertEquals(2, issue.part); assertTrue(issue.failure); assertEquals("Limite de uso", issue.reason)
        assertNull("rodando, 'Em análise' não é interrupção", r4PartIssue(gemini503.copy(partStatus = lines(2, 1 to "Em análise · x")), running = true))
        assertNull(r4PartIssue(null, false))
    }

    @Test fun avisoAntigoSoNaRevisaoEDispensavel() {
        assertTrue(r4ShowRunnerNotice(onReview = true, running = false, notice = "Gemini · falhou", dismissed = null))
        assertFalse("fora da Revisão é contexto velho", r4ShowRunnerNotice(false, false, "Gemini · falhou", null))
        assertFalse("outra análise rodando", r4ShowRunnerNotice(true, true, "Gemini · falhou", null))
        assertFalse("dispensado", r4ShowRunnerNotice(true, false, "Gemini · falhou", "Gemini · falhou"))
        assertTrue("aviso novo volta", r4ShowRunnerNotice(true, false, "Local · ok", "Gemini · falhou"))
        assertFalse(r4ShowRunnerNotice(true, false, " ", null))
    }

    @Test fun alvoDaRetomadaPeloLote() {
        val doc = BrainDocument("doc1", "Dossiê.md", "d", "abcdef0123456789", null, 0)
        val g = BrainGraph(documents = listOf(doc))
        assertEquals(doc to MemoryEngine.GEMINI, r4AnalysisTarget(gemini503, g))
        assertNull("documento fora da memória ativa", r4AnalysisTarget(gemini503, BrainGraph()))
        assertNull(r4AnalysisTarget(gemini503.copy(batch = ""), g))
        assertNull(r4AnalysisTarget(gemini503.copy(batch = "abcdef0123-XYZ"), g))
    }
}
