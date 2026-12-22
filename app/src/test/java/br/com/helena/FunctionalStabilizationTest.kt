package br.com.helena

import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class FunctionalStabilizationTest {
    private val tab = newTab(Provider.CHATGPT, "Conta de trabalho")
    private val owner = Employee(UUID.randomUUID().toString(), officeWebSource(tab, true).link, "zEric Gpt",
        enabled = true, permissions = setOf(OfficePermission.OFFICE_TEXT, OfficePermission.OFFICE_FILES))
    private val prompt = "na aba gpt zeric me gere uma imagem"

    @Test fun a14CommandAsksForDescriptionWithoutUsingAPlanner() {
        assertEquals("gpt zeric" to "", singleImageRequest(prompt))
        assertThrows(ApiFailure::class.java) { singleImagePlan(prompt, listOf(tab), listOf(owner)) }
        val plan = checkNotNull(singleImagePlan("$prompt de uma lata", listOf(tab), listOf(owner)))
        assertTrue(plan.imageOnly)
        assertEquals(tab.id, plan.source)
        assertEquals("de uma lata", plan.imagePrompt)
    }

    @Test fun addressByIdAndRefusePermissionOrAmbiguity() {
        for (id in listOf(tab.id, owner.id, tab.label, owner.name)) {
            assertEquals(tab.id, singleImagePlan("na aba $id, gere uma imagem de café", listOf(tab), listOf(owner))?.source)
        }
        assertThrows(ApiFailure::class.java) { singleImagePlan("$prompt de café", listOf(tab), listOf(owner.copy(enabled = false))) }
        assertThrows(ApiFailure::class.java) { singleImagePlan("$prompt de café", listOf(tab, newTab(Provider.CHATGPT, "GPT zEric")), listOf(owner)) }
    }

    @Test fun textUsesWebEmployeeIdEvenIfApiHasSameName() {
        val request = checkNotNull(directedWebText("na aba gpt zeric escreva um anúncio", listOf(owner), listOf(tab)))
        assertEquals(DirectedOfficeRequest(owner.id, "escreva um anúncio"), directOfficeRequest(request))
        assertNull(directedWebText(prompt, listOf(owner), listOf(tab)))
    }

    @Test fun thermalAndRamAreIndependent() {
        val limit = 260L * 1048576
        assertNull(labPauseReason(limit, 2, false))
        assertNull(labPauseReason(null, null, false))
        assertTrue(labPauseReason(limit, 3, false)!!.contains("temperatura"))
        assertTrue(labPauseReason(limit - 1, null, false)!!.contains("259 MiB"))
        assertTrue(labPauseReason(limit, 0, true)!!.contains("Android"))
        assertTrue(labPauseReason(1, 4, true)!!.contains("temperatura"))
    }

    @Test fun fourCasesThenLoadFailureRetriesOnlyFifth() {
        val results = JSONArray()
        for (i in 1..4) results.put(JSONObject().put("case", i))
        results.put(JSONObject().put("case", 5).put("error", "Não foi possível carregar o modelo local."))
        assertEquals(setOf(1,2,3,4), completedLabCases(results))
    }

    @Test fun keepRecoverableHistory() {
        assertEquals(setOf(WorkStatus.DONE, WorkStatus.CANCELLED), WorkStatus.entries.filter(::workHistoryRemovable).toSet())
    }

    @Test fun invalidMiddlePartDoesNotReplaySuccesses() {
        assertEquals(listOf(1,4,5), remainingSections(6,4,setOf(1,4)))
        assertEquals(listOf(1), remainingSections(6,6,setOf(1)))
        assertTrue(remainingSections(6,6,emptySet()).isEmpty())
    }

    @Test fun exactSourceSurvivesEmphasisAndRejectsInventedEvidence() {
        val source = "A **decisão** foi aprovada pelo projeto"
        assertEquals(source, literalBrainQuote(source, "A decisão foi aprovada pelo projeto"))
        assertNull(literalBrainQuote(source, "A decisão não foi aprovada pelo projeto"))
    }

    @Test fun explicitDossierLabelsStayProposals() {
        val text = "# Notas\n- **Pendência:** revisar o aplicativo.\n**Decisão:** preservar o histórico."
        val graph = BrainGraph().addBrainDocument(inspectBrainMarkdown(text.toByteArray()), "notas.md", null,null,1000)
        val parts = nativeDocumentCandidates(graph, graph.documents.single(), text, markdownStructure(text), 1001)
        assertEquals(2, parts.size)
        assertTrue(parts.all { it.quote in text })
        assertFalse(graph.nodes.any { it.kind == BrainKind.TASK })
    }

    @Test fun realDossierWhenSupplied() {
        val path = System.getenv("LACREME_DOSSIER")
        assumeTrue(path != null)
        val original = File(checkNotNull(path)).readBytes()
        val graph = BrainGraph().addBrainDocument(inspectBrainMarkdown(original), "notas.md", null,null,1000)
        val text = knowledgeSource(original.toString(Charsets.UTF_8))
        val structure = markdownStructure(text)
        val parts = brainDocumentParts(text).toList()
        val proposed = parts.flatMap { nativeDocumentCandidates(graph, graph.documents.single(), it, structure, 1001) }
        println("Dossier sections=${parts.size}, unique=${proposed.distinctBy { it.id }.size}")
        assertTrue(proposed.isNotEmpty())
        assertTrue(proposed.all { it.quote in text })
        val approved = proposed.distinctBy { it.id }.fold(graph) { prior, proposal ->
            decideBrain(prior, proposal, 1002)
        }
        val reread = decodeBrain(approved.encodeBrain())
        assertEquals(approved, reread)
        assertEquals(proposed.distinctBy { it.id }.size, reread.revisions.size)
        assertEquals(0, graph.revisions.size)
        println("Dossier approval count=${reread.revisions.size}")
    }
    @Test fun restartPreservesCountsWithoutAssumingExecution() {
        val row = WorkRecord("lab:example", "Benchmark", WorkKind.COMPUTE, WorkStatus.RUNNING, "Teste",4,22)
        val restored = WorkRecord.decode(row.encode())
        assertEquals(4L, restored.done)
        assertEquals(WorkStatus.PAUSED, restored.status)
        assertFalse(workHistoryRemovable(restored.status))
    }

    @Test fun renamedAndArchivedConversationsSearchOnlyTheirOwnMessages() {
        val a = HelenaThread("a","Nova conversa").copy(title = "Reunião", archived = true)
        val b = HelenaThread("b","Notas")
        val saved = readHelenaThreads(JSONArray(listOf(a.encode(), b.encode())).toString())
        assertTrue(matchesConversation(saved.first(),"reuniao") { error("No body read") })
        assertTrue(matchesConversation(saved.first(),"DECISAO") { """{"entries":[{"text":"Decisão"}]}""" })
        assertFalse(matchesConversation(saved.last(),"decisao") { """{"entries":[]}""" })
        assertEquals(listOf(b), readHelenaThreads(JSONArray(saved.drop(1).map { it.encode() }).toString()))
    }

    @Test fun invalidProposalDoesNotDestroyValidSiblingOrClassifyDuplicateAsInvalid() {
        val text = "A decisão do projeto foi preservar a memória."
        val graph = BrainGraph().addBrainDocument(inspectBrainMarkdown(text.toByteArray()), "notas.md", null, null, 1000)
        val item = JSONObject().put("titulo","decisão").put("categoria","DECISION").put("trecho",text)
        val result = parseBrainBatch(graph, graph.documents.single(),text,emptyList(),JSONArray().put(item).put(item).put(JSONObject()).toString(),1001)
        assertEquals(1,result.proposals.size)
        assertEquals(1,result.rejected)
        assertEquals(1,result.duplicates)
    }

    @Test fun rejectedBatchCarriesActualCountAndDoesNotThrow() {
        val text = "A equipe usa SQLite para persistência."
        val graph = BrainGraph().addBrainDocument(inspectBrainMarkdown(text.toByteArray()), "notas.md", null, null, 1000)
        val data = parseBrainBatch(graph,graph.documents.single(),text,emptyList(),"[{},{}]",1001)
        assertEquals(2, data.rejected)
        assertEquals(0, data.duplicates)
        assertTrue(data.proposals.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            parseBrainBatch(graph,graph.documents.single(),text,emptyList(),"sem JSON",1002)
        }
    }

    @Test fun gptPrefixCanReferToWebTabWithShortName() {
        val short = tab.copy(label = "zEric")
        assertEquals(short.id, singleImagePlan("$prompt de café",listOf(short))?.source)
        assertEquals(short.id, singleImagePlan("na aba chatgpt zeric gere uma foto de café",listOf(short))?.source)
    }
}
