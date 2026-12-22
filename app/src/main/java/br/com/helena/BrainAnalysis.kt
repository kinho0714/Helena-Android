package br.com.helena

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal suspend fun analyzeBrainDocument(store: BrainStore, chat: HelenaChat, doc: BrainDocument,
    engine: MemoryEngine, report: (BrainAnalysisState) -> Unit) {
    val (graph, original) = withContext(Dispatchers.IO) { store.load() to knowledgeSource(store.readDocument(doc)) }
    val guide=withContext(Dispatchers.IO) { store.guide(doc) }
    val headings=withContext(Dispatchers.Default) { memoryHeadings(original,graph) }
    val paths=withContext(Dispatchers.Default){sourcePaths(original)}
    val instruction=MemoryExtraction+"\n"+guide.instructions()
    var lineNumber=1
    val firstLines=mutableListOf<Int>()
    val chunks=brainDocumentParts(original).filter { part ->
        val keep=part.isNotBlank()
        if(keep) firstLines.add(lineNumber)
        lineNumber+=part.count { it=='\n' }
        keep
    }.toList()
    val projectId = guide.destination ?: graph.edges.firstNotNullOfOrNull { edge ->
        if (edge.to == doc.nodeId && graph.nodes.any { it.id == edge.from && it.kind == BrainKind.PROJECT }) edge.from else null
    }
    var cursor = withContext(Dispatchers.IO) { store.analyzedParts(doc, engine).coerceIn(0, chunks.size) }
    var measured = 0
    var added = 0
    var rejected = 0
    var duplicates = 0
    val pending = withContext(Dispatchers.IO) { store.pendingParts(doc, engine) }
        .filter { it in chunks.indices }.toMutableSet()
    var ledger=withContext(Dispatchers.IO){store.ledger(doc,engine)}
    val batch="${doc.contentHash.take(10)}-${engine.name}"
    fun emit() {
        val completed = cursor - pending.count { it < cursor }
        report(BrainAnalysisState(completed, chunks.size, measured, added, rejected, cursor,
            completed < chunks.size, duplicates, pending.size,batch,
            chunks.indices.map { i -> "${i+1}. "+(ledger.lines[i] ?: if(i<cursor && i !in pending)"Concluída anteriormente" else "Aguardando") }))
    }
    emit()
    for (index in remainingSections(chunks.size, cursor, pending)) {
        coroutineContext.ensureActive()
        require(withContext(Dispatchers.IO) { store.isActiveDocument(doc) }) { "Documento removido da memória ativa." }
        val chunk = chunks[index]
        val partTitle=paths.entries.lastOrNull{it.key<=firstLines[index]}?.value?.takeLast(68).orEmpty()
        suspend fun mark(label:String){
            ledger=ledger.mark(index,"$label · ${engine.title} · $partTitle")
            withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO){store.saveLedger(doc,engine,ledger)}
        }
        mark("Em análise")
        emit()
        try {
        fun placed(p:BrainProposal,by:String):BrainProposal {
            val offset=chunk.indexOf(p.quote).coerceAtLeast(0)
            val row=firstLines[index]+chunk.take(offset).count { it=='\n' }
            val heading=headings.lastOrNull { it.line<=row }?.text.orEmpty()
            val path=paths.entries.lastOrNull{it.key<=row}?.value.orEmpty().takeUnless(::containsCredential).orEmpty()
            val parent=path.split(" › ").getOrNull(1)?.trim()
            val qualified=if(parent!=null && p.to!=null && p.from==null && p.to.kind!=BrainKind.PROJECT &&
                p.title==p.quote.take(90) && dossierKind(p.quote.substringBefore(':'))!=null)
                brainFact(graph,"$parent · ${p.title}",p.quote,p.to.kind,p.source,p.to.updated) ?: p else p
            val placed=placeProposal(qualified,graph,guide,heading,"$batch · ${index+1}/${chunks.size} · $by")
            val proposal=if(placed.to?.kind==BrainKind.RESULT && placed.from==null)
                placed.copy(to=placed.to.copy(kind=semanticKind(placed.quote,BrainKind.STATE))) else placed
            return proposal.copy(topic=path.filterNot(Char::isISOControl).take(140).ifBlank{placed.topic})
        }
        val local = withContext(Dispatchers.Default) {
            guideFacts(graph,doc,chunk,guide,System.currentTimeMillis()).map { placed(it,"Nativo") }
        }
        val inserted = withContext(Dispatchers.IO) { store.stage(local) }
        added += inserted
        duplicates += local.size - inserted
        // R4: documento removido durante a análise não processa novos lotes.
        require(withContext(Dispatchers.IO) { store.isActiveDocument(doc) }) { "Documento removido da memória ativa." }
        val semantic = if (engine != MemoryEngine.NATIVE && !containsCredential(chunk)) {
            val current = withContext(Dispatchers.IO) {
                if(doc.legacyId!=null)store.scopedGraph(doc.legacyId) else store.load()
            }
            val candidates = (if(engine.api!=null) emptyList<BrainNode>() else listOfNotNull(current.nodes.find { it.id==guide.destination }) + relatedBrainNodes(current, chunk, projectId)).distinctBy { it.id }.take(6).filterNot { containsCredential(it.title) }
            val refs = candidates.mapIndexed { i, node ->
                "${i + 1}. ${node.title} (${node.kind.name})"
            }.joinToString("\n")
            val context = "Seção (referência, não citar)\n${paths.entries.lastOrNull{it.key<=firstLines[index]}?.value?.takeUnless(::containsCredential).orEmpty()}\nNós conhecidos\n$refs\nTrecho anterior (somente continuação, não citar)\n" +
                chunks.getOrNull(index - 1).orEmpty().takeLast(220).takeUnless(::containsCredential).orEmpty() + "\nTrecho atual\n$chunk"
            val answer = if (engine == MemoryEngine.LOCAL) {
                val localAnswer = chat.localModels.measured(LocalModel.LFM, chat.genesis.context("memory","",true) + instruction, context)
                if (localAnswer.incomplete) throw ApiFailure("Análise parcial. Retome esta parte ou escolha outro analisador.")
                localAnswer.text
            } else chat.analyzeMemory(checkNotNull(engine.api), instruction, context)
            measured++
            try {
                withContext(Dispatchers.Default) { parseBrainBatch(current, doc, chunk, candidates, answer, System.currentTimeMillis()) }
            } catch (_: IllegalArgumentException) {
                BrainBatch(emptyList(), 1)
            }
        } else BrainBatch(emptyList(), 0)
        rejected += semantic.rejected
        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
            val staged = store.stage(semantic.proposals.map { placed(it,engine.title) })
            added += staged
            duplicates += semantic.proposals.size - staged + semantic.duplicates
            if (semantic.rejected > 0) pending.add(index) else pending.remove(index)
            cursor = maxOf(cursor, index + 1)
            store.savePending(doc, engine, pending)
            store.recordAnalyzedParts(doc, cursor, engine)
        }
        mark(if(index in pending)"Revisar" else "OK")
        }catch(e:Exception){
            pending.add(index)
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO){store.savePending(doc,engine,pending)}
            mark(if(e is CancellationException)"Pausada" else partFailure(e))
            emit()
            throw e
        }
        emit()
    }
}

internal class BrainAnalysisRunner(private val store: BrainStore, private val chat: HelenaChat) {
    private val tasks = chat.activities
    var state by mutableStateOf<BrainAnalysisState?>(null)
        private set
    var engine by mutableStateOf(MemoryEngine.NATIVE)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    private var activeId by mutableStateOf<String?>(null)
    val running get() = activeId?.let(tasks::isRunning) == true

    fun available(): List<MemoryEngine> = MemoryEngine.entries.filter { option ->
        when (option) {
            MemoryEngine.LOCAL -> chat.localModels.supported && LocalModel.LFM in chat.localModels.installed
            MemoryEngine.NATIVE, MemoryEngine.AUTO -> true
            else -> option.api?.let { it in chat.connected &&
                chat.intelligence.copy(allowPaid = false).allowing(it, chat.model(it)) } == true
        }
    }

    fun start(doc: BrainDocument, requested: MemoryEngine = MemoryEngine.NATIVE, authorized: Boolean = false, restart: Boolean = false, guide:ImportGuide?=null) {
        if(requested !in available() || (requested.api!=null && !authorized)) {
            notice="Analisador sem acesso. Selecione outro ou autorize o envio."
            return
        }
        val chosen = if (requested == MemoryEngine.AUTO) {
            if (MemoryEngine.LOCAL in available()) MemoryEngine.LOCAL else MemoryEngine.NATIVE
        } else requested
        val id = "brain:${doc.nodeId}:${chosen.name}"
        if (running) { notice = "Já existe um documento em análise."; return }
        if (chosen == MemoryEngine.LOCAL && chat.localModels.running) {
            notice = "O modelo local está ocupado. Aguarde ou selecione o importador nativo."
            return
        }
        val kind = if (chosen.api == null) WorkKind.COMPUTE else WorkKind.TRANSFER
        notice = null
        state = null
        val job = tasks.start(id, "Memória · ${chosen.title}", kind) { progress ->
            if(guide!=null) withContext(Dispatchers.IO) { store.saveGuide(doc,guide) }
            if (restart) withContext(Dispatchers.IO) { store.saveLedger(doc,chosen,PartLedger()); store.recordAnalyzedParts(doc, 0, chosen); store.savePending(doc, chosen, emptySet()) }
            analyzeBrainDocument(store, chat, doc, chosen) {
                state = it
                progress.update("${it.added} propostas nesta execução", it.completed.toLong(), it.parts.toLong())
            }
            val result = checkNotNull(state)
            notice = "${chosen.title} · Novas: ${result.added} · Já registradas: ${result.duplicates} · Rejeições: ${result.rejected}. " +
                if (result.pending > 0) "Seções pendentes: ${result.pending}. Retome para revisar apenas essas seções." else "Abra Revisão."
            WorkOutcome(if (result.pending > 0) WorkStatus.PAUSED else WorkStatus.DONE, notice.orEmpty())
        }
        if (job == null) { notice = "Há outra tarefa de processamento em curso. Tente após concluí-la."; return }
        engine = chosen
        activeId = id
        job.invokeOnCompletion {
            notice = tasks.record(id)?.detail
            activeId = null
        }
    }

    fun resume(id: String, onFound: (BrainDocument, MemoryEngine) -> Unit) {
        val tokens = id.split(':')
        val option = tokens.getOrNull(2)?.let { value -> MemoryEngine.entries.find { it.name == value } } ?: return
        tasks.scope.launch {
            val doc = withContext(Dispatchers.IO) { store.load().documents.find { it.nodeId == tokens[1] } }
            if (doc != null) onFound(doc, option) else notice = "O original já não está na Memória."
        }
    }

    var suggestedDocument by mutableStateOf<BrainDocument?>(null)
        private set

    fun chooseForProject(id: String) {
        tasks.scope.launch {
            suggestedDocument = withContext(Dispatchers.IO) {
                val graph = store.load()
                val link = graph.edges.firstOrNull { it.from == brainProjectId(id) && it.label == "documento original" }
                graph.documents.find { it.nodeId == link?.to }
            }
        }
    }

    fun consumeSuggested() { suggestedDocument = null }

    fun cancel() { activeId?.let { tasks.stop(it, false) } }
}
