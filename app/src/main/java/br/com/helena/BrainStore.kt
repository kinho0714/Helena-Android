package br.com.helena

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

internal data class BrainImport(val sourceName: String, val bytes: ByteArray, val content: BrainMarkdown)

internal class BrainStore(private val context: Context, private val projects: ProjectStore) {
    private val spaces=context.getSharedPreferences("space-links-v1",Context.MODE_PRIVATE)
    fun links(id:String)=SpaceLinks.read(spaces.getString(id,null))
    @Synchronized
    fun updateSpace(id:String,links:SpaceLinks){
        requireOfficeId(id)
        val newlyLinked = links.linked - this.links(id).linked
        if (newlyLinked.isNotEmpty()) {
            val graph = journal.load()
            require(newlyLinked.none(graph::isDiscarded)) { "Um conhecimento selecionado está na lixeira ou foi descartado." }
        }
        check(spaces.edit().putString(id,links.encode()).commit()){"Falha ao salvar vínculos."}
    }
    /** Resumo, próxima ação e vínculos dos projetos indicados, para o backup versionado. */
    fun spaceLinks(ids: List<String>): Map<String, SpaceLinks> =
        ids.associateWith(::links).filterValues { it != SpaceLinks() }

    /** Restaura vínculos com IDs remapeados e referências conferidas no grafo atual. Dados locais não são apagados. */
    @Synchronized
    fun restoreSpaces(incoming: Map<String, SpaceLinks>, bindings: Map<String, String>): SpaceRestoreReport {
        if (incoming.isEmpty()) return SpaceRestoreReport()
        val nodes = load().nodes.map(BrainNode::id).toSet()
        val current = spaceLinks(bindings.values.distinct())
        val (merged, report) = mergeSpaceLinks(current, incoming, bindings, nodes)
        merged.forEach { (id, links) -> if (current[id] != links) updateSpace(id, links) }
        return report
    }
    // 0.8.4.1 · Toda leitura para memória, busca da Helena, contexto e análise passa por aqui e já sai sem os inativos.
    fun scopedGraph(id:String?)=(if(id==null) load() else load().forSpace(id,links(id))).withoutInactive()
    @Synchronized
    fun setActive(id: String, active: Boolean): BrainGraph = load().withActivity(id, active).also(journal::save)

    /** BRN-04: lote atomico, uma carga e uma gravacao; ID inexistente recusa o lote inteiro. */
    @Synchronized
    fun setActive(ids: Set<String>, active: Boolean): BrainGraph {
        var graph = load()
        for (id in ids) graph = graph.withActivity(id, active)
        if (ids.isNotEmpty()) journal.save(graph)
        return graph
    }
    private val proposals = File(context.filesDir, "second-brain/review.json")
    private val journal = BrainJournal(File(context.filesDir, "second-brain/knowledge.json"))

    @Synchronized
    fun load(): BrainGraph {
        // R4: limpeza interrompida é concluída antes de qualquer leitura.
        r4RecoverPending()
        val previous = journal.load()
        val next = indexBrainProjects(previous, projects.portableProjects())
        if (previous != next) journal.save(next)
        // Retry only already-confirmed permanent deletions after process death. Never clear trash automatically.
        cleanupPurged(next)
        return next
    }

    @Synchronized
    fun edit(change: BrainEdit): BrainGraph {
        if (change is BrainEdit.Remove) return trash(setOf(change.id))
        val next = applyBrainEdit(load(), change, System.currentTimeMillis())
        journal.save(next)
        return next
    }

    @Synchronized
    fun trash(ids: Set<String>): BrainGraph {
        val current = load()
        val impact = current.removalImpact(ids, protectedSpaceNodes())
        require(impact.blocked.isEmpty()) { impact.blocked.values.first() }
        val next = current.moveToTrash(ids, System.currentTimeMillis())
        journal.save(next)
        return next
    }

    @Synchronized
    fun restoreTrash(ids: Set<String>): BrainRestoreResult {
        val current = load()
        for (doc in current.trash.filter { it.id in ids }.flatMap { it.documents }) {
            val original = projects.originalForMemory(null, doc.digest)
            require(original.isFile && brainDigest(readBrainBytes(original, MaxProjectBytes)) == doc.digest) {
                "O original de ${doc.name} está indisponível; item mantido na lixeira."
            }
        }
        return current.restoreTrash(ids, System.currentTimeMillis()).also { journal.save(it.graph) }
    }

    @Synchronized
    fun purgeTrash(ids: Set<String>): Pair<BrainGraph, Boolean> {
        val current = load()
        val next = current.purgeTrash(ids, System.currentTimeMillis())
        journal.save(next) // Commit first; cleanup cannot cause the active graph to revert.
        val clean = cleanupPurged(next)
        val queueClean = runCatching { saveReview(review()) }.isSuccess
        return next to (clean && queueClean)
    }

    private fun cleanupPurged(graph: BrainGraph): Boolean {
        if (graph.purgedDigests.isEmpty() && graph.purgedContentHashes.isEmpty()) return true
        return runCatching {
            var clean = true
            val retained = graph.allBrainDocuments()
            for (digest in graph.purgedDigests - retained.map { it.digest }.toSet()) {
                val original = projects.originalForMemory(null, digest)
                if (original.exists() && !original.delete()) clean = false
            }
            val hashes = graph.purgedContentHashes - retained.map { it.contentHash }.toSet()
            val folder = File(context.filesDir, "second-brain/analysis")
            val files = folder.listFiles()
            if (folder.exists() && files == null) clean = false
            files?.forEach { file ->
                if (hashes.any { file.name.startsWith("$it.") || file.name.startsWith("$it-") } && !file.delete()) clean = false
            }
            clean
        }.getOrDefault(false)
    }

    @Synchronized
    fun protectedSpaceNodes(): Set<String> = spaces.all.keys.flatMap { links(it).linked }.toSet()

    private fun requireUnshared(proposals: List<BrainProposal>, graph: BrainGraph) {
        val ids = proposals.filter { it.removes }.mapNotNull { it.from?.id }.toSet()
        if (ids.isNotEmpty()) {
            val impact = graph.removalImpact(ids, protectedSpaceNodes())
            require(impact.blocked.isEmpty()) { impact.blocked.values.first() }
        }
    }

    @Synchronized
    fun hideNode(id: String, hidden: Boolean): BrainGraph =
        load().withNodeVisibility(id, hidden).also(journal::save)

    @Synchronized
    fun hideEdge(id: String, hidden: Boolean): BrainGraph =
        load().withEdgeVisibility(id, hidden).also(journal::save)

    fun prepare(uri: Uri): BrainImport {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }.orEmpty()
        require(name.endsWith(".md", true) || name.endsWith(".markdown", true)) { "Escolha um arquivo .md ou .markdown." }
        val bytes = resolver.openInputStream(uri)?.use { readBrainBytes(it, MaxProjectBytes) }
            ?: throw IllegalArgumentException("O Android não abriu o arquivo.")
        require(runCatching { parseGenesis(bytes.toString(Charsets.UTF_8)) }.isFailure) { "Importe módulos em Inteligência da Helena → Genesis." }
        return BrainImport(name, bytes, inspectBrainMarkdown(bytes))
    }

    @Synchronized
    fun import(pending: BrainImport, projectId: String?): Pair<BrainGraph, Boolean> {
        val old = load()
        // R4: duplicata ativa, item restaurável e reimportação explícita após
        // expurgo são casos distintos. Expurgado volta como nova geração, sem
        // ressuscitar nós, relações ou propostas da versão descartada.
        val (decision, generation) = r4ImportDecision(old, pending.content.contentHash)
        require(decision != R4ImportDecision.IN_TRASH) {
            "Este conteúdo está na lixeira. Restaure-o por lá."
        }
        val duplicate = decision == R4ImportDecision.DUPLICATE_ACTIVE
        val next = old.addBrainDocument(pending.content, pending.sourceName, null, projectId,
            System.currentTimeMillis(), extract=false, generation=generation)
        // AUD-BRN-03: reimportacao identica repara original ausente/corrompido (keepMemoryOriginal
        // so grava se faltar ou digest nao conferir); nunca apaga nem substitui por conteudo diverso.
        projects.keepMemoryOriginal(pending.content.digest, pending.bytes)
        if (old != next) journal.save(next)
        return next to duplicate
    }

    @Synchronized
    fun review(): List<BrainProposal> {
        if (!proposals.isFile) return emptyList()
        val graph = load()
        val recorded = graph.revisions.map { it.proposal.id }.toSet()
        val queue = readBrainProposals(org.json.JSONArray(readBrainBytes(proposals, 4 * 1024 * 1024).toString(Charsets.UTF_8)))
        val retained = queue.filterNot { graph.referencesDiscarded(it, graph.purgedIds) }
        if (queue != retained) runCatching { saveReview(retained) }
        return retained.filterNot { it.id in recorded || graph.rejectsProposal(it) }
    }

    @Synchronized
    fun stage(incoming: List<BrainProposal>): Int {
        val current = review()
        val graph = load()
        val ignored = graph.revisions.map { it.proposal.id }.toSet()+dismissed()
        val merged=mergeReview(current,incoming.filterNot(graph::rejectsProposal),ignored)
        if(merged!=current) saveReview(merged)
        return merged.size-current.size
    }

    private val dismissedFile = File(context.filesDir, "second-brain/dismissed-relations.json")

    private fun dismissed(): Set<String> = if (!dismissedFile.isFile) emptySet() else runCatching {
        val array = org.json.JSONArray(readBrainBytes(dismissedFile, 512 * 1024).toString(Charsets.UTF_8))
        List(array.length(), array::getString).toSet()
    }.getOrDefault(emptySet())

    /** Consulta em linguagem natural com status e fontes legíveis (somente leitura). */
    @Synchronized
    fun recall(query: String, projectId: String?, limit: Int = 6): MemoryRecall =
        recallMemory(scopedGraph(projectId), query, projectId?.let(::brainProjectId), if(projectId==null) runCatching { review() }.getOrDefault(emptyList()) else emptyList(), limit)
            .copy(projectScoped = projectId != null)

    /** Reorganiza sem reimportar: propõe relações com evidência e informa órfãos e duplicatas. */
    @Synchronized
    fun reorganize(): ReorganizeReport {
        val queue = review()
        val report = reorganizeBrain(load(), queue, dismissed(), System.currentTimeMillis())
        if (report.proposals.isNotEmpty()) stage(report.proposals)
        return report
    }

    /** Divergência detectada numa frase da conversa vira proposta; nada muda no grafo sem aprovação. */
    @Synchronized
    fun stageDivergence(statement: String, projectId: String?): Pair<List<Divergence>, Boolean> {
        val graph = scopedGraph(projectId)
        val found = findDivergences(graph, statement)
        if (found.isEmpty()) return found to false
        val proposal = conversationKnowledge(graph, statement, null, projectId?.let(::brainProjectId), System.currentTimeMillis())
            ?.takeIf { p -> p.links.any { it.label == SupersedesLabel } } ?: return found to false
        return found to (stage(listOf(proposal)) > 0)
    }

    @Synchronized
    fun reviewCommand(intent: MemoryIntent, previous: String?, request: String = "", projectId: String? = null): String {
        val graph = scopedGraph(projectId)
        if (intent.verb in setOf("memorize", "guarde", "registre")) {
            val proposal = conversationKnowledge(graph, request.ifBlank { intent.detail }, previous,
                projectId?.let(::brainProjectId), System.currentTimeMillis())
                ?: return "Preciso do conteúdo a registrar. Exemplo · Memorize: a Aurora usará Flutter."
            val count = stage(listOf(proposal))
            if (count == 0) return "Essa proposta já está na revisão ou no histórico da Memória."
            val names = proposal.links.mapNotNull { link -> graph.nodes.firstOrNull { it.id == link.nodeId }?.let { link to it } }
            val replaced = names.filter { it.first.label == SupersedesLabel }.map { it.second.title }
            val linked = names.filter { it.first.label != SupersedesLabel }.map { it.second.title }
            return buildString {
                append("Deixei a proposta em Memória → Revisão como ${proposal.to?.kind?.title?.lowercase() ?: "conhecimento"}: “${proposal.to?.title}”.")
                if (linked.isNotEmpty()) append(" Ao aprovar, ela fica vinculada a ${linked.joinToString()}.")
                if (replaced.isNotEmpty()) append(" Atenção: diverge de ${replaced.joinToString { "“$it”" }}. A decisão anterior continua registrada e só passa a constar como substituída se você aprovar.")
                append(" O grafo muda somente após sua aprovação.")
            }
        }
        if (intent.verb == "encontre" || intent.verb == "busque") {
            val conflicts = review().filter { it.conflict && (projectId==null || it.targetId==brainProjectId(projectId)) }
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
    fun revise(item:BrainProposal) {
        val queue=review()
        val original=queue.single { it.id==item.id }
        require(original.quote==item.quote && original.source==item.source && original.from==item.from && original.to?.id==item.to?.id)
        saveReview(queue.map { if(it.id==item.id) item.checked() else it })
    }

    private fun guideFile(doc:BrainDocument):File {
        require(validBrainHash(doc.contentHash))
        return File(context.filesDir,"second-brain/analysis/${doc.contentHash}.guide")
    }
    fun guide(doc:BrainDocument):ImportGuide {
        val f=guideFile(doc)
        return if(!f.exists()) ImportGuide() else ImportGuide.read(org.json.JSONObject(readBrainBytes(f,2048).toString(Charsets.UTF_8)))
    }
    @Synchronized
    fun saveGuide(doc:BrainDocument,g:ImportGuide) {
        if (journal.load().documents.any { it == doc }) writeBrainFile(guideFile(doc),g.encode().toString().toByteArray())
    }

    @Synchronized
    fun batch(ids:Set<String>,apply:Boolean):BrainGraph {
        val queue=review()
        val chosen=queue.filter { it.id in ids }
        require(chosen.size==ids.size && ids.isNotEmpty()) { "A revisão mudou. Confira a seleção." }
        val graph=load()
        if (apply) requireUnshared(chosen, graph)
        val next=if(apply) approveSelection(graph,chosen,System.currentTimeMillis()) else graph
        if(apply) journal.save(next)
        else chosen.map { it.id }.toSet().takeIf { it.isNotEmpty() }?.let(::rememberDismissed)
        saveReview(queue.filterNot { it.id in ids })
        return next
    }

    @Synchronized
    fun approve(id: String): BrainGraph {
        val queue = review()
        val proposal = queue.single { it.id == id }
        val graph = load()
        requireUnshared(listOf(proposal), graph)
        val next = approveSelection(graph, listOf(proposal), System.currentTimeMillis())
        journal.save(next)
        saveReview(queue.filterNot { it.id == id })
        return next
    }

    @Synchronized
    fun discard(id: String) {
        val queue = review()
        // Relações sugeridas e recusadas não voltam numa próxima reorganização.
        queue.firstOrNull { it.id == id }?.let { rememberDismissed(setOf(it.id)) }
        saveReview(queue.filterNot { it.id == id })
    }

    private fun rememberDismissed(ids: Set<String>) {
        val all = (dismissed() + ids).toList().takeLast(4000)
        writeBrainFile(dismissedFile, org.json.JSONArray(all).toString().toByteArray())
    }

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

    @Synchronized
    fun recordAnalyzedParts(doc: BrainDocument, completed: Int, engine: MemoryEngine = MemoryEngine.LOCAL) {
        require(completed >= 0)
        if (journal.load().documents.any { it == doc }) writeBrainFile(analysisProgress(doc, engine), completed.toString().toByteArray())
    }

    fun pendingParts(doc: BrainDocument, engine: MemoryEngine): Set<Int> {
        val file = File(analysisProgress(doc, engine).path + ".pending")
        return if (!file.isFile) emptySet() else readBrainBytes(file, 1024 * 1024)
            .toString(Charsets.UTF_8).split(',').mapNotNull(String::toIntOrNull).toSet()
    }

    @Synchronized
    fun savePending(doc: BrainDocument, engine: MemoryEngine, indexes: Set<Int>) {
        if (journal.load().documents.any { it == doc }) writeBrainFile(File(analysisProgress(doc, engine).path + ".pending"),
            indexes.sorted().joinToString(",").ifEmpty { "-" }.toByteArray())
    }

    fun ledger(doc:BrainDocument,engine:MemoryEngine):PartLedger {
        val f=File(analysisProgress(doc,engine).path+".ledger")
        return if(f.isFile)PartLedger.decode(readBrainBytes(f,4*1024*1024).toString(Charsets.UTF_8)) else PartLedger()
    }
    @Synchronized
    fun saveLedger(doc:BrainDocument,engine:MemoryEngine,value:PartLedger) {
        if (journal.load().documents.any { it == doc }) writeBrainFile(File(analysisProgress(doc,engine).path+".ledger"),value.encode().toByteArray())
    }

    private fun analysisProgress(doc: BrainDocument, engine: MemoryEngine): File {
        require(validBrainHash(doc.contentHash))
        // Only the offline parser changed. Do not replay external calls on upgrade.
        val suffix = when (engine) {
            MemoryEngine.NATIVE -> "-native-v2"
            MemoryEngine.LOCAL -> ""
            else -> "-${engine.name.lowercase(java.util.Locale.ROOT)}"
        }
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

    @Synchronized
    fun recordAnalyzedWebParts(doc: BrainDocument, memberId: String, count: Int) {
        if (journal.load().documents.any { it == doc }) writeBrainFile(webAnalysisProgress(doc, memberId), count.toString().toByteArray())
    }

    @Synchronized
    fun isActiveDocument(doc: BrainDocument) = journal.load().documents.any { it == doc }

    @Synchronized
    fun readDocument(doc: BrainDocument): String {
        require(isActiveDocument(doc)) { "O documento não está ativo na memória." }
        val actual = inspectBrainMarkdown(readBrainBytes(projects.originalForMemory(doc.legacyId, doc.digest), MaxProjectBytes))
        require(actual.digest == doc.digest) { "O documento original mudou." }
        return actual.text
    }

    // ---- 0.8.6 PRE R4 · Limpeza com prévia, backup privado e recuperação ----

    private val r4IntentFile = File(context.filesDir, "second-brain/r4-pending.json")
    private val r4BackupRoot = File(context.filesDir, "second-brain/r4-backups")
    val changing086 = androidx.compose.runtime.mutableStateOf(false)
    var occupied086: () -> Boolean = { false }
    private fun guard086(ids: Set<String>, reset: Boolean) {
        check(!occupied086()) { "Aguarde as atividades em andamento." }
        ProjectFence086.idle(context.filesDir, ids, reset)
    }
    fun backups086() = r4BackupRoot.listFiles().orEmpty().filter { File(it, "manifest.json").isFile }
        .sortedByDescending { it.lastModified() }.take(3).map { it.name }
    private var r4Applying = false

    private data class R4Plan(val text: String, val blockers: List<String>, val revision: String)

    private fun r4ValidateMode(projectIds: Set<String>, resetMemory: Boolean) {
        require((projectIds.isNotEmpty() && !resetMemory) || (projectIds.isEmpty() && resetMemory)) {
            "Escolha projetos para remover ou zerar a memória, um modo por vez."
        }
    }

    private fun r4Revision(projectIds: Set<String>, resetMemory: Boolean, graph: BrainGraph): String {
        val canonical = buildString {
            append(if (resetMemory) "reset" else "projects")
            append('|').append(projectIds.sorted().joinToString(","))
            append('|').append(brainDigest(graph.encodeBrain()))
            append('|').append(projects.list().joinToString(",") { "${it.id}:${it.title}" })
            append('|').append(projects.activeId.orEmpty())
            append('|').append(spaces.all.keys.sorted().joinToString(",") { "$it=${links(it).encode()}" })
            append('|').append(if (proposals.isFile) brainDigest(readBrainBytes(proposals, 4 * 1024 * 1024)) else "-")
            append('|').append(if (dismissedFile.isFile) brainDigest(readBrainBytes(dismissedFile, 512 * 1024)) else "-")
        }
        return brainDigest(canonical.toByteArray())
    }

    private fun r4AnalysisWarning(documents: List<BrainDocument>): Boolean {
        val folder = File(context.filesDir, "second-brain/analysis")
        val files = folder.listFiles().orEmpty()
        return documents.any { doc ->
            files.any { file ->
                file.name.startsWith(doc.contentHash) &&
                    ((file.name.endsWith(".ledger") && runCatching {
                        readBrainBytes(file, 4 * 1024 * 1024).toString(Charsets.UTF_8).contains("Em análise")
                    }.getOrDefault(false)) ||
                        (file.name.endsWith(".pending") && runCatching {
                            readBrainBytes(file, 1024 * 1024).toString(Charsets.UTF_8).trim() !in setOf("", "-")
                        }.getOrDefault(false)))
            }
        }
    }

    private fun r4Plan(projectIds: Set<String>, resetMemory: Boolean): R4Plan {
        r4ValidateMode(projectIds, resetMemory)
        guard086(projectIds, resetMemory)
        val graph = load()
        val allProjects = projects.list()
        val blockers = mutableListOf<String>()
        val revision = r4Revision(projectIds, resetMemory, graph)
        if (graph.allBrainDocuments().any { !projects.originalForMemory(it.legacyId, it.digest).isFile } &&
            blockers.none { it.contains("Original") })
            blockers += "Original de documento indisponível para backup privado."
        val text = if (resetMemory) {
            buildString {
                appendLine("Zerar a memória do Segundo Cérebro")
                appendLine("Projetos preservados: ${allProjects.size} (arquivos e lista ativa intactos; documentos serão reindexados)")
                appendLine("Conhecimentos removidos: ${graph.nodes.size} nós, ${graph.edges.size} relações, ${graph.documents.size} documentos")
                appendLine("Lixeira esvaziada: ${graph.trash.size} itens; revisão e análises apagadas")
                appendLine("Preservados: abas, contas, chats, integrações, tarefas e arquivos externos")
                if (r4AnalysisWarning(graph.documents))
                    appendLine("Aviso: há análise em andamento ou interrompida; ela não será retomada após zerar")
                blockers.forEach { appendLine("Impedimento: $it") }
                appendLine("Backup privado restaurável será gravado e verificado antes de aplicar")
                append("Revisão: $revision")
            }
        } else {
            val known = allProjects.associateBy { it.id }
            val unknown = projectIds.filterNot { it in known }
            if (unknown.isNotEmpty()) blockers += "Projeto não encontrado na lista ativa."
            if (graph.allBrainDocuments().any { !projects.originalForMemory(it.legacyId, it.digest).isFile })
                blockers += "Original de documento indisponível para backup privado."
            val removal = r4RemoveProjects(graph, projectIds)
            val reviewCount = runCatching { review() }.getOrDefault(emptyList())
                .count { graph.referencesDiscarded(it, removal.removedNodeIds) }
            buildString {
                appendLine("Remover projetos da lista ativa")
                appendLine("Projetos: " + projectIds.sorted().joinToString { known[it]?.title ?: "desconhecido" })
                appendLine("Removidos da memória: ${removal.removedNodeIds.size} nós, ${removal.removedDocuments.size} documentos exclusivos")
                if (removal.preservedShared > 0)
                    appendLine("Documentos compartilhados preservados: ${removal.preservedShared}")
                if (reviewCount > 0) appendLine("Propostas de revisão descartadas: $reviewCount")
                if (projects.activeId in projectIds)
                    appendLine("Aviso: o projeto ativo será desselecionado")
                if (r4AnalysisWarning(removal.removedDocuments))
                    appendLine("Aviso: há análise em andamento ou interrompida; lotes desse documento não serão processados")
                appendLine("Preservados: fontes compartilhadas, arquivos externos, abas, contas, chats, integrações e tarefas")
                blockers.forEach { appendLine("Impedimento: $it") }
                appendLine("Backup privado restaurável será gravado e verificado antes de aplicar")
                append("Revisão: $revision")
            }
        }
        return R4Plan(text, blockers, revision)
    }

    @Synchronized
    internal fun r4PreviewInternal(projectIds: Set<String>, resetMemory: Boolean): String =
        r4Plan(projectIds, resetMemory).text

    @Synchronized
    internal fun r4ApplyInternal(projectIds: Set<String>, resetMemory: Boolean, preview: String): String {
        val plan = r4Plan(projectIds, resetMemory)
        check(!r4IntentFile.exists()) { "Há uma limpeza pendente." }
        require(plan.text == preview) { "A prévia mudou. Confira novamente antes de aplicar." }
        require(plan.blockers.isEmpty()) { plan.blockers.first() }
        val graph = load()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date())
        var backupDir = File(r4BackupRoot, "$stamp-${plan.revision.take(8)}")
        var suffix = 2
        while (backupDir.exists()) backupDir = File(r4BackupRoot, "$stamp-${plan.revision.take(8)}-${suffix++}")
        // Backup verificado antes de qualquer mutação; falha bloqueia a limpeza.
        r4WriteBackup(
            backupDir, graph,
            projects.portableProjects().map { ProjectDocument(it.id, it.title) to it.file },
            projects.activeId,
            spaces.all.keys.associateWith { links(it) },
            if (proposals.isFile) readBrainBytes(proposals, 4 * 1024 * 1024) else null,
            if (dismissedFile.isFile) readBrainBytes(dismissedFile, 512 * 1024) else null,
            System.currentTimeMillis(),
            graph.allBrainDocuments().distinctBy { it.digest }
                .map { it.digest to projects.originalForMemory(it.legacyId, it.digest) }
        )
        synchronized(ProjectFence086) {
        r4ReadBackup(backupDir).checkOriginals086()
        check(r4Plan(projectIds, resetMemory).text == preview) { "Estado alterado. Gere a prévia novamente." }
        // Intenção persistida: interrupção a partir daqui é concluída na próxima carga.
        writeBrainFile(r4IntentFile, org.json.JSONObject()
            .put("mode", if (resetMemory) "reset" else "projects")
            .put("ids", org.json.JSONArray(projectIds.sorted()))
            .put("backup", backupDir.name).toString().toByteArray())
        r4Applying = true
        try {
            r4Complete(projectIds, resetMemory)
        } finally {
            r4Applying = false
        }
        check(r4IntentFile.delete())
        }
        // Retenção de backups privados: só os 3 mais recentes.
        r4BackupRoot.listFiles()?.filter { it.isDirectory }
            ?.sortedByDescending { it.lastModified() }?.drop(3)
            ?.forEach { it.deleteRecursively() }
        return if (resetMemory)
            "Memória zerada. Projetos preservados e reindexados. Backup privado: ${backupDir.name}."
        else
            "${projectIds.size} projeto(s) removido(s) da lista ativa e da memória. Backup privado: ${backupDir.name}."
    }

    /** Conclui a limpeza de forma idempotente (apply e recuperação pós-interrupção). */
    private fun r4Complete(projectIds: Set<String>, resetMemory: Boolean) {
        if (resetMemory) {
            val next = r4ResetMemory(journal.load(), projects.portableProjects())
            journal.save(next)
            saveReview(emptyList())
            dismissedFile.delete()
            File(context.filesDir, "second-brain/analysis").listFiles()?.forEach { it.delete() }
            cleanupPurged(next)
            val kept = next.nodes.map { it.id }.toSet()
            for (id in spaces.all.keys.toList()) {
                val current = links(id)
                val cleaned = current.copy(linked = current.linked intersect kept,
                    excluded = current.excluded intersect kept)
                if (cleaned != current) {
                    check(spaces.edit().putString(id, cleaned.encode()).commit()) { "Falha ao limpar vínculos." }
                }
            }
        } else {
            val removal = r4RemoveProjects(journal.load(), projectIds)
            removal.graph.preserveShared086(projectIds, projects::originalForMemory, projects::keepMemoryOriginal)
            projects.removeProjects(projectIds)
            journal.save(removal.graph)
            if (proposals.isFile) {
                val queue = readBrainProposals(org.json.JSONArray(
                    readBrainBytes(proposals, 4 * 1024 * 1024).toString(Charsets.UTF_8)))
                saveReview(queue.filterNot { removal.graph.referencesDiscarded(it, removal.removedNodeIds) })
            }
            val editor = spaces.edit()
            for (id in spaces.all.keys.toList()) {
                if (id in projectIds) editor.remove(id) else {
                    val current = links(id)
                    val cleaned = current.copy(linked = current.linked - removal.removedNodeIds,
                        excluded = current.excluded - removal.removedNodeIds)
                    if (cleaned != current) editor.putString(id, cleaned.encode())
                }
            }
            check(editor.commit()) { "Falha ao limpar vínculos." }
            cleanupPurged(removal.graph)
        }
    }

    private fun r4RecoverPending() {
        if (r4Applying || !r4IntentFile.isFile) return
        try {
            val intent = org.json.JSONObject(readBrainBytes(r4IntentFile, 64 * 1024).toString(Charsets.UTF_8))
            // Só conclui se o backup correspondente continua íntegro.
            r4ReadBackup(File(r4BackupRoot, intent.getString("backup")))
            val ids = intent.getJSONArray("ids").let { array -> List(array.length(), array::getString).toSet() }
            synchronized(ProjectFence086) {
            try { guard086(ids, intent.getString("mode") == "reset") } catch (_: Exception) { return }
            r4Applying = true
            try {
                r4Complete(ids, intent.getString("mode") == "reset")
            } finally {
                r4Applying = false
            }
            r4IntentFile.delete()
            }
        } catch (error: Exception) {
            // Arquivo auxiliar corrompido nunca bloqueia a leitura da memória:
            // quarentena da intenção e segue com o grafo atual.
            r4IntentFile.renameTo(File(r4IntentFile.path + ".failed-" + System.currentTimeMillis()))
        }
    }

    /**
     * Restaura um backup privado pré-limpeza por mescla: projetos voltam à lista,
     * memória e vínculos são mesclados sem apagar o que foi criado depois.
     */
    @Synchronized
    internal fun r4RestoreBackup(name: String): String = synchronized(ProjectFence086) {
        guard086(emptySet(), true)
        check(!r4IntentFile.exists())
        require(name.isNotBlank() && !name.contains('/') && !name.contains("..")) { "Backup inválido." }
        val contents = r4ReadBackup(File(r4BackupRoot, name))
        contents.checkOriginals086()
        val added = projects.restoreProjects(
            contents.projects.map { it to contents.projectFiles.getValue(it.id) }, contents.activeId)
        // Backup próprio: retira os tombstones que a limpeza criou para o
        // conteúdo do backup, senão a mescla descartaria o que deve voltar.
        val current = journal.load()
        val backupIds = contents.graph.nodes.map { it.id }.toSet() +
            contents.graph.trash.flatMap { it.nodes }.map { it.id }
        val backupKeys = contents.graph.nodes.map(::brainDiscardKey).toSet()
        val backupDigests = contents.graph.allBrainDocuments().map { it.digest }.toSet()
        val backupHashes = contents.graph.allBrainDocuments().map { it.contentHash }.toSet()
        journal.save(current.copy(
            purgedIds = current.purgedIds - backupIds,
            purgedKeys = current.purgedKeys - backupKeys,
            purgedDigests = current.purgedDigests - backupDigests,
            purgedContentHashes = current.purgedContentHashes - backupHashes))
        val bindings = contents.projects.associate { it.id to it.id }
        restore(BrainBundle(contents.graph, contents.originalFiles), bindings)
        contents.review?.let { bytes ->
            val incoming = readBrainProposals(org.json.JSONArray(bytes.toString(Charsets.UTF_8)))
            val queue = if (proposals.isFile) readBrainProposals(org.json.JSONArray(
                readBrainBytes(proposals, 4 * 1024 * 1024).toString(Charsets.UTF_8))) else emptyList()
            saveReview((queue + incoming).distinctBy { it.id })
        }
        contents.dismissed?.let { bytes ->
            val incoming = org.json.JSONArray(bytes.toString(Charsets.UTF_8))
                .let { array -> List(array.length(), array::getString) }
            rememberDismissed(incoming.toSet())
        }

        restoreSpaces(contents.spaces, bindings)
        return "Backup $name restaurado por mescla ($added projeto(s) de volta à lista)."
    }

    @Synchronized
    fun bundle(): BrainBundle {
        val graph = load()
        return BrainBundle(graph, graph.allBrainDocuments().associate { it.digest to projects.originalForMemory(it.legacyId, it.digest) })
    }

    @Synchronized
    fun restore(bundle: BrainBundle, mappings: Map<String, String> = emptyMap()): BrainGraph {
        val old = journal.load()
        val merged = restoredBrain(old, bundle.graph, mappings, projects.portableProjects())
        for (doc in merged.allBrainDocuments()) {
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

internal class DeviceMemory(private val store:BrainStore):SupervisorMemory {
    override suspend fun references(query:String, projectId:String?, maxChars:Int)=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        recallBlock(store.recall(query,projectId),maxChars)
    }
    suspend fun recall(query:String, projectId:String?, limit:Int=6)=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        store.recall(query,projectId,limit)
    }
}
