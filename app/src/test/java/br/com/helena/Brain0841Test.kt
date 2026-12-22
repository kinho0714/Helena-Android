package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.4.1 · 001/002 (abas) e Segundo Cérebro: árvore, exclusão lógica reversível e textos de remoção. */
class Brain0841Test {
    private fun node(key: String, title: String, kind: BrainKind, origin: BrainOrigin = BrainOrigin.USER) =
        BrainNode(brainId(key), title, "corpo $key", kind, origin, "fonte", 1, 1)
    private fun edge(from: BrainNode, to: BrainNode, label: String) =
        BrainEdge(brainId("${from.id}>${to.id}"), from.id, to.id, label, "estrutura", true, 1)

    private val project = node("p", "Projeto 084", BrainKind.PROJECT, BrainOrigin.PROJECT_STORE)
    private val doc = node("d", "Projeto 084", BrainKind.DOCUMENT, BrainOrigin.MARKDOWN)
    private val section = node("s", "Projeto 084", BrainKind.KNOWLEDGE, BrainOrigin.SECTION)
    private val loose = node("l", "Calculadora", BrainKind.KNOWLEDGE)
    private val graph = BrainGraph(listOf(section, loose, doc, project),
        listOf(edge(project, doc, "contém documento"), edge(doc, section, "contém seção")))

    @Test fun `001 Muse aceita auth muse ai como host exato sem curinga`() {
        val hosts = Provider.MUSE.embeddedHosts
        assertTrue("auth.muse.ai" in hosts && "muse.ai" in hosts)
        assertFalse(hosts.any { it.startsWith("*") || it.startsWith(".") })
    }

    @Test fun `002 guia de entrada federada diz suporte sessao e alternativa`() {
        val g = federatedGuide("accounts.google.com", "Gemini")
        assertTrue(g.support.contains("Google") && g.support.contains("não suportada"))
        assertTrue(g.session.contains("navegador do aparelho"))
        assertTrue(g.alternative.contains("API em Integrações"))
    }

    @Test fun `biblioteca em arvore projeto documento secao cada item uma vez`() {
        val rows = libraryTree(graph.nodes, graph.edges)
        // Raízes na ordem recebida (recentes); filhos logo abaixo do pai.
        assertEquals(listOf(loose.id, project.id, doc.id, section.id), rows.map { it.node.id })
        assertEquals(listOf(0, 0, 1, 2), rows.map { it.depth })
        assertEquals("Projeto 084", rows[2].parentTitle)
        assertEquals(graph.nodes.size, rows.map { it.node.id }.toSet().size)
    }

    @Test fun `exclusao logica some da memoria persiste e e reversivel`() {
        val a = node("a", "Calculadora", BrainKind.KNOWLEDGE); val b = node("b", "Decisão da calculadora", BrainKind.DECISION)
        val section = b
        val simple = BrainGraph(listOf(a, b), listOf(BrainEdge(brainId("ab"), a.id, b.id, "relacionado", "evidência", false, 1))).validated()
        val off = simple.withActivity(section.id, active = false)
        assertTrue(section.id in off.inactiveNodes)
        val active = off.withoutInactive()
        assertFalse(active.nodes.any { it.id == section.id })
        assertFalse(active.edges.any { it.to == section.id })
        assertTrue(recallMemory(active, "calculadora", null, emptyList(), 6).found.none { it.node.id == section.id })
        val reloaded = decodeBrain(off.encodeBrain())
        assertEquals(setOf(section.id), reloaded.inactiveNodes)
        assertTrue(reloaded.nodes.any { it.id == section.id }) // continua na Biblioteca
        assertTrue(reloaded.withActivity(section.id, active = true).inactiveNodes.isEmpty())
        assertTrue(decodeBrain(simple.encodeBrain()).inactiveNodes.isEmpty())
        // Arquivo da 0.8.4 (sem o campo novo) continua abrindo.
        val legacy = org.json.JSONObject(String(simple.encodeBrain())).apply { remove("inactiveNodes") }.toString().toByteArray()
        assertTrue(decodeBrain(legacy).inactiveNodes.isEmpty())
    }

    @Test fun `resumo de remocao com plural correto`() {
        assertEquals("Nenhum item pode ir à lixeira.", removalSummary(0, 0, 0))
        assertEquals("1 item vai à lixeira · 1 seção dependente · 2 relações.", removalSummary(1, 1, 2))
        assertEquals("3 itens vão à lixeira · 1 relação.", removalSummary(3, 0, 1))
    }
}
