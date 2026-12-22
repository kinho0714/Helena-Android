package br.com.helena

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainRelationsTest {
    private val docHash = "a".repeat(64)
    private val docId = brainDocumentId(docHash)
    private fun id(name: String) = brainId("test:$name")
    private fun node(name: String, title: String, body: String, kind: BrainKind = BrainKind.KNOWLEDGE,
        source: String = "Markdown $docId", updated: Long = 10) =
        BrainNode(id(name), title, body, kind, BrainOrigin.MARKDOWN, source, 1, updated)

    /** Retrato parecido com o teste físico: vários conhecimentos, documentos, projetos e nenhuma relação. */
    private fun dossier(): BrainGraph {
        val doc = BrainNode(docId, "Dossiê laCreme", "", BrainKind.DOCUMENT, BrainOrigin.MARKDOWN, "Importado", 1, 1)
        val nodes = listOf(
            node("cyber", "Cyberfield", "Jogo tático em desenvolvimento com Godot. Também chamado de CF.", BrainKind.PROJECT),
            node("aurora", "Aurora", "Aplicativo de diário pessoal. Interface em Flutter.", BrainKind.PROJECT),
            node("godot", "Godot", "Motor de jogos de código aberto.", BrainKind.TECHNOLOGY),
            node("flutter", "Flutter", "Framework de interface multiplataforma.", BrainKind.TECHNOLOGY),
            node("eric", "Eric Souza", "Responsável pelo design.", BrainKind.PERSON),
            node("dec1", "Aurora usará Flutter", "Decidimos que a Aurora usará Flutter na interface.", BrainKind.DECISION),
            node("task1", "Revisar mapa do Cyberfield", "Revisar o mapa da fase 2 do Cyberfield com Eric Souza.", BrainKind.TASK),
            node("state1", "Cyberfield pausado", "O Cyberfield foi pausado em maio.", BrainKind.STATE),
            node("hyp", "Monetização do Cyberfield", "Talvez a monetização use assinatura; a conferir.", BrainKind.GOAL),
            node("misc", "Receita de bolo", "Farinha, ovos e açúcar. Projeto de fim de semana.", BrainKind.KNOWLEDGE)
        )
        return BrainGraph(nodes = listOf(doc) + nodes,
            documents = listOf(BrainDocument(docId, "dossie-lacreme.md", "b".repeat(64), docHash, null, 1))).validated()
    }

    @Test fun nonexistentProjectReturnsNothingInsteadOfFalsePositives() {
        val recall = recallMemory(dossier(), "Projeto Abacaxi Lunar 987654")
        assertTrue(recall.empty)
        assertTrue(recall.unknownTerms.containsAll(listOf("abacaxi", "lunar", "987654")))
        val answer = memoryAnswer(recall)
        assertTrue(answer.startsWith("Não encontrei registros"))
        assertFalse("Receita" in answer || "Cyberfield" in answer)
        // Uma palavra existente misturada com um nome inexistente também não basta.
        assertTrue(recallMemory(dossier(), "Consulte o projeto Abacaxi Flutter 987654").found.none { it.node.title == "Receita de bolo" })
        assertTrue(recallMemory(dossier(), "status do projeto Netuno").empty)
    }

    @Test fun naturalQueryFindsEntityAliasesAndRelatedContext() {
        val graph = dossier()
        val recall = recallMemory(graph, "O que você sabe sobre o Cyberfield?")
        assertEquals("Cyberfield", recall.entity?.title)
        assertEquals("Cyberfield", recall.found.first().node.title)
        val titles = recall.found.map { it.node.title }
        assertTrue("Cyberfield pausado" in titles && "Revisar mapa do Cyberfield" in titles)
        assertFalse("Receita de bolo" in titles)
        // Alias declarado no corpo ("Também chamado de CF") não é exigido; nome curto não vira alias.
        val byAlias = recallMemory(graph, "como anda o projeto cyberfield")
        assertEquals("Cyberfield", byAlias.entity?.title)
    }

    @Test fun statusDistinguishesFactsHypothesesOutdatedAndSuperseded() {
        var graph = dossier()
        val hyp = graph.nodes.first { it.title == "Monetização do Cyberfield" }
        assertEquals(KnowledgeStatus.HYPOTHESIS, knowledgeStatus(graph, hyp))
        val fact = graph.nodes.first { it.title == "Godot" }
        assertEquals(KnowledgeStatus.FACT, knowledgeStatus(graph, fact))
        val old = graph.nodes.first { it.title == "Aurora usará Flutter" }
        val newer = node("dec2", "Aurora usará React Native", "A Aurora usará React Native.", BrainKind.DECISION)
        graph = graph.copy(nodes = graph.nodes + newer,
            edges = listOf(BrainEdge(newBrainId(), newer.id, old.id, SupersedesLabel, "Divergência aprovada", false, 2))).validated()
        assertEquals(KnowledgeStatus.SUPERSEDED, knowledgeStatus(graph, old))
        val outdated = old.copy(body = "$OutdatedMarker\n\nTexto antigo")
        val plain = dossier()
        assertEquals(KnowledgeStatus.OUTDATED, knowledgeStatus(plain.copy(nodes = plain.nodes.map { if (it.id == old.id) outdated else it }), outdated))
        assertEquals("Documento dossie-lacreme.md", readableSource(graph, fact))
    }

    @Test fun relationSuggestionsNeedEvidenceAndSkipDuplicates() {
        val graph = dossier()
        val suggestions = suggestRelations(graph, includeProvenance = false)
        fun has(from: String, to: String, label: String) = suggestions.any { it.from.title == from && it.to.title == to && it.label == label }
        assertTrue(has("Aurora usará Flutter", "Aurora", "decisão sobre"))
        assertTrue(has("Revisar mapa do Cyberfield", "Cyberfield", "tarefa de"))
        assertTrue(has("Revisar mapa do Cyberfield", "Eric Souza", "envolve"))
        assertTrue(has("Cyberfield", "Godot", "usa"))
        assertTrue(has("Aurora", "Flutter", "usa"))
        assertTrue(suggestions.all { it.evidence.startsWith("Citação") && it.evidence.length <= 240 })
        // "Projeto de fim de semana" não cita projeto nenhum: nenhuma relação inventada para a receita.
        assertTrue(suggestions.none { it.from.title == "Receita de bolo" || it.to.title == "Receita de bolo" })
        // Par já ligado e sugestão recusada não voltam.
        val aurora = graph.nodes.first { it.title == "Aurora" }
        val flutter = graph.nodes.first { it.title == "Flutter" }
        val linked = graph.copy(edges = listOf(BrainEdge(newBrainId(), flutter.id, aurora.id, "usado por", "manual", false, 1))).validated()
        assertTrue(suggestRelations(linked, includeProvenance = false).none { it.from.id == aurora.id && it.to.id == flutter.id })
        val dismissed = setOf(relationSuggestionId(aurora.id, flutter.id, "usa"))
        assertTrue(suggestRelations(graph, dismissed, includeProvenance = false).none { it.from.id == aurora.id && it.to.id == flutter.id })
        // Origem documental é relação real, separada das citações.
        assertTrue(suggestRelations(graph).any { it.rule == "origem" && it.from.id == docId })
    }

    @Test fun reorganizeStagesWithinQueueCapacityAndApprovalCreatesEdges() {
        val graph = dossier()
        assertEquals(graph.nodes.count { it.kind != BrainKind.DOCUMENT }, orphanNodes(graph).size)
        val report = reorganizeBrain(graph, emptyList(), emptySet(), 100, capacity = 5)
        assertEquals(5, report.proposals.size)
        assertTrue(report.remaining > 0)
        val approved = approveSelection(graph, report.proposals, 200)
        assertEquals(5, approved.edges.size)
        assertEquals(5, approved.revisions.size)
        assertTrue(orphanNodes(approved).size < orphanNodes(graph).size)
        // A mesma proposta não é aplicada duas vezes.
        val again = reorganizeBrain(approved, emptyList(), emptySet(), 300)
        assertTrue(again.proposals.none { p -> approved.edges.any { it.from == p.relation!!.from && it.to == p.relation!!.to } })
        // Proposta serializa e volta igual.
        val round = readBrainProposal(JSONObject(report.proposals.first().encode().toString()))
        assertEquals(report.proposals.first(), round)
    }

    @Test fun duplicatesAreReportedNotMerged() {
        val graph = dossier()
        val copy = graph.copy(nodes = graph.nodes + node("god2", "godot", "Outra nota sobre o motor.", BrainKind.TECHNOLOGY)).validated()
        val groups = duplicateGroups(copy)
        assertEquals(1, groups.size)
        assertEquals(2, groups.single().size)
    }

    @Test fun extractionSeparatesInstructionsFromKnowledge() {
        assertEquals("a Aurora usará Flutter", extractKnowledge("Helena, memorize que a Aurora usará Flutter, por favor."))
        assertEquals("o prazo do Cyberfield é junho", extractKnowledge("Registre a decisão: o prazo do Cyberfield é junho e depois me avise"))
        assertEquals("a Aurora terá modo escuro", extractKnowledge("Guarde na memória que a Aurora terá modo escuro"))
    }

    @Test fun decisionFromChatIsLinkedToEntityAndProject() {
        val graph = dossier()
        val proposal = conversationKnowledge(graph, "Memorize a decisão: a Aurora terá modo escuro no lançamento", null, null, 50)
        assertNotNull(proposal)
        proposal!!
        assertEquals(BrainKind.DECISION, proposal.to!!.kind)
        assertEquals("Aurora", proposal.topic)
        val aurora = graph.nodes.first { it.title == "Aurora" }
        assertTrue(proposal.links.any { it.nodeId == aurora.id && it.label == "decisão sobre" })
        assertFalse("Memorize" in proposal.to!!.body)
        val approved = approveSelection(graph, listOf(proposal), 60)
        val newNode = approved.nodes.first { it.id == proposal.to!!.id }
        assertTrue(approved.edges.any { it.from == newNode.id && it.to == aurora.id && it.label == "decisão sobre" })
    }

    @Test fun contradictionCreatesDivergenceAndPreservesPreviousDecision() {
        val graph = dossier()
        val old = graph.nodes.first { it.title == "Aurora usará Flutter" }
        val divergences = findDivergences(graph, "Na verdade decidimos que a Aurora vai usar React Native")
        assertEquals(old.id, divergences.single().existing.id)
        assertTrue(looksLikeDecision("Decidimos que a Aurora vai usar React Native"))
        assertFalse(looksLikeDecision("A Aurora vai usar React Native?"))
        // Concordância não é divergência.
        assertTrue(findDivergences(graph, "Confirmado: a Aurora usará Flutter").isEmpty())
        // Negação da mesma tecnologia também diverge.
        assertEquals(old.id, findDivergences(graph, "Decidimos que a Aurora não vai usar Flutter").single().existing.id)
        // Sem entidade conhecida, nada é comparado.
        assertTrue(findDivergences(graph, "Decidimos usar Kotlin no Projeto Netuno").isEmpty())
        val proposal = conversationKnowledge(graph, "Decidimos que a Aurora vai usar React Native", null, null, 70)!!
        assertTrue(proposal.links.any { it.nodeId == old.id && it.label == SupersedesLabel })
        assertTrue(proposal.reason.startsWith("Divergência"))
        val approved = approveSelection(graph, listOf(proposal), 80)
        assertEquals(old, approved.nodes.first { it.id == old.id })
        assertEquals(KnowledgeStatus.SUPERSEDED, knowledgeStatus(approved, old))
        // A anterior fica marcada como substituída na recuperação.
        val recall = recallMemory(approved, "Qual a decisão sobre a Aurora?")
        assertTrue(recall.found.any { it.node.id == old.id && it.status == KnowledgeStatus.SUPERSEDED })
    }

    @Test fun dateDivergence() {
        val graph = dossier().let { g -> g.copy(nodes = g.nodes + node("launch", "Lançamento do Cyberfield",
            "Decidimos lançar o Cyberfield em março.", BrainKind.DECISION)).validated() }
        assertEquals("Lançamento do Cyberfield", findDivergences(graph, "Decidimos lançar o Cyberfield em junho").single().existing.title)
        assertTrue(findDivergences(graph, "Decidimos lançar o Cyberfield em março").isEmpty())
    }

    @Test fun recallBlockCarriesStatusAndSource() {
        val block = recallBlock(recallMemory(dossier(), "Cyberfield"), 900)
        assertTrue("[Projeto · Fato aprovado] Cyberfield" in block)
        assertTrue("fonte: Documento dossie-lacreme.md" in block)
        assertTrue(block.length <= 900)
        assertNull(dossier().nodes.firstOrNull { it.title == "Inexistente" })
    }

    @Test fun noPrivateNeighbourSourceRelationOrMarkdownInPrompt() {
        val g = dossier()
        val x = g.nodes.first { it.title == "Cyberfield" }
        val secret = "token: AUDITORIA_FICTICIA_123"
        val y = node("n084", "Outro", secret, BrainKind.KNOWLEDGE)
        val edge = BrainEdge(brainId("e084"),x.id,y.id,"assunto","",false,12)
        val found = recallMemory(g.copy(nodes=listOf(x,y),edges=listOf(edge)), "Cyberfield")
        assertTrue(found.found.any { it.node.id == x.id })
        assertTrue(found.found.none { it.node.id == y.id })
        val first = found.found.first()
        for (entry in listOf(first.copy(source=secret),first.copy(relation=secret),first.copy(node=y))) {
            assertEquals("",recallBlock(found.copy(found=listOf(entry)),900))
        }
        val excerpt = projectExcerpt("# Projeto\n$secret\nCyberfield em teste", "Cyberfield")
        assertTrue("Cyberfield" in excerpt)
        assertFalse(secret in excerpt)
        val key = ApiConnection("gemini-3.5-flash-lite", "fake-test-key")
        val body = HelenaApi.request(Engine.GEMINI,key,"contexto",listOf(ModelMessage(true,excerpt)),true).body!!
        assertFalse("AUDITORIA_FICTICIA" in body.toString())
        for (provider in listOf(Engine.GEMINI,Engine.OPENROUTER)) {
            val conn = if(provider==Engine.GEMINI) key else ApiConnection("openai/mini","fake-test-key")
            assertTrue(runCatching { HelenaApi.request(provider,conn,"contexto",listOf(ModelMessage(false,secret),ModelMessage(true,"revisar")),true) }.exceptionOrNull() is ApiFailure)
        }
        assertTrue(unsafePayload(JSONObject().put("payload",JSONObject().put("token","valor"))))
    }

}
