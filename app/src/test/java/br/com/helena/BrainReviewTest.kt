package br.com.helena

import java.io.ByteArrayOutputStream
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrainReviewTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 1000L

    private fun graphWithDocument(text: String): BrainGraph =
        BrainGraph().addBrainDocument(inspectBrainMarkdown(text.toByteArray()), "notas.md", null, null, now)

    @Test fun noFactFromFencedOrIndentedCodeAndOriginalIsUntouched() {
        val original = "# Reunião\n\n~~~\nPessoa: Intruso no bloco\n~~~\n\n    Projeto: comando suspeito\n\nTecnologia — SQLite: SQLite guarda a memória."
        val graph = graphWithDocument(original)
        val chunk = knowledgeSource(original)
        val proposals = documentCandidates(graph, graph.documents.single(), chunk, now)
        assertEquals(listOf("SQLite"), proposals.map(BrainProposal::title))
        assertEquals(BrainKind.TECHNOLOGY, proposals.single().to?.kind)
        assertTrue("Intruso" in original)
        assertFalse("Intruso" in chunk)
        assertFalse("comando suspeito" in chunk)
        assertTrue(graph.revisions.isEmpty())
    }

    @Test fun chunksPreserveCharactersAndVisitTheEnd() {
        val source = ("Linha com símbolo 🌟 e português.\n").repeat(200) + "última"
        val parts = brainDocumentParts(source, 113).toList()
        assertEquals(source, parts.joinToString(""))
        assertTrue(parts.all { it.length <= 113 && !it.last().isHighSurrogate() })
        assertEquals((12..23).toList(), analysisWindow(50, 12).toList())
        assertEquals(listOf(48, 49), analysisWindow(50, 48).toList())
        assertTrue(analysisWindow(50, 50).isEmpty())
    }

    @Test fun modelReferencesMustExistInLiteralSource() {
        val original = "A laCreme usa SQLite para registrar decisões."
        val graph = graphWithDocument(original)
        val doc = graph.documents.single()
        val raw = """[{"titulo":"SQLite","trecho":"A laCreme usa SQLite para registrar decisões.","categoria":"TECHNOLOGY"}]"""
        assertEquals("SQLite", parseBrainModel(graph, doc, original, emptyList(), raw, now).single().title)
        assertThrows(IllegalArgumentException::class.java) {
            parseBrainModel(graph, doc, original, emptyList(), raw.replace("registrar", "apagar"), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseBrainModel(graph, doc, original, emptyList(), raw.replace("TECHNOLOGY", "DOCUMENT").replace("SQLite", "SQL"), now)
        }
    }

    @Test fun batchRetainsValidProposalAndRealWhitespaceFromSource() {
        val original = "A laCreme usa SQLite para\n registrar decisões."
        val graph = graphWithDocument(original)
        val raw = """[
            {"titulo":"SQLite","trecho":"A laCreme usa SQLite para registrar decisões.","categoria":"TECHNOLOGY"},
            {"titulo":"Postgres","trecho":"A laCreme usa Postgres para registrar decisões.","categoria":"TECHNOLOGY"}
        ]"""
        val result = parseBrainBatch(graph, graph.documents.single(), original, emptyList(), raw, now)
        assertEquals(1, result.rejected)
        assertEquals(original, result.proposals.single().quote)
    }

    @Test fun relationshipUsesAnExistingCandidateAndBothEndpoints() {
        val text = "O projeto laCreme usa SQLite para a memória."
        val initial = graphWithDocument(text)
        val existing = applyBrainEdit(initial, BrainEdit.Write(null, BrainKind.PROJECT, "laCreme", ""), now)
        val candidate = existing.nodes.last()
        val raw = """[{"titulo":"SQLite","trecho":"$text","categoria":"TECHNOLOGY","relacionar":"1"}]"""
        val parsed = parseBrainModel(existing, existing.documents.single(), text, listOf(candidate), raw, now)
        assertEquals(2, parsed.size)
        val edge = parsed.single { it.relation != null }
        val changed = decideBrain(existing, edge, now)
        assertEquals(candidate.id, changed.edges.single().to)
        assertTrue(reverseBrain(changed, edge.id, now + 1).edges.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            parseBrainModel(existing, existing.documents.single(), text, listOf(candidate),
                raw.replace("\"1\"", "\"8\""), now)
        }
    }

    @Test fun duplicateAndSameTitleConflictAreHandledSeparately() {
        val old = applyBrainEdit(BrainGraph(), BrainEdit.Write(null, BrainKind.DECISION, "Prazo", "março"), now)
        val imported = old.addBrainDocument(inspectBrainMarkdown("Decisão — Prazo: Entrega em julho.".toByteArray()),
            "mudanca.md", null, null, now)
        val proposal = documentCandidates(imported, imported.documents.single(), "Decisão — Prazo: Entrega em julho.", now).single()
        assertTrue(proposal.conflict)
        val applied = decideBrain(imported, proposal, now + 1)
        assertTrue(documentCandidates(applied, imported.documents.single(), "Decisão — Prazo: Entrega em julho.", now).isEmpty())
        assertEquals("março", applied.revisions.single().proposal.from?.body)
        assertEquals("março", reverseBrain(applied, proposal.id, now + 2).nodes.first { it.title == "Prazo" }.body)
    }

    @Test fun detectsExplicitNaturalCommandsWithoutCatchingUnrelatedWork() {
        val memory = memoryIntent("Helena, memorize essa decisão.")!!
        val p = conversationCandidates(BrainGraph(), memory, "A produção começa em março.", now).single()
        assertEquals(BrainKind.DECISION, p.to?.kind)
        assertEquals("A produção começa em março.", p.quote)
        assertNull(memoryIntent("Encontre receitas de massas"))
        assertNull(memoryIntent("Atualize o APK"))
        assertNotNull(memoryIntent("Encontre contradições na minha memória"))
    }

    @Test fun changesBetweenSuggestionAndApprovalOrUndoAreNotOverwritten() {
        val before = applyBrainEdit(BrainGraph(), BrainEdit.Write(null, BrainKind.GOAL, "Meu planejamento", "Fevereiro"), now)
        val intent = memoryIntent("Atualize meu planejamento: março")!!
        val goal = before.nodes.single()
        val proposal = conversationCandidates(before, intent, null, now + 1).single()
        val edited = applyBrainEdit(before, BrainEdit.Write(goal.id, goal.kind, goal.title, "Abril"), now + 2)
        assertThrows(IllegalArgumentException::class.java) { decideBrain(edited, proposal, now + 3) }
        val changed = decideBrain(before, proposal, now + 1)
        val newer = applyBrainEdit(changed, BrainEdit.Write(goal.id, goal.kind, goal.title, "Abril"), now + 2)
        assertThrows(IllegalArgumentException::class.java) { reverseBrain(newer, proposal.id, now + 3) }
    }

    @Test fun revisionRoundTripsJournalAndZipAndV1RemainsReadable() {
        val old = BrainGraph()
        val json = JSONObject(old.encodeBrain().toString(Charsets.UTF_8)).put("version", 1).apply { remove("revisions") }
        assertEquals(old, decodeBrain(json.toString().toByteArray()))
        val intent = memoryIntent("Helena, memorize: devemos entregar o rascunho.")!!
        val p = conversationCandidates(old, intent, null, now).single()
        val graph = decideBrain(old, p, now)
        val journal = BrainJournal(File(temp.newFolder(), "graph.json")).also { it.save(graph) }
        assertEquals(graph, journal.load())
        val zip = ByteArrayOutputStream().apply { BrainArchive.write(this, BrainBundle(graph, emptyMap())) }
        val restored = BrainArchive.read(zip.toByteArray().inputStream(), temp.newFolder()).graph
        assertEquals(graph, restored)
        val merged = mergeBrain(graph, restored, emptyMap())
        assertEquals(graph, merged)
        assertTrue(reverseBrain(restored, p.id, now + 1).nodes.isEmpty())
        assertEquals(listOf(p), readBrainProposals(JSONArray().put(p.encode())))
    }

    @Test fun conversationalRemovalIsReversibleAndWillNotDropNewEdges() {
        val start = applyBrainEdit(BrainGraph(), BrainEdit.Write(null, BrainKind.KNOWLEDGE, "Nota antiga", "Revisar"), now)
        val intent = memoryIntent("Helena, exclua Nota antiga da memória")!!
        val candidate = conversationCandidates(start, intent, null, now).single()
        assertTrue(candidate.removes)
        assertEquals(1, start.nodes.size)
        val result = decideBrain(start, candidate, now + 1)
        assertTrue(result.nodes.isEmpty())
        assertEquals(start.nodes, reverseBrain(result, candidate.id, now + 2).nodes)
        val extended = applyBrainEdit(start, BrainEdit.Write(null, BrainKind.CONCEPT, "Vizinho", ""), now)
        val related = applyBrainEdit(extended, BrainEdit.Relate(start.nodes.single().id, extended.nodes.last().id,
            "depende de", "Fonte"), now)
        assertThrows(IllegalArgumentException::class.java) { decideBrain(related, candidate, now + 1) }
    }

    @Test fun authorizedLinksReturnOnlyApprovedIdentities() {
        val first = applyBrainEdit(BrainGraph(), BrainEdit.Write(null, BrainKind.CONCEPT, "Projeto Helena", "privado"), now)
        val graph = applyBrainEdit(first, BrainEdit.Write(null, BrainKind.GOAL, "Roteiro Helena", "autorizado"), now)
        val allowed = graph.nodes.last()
        val permissions = BrainContextPermission(graph.nodes.first().id, newBrainId(), setOf(allowed.id))
        assertEquals(listOf(allowed), permissions.authorized(graph, "Helena"))
    }

    @Test fun benchmarkScoringIsTypedAndFixedAndNativeMetricsAreDecoded() {
        assertTrue(localLabCases.size >= 20)
        assertEquals(localLabCases.size, localLabCases.map { it.command }.distinct().size)
        val numeric = localLabCases.first { it.field == "quantidade" }
        assertTrue(labCorrect(numeric, """{"quantidade":3}"""))
        assertFalse(labCorrect(numeric, """{"quantidade":"3"}"""))
        assertFalse(labCorrect(numeric, "quebrado"))
        val sample = "O@450,1450,11,1520000\n{\"quantidade\":3}".toByteArray()
        val answer = decodeLocalAnswer(sample, LocalModel.LFM, 1470L, false)
        assertEquals(10.0, answer.metrics?.tokensPerSecond ?: -1.0, .001)
        assertEquals(1520000L, answer.metrics?.peakRssKiB)
        assertTrue(labCorrect(numeric, answer.text))
    }
}
