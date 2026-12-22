package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.ByteArrayOutputStream
import org.json.JSONObject

class BrainTrashTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 1000L

    private fun add(g: BrainGraph, title: String, body: String = title, kind: BrainKind = BrainKind.KNOWLEDGE) =
        applyBrainEdit(g, BrainEdit.Write(null, kind, title, body), now)

    private fun relate(g: BrainGraph, from: String, to: String) =
        applyBrainEdit(g, BrainEdit.Relate(from, to, "usa", "Evidência fictícia"), now)

    @Test fun manualRemovalPersistsAcrossJournalInstancesAndRestoresExactIdentity() {
        val initial = add(add(BrainGraph(), "Nebulosa"), "Aurora")
        val (a, b) = initial.nodes
        val connected = relate(initial, a.id, b.id)
        val file = File(temp.newFolder(), "knowledge.json")
        BrainJournal(file).save(connected.moveToTrash(setOf(a.id), now + 1))
        val reopened = BrainJournal(file).load()
        assertEquals(listOf(b), reopened.nodes)
        assertTrue(reopened.edges.isEmpty())
        assertEquals(a, reopened.trash.single().root)
        assertTrue(recallMemory(reopened, "Nebulosa").found.isEmpty())
        assertFalse(exportBrainMarkdown(reopened).contains("Nebulosa"))
        val restored = reopened.restoreTrash(setOf(a.id), now + 2)
        assertEquals(connected.nodes.toSet(), restored.graph.nodes.toSet())
        assertEquals(connected.edges, restored.graph.edges)
        assertEquals(0, restored.skippedLinks)
        assertTrue(restored.graph.trash.isEmpty())
    }

    @Test fun independentRestoresReconnectWhenBothEndpointsReturn() {
        val base = add(add(BrainGraph(), "Nebulosa"), "Aurora")
        val (a, b) = base.nodes
        val connected = relate(base, a.id, b.id)
        val trashed = connected.moveToTrash(setOf(a.id), now + 1).moveToTrash(setOf(b.id), now + 2)
        val first = trashed.restoreTrash(setOf(a.id), now + 3)
        assertTrue(first.graph.edges.isEmpty())
        assertEquals(1, first.deferredLinks)
        val second = first.graph.restoreTrash(setOf(b.id), now + 4)
        assertEquals(connected.edges, second.graph.edges)
        val both = trashed.restoreTrash(setOf(a.id, b.id), now + 5)
        assertEquals(connected.edges, both.graph.edges)
        assertEquals(2, both.restored)
    }

    @Test fun permanentRemovalDoesNotRecreateMissingEndpointAndReportsLoss() {
        val base = add(add(BrainGraph(), "Nebulosa"), "Aurora")
        val (a, b) = base.nodes
        val trash = relate(base, a.id, b.id).moveToTrash(setOf(a.id, b.id), now + 1)
        val purged = trash.purgeTrash(setOf(b.id), now + 2)
        assertTrue(purged.isDiscarded(b.id))
        assertEquals(1, purged.trash.single().lostLinks)
        val restored = purged.restoreTrash(setOf(a.id), now + 3)
        assertEquals(listOf(a), restored.graph.nodes)
        assertTrue(restored.graph.edges.isEmpty())
        assertEquals(1, restored.skippedLinks)
        assertThrows(IllegalArgumentException::class.java) { restored.graph.restoreTrash(setOf(b.id), now + 4) }
    }

    @Test fun manualDuplicateConflictLeavesEntireBatchUntouched() {
        val base = add(add(BrainGraph(), "Nebulosa"), "Aurora")
        val (a, b) = base.nodes
        val trash = base.moveToTrash(setOf(a.id, b.id), now + 1)
        val collision = add(trash, a.title, a.body)
        assertThrows(IllegalArgumentException::class.java) { collision.restoreTrash(setOf(a.id, b.id), now + 2) }
        assertEquals(2, collision.trash.size)
        assertEquals(1, collision.nodes.size)
    }

    @Test fun markdownDuplicateAndSectionsStayDiscardedUntilRestore() {
        val original = inspectBrainMarkdown("# Aurora\n\nNota fictícia\n## Seção\nDetalhe".toByteArray())
        val graph = BrainGraph().addBrainDocument(original, "notas.md", null, null, now)
        val root = graph.documents.single().nodeId
        assertTrue(graph.nodes.any { it.origin == BrainOrigin.SECTION })
        val impact = graph.removalImpact(setOf(root))
        assertEquals(graph.nodes.size - 1, impact.dependents)
        val trash = graph.moveToTrash(setOf(root), now + 1)
        assertTrue(trash.nodes.isEmpty())
        assertTrue(trash.documents.isEmpty())
        assertEquals(graph.nodes.toSet(), trash.trash.single().nodes.toSet())
        assertEquals(graph.documents, trash.trash.single().documents)
        val duplicate = inspectBrainMarkdown(("\uFEFF" + original.text.replace("\n", "\r\n")).toByteArray())
        assertEquals(trash, trash.addBrainDocument(duplicate, "outro.md", null, null, now + 2))
        val restored = trash.restoreTrash(setOf(root), now + 3).graph
        assertEquals(graph.documents, restored.documents)
        assertEquals(graph.edges, restored.edges)
        val purge = trash.purgeTrash(setOf(root), now + 4)
        assertEquals(purge, purge.addBrainDocument(original, "outra.md", null, null, now + 5))
    }

    @Test fun protectedProjectSectionAndWorkspaceReferenceHaveExplicitReasons() {
        val original = temp.newFile().apply { writeText("# Projeto Aurora\n\nTexto fictício") }
        val project = PortableProject(newBrainId(), "Aurora", original)
        val indexed = add(indexBrainProjects(BrainGraph(), listOf(project)), "Nebulosa")
        val root = brainProjectId(project.id)
        val doc = indexed.documents.single().nodeId
        val section = indexed.nodes.first { it.origin == BrainOrigin.SECTION }.id
        val manual = indexed.nodes.last().id
        val mixed = indexed.removalImpact(setOf(root, doc, section, manual))
        assertEquals(setOf(manual), mixed.eligible)
        assertEquals(setOf(root, doc, section), mixed.blocked.keys)
        assertTrue(indexed.removalImpact(setOf(manual), setOf(manual)).eligible.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { indexed.moveToTrash(mixed.blocked.keys, now + 1) }
        assertEquals(indexed.nodes.filterNot { it.id == manual }.toSet(),
            indexed.moveToTrash(mixed.eligible, now + 1).nodes.toSet())
        assertTrue(original.isFile)
    }

    @Test fun visualHidingIsPersistentAndNeverChangesRecallOrOrigin() {
        val graph = add(add(BrainGraph(), "Nebulosa"), "Aurora")
        val (a, b) = graph.nodes
        val connected = relate(graph, a.id, b.id)
        val generated = connected.copy(edges = connected.edges.map { it.copy(generated = true) })
        val edge = generated.edges.single()
        val hidden = generated.withNodeVisibility(a.id, true).withEdgeVisibility(edge.id, true)
        val reopened = decodeBrain(hidden.encodeBrain())
        assertEquals(hidden, reopened)
        assertEquals(generated.nodes, reopened.nodes)
        assertEquals(generated.edges, reopened.edges)
        assertEquals(listOf(b), reopened.graphView().nodes)
        assertTrue(reopened.graphView().edges.isEmpty())
        assertTrue(recallMemory(reopened, "Nebulosa").found.any { it.node.id == a.id })
        assertEquals(generated, reopened.withNodeVisibility(a.id, false).withEdgeVisibility(edge.id, false))
        assertThrows(IllegalArgumentException::class.java) { applyBrainEdit(reopened, BrainEdit.Unlink(edge.id), now + 1) }
    }

    @Test fun reanalysisAndStaleReviewCannotReviveDiscardedFactEvenWithRenamedTitle() {
        val raw = inspectBrainMarkdown("# Aurora\nDecisão: usar motores fictícios".toByteArray())
        val graph = BrainGraph().addBrainDocument(raw, "notas.md", null, null, now, extract = false)
        val doc = graph.documents.single()
        val source = "Markdown ${doc.nodeId}"
        val quote = "Decisão: usar motores fictícios"
        val proposal = requireNotNull(brainFact(graph, "Motor fictício", quote, BrainKind.DECISION, source, now))
        val approved = decideBrain(graph, proposal, now + 1)
        val id = proposal.to!!.id
        assertFalse(approved.canRemove(approved.nodes.first { it.id == doc.nodeId }))
        val edited = applyBrainEdit(approved, BrainEdit.Write(id, BrainKind.DECISION, "Motor revisado", "Outra nota"), now + 2)
        val trashed = edited.moveToTrash(setOf(id), now + 3)
        assertNull(brainFact(trashed, "Motor fictício", quote, BrainKind.DECISION, source, now + 4))
        assertNull(brainFact(trashed, "Motores", quote, BrainKind.DECISION, source, now + 4))
        assertThrows(IllegalArgumentException::class.java) { decideBrain(trashed, proposal, now + 4) }
        val purged = trashed.purgeTrash(setOf(id), now + 5)
        val reopened = decodeBrain(purged.encodeBrain())
        assertNull(brainFact(reopened, "Motores", quote, BrainKind.DECISION, source, now + 6))
        assertTrue(reopened.revisions.none { it.proposal.to?.id == id })
    }

    @Test fun activeBackupCannotResurrectLocalDiscardAndTrashSurvivesArchive() {
        val raw = inspectBrainMarkdown("# Aurora\n\nTexto fictício".toByteArray())
        val original = temp.newFile().apply { writeText(raw.text) }
        val active = BrainGraph().addBrainDocument(raw, "notas.md", null, null, now, extract = false)
        val id = active.documents.single().nodeId
        val trashed = active.moveToTrash(setOf(id), now + 1)
        val bytes = ByteArrayOutputStream().apply {
            BrainArchive.write(this, BrainBundle(trashed, mapOf(raw.digest to original)))
        }.toByteArray()
        val restored = BrainArchive.read(bytes.inputStream(), temp.newFolder())
        assertEquals(trashed, restored.graph)
        assertEquals(raw.digest, brainDigest(restored.originals.getValue(raw.digest).readBytes()))
        assertTrue(mergeBrain(trashed, active, emptyMap()).nodes.isEmpty())
        val purged = trashed.purgeTrash(setOf(id), now + 2)
        assertTrue(mergeBrain(purged, active, emptyMap()).nodes.isEmpty())
        assertTrue(mergeBrain(purged, trashed, emptyMap()).trash.isEmpty())
        // Incoming trash never deletes an independently active local item.
        assertEquals(active.nodes, mergeBrain(active, trashed, emptyMap()).nodes)
    }

    @Test fun legacySnapshotsLoadWithEmptyManagementStateAndSpaceScopeOmitsTrash() {
        val initial = add(add(BrainGraph(), "Aurora", kind = BrainKind.PROJECT), "Nebulosa")
        val projectId = initial.nodes.first().id
        val graph = initial.copy(nodes = initial.nodes.map {
            if (it.kind == BrainKind.PROJECT) it.copy(id = brainProjectId(projectId)) else it
        })
        val project = graph.nodes.first()
        val node = graph.nodes.last()
        val json = JSONObject(graph.encodeBrain().toString(Charsets.UTF_8)).put("version", 2)
        listOf("trash", "hiddenNodes", "hiddenEdges", "purgedIds", "purgedKeys", "purgedDigests", "purgedContentHashes", "suppressedRelations").forEach { json.remove(it) }
        assertEquals(graph, decodeBrain(json.toString().toByteArray()))
        val trash = graph.moveToTrash(setOf(node.id), now + 1)
        val scoped = trash.forSpace(projectId, SpaceLinks(linked = setOf(project.id, node.id)))
        assertEquals(listOf(project), scoped.nodes)
        assertTrue(scoped.nodes.none { it.id == node.id })
        assertTrue(scoped.trash.isEmpty())
    }
    @Test fun manuallyRemovedRelationDoesNotReturnFromOldBackupOrReview() {
        val initial = add(add(BrainGraph(), "Nebulosa"), "Aurora")
        val (a, b) = initial.nodes
        val graph = relate(initial, a.id, b.id)
        val edge = graph.edges.single()
        val removed = decodeBrain(applyBrainEdit(graph, BrainEdit.Unlink(edge.id), now + 1).encodeBrain())
        val proposal = BrainProposal(newBrainId(), "Conversa com Helena", "Evidência fictícia", relation = edge)
        assertTrue(removed.rejectsProposal(proposal))
        assertTrue(mergeBrain(removed, graph, emptyMap()).edges.isEmpty())
        val explicit = relate(removed, a.id, b.id)
        assertFalse(explicit.rejectsProposal(proposal))
        assertEquals(1, explicit.edges.size)
    }

    @Test fun restoringAReviewedDeletionMarksTheVersionReversed() {
        val graph = add(BrainGraph(), "Nebulosa")
        val node = graph.nodes.single()
        val p = BrainProposal(newBrainId(), "Conversa com Helena", "Excluir Nebulosa", from = node)
        val removed = decideBrain(graph, p, now + 1)
        assertEquals(node, removed.trash.single().root)
        val restored = removed.restoreTrash(setOf(node.id), now + 2).graph
        assertEquals(listOf(node), restored.nodes)
        assertEquals(now + 2, restored.revisions.single().reversedAt)
    }

    @Test fun aFactRestorationWaitsForDocumentOrWarnsIfPermanentlyDiscarded() {
        val raw = inspectBrainMarkdown("# Aurora\nDecisão fictícia".toByteArray())
        val start = BrainGraph().addBrainDocument(raw, "notas.md", null, null, now, extract = false)
        val doc = start.documents.single()
        val proposal = requireNotNull(brainFact(start, "Decisão", "Decisão fictícia", BrainKind.DECISION, "Markdown ${doc.nodeId}", now))
        val graph = decideBrain(start, proposal, now + 1)
        val fact = proposal.to!!.id
        val trash = graph.moveToTrash(setOf(fact), now + 2).moveToTrash(setOf(doc.nodeId), now + 3)
        assertThrows(IllegalArgumentException::class.java) { trash.restoreTrash(setOf(fact), now + 4) }
        assertEquals(2, trash.restoreTrash(setOf(fact, doc.nodeId), now + 4).graph.nodes.size)
        val purged = trash.purgeTrash(setOf(doc.nodeId), now + 5)
        val result = purged.restoreTrash(setOf(fact), now + 6)
        assertEquals(1, result.missingSources)
        assertEquals("Documento removido", readableSource(result.graph, result.graph.nodes.single()))
    }

    @Test fun invalidSnapshotCannotReplaceLastCommittedJournal() {
        val original = add(BrainGraph(), "Nebulosa")
        val node = original.nodes.single()
        val trashed = original.moveToTrash(setOf(node.id), now + 1)
        val file = File(temp.newFolder(), "knowledge.json")
        BrainJournal(file).save(trashed)
        val previous = file.readBytes()
        val invalid = trashed.copy(nodes = listOf(node))
        assertThrows(IllegalArgumentException::class.java) { BrainJournal(file).save(invalid) }
        assertArrayEquals(previous, file.readBytes())
        assertEquals(trashed, BrainJournal(file).load())
    }

}
