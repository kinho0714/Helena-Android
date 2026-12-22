package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class R4MemoryTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 1000L
    @Test fun sharedDocumentSurvivesPhysicalRemovalAndReload() {
        val text = "# Documento comum\n\nFonte fictícia."
        val a = PortableProject(newBrainId(),"Alfa",projectFile("a.md",text))
        val b = PortableProject(newBrainId(),"Beta",projectFile("b.md",text))
        val graph = indexed(a,b)
        val keep = File(temp.root,"shared.md")
        val ids = setOf(a.id)
        val remaining = r4RemoveProjects(graph,ids).graph
        remaining.preserveShared086(ids, { id,_ -> if(id == a.id) a.file else keep },
            { _,bytes -> keep.writeBytes(bytes) })
        assertTrue(a.file.delete())
        assertEquals(text,keep.readText())
        val reloaded = indexBrainProjects(decodeBrain(remaining.encodeBrain()), listOf(b))
        assertEquals(1,reloaded.documents.size)
        assertTrue(reloaded.edges.any { it.from == brainProjectId(b.id) && it.to == reloaded.documents.single().nodeId })
    }

    private fun projectFile(name: String, text: String): File =
        File(temp.newFolder(), name).apply { writeText(text) }

    private fun indexed(vararg projects: PortableProject): BrainGraph =
        indexBrainProjects(BrainGraph(), projects.toList())

    @Test fun removingProjectKeepsSharedKnowledgeAndOtherProject() {
        val aurora = PortableProject(newBrainId(), "Aurora",
            projectFile("aurora.md", "# Aurora\n\nProjeto fictício A.\n## Motor\nUsa Flutter."))
        val nebulosa = PortableProject(newBrainId(), "Nebulosa",
            projectFile("nebulosa.md", "# Nebulosa\n\nProjeto fictício B."))
        var graph = indexed(aurora, nebulosa)
        graph = applyBrainEdit(graph, BrainEdit.Write(null, BrainKind.KNOWLEDGE,
            "Decisão compartilhada", "Vale para os dois projetos."), now)
        val shared = graph.nodes.first { it.title == "Decisão compartilhada" }

        val removal = r4RemoveProjects(graph, setOf(aurora.id))
        val next = removal.graph
        assertTrue(next.nodes.none { it.id == brainProjectId(aurora.id) })
        assertTrue(next.nodes.any { it.id == brainProjectId(nebulosa.id) })
        assertTrue(next.nodes.any { it.id == shared.id })
        assertTrue(next.documents.none { it.legacyId == aurora.id })
        assertTrue(next.documents.any { it.legacyId == nebulosa.id })
        assertTrue(next.edges.none { it.from in removal.removedNodeIds || it.to in removal.removedNodeIds })
        // Tombstones impedem ressurreição por sincronização.
        assertTrue(brainProjectId(aurora.id) in next.purgedIds)
        val merged = mergeBrain(next, graph, emptyMap())
        assertTrue(merged.nodes.none { it.id == brainProjectId(aurora.id) })
        // Reindexação sem o projeto removido não recria nada.
        val reindexed = indexBrainProjects(next, listOf(nebulosa))
        assertTrue(reindexed.nodes.none { it.id == brainProjectId(aurora.id) })
    }

    @Test fun resetMemoryKeepsProjectsAndBlocksOldProposals() {
        val aurora = PortableProject(newBrainId(), "Aurora",
            projectFile("aurora.md", "# Aurora\n\nProjeto fictício."))
        var graph = indexed(aurora)
        graph = applyBrainEdit(graph, BrainEdit.Write(null, BrainKind.KNOWLEDGE,
            "Segredo de trabalho", "Conhecimento manual fictício."), now)
        val manual = graph.nodes.first { it.title == "Segredo de trabalho" }
        graph = graph.moveToTrash(setOf(manual.id), now + 1)

        val reset = r4ResetMemory(graph, listOf(aurora))
        assertTrue(reset.nodes.any { it.id == brainProjectId(aurora.id) })
        assertTrue(reset.documents.any { it.legacyId == aurora.id })
        assertTrue(reset.nodes.none { it.id == manual.id })
        assertTrue(reset.trash.isEmpty())
        assertTrue(manual.id in reset.purgedIds)
        // Sincronização com o grafo antigo não ressuscita o conhecimento zerado.
        val merged = mergeBrain(reset, graph, emptyMap())
        assertTrue(merged.nodes.none { it.id == manual.id })
    }

    @Test fun reimportAfterPurgeUsesNewGenerationWithoutResurrecting() {
        val original = inspectBrainMarkdown("# Aurora\n\nNota fictícia\n## Seção\nDetalhe".toByteArray())
        var graph = BrainGraph().addBrainDocument(original, "notas.md", null, null, now)
        val firstId = brainDocumentId(original.contentHash)

        // Duplicata ativa.
        assertEquals(R4ImportDecision.DUPLICATE_ACTIVE,
            r4ImportDecision(graph, original.contentHash).first)

        // Na lixeira: restaurável, não reimportável.
        graph = graph.moveToTrash(setOf(firstId), now + 1)
        assertEquals(R4ImportDecision.IN_TRASH, r4ImportDecision(graph, original.contentHash).first)

        // Expurgado: reimportação explícita em nova geração.
        graph = graph.purgeTrash(setOf(firstId), now + 2)
        val (decision, generation) = r4ImportDecision(graph, original.contentHash)
        assertEquals(R4ImportDecision.REIMPORT_PURGED, decision)
        assertEquals(1, generation)
        val reimported = graph.addBrainDocument(original, "notas.md", null, null, now + 3,
            extract = false, generation = generation)
        val doc = reimported.documents.single()
        assertEquals(1, doc.generation)
        assertNotEquals(firstId, doc.nodeId)
        assertTrue(firstId in reimported.purgedIds)
        // Round-trip de persistência preserva a geração.
        val reopened = decodeBrain(reimported.encodeBrain())
        assertEquals(doc, reopened.documents.single())
        // Proposta antiga da versão descartada continua rejeitada.
        val oldProposal = BrainProposal(newBrainId(), "Markdown $firstId", "Detalhe",
            to = BrainNode(newBrainId(), "Detalhe", "Detalhe", BrainKind.KNOWLEDGE,
                BrainOrigin.USER, "Markdown $firstId", now, now))
        assertTrue(reimported.rejectsProposal(oldProposal))
    }

    @Test fun privateBackupRoundTripAndTamperDetection() {
        val aurora = PortableProject(newBrainId(), "Aurora",
            projectFile("aurora.md", "# Aurora\n\nProjeto fictício."))
        val graph = indexed(aurora)
        val dir = File(temp.newFolder(), "backup")
        r4WriteBackup(dir, graph,
            listOf(ProjectDocument(aurora.id, aurora.title) to aurora.file),
            aurora.id, mapOf(aurora.id to SpaceLinks(summary = "Resumo fictício")),
            null, null, now)
        val contents = r4ReadBackup(dir)
        assertEquals(graph, contents.graph)
        assertEquals(listOf(ProjectDocument(aurora.id, "Aurora")), contents.projects)
        assertEquals(aurora.id, contents.activeId)
        assertEquals("Resumo fictício", contents.spaces.getValue(aurora.id).summary)
        assertEquals(aurora.file.readText(),
            contents.projectFiles.getValue(aurora.id).readText())

        File(dir, "knowledge.json").appendText(" ")
        assertThrows(IllegalArgumentException::class.java) { r4ReadBackup(dir) }
    }

    @Test fun interruptedAnalysisResumesOnlyMissingParts() {
        // Gemini 503 na parte 1 de 9: cursor em 1, parte 0 pendente.
        val ledger = PartLedger().mark(0, "Serviço indisponível · Gemini indisponível (HTTP 503)")
        val plan = r4ResumePlan(ledger, total = 9, cursor = 1, pending = setOf(0))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7, 8), plan.missing)
        assertTrue(plan.interrupted)

        val done = PartLedger((0..8).associateWith { "OK · Gemini · Seção" })
        val finished = r4ResumePlan(done, total = 9, cursor = 9, pending = emptySet())
        assertTrue(finished.missing.isEmpty())
        assertEquals(9, finished.completed)
        assertFalse(finished.interrupted)

        val partial = PartLedger((0..4).associateWith { "OK · Gemini · Seção" })
            .mark(5, "Serviço indisponível · Gemini indisponível (HTTP 503)")
        val resumed = r4ResumePlan(partial, total = 9, cursor = 6, pending = setOf(5))
        assertEquals(listOf(5, 6, 7, 8), resumed.missing)
        assertEquals(5, resumed.completed)
    }
}
