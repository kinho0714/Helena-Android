package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BrainTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 1000L

    private fun add(graph: BrainGraph, title: String, body: String = "", kind: BrainKind = BrainKind.KNOWLEDGE) =
        applyBrainEdit(graph, BrainEdit.Write(null, kind, title, body), now)

    @Test fun localEditsPreserveIdentityEvidenceAndHistoryAfterReopen() {
        val initial = add(add(BrainGraph(), "Alfa", "Pesquisa", BrainKind.PROJECT), "Betânia", kind = BrainKind.PERSON)
        val (project, person) = initial.nodes
        val related = applyBrainEdit(initial, BrainEdit.Relate(project.id, person.id, "tem responsável", "Reunião de 13/12"), now + 1)
        val changed = applyBrainEdit(related, BrainEdit.Write(person.id, BrainKind.PERSON, "Betânia Silva", "Pesquisa"), now + 2)
        val file = File(temp.newFolder(), "brain.json")
        BrainJournal(file).save(changed)
        val reopened = BrainJournal(file).load()
        assertEquals(changed, reopened)
        assertEquals(person.id, reopened.edges.single().to)
        assertEquals("Reunião de 13/12", reopened.edges.single().evidence)
        assertTrue(brainMatches(reopened.nodes.last(), listOf("betania", "pesquisa")))
        assertEquals("Conhecimento editado", reopened.history.last().action)
    }

    @Test fun relationshipNeedsAnExistingDistinctEndpointAndEvidence() {
        val graph = add(add(BrainGraph(), "A"), "B")
        val (a, b) = graph.nodes
        assertThrows(IllegalArgumentException::class.java) {
            applyBrainEdit(graph, BrainEdit.Relate(a.id, b.id, "usa", ""), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            applyBrainEdit(graph, BrainEdit.Relate(a.id, a.id, "usa", "Manual"), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            applyBrainEdit(graph, BrainEdit.Relate(a.id, newBrainId(), "usa", "Manual"), now)
        }
    }

    @Test fun removalKeepsOtherKnowledgeAndAnAuditEvent() {
        val graph = add(add(BrainGraph(), "A"), "B")
        val (a, b) = graph.nodes
        val connected = applyBrainEdit(graph, BrainEdit.Relate(a.id, b.id, "usa", "Manual"), now)
        val removed = applyBrainEdit(connected, BrainEdit.Remove(a.id), now + 1)
        assertEquals(listOf(b), removed.nodes)
        assertTrue(removed.edges.isEmpty())
        assertEquals(a.id, removed.history.last().subject)
    }

    @Test fun markdownValidationUnderstandsUtf8AndIgnoresFencedHeadings() {
        val bytes = "\uFEFF# Início\r\n\r\n```js\r\n# interno\r\n```\r\n\r\nSeção\r\n-----\r\ntexto".toByteArray()
        val parsed = inspectBrainMarkdown(bytes)
        val headings = brainSections(parsed.text)
        assertEquals(listOf("Início", "Seção"), headings.map(BrainSection::heading))
        assertEquals(listOf(1, 7), headings.map(BrainSection::line))
        assertEquals(brainDigest(bytes), parsed.digest)
        assertThrows(IllegalArgumentException::class.java) { inspectBrainMarkdown(byteArrayOf(0xFF.toByte())) }
        assertThrows(IllegalArgumentException::class.java) { inspectBrainMarkdown(ByteArray(MaxProjectBytes + 1)) }
    }

    @Test fun identicalContentWithAnotherFilenameOrLineEndingsUsesTheOriginal() {
        val p = add(BrainGraph(), "Projeto Alfa", kind = BrainKind.PROJECT)
        val first = inspectBrainMarkdown("# Projeto\r\nNotas".toByteArray())
        val second = inspectBrainMarkdown("\uFEFF# Projeto\nNotas".toByteArray())
        assertEquals(first.contentHash, second.contentHash)
        assertNotEquals(first.digest, second.digest)
        val initial = p.addBrainDocument(first, "original.md", null, null, now)
        val associated = initial.addBrainDocument(second, "renomeado.markdown", null, p.nodes.first().id, now + 1)
        assertEquals(1, associated.documents.size)
        assertEquals("original.md", associated.documents.single().name)
        assertEquals(first.digest, associated.documents.single().digest)
        assertEquals(associated, associated.addBrainDocument(second, "again.md", null, p.nodes.first().id, now + 2))
    }

    @Test fun previouslyImportedProjectsAreIndexedInPlaceOnce() {
        val source = temp.newFile().apply { writeText("# Projeto existente\nObjetivo") }
        val legacy = PortableProject(newBrainId(), "Legado", source)
        val before = source.readBytes()
        val indexed = indexBrainProjects(BrainGraph(), listOf(legacy))
        val projectId = brainProjectId(legacy.id)
        assertTrue(indexed.nodes.any { it.id == projectId && it.source == legacy.id && it.kind == BrainKind.PROJECT })
        assertEquals(legacy.id, indexed.documents.single().legacyId)
        assertEquals(indexed, indexBrainProjects(indexed, listOf(legacy)))
        assertArrayEquals(before, source.readBytes())
        assertThrows(IllegalArgumentException::class.java) {
            applyBrainEdit(indexed, BrainEdit.Remove(indexed.documents.single().nodeId), now)
        }
    }

    @Test fun backupRoundTripKeepsExactBytesAndDoesNotOverwriteANewerLocalNote() {
        val bytes = "\uFEFF# Matéria\r\n\r\nCorpo original.".toByteArray()
        val original = temp.newFile().apply { writeBytes(bytes) }
        val parsed = inspectBrainMarkdown(bytes)
        val initial = add(BrainGraph(), "Nota").addBrainDocument(parsed, "materia.markdown", null, null, now)
        val packed = ByteArrayOutputStream().apply {
            BrainArchive.write(this, BrainBundle(initial, mapOf(parsed.digest to original)))
        }.toByteArray()
        val read = BrainArchive.read(packed.inputStream(), temp.newFolder())
        assertEquals(initial, read.graph)
        assertArrayEquals(bytes, read.originals.getValue(parsed.digest).readBytes())
        val note = initial.nodes.first()
        val edited = applyBrainEdit(initial, BrainEdit.Write(note.id, note.kind, "Edição local", ""), now + 1)
        assertEquals(edited, mergeBrain(edited, read.graph, emptyMap()))
    }

    @Test fun combinedBackupRetainsLegacyFieldsAndMapsProjectIdsDuringRestore() {
        val raw = temp.newFile().apply { writeText("# Memo\nHistórico") }
        val old = PortableProject(newBrainId(), "Memo", raw)
        val graph = indexBrainProjects(BrainGraph(), listOf(old))
        val packageWithGraph = PortableBackup(listOf(old), listOf(PortableTab(Provider.CLAUDE, "Trabalho")),
            brain = BrainBundle(graph, mapOf(graph.documents.single().digest to raw)))
        val buffer = ByteArrayOutputStream().apply { BackupArchive.write(this, packageWithGraph) }
        val read = BackupArchive.read(buffer.toByteArray().inputStream(), temp.newFolder())
        assertEquals(old.id, read.projects.single().id)
        assertEquals(packageWithGraph.tabs, read.tabs)
        val actual = old.copy(id = newBrainId())
        val local = indexBrainProjects(BrainGraph(), listOf(actual))
        val incoming = checkNotNull(read.brain).graph
        val merged = mergeBrain(local, incoming, mapOf(old.id to actual.id))
        assertEquals(1, merged.nodes.count { it.kind == BrainKind.PROJECT })
        assertEquals(1, merged.documents.size)
        assertEquals(1, merged.edges.count { it.from == brainProjectId(actual.id) && it.generated && it.label == "documento original" })
        assertEquals(merged, mergeBrain(merged, incoming, mapOf(old.id to actual.id)))
    }

    @Test fun freshCombinedRestoreKeepsEditedMetadataFromBackup() {
        val raw = temp.newFile().apply { writeText("# Original") }
        val project = PortableProject(newBrainId(), "Projeto", raw)
        val prior = indexBrainProjects(BrainGraph(), listOf(project))
        val doc = prior.documents.single()
        val edited = applyBrainEdit(prior, BrainEdit.Write(doc.nodeId, BrainKind.DOCUMENT, "Título revisado", "Anotação"), now)
        val restored = restoredBrain(BrainGraph(), edited, mapOf(project.id to project.id), listOf(project))
        assertEquals("Título revisado", restored.nodes.single { it.id == doc.nodeId }.title)
        assertEquals(edited, restored)
    }

    @Test fun integrityCheckRejectsAnAlteredOriginal() {
        val file = temp.newFile().apply { writeText("# Boletim\nA") }
        val parsed = inspectBrainMarkdown(file.readBytes())
        val graph = BrainGraph().addBrainDocument(parsed, "boletim.md", null, null, now)
        val valid = ByteArrayOutputStream().apply { BrainArchive.write(this, BrainBundle(graph, mapOf(parsed.digest to file))) }
        val changed = ByteArrayOutputStream()
        ZipOutputStream(changed).use { target ->
            ZipInputStream(valid.toByteArray().inputStream()).use { source ->
                while (true) {
                    val entry = source.nextEntry ?: break
                    val data = source.readBytes()
                    if (entry.name.startsWith("originals/")) data[data.lastIndex] = 'B'.code.toByte()
                    target.putNextEntry(ZipEntry(entry.name))
                    target.write(data)
                    target.closeEntry()
                }
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrainArchive.read(changed.toByteArray().inputStream(), temp.newFolder())
        }
    }

    @Test fun possibleCredentialsAreRejectedBeforeExport() {
        val graph = add(BrainGraph(), "Nota privada", "senha: segredoteste123")
        assertThrows(IllegalArgumentException::class.java) {
            BrainArchive.write(ByteArrayOutputStream(), BrainBundle(graph, emptyMap()))
        }
    }

    @Test fun subgraphIsBoundedAndCanPageOrFilterWithoutInventingRelations() {
        val center = BrainNode(newBrainId(), "Centro", "", BrainKind.PROJECT, BrainOrigin.USER, "Manual", now, now)
        val neighbors = (1 until BrainNodeLimit).map {
            center.copy(id = newBrainId(), title = "Nó ${it.toString().padStart(4, '0')}",
                kind = if (it % 2 == 0) BrainKind.KNOWLEDGE else BrainKind.TECHNOLOGY)
        }
        val edges = neighbors.map { BrainEdge(newBrainId(), center.id, it.id, "relaciona", "Evidência", false, now) }
        val graph = BrainGraph(listOf(center) + neighbors, edges).validated()
        val first = brainNeighborhood(graph, center.id, BrainKind.TECHNOLOGY, 12)
        val next = brainNeighborhood(graph, center.id, BrainKind.TECHNOLOGY, 12, 12)
        assertEquals(13, first.nodes.size)
        assertEquals(12, first.edges.size)
        assertEquals(center.id, first.nodes.first().id)
        assertTrue(first.nodes.drop(1).toSet().intersect(next.nodes.drop(1).toSet()).isEmpty())
        assertEquals(488, first.hidden)
    }
}
