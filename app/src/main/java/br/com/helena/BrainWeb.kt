package br.com.helena

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MemoryWebWorker(val id: String, val tabId: String, val title: String)
internal data class BrainWebRequest(val document: BrainDocument, val worker: MemoryWebWorker)
private data class BrainWebPart(val index: Int, val total: Int, val text: String, val candidates: List<BrainNode>)

private fun prepareBrainWeb(store: BrainStore, request: BrainWebRequest): BrainWebPart? {
    val doc = request.document
    val graph = store.load()
    val chunks = brainDocumentParts(knowledgeSource(store.readDocument(doc))).filter(String::isNotBlank).toList()
    val index = store.analyzedWebParts(doc, request.worker.id)
    val chunk = chunks.getOrNull(index) ?: return null
    require(!containsCredential(chunk)) { "Revise o original antes de compartilhar o trecho, pois ele pode conter uma credencial." }
    val project = graph.edges.firstOrNull { it.to == doc.nodeId &&
        graph.nodes.any { node -> node.id == it.from && node.kind == BrainKind.PROJECT } }?.from
    return BrainWebPart(index, chunks.size, chunk, relatedBrainNodes(graph, chunk, project).filterNot { containsCredential(it.title) })
}

@Composable
internal fun BrainWebDialog(store: BrainStore, request: BrainWebRequest, openTab: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val tasks = remember(context) { BackgroundTasks.get(context) }
    val id = "brain-web:${request.document.nodeId}:${request.worker.id}"
    val scope = rememberCoroutineScope()
    var part by remember(request) { mutableStateOf<BrainWebPart?>(null) }
    var answer by remember(request) { mutableStateOf("") }
    var notice by remember(request) { mutableStateOf<String?>(null) }
    var reloading by remember(request) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(request, reloading) {
        try {
            val next = withContext(Dispatchers.IO) { prepareBrainWeb(store, request) }
            part = next
            if (next == null) notice = "Todas as partes foram verificadas. Confira a Revisão da Memória."
            tasks.note(id, "Memória · ${request.worker.title}", if (next == null) WorkStatus.DONE else WorkStatus.MANUAL,
                notice ?: "Valide o retorno da parte no painel de atividades.", next?.index?.toLong(), next?.total?.toLong())
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { notice = failure.message ?: "Não foi possível ler o original." }
    }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(request.worker.title) },
        text = { Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            part?.let { item ->
                Text("Parte ${item.index + 1} de ${item.total}. Envie o trecho somente se autorizar seu uso no provedor.")
                SelectionContainer { Text(item.text, style = MaterialTheme.typography.bodySmall) }
                TextButton(enabled = !busy, onClick = {
                    val refs = item.candidates.mapIndexed { i, node -> "${i + 1}. ${node.title}" }.joinToString("\n")
                    val clip = ClipData.newPlainText("Trecho para análise", "$MemoryExtraction\nNós conhecidos\n$refs\nTrecho\n${item.text}")
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        val sensitive = ClipDescription.EXTRA_IS_SENSITIVE
                        clip.description.extras = PersistableBundle().apply { putBoolean(sensitive, true) }
                    }
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                    openTab()
                    close()
                }) { Text("Autorizar, copiar trecho e abrir aba") }
                OutlinedTextField(answer, { answer = it.take(8000) }, label = { Text("Colar JSON retornado") },
                    minLines = 2, modifier = Modifier.fillMaxWidth())
            }
            notice?.let { Text(it) }
        } },
        confirmButton = { TextButton(enabled = !busy && part != null && answer.isNotBlank(), onClick = {
            val current = part ?: return@TextButton
            busy = true
            scope.launch {
                try {
                    val saved = withContext(Dispatchers.IO) {
                        require(store.isActiveDocument(request.document)) { "O documento não está ativo na memória." }
                        val graph = store.load()
                        val proposals = parseBrainModel(graph, request.document, current.text, current.candidates, answer, System.currentTimeMillis())
                        withContext(NonCancellable) {
                            check(store.analyzedWebParts(request.document, request.worker.id) == current.index)
                            val count = store.stage(proposals)
                            store.recordAnalyzedWebParts(request.document, request.worker.id, current.index + 1)
                            count
                        }
                    }
                    tasks.note(id, "Memória · ${request.worker.title}", WorkStatus.MANUAL,
                        "$saved propostas gravadas para revisão.", (current.index + 1).toLong(), current.total.toLong())
                    notice = "$saved propostas gravadas para revisão."
                    part = null
                    answer = ""
                    reloading++
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { notice = "O retorno não passou na validação. Confira o JSON e as citações." }
                finally { busy = false }
            }
        }) { Text("Validar retorno") } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Fechar") } })
}
