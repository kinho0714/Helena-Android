package br.com.helena

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

internal data class BrainImport(val sourceName: String, val bytes: ByteArray, val content: BrainMarkdown)

internal class BrainStore(private val context: Context, private val projects: ProjectStore) {
    private val proposals = File(context.filesDir, "second-brain/review.json")
    private val journal = BrainJournal(File(context.filesDir, "second-brain/knowledge.json"))

    @Synchronized
    fun load(): BrainGraph {
        val previous = journal.load()
        val next = indexBrainProjects(previous, projects.portableProjects())
        if (previous != next) journal.save(next)
        return next
    }

    @Synchronized
    fun edit(change: BrainEdit): BrainGraph {
        val current = load()
        val next = applyBrainEdit(current, change, System.currentTimeMillis())
        journal.save(next)
        // Remove only a private memory original. ProjectStore documents keep their original path.
        val retained = next.documents.map(BrainDocument::digest).toSet()
        current.documents.filter { it.legacyId == null && it.digest !in retained }.forEach {
            projects.originalForMemory(null, it.digest).delete()
            val base = analysisProgress(it, MemoryEngine.LOCAL)
            base.parentFile?.listFiles()?.filter { file ->
                file.name == base.name || file.name.startsWith("${it.contentHash}-")
            }?.forEach(File::delete)
        }
        return next
    }

    fun prepare(uri: Uri): BrainImport {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }.orEmpty()
        require(name.endsWith(".md", true) || name.endsWith(".markdown", true)) { "Escolha um arquivo .md ou .markdown." }
        val bytes = resolver.openInputStream(uri)?.use { readBrainBytes(it, MaxProjectBytes) }
            ?: throw IllegalArgumentException("O Android não abriu o arquivo.")
        return BrainImport(name, bytes, inspectBrainMarkdown(bytes))
    }

    @Synchronized
    fun import(pending: BrainImport, projectId: String?): Pair<BrainGraph, Boolean> {
        val old = load()
        val duplicate = old.documents.any { it.contentHash == pending.content.contentHash }
        val next = old.addBrainDocument(pending.content, pending.sourceName, null, projectId, System.currentTimeMillis())
        if (!duplicate) projects.keepMemoryOriginal(pending.content.digest, pending.bytes)
        if (old != next) journal.save(next)
        return next to duplicate
    }

    @Synchronized
    fun review(): List<BrainProposal> {
        if (!proposals.isFile) return emptyList()
        val recorded = load().revisions.map { it.proposal.id }.toSet()
        return readBrainProposals(org.json.JSONArray(readBrainBytes(proposals, 4 * 1024 * 1024).toString(Charsets.UTF_8)))
            .filterNot { it.id in recorded }
    }

    @Synchronized
    fun stage(incoming: List<BrainProposal>): Int {
        val current = review()
        val ignored = load().revisions.map { it.proposal.id }.toSet()
        val added = incoming.map(BrainProposal::checked).filterNot { it.id in ignored }
            .distinctBy(BrainProposal::id).filterNot { next -> current.any { it.id == next.id } }
        require(added.size + current.size <= 100) { "Revise propostas disponíveis antes de adicionar mais." }
        if (added.isNotEmpty()) saveReview(current + added)
        return added.size
    }

    @Synchronized
    fun reviewCommand(intent: MemoryIntent, previous: String?): String {
        val graph = load()
        if (intent.verb == "encontre" || intent.verb == "busque") {
            val conflicts = review().filter(BrainProposal::conflict)
            val titles = graph.nodes.groupBy { brainSearchText(it.title) }.values.filter { group ->
                group.map { brainSearchText(it.body) }.distinct().size > 1
            }.map { it.first().title }
            val known = (conflicts.map(BrainProposal::title) + titles).distinct().take(6)
            return if (known.isEmpty()) "A busca local não encontrou divergências pelo título. Compare as fontes na Memória."
                else "Há possíveis divergências em ${known.joinToString()}. Compare as fontes na Memória."
        }
        val drafts = conversationCandidates(graph, intent, previous, System.currentTimeMillis())
        if (drafts.isEmpty()) return "Preciso de um título ou do texto exato. Exemplo · Atualize meu planejamento: lançar em março (para um nó chamado Meu planejamento)."
        val count = stage(drafts)
        return if (count > 0) "Deixei a proposta em Memória → Revisão. O grafo muda após sua aprovação."
            else "Essa proposta já está na revisão ou no histórico da Memória."
    }

    @Synchronized
    fun approve(id: String): BrainGraph {
        val queue = review()
        val proposal = queue.single { it.id == id }
        val next = decideBrain(load(), proposal, System.currentTimeMillis())
        journal.save(next)
        saveReview(queue.filterNot { it.id == id })
        return next
    }

    @Synchronized
    fun discard(id: String) = saveReview(review().filterNot { it.id == id })

    @Synchronized
    fun undo(id: String): BrainGraph {
        val next = reverseBrain(load(), id, System.currentTimeMillis())
        journal.save(next)
        return next
    }

    private fun saveReview(queue: List<BrainProposal>) =
        writeBrainFile(proposals, org.json.JSONArray(queue.map(BrainProposal::encode)).toString().toByteArray())

    fun analyzedParts(doc: BrainDocument, engine: MemoryEngine = MemoryEngine.LOCAL): Int {
        val file = analysisProgress(doc, engine)
        return if (file.isFile) readBrainBytes(file, 20).toString(Charsets.UTF_8).toIntOrNull() ?: 0 else 0
    }

    fun recordAnalyzedParts(doc: BrainDocument, completed: Int, engine: MemoryEngine = MemoryEngine.LOCAL) {
        require(completed >= 0)
        writeBrainFile(analysisProgress(doc, engine), completed.toString().toByteArray())
    }

    private fun analysisProgress(doc: BrainDocument, engine: MemoryEngine): File {
        require(validBrainHash(doc.contentHash))
        val suffix = if (engine == MemoryEngine.LOCAL) "" else "-${engine.name.lowercase(java.util.Locale.ROOT)}"
        return File(context.filesDir, "second-brain/analysis/${doc.contentHash}$suffix.part-count")
    }

    private fun webAnalysisProgress(doc: BrainDocument, memberId: String): File {
        requireOfficeId(memberId)
        require(validBrainHash(doc.contentHash))
        return File(context.filesDir, "second-brain/analysis/${doc.contentHash}-$memberId.part-count")
    }

    fun analyzedWebParts(doc: BrainDocument, memberId: String): Int {
        val file = webAnalysisProgress(doc, memberId)
        return if (file.isFile) readBrainBytes(file, 20).toString(Charsets.UTF_8).toIntOrNull() ?: 0 else 0
    }

    fun recordAnalyzedWebParts(doc: BrainDocument, memberId: String, count: Int) =
        writeBrainFile(webAnalysisProgress(doc, memberId), count.toString().toByteArray())

    fun readDocument(doc: BrainDocument): String {
        val actual = inspectBrainMarkdown(readBrainBytes(projects.originalForMemory(doc.legacyId, doc.digest), MaxProjectBytes))
        require(actual.digest == doc.digest) { "O documento original mudou." }
        return actual.text
    }

    @Synchronized
    fun bundle(): BrainBundle {
        val graph = load()
        return BrainBundle(graph, graph.documents.associate { it.digest to projects.originalForMemory(it.legacyId, it.digest) })
    }

    @Synchronized
    fun restore(bundle: BrainBundle, mappings: Map<String, String> = emptyMap()): BrainGraph {
        val old = journal.load()
        val merged = restoredBrain(old, bundle.graph, mappings, projects.portableProjects())
        for (doc in merged.documents) {
            val original = bundle.originals[doc.digest] ?: continue
            val local = projects.originalForMemory(doc.legacyId, doc.digest)
            if (local.isFile && runCatching { brainDigest(readBrainBytes(local, MaxProjectBytes)) == doc.digest }
                    .getOrDefault(false)) continue
            projects.keepMemoryOriginal(doc.digest, readBrainBytes(original, MaxProjectBytes))
        }
        if (old != merged) journal.save(merged)
        return merged
    }
}
