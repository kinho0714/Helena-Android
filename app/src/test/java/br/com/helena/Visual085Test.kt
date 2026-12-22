package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.5 · Funções puras da frente visual (estado em linguagem simples, sem inventar dados). */
class Visual085Test {
    @Test fun `envio direto falha fechado e diz o estado`() {
        assertTrue(envioLegenda(ativo = true, disponivel = false).contains("revogar"))
        assertTrue(envioLegenda(ativo = false, disponivel = false).startsWith("Indisponível"))
        assertTrue(envioLegenda(ativo = true, disponivel = true).startsWith("Ligado"))
        assertTrue(envioLegenda(ativo = false, disponivel = true).contains("prévia"))
    }

    @Test fun `ultima verificacao nunca inventa data`() {
        val now = 1_000_000_000_000L
        assertEquals("Ainda não verificado", visual085LastCheck(0L, now))
        assertEquals("Última verificação agora", visual085LastCheck(now - 10_000, now))
        assertEquals("Última verificação há 5 min", visual085LastCheck(now - 5 * 60_000, now))
        assertEquals("Última verificação há 3 h", visual085LastCheck(now - 3 * 3_600_000, now))
        assertTrue(visual085LastCheck(now - 3 * 86_400_000L, now).startsWith("Última verificação em "))
    }

    @Test fun `busca de provedor mantem escolhido e outro site`() {
        val r = visual085FilterProviders("grok", Provider.CHATGPT)
        assertTrue(Provider.GROK in r && Provider.CHATGPT in r && Provider.CUSTOM in r)
        assertEquals(3, r.size)
        assertEquals(Provider.entries.toList(), visual085FilterProviders("", Provider.CHATGPT))
        assertTrue(visual085Matches(Provider.GEMINI, "google"))
        assertEquals(listOf(Provider.CHATGPT, Provider.CUSTOM), visual085FilterProviders("zzz", Provider.CHATGPT))
    }

    @Test fun `executores agrupados sem grupos vazios`() {
        fun e(id: String, k: IntegrationKind) = IntegrationEntry(id, k, id, "o", emptyList(), "Disponível", true, null, "d", "x", true)
        val g = visual085ExecutorGroups(listOf(e("a", IntegrationKind.API), e("t", IntegrationKind.TAB), e("b", IntegrationKind.API)))
        assertEquals(listOf("Contas de API", "Abas assistidas"), g.map { it.first })
        assertEquals(2, g[0].third.size)
    }
}
