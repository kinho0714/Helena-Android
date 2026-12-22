package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.6 PRE R4 · Regras puras da tela Gerenciar projetos / Zerar memória. Projetos fictícios; nada é gravado. */
class R4UiCleanupTest {
    private val a = ProjectDocument("11111111-1111-4111-8111-111111111111", "Teste Aurora")
    private val b = ProjectDocument("22222222-2222-4222-8222-222222222222", "Teste Órbita")
    private val c = ProjectDocument("33333333-3333-4333-8333-333333333333", "Livro Hélio")
    private val all = listOf(a, b, c)

    @Test fun exatamenteUmModo() {
        assertEquals(R4CleanupRequest(emptySet(), true), r4CleanupRequest(R4CleanupMode.MEMORY, setOf(a.id), all))
        assertEquals(R4CleanupRequest(setOf(a.id, b.id), false), r4CleanupRequest(R4CleanupMode.PROJECTS, setOf(a.id, b.id), all))
        assertNull("projetos exigem seleção", r4CleanupRequest(R4CleanupMode.PROJECTS, emptySet(), all))
    }

    @Test fun soIdsReaisDaListaAtual() {
        assertNull("ID de nó ou de projeto já removido não vale", r4CleanupRequest(R4CleanupMode.PROJECTS, setOf(a.id, "p1"), all))
        assertNull(r4CleanupRequest(R4CleanupMode.PROJECTS, setOf(a.id), listOf(b)))
    }

    @Test fun aplicarExigePreviaVigenteEConfirmacao() {
        val req = R4CleanupRequest(setOf(a.id), false)
        val previewed = R4CleanupStep.Previewed(req, "Escopo: 1 projeto · revisão r1")
        assertFalse(r4CanApply(previewed, req, confirmed = false))
        assertTrue(r4CanApply(previewed, req, confirmed = true))
        assertFalse("outra seleção", r4CanApply(previewed, R4CleanupRequest(setOf(b.id), false), true))
        assertFalse("sem pedido", r4CanApply(previewed, null, true))
        assertFalse("prévia vazia", r4CanApply(R4CleanupStep.Previewed(req, "  "), req, true))
        assertFalse(r4CanApply(R4CleanupStep.Choosing, req, true))
        assertFalse("já aplicando", r4CanApply(R4CleanupStep.Applying(req, "x"), req, true))
    }

    @Test fun mudarSelecaoDescartaPrevia() {
        val req = R4CleanupRequest(setOf(a.id), false)
        val previewed = R4CleanupStep.Previewed(req, "x")
        assertEquals(previewed, r4AfterSelectionChange(previewed, req))
        assertEquals(R4CleanupStep.Choosing, r4AfterSelectionChange(previewed, R4CleanupRequest(setOf(a.id, b.id), false)))
        assertEquals(R4CleanupStep.Choosing, r4AfterSelectionChange(previewed, R4CleanupRequest(emptySet(), true)))
        val done = R4CleanupStep.Done(req, "ok")
        assertEquals("resultado não some ao limpar a seleção", done, r4AfterSelectionChange(done, null))
    }

    @Test fun cancelarAntesDeAplicarNuncaDurante() {
        val req = R4CleanupRequest(setOf(a.id), false)
        assertTrue(r4CanCancel(R4CleanupStep.Previewing(req)))
        assertTrue(r4CanCancel(R4CleanupStep.Previewed(req, "x")))
        assertTrue(r4CanCancel(R4CleanupStep.Failed(req, "x")))
        assertFalse(r4CanCancel(R4CleanupStep.Applying(req, "x")))
    }

    @Test fun recarregarMantemSoOQueExiste() {
        assertEquals(setOf(b.id), r4Reselect(setOf(a.id, b.id), listOf(b, c)))
        assertTrue(r4Reselect(setOf(a.id), emptyList()).isEmpty())
    }

    @Test fun buscaPorNomeOuId() {
        assertEquals(listOf(a, b), r4FilterProjects(all, "teste"))
        assertEquals(listOf(b), r4FilterProjects(all, "orbita"))
        assertEquals(listOf(c), r4FilterProjects(all, "3333-4333"))
        assertEquals(listOf(c, a, b), r4FilterProjects(all, " "))
        assertTrue(r4FilterProjects(all, "inexistente").isEmpty())
    }

    @Test fun duploToqueNaoDisparaDuasVezes() {
        val flight = R4SingleFlight()
        assertTrue(flight.tryEnter())
        assertFalse(flight.tryEnter())
        assertTrue(flight.busy)
        flight.leave()
        assertTrue(flight.tryEnter())
    }

    @Test fun mensagemSegura() {
        assertEquals("Projeto em execução: Teste Aurora", r4SafeMessage(IllegalStateException("Projeto em execução: Teste Aurora")))
        assertEquals("falhou", r4SafeMessage(RuntimeException(), "falhou"))
        assertEquals("falhou", r4SafeMessage(RuntimeException("token sk-" + ('a'..'x').joinToString("") + "123456"), "falhou"))
        assertFalse(r4SafeMessage(RuntimeException("a\u0000b\nc")).any(Char::isISOControl))
        assertTrue(r4SafeMessage(RuntimeException("x".repeat(500))).length <= 240)
    }

    @Test fun explicacoesSeparamOsModos() {
        assertTrue(r4ModeExplanation(R4CleanupMode.MEMORY).contains("Nenhum projeto sai"))
        assertTrue(r4ModeExplanation(R4CleanupMode.PROJECTS).contains("em execução"))
        listOf("abas", "contas", "credenciais", "conversas", "integrações", "tarefas", "backup").forEach {
            assertTrue(it, R4CleanupKeeps.contains(it))
        }
        val names = R4ActionGuide.map { it.first }
        listOf("Ocultar do grafo", "Tirar da memória ativa", "Voltar à memória ativa", "Enviar à lixeira", "Excluir definitivamente",
            "Gerenciar projetos", "Zerar memória").forEach { assertTrue(it, it in names) }
    }

    @Test fun protegidosDeProjetoApontamParaGerenciar() {
        val g = BrainGraph(listOf(
            BrainNode("p", "Teste Aurora", "", BrainKind.PROJECT, BrainOrigin.PROJECT_STORE, a.id, 0, 0),
            BrainNode("k", "Nota", "", BrainKind.KNOWLEDGE, BrainOrigin.USER, "Manual", 0, 0)))
        assertTrue(r4BlockedHasProjects(g, setOf("p")))
        assertFalse(r4BlockedHasProjects(g, setOf("k")))
        assertFalse(r4BlockedHasProjects(g, emptySet()))
    }

    @Test fun selecaoLegivelComNomeEId() {
        assertEquals(listOf("Teste Aurora · ID ${a.id}", "Teste Órbita · ID ${b.id}"), r4SelectionLines(setOf(b.id, a.id), all))
        assertEquals(listOf("ID x (fora da lista atual)"), r4SelectionLines(setOf("x"), all))
    }
}
