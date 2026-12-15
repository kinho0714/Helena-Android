package br.com.helena

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class BrainPage(val label: String) { HOME("Visão geral"), MAP("Grafo"), LIBRARY("Biblioteca"), HISTORY("Histórico"), REVIEW("Revisão") }
private data class BrainPreview(val directory: File, val bundle: BrainBundle)

@Composable
internal fun BrainScreen(store: BrainStore, projects: List<ProjectDocument>, runner: BrainAnalysisRunner,
    openReview: Boolean, consumeReview: () -> Unit, webWorkers: List<MemoryWebWorker>,
    openWebAnalysis: (BrainWebRequest) -> Unit, openProject: (ProjectDocument) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var graph by remember { mutableStateOf(BrainGraph()) }
    var page by rememberSaveable { mutableStateOf(BrainPage.HOME) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<BrainKind?>(null) }
    var limit by rememberSaveable(page, query, filter) { mutableIntStateOf(25) }
    var proposals by remember { mutableStateOf<List<BrainProposal>>(emptyList()) }
    var approval by rememberSaveable { mutableStateOf<String?>(null) }
    var undo by rememberSaveable { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<BrainImport?>(null) }
    var preview by remember { mutableStateOf<BrainPreview?>(null) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var relating by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var unlink by rememberSaveable { mutableStateOf<String?>(null) }
    var transfer by rememberSaveable { mutableStateOf(false) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    val node = graph.nodes.firstOrNull { it.id == selected }
    val original = graph.documents.firstOrNull { it.nodeId == selected }

    fun work(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        failed = false
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed = true
                message = error.message?.take(180) ?: "A operação não pôde ser concluída."
            } finally { busy = false }
        }
    }

    fun reload() = work {
        val state = withContext(Dispatchers.IO) { store.load() to store.review() }
        graph = state.first
        proposals = state.second
        ready = true
    }

    fun commit(edit: BrainEdit, after: () -> Unit = {}) = work {
        graph = withContext(Dispatchers.IO) { store.edit(edit) }
        after()
    }

    LaunchedEffect(store, projects, runner.running) {
        if (!runner.running || !ready) reload()
    }
    LaunchedEffect(openReview) {
        if (openReview) {
            selected = null
            page = BrainPage.REVIEW
            consumeReview()
        }
    }
    BackHandler(enabled = selected != null || page in setOf(BrainPage.HISTORY, BrainPage.REVIEW)) {
        if (selected != null) selected = null else page = BrainPage.HOME
    }

    val chooseMarkdown = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work { pending = withContext(Dispatchers.IO) { store.prepare(uri) } }
    }
    val chooseBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work {
            preview = withContext(Dispatchers.IO) {
                val staged = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "brain-restore-").toFile()
                try {
                    val bundle = checkNotNull(context.contentResolver.openInputStream(uri)).use { BrainArchive.read(it, staged) }
                    BrainPreview(staged, bundle)
                } catch (failure: Exception) {
                    staged.deleteRecursively()
                    throw failure
                }
            }
            transfer = false
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) work {
            withContext(Dispatchers.IO) {
                val staged = File.createTempFile("brain-export-", ".zip", context.cacheDir)
                try {
                    BrainArchive.write(staged.outputStream(), store.bundle())
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                        staged.inputStream().use { it.copyTo(output) }
                    }
                } finally { staged.delete() }
            }
            transfer = false
            message = "ZIP da memória exportado."
        }
    }
    val savedOriginalRequest = rememberSaveable { mutableStateOf<String?>(null) }
    val saveOriginal = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val target = result.data?.data
        val digest = savedOriginalRequest.value
        savedOriginalRequest.value = null
        if (result.resultCode == android.app.Activity.RESULT_OK && target != null && digest != null) work {
            withContext(Dispatchers.IO) {
                val file = checkNotNull(store.bundle().originals[digest])
                val bytes = readBrainBytes(file, MaxProjectBytes)
                require(brainDigest(bytes) == digest)
                checkNotNull(context.contentResolver.openOutputStream(target, "wt")).use { it.write(bytes) }
            }
            message = "Original exportado."
        }
    }

    var analysisDocument by remember { mutableStateOf<BrainDocument?>(null) }
    analysisDocument?.let { doc ->
        MemoryEngineDialog(runner.available(), onDismiss = { analysisDocument = null },
            webWorkers = webWorkers, onWeb = { worker -> analysisDocument = null; openWebAnalysis(BrainWebRequest(doc, worker)) }) { choice, consent, restart ->
            analysisDocument = null
            runner.start(doc, choice, consent, restart)
        }
    }

    var matches by remember { mutableStateOf<List<BrainNode>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var importsOnly by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(graph, query, filter, page) {
        if (page != BrainPage.LIBRARY) return@LaunchedEffect
        val words = brainSearchText(query).split(Regex("\\s+")).filter(String::isNotBlank).take(12)
        if (words.isEmpty()) {
            matches = graph.nodes.filter { filter == null || it.kind == filter }.sortedBy { it.title }
            searching = false
        } else {
            searching = true
            delay(220)
            matches = withContext(Dispatchers.IO) {
                val docs = graph.documents.associateBy(BrainDocument::nodeId)
                graph.nodes.filter { candidate ->
                    ensureActive()
                    (filter == null || candidate.kind == filter) &&
                        (brainMatches(candidate, words) || docs[candidate.id]?.let { doc ->
                            val text = runCatching { brainSearchText(store.readDocument(doc)) }.getOrNull()
                            text != null && words.all(text::contains)
                        } == true)
                }.sortedBy { it.title }
            }
            searching = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null || page in setOf(BrainPage.HISTORY, BrainPage.REVIEW)) {
                IconButton(onClick = { if (selected != null) selected = null else page = BrainPage.HOME }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar à memória")
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 3.dp)) {
                Text(if (node == null) "Segundo Cérebro" else node.kind.title, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            IconButton(enabled = ready && !busy, onClick = { transfer = true }) {
                Icon(Icons.Outlined.Download, "Exportação e restauração")
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (runner.running) {
            BrainAnalysisCard(runner.engine.title, runner.state, onCancel = runner::cancel)
        }
        runner.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        message?.let { Text(it, modifier = Modifier.padding(vertical = 8.dp),
            color = if (failed) scheme.error else scheme.primary, style = MaterialTheme.typography.bodySmall) }
        if (!ready) {
            if (busy) BrainSkeleton()
            else BrainEmptyState("Memória não carregada",
                "Carregue a memória deste aparelho para explorar seus conhecimentos.",
                action = { TextButton(onClick = ::reload) { Text("Carregar memória") } })
        } else if (node != null) {
            BrainDetails(
                graph, node, original, store,
                onSelect = { selected = it },
                onMap = { focus = node.id; selected = null; page = BrainPage.MAP },
                onEdit = { editor = node.id }, onRelate = { relating = true }, onUnlink = { unlink = it },
                onRemove = { removing = true }, onAnalyze = original?.let { doc -> { analysisDocument = doc } },
                onSaveOriginal = { doc ->
                    savedOriginalRequest.value = doc.digest
                    saveOriginal.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("text/markdown").putExtra(Intent.EXTRA_TITLE, doc.name))
                },
                openProject = projects.find { it.id == node.source && node.origin == BrainOrigin.PROJECT_STORE }?.let {
                    { openProject(it) }
                }
            )
        } else {
            if (page !in setOf(BrainPage.HISTORY, BrainPage.REVIEW)) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(BrainPage.HOME, BrainPage.MAP, BrainPage.LIBRARY, BrainPage.REVIEW).forEach { view ->
                    FilterChip(selected = page == view, onClick = { page = view }, label = { Text(if (view == BrainPage.REVIEW && proposals.isNotEmpty()) "Revisão · ${proposals.size}" else view.label) })
                }
            }
            when (page) {
                BrainPage.HOME -> BrainOverview(graph, busy,
                    create = { editor = "new" }, import = { chooseMarkdown.launch(arrayOf("*/*")) },
                    projects = { filter = BrainKind.PROJECT; page = BrainPage.LIBRARY },
                    documents = { filter = BrainKind.DOCUMENT; page = BrainPage.LIBRARY },
                    history = { page = BrainPage.HISTORY }, recent = { selected = it })
                BrainPage.REVIEW -> BrainReviewPage(proposals, graph.revisions, graph, busy,
                    approve = { approval = it },
                    discard = { id -> work { proposals = withContext(Dispatchers.IO) { store.discard(id); store.review() } } },
                    revert = { undo = it }, openNode = { selected = it }, analysis = runner.state)
                BrainPage.HISTORY -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!importsOnly, { importsOnly = false }, label = { Text("Todas") })
                        FilterChip(importsOnly, { importsOnly = true }, label = { Text("Importações") })
                    } }
                    val events = graph.history.asReversed().filter {
                        !importsOnly || it.action.startsWith("Markdown") || it.action == "Documento associado"
                    }
                    if (events.isEmpty()) item {
                        BrainEmptyState("Sem registros", "Ainda não há registros neste filtro.", accent = ActivityMint)
                    }
                    items(events, key = BrainEvent::id) { event ->
                        BrainTimelineItem(event.action, event.title, event.at)
                    }
                }
                BrainPage.LIBRARY -> Column(Modifier.weight(1f)) {
                    OutlinedTextField(query, { query = it.take(100) }, label = { Text("Pesquisar títulos e conteúdo") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { filterOpen = true }) { Text(filter?.title ?: "Todas as categorias") }
                        TextButton(onClick = { editor = "new" }, enabled = !busy) { Text("Criar conhecimento") }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("Todas") })
                        BrainKind.entries.forEach { kind ->
                            FilterChip(selected = filter == kind, onClick = { filter = kind }, label = { Text(kind.title) },
                                leadingIcon = { Box(Modifier.size(8.dp).clip(CircleShape).background(brainKindColor(kind))) })
                        }
                    }
                    if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (!searching && matches.isNotEmpty()) Text("${matches.size} ${if (matches.size == 1) "conhecimento" else "conhecimentos"}",
                        style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (matches.isEmpty() && !searching) item {
                            BrainEmptyState("Nada encontrado", "Tente outro termo ou escolha outra categoria.")
                        }
                        items(matches.take(limit), key = BrainNode::id) { item ->
                            BrainListNode(item) { selected = item.id }
                        }
                        if (matches.size > limit) item { TextButton(onClick = { limit += 25 }) { Text("Mostrar mais") } }
                    }
                }
                BrainPage.MAP -> {
                    val center = graph.nodes.find { it.id == focus } ?: graph.nodes.firstOrNull { it.kind == BrainKind.PROJECT }
                        ?: graph.nodes.firstOrNull()
                    if (center == null) {
                        Text("Crie um conhecimento ou importe Markdown para explorar o grafo.", Modifier.padding(top = 16.dp))
                    } else BrainMap(graph, center, filter, choose = { filterOpen = true }, navigate = { focus = it },
                        details = { selected = it }, library = { filter = null; page = BrainPage.LIBRARY })
                }
            }
        }
    }

    if (filterOpen) {
        AlertDialog(onDismissRequest = { filterOpen = false }, title = { Text("Filtrar por categoria") },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                (listOf<BrainKind?>(null) + BrainKind.entries).forEach {
                    TextButton(onClick = { filter = it; filterOpen = false }) { Text(it?.title ?: "Todas") }
                }
            } }, confirmButton = { TextButton(onClick = { filterOpen = false }) { Text("Fechar") } })
    }
    editor?.let { id ->
        val old = graph.nodes.firstOrNull { it.id == id }
        BrainEditor(old, busy, close = { editor = null }) { edit -> commit(edit) { editor = null } }
    }
    if (relating && node != null) BrainRelationDialog(node, graph.nodes, busy, close = { relating = false }) {
        commit(it) { relating = false }
    }
    if (removing && node != null) AlertDialog(onDismissRequest = { if (!busy) removing = false },
        title = { Text("Excluir conhecimento?") }, text = {
            Text("“${node.title}” e as suas relações serão removidos da memória. A ação ficará no histórico.")
        }, confirmButton = { TextButton(enabled = !busy, onClick = {
            commit(BrainEdit.Remove(node.id)) { removing = false; selected = null }
        }) { Text("Excluir") } }, dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancelar") } })
    unlink?.let { id ->
        AlertDialog(onDismissRequest = { unlink = null }, title = { Text("Remover relação?") },
            text = { Text("Os dois conhecimentos continuarão na memória.") },
            confirmButton = { TextButton(enabled = !busy, onClick = { commit(BrainEdit.Unlink(id)) { unlink = null } }) { Text("Remover") } },
            dismissButton = { TextButton(onClick = { unlink = null }) { Text("Cancelar") } })
    }
    pending?.let { incoming -> BrainImportDialog(incoming, graph, busy, message, close = { pending = null }) { project ->
        work {
            val (next, duplicate) = withContext(Dispatchers.IO) { store.import(incoming, project) }
            graph = next
            pending = null
            selected = brainDocumentId(incoming.content.contentHash)
            message = if (duplicate) "Já existe um documento com esse conteúdo. Abri o original da memória." else "Original importado."
            analysisDocument = next.documents.firstOrNull { it.nodeId == selected }
        }
    } }
    approval?.let { id ->
        AlertDialog(onDismissRequest = { if (!busy) approval = null }, title = { Text("Aprovar proposta?") },
            text = { Column {
                Text("A alteração entra no grafo e sua origem fica no histórico de versões.")
                if (failed) message?.let { Text(it, color = scheme.error) }
            } },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                work {
                    val result = withContext(Dispatchers.IO) { store.approve(id) to store.review() }
                    graph = result.first
                    proposals = result.second
                    approval = null
                }
            }) { Text("Aprovar") } }, dismissButton = { TextButton(onClick = { approval = null }) { Text("Voltar") } })
    }
    undo?.let { id ->
        AlertDialog(onDismissRequest = { if (!busy) undo = null }, title = { Text("Desfazer esta versão?") },
            text = { Column {
                Text("A comparação permanece no histórico. Um nó alterado posteriormente precisa de revisão manual.")
                if (failed) message?.let { Text(it, color = scheme.error) }
            } },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                work {
                    graph = withContext(Dispatchers.IO) { store.undo(id) }
                    undo = null
                }
            }) { Text("Desfazer alteração") } }, dismissButton = { TextButton(onClick = { undo = null }) { Text("Voltar") } })
    }
    if (transfer) AlertDialog(onDismissRequest = { if (!busy) transfer = false },
        title = { Text("Portabilidade da memória") }, text = {
            Column {
                Text("O ZIP reúne JSON, Markdown e originais, com verificação de integridade. Guarde o arquivo em local privado.")
                if (failed) message?.let { Text(it, color = scheme.error) }
                TextButton(enabled = !busy, onClick = { export.launch("laCreme-memoria.zip") }) { Text("Exportar ZIP") }
                TextButton(enabled = !busy, onClick = { chooseBackup.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                    Text("Importar ZIP da memória")
                }
            }
        }, confirmButton = { TextButton(enabled = !busy, onClick = { transfer = false }) { Text("Fechar") } })
    preview?.let { restore ->
        fun close() { restore.directory.deleteRecursively(); preview = null }
        AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("Mesclar memória?") }, text = {
            Column {
                Text("${restore.bundle.graph.nodes.size} conhecimentos e ${restore.bundle.graph.documents.size} documentos. Em conflito, as suas versões atuais têm prioridade.")
                if (failed) message?.let { Text(it, color = scheme.error) }
            }
        }, confirmButton = { TextButton(enabled = !busy, onClick = {
            work {
                graph = withContext(Dispatchers.IO) { store.restore(restore.bundle) }
                close()
                message = "Memória mesclada."
            }
        }) { Text("Mesclar") } }, dismissButton = { TextButton(enabled = !busy, onClick = ::close) { Text("Cancelar") } })
    }
}

@Composable
private fun BrainOverview(
    graph: BrainGraph, busy: Boolean, create: () -> Unit, import: () -> Unit, projects: () -> Unit,
    documents: () -> Unit, history: () -> Unit, recent: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val kinds = remember(graph) { graph.nodes.groupingBy(BrainNode::kind).eachCount() }
    val links = remember(graph) {
        val counts = HashMap<String, Int>()
        graph.edges.forEach { counts.merge(it.from, 1, Int::plus); counts.merge(it.to, 1, Int::plus) }
        counts
    }
    val projectNodes = remember(graph) { graph.nodes.filter { it.kind == BrainKind.PROJECT }.sortedBy { it.title } }
    LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.verticalGradient(listOf(ActivityLavender.copy(alpha = .30f), scheme.surfaceContainer)))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Segundo Cérebro", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = BrainSerif),
                    letterSpacing = (-.5).sp)
                Text("${graph.nodes.size} conhecimentos · ${graph.edges.size} relações · ${graph.documents.size} documentos",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                if (kinds.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BrainKind.entries.filter { (kinds[it] ?: 0) > 0 }.forEach { kind -> BrainKindTile(kind, kinds.getValue(kind)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = create, enabled = !busy) { Text("Criar conhecimento") }
                    OutlinedButton(onClick = import, enabled = !busy) { Text("Importar Markdown") }
                }
            }
        }
        if (graph.nodes.isEmpty()) item {
            BrainEmptyState("Sua memória começa aqui",
                "Crie um conhecimento ou importe um Markdown. Tudo fica offline neste aparelho.")
        }
        if (projectNodes.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Projetos", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = projects) { Text("Ver todos · ${projectNodes.size}") }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    projectNodes.take(12).forEach { project ->
                        BrainProjectCard(project, links[project.id] ?: 0) { recent(project.id) }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = documents, modifier = Modifier.weight(1f)) {
                    Text("Documentos · ${graph.documents.size}", maxLines = 1)
                }
                OutlinedButton(onClick = history, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Histórico", maxLines = 1)
                }
            }
        }
        if (graph.nodes.isNotEmpty()) item { Text("Recentes", style = MaterialTheme.typography.titleMedium) }
        items(graph.nodes.sortedByDescending(BrainNode::updated).take(10), key = BrainNode::id) { node ->
            BrainListNode(node) { recent(node.id) }
        }
    }
}

@Composable
private fun BrainListNode(node: BrainNode, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = brainKindColor(node.kind)
    Surface(onClick = onClick, color = scheme.surfaceContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(node.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrainKindPill(node.kind)
                    Text(node.origin.title, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BrainDetails(
    graph: BrainGraph, node: BrainNode, doc: BrainDocument?, store: BrainStore, onSelect: (String) -> Unit,
    onMap: () -> Unit, onEdit: () -> Unit, onRelate: () -> Unit, onUnlink: (String) -> Unit,
    onRemove: () -> Unit, onSaveOriginal: (BrainDocument) -> Unit, openProject: (() -> Unit)?, onAnalyze: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    val accent = brainKindColor(node.kind)
    var read by rememberSaveable(node.id) { mutableStateOf(false) }
    var original by remember(node.id) { mutableStateOf<List<String>>(emptyList()) }
    var loadError by remember(node.id) { mutableStateOf<String?>(null) }
    val structure by produceState(emptyList<NativeMarkdownBlock>(), doc) {
        value = withContext(Dispatchers.IO) { doc?.let { runCatching { markdownStructure(knowledgeSource(store.readDocument(it))) }.getOrDefault(emptyList()) }.orEmpty() }
    }
    var pages by rememberSaveable(node.id) { mutableIntStateOf(2) }
    LaunchedEffect(read, doc) {
        if (read && doc != null && original.isEmpty()) {
            try {
                original = withContext(Dispatchers.IO) { store.readDocument(doc).chunked(4200) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { loadError = error.message ?: "Original indisponível." }
        }
    }
    val byId = remember(graph) { graph.nodes.associateBy(BrainNode::id) }
    val connections = remember(graph, node.id) { graph.edges.filter { it.from == node.id || it.to == node.id } }
    var edgeLimit by rememberSaveable(node.id) { mutableIntStateOf(25) }
    LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onAnalyze != null) item { OutlinedButton(onClick = onAnalyze) { Text("Escolher analisador") } }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                    .background(Brush.verticalGradient(listOf(accent.copy(alpha = .30f), scheme.surfaceContainer)))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BrainKindPill(node.kind)
                Text(node.title, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = BrainSerif), letterSpacing = (-.4).sp)
                Text("${node.origin.title} · ${DateFormat.getDateInstance().format(Date(node.updated))}",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (node.origin != BrainOrigin.SECTION) Text(node.source, style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = onMap) { Text("No grafo") }
                    TextButton(onClick = onRelate) { Text("Relacionar") }
                    if (node.editableMetadata()) TextButton(onClick = onEdit) { Text("Editar") }
                    if (openProject != null) TextButton(onClick = openProject) { Text("Abrir projeto na Helena") }
                }
            }
        }
        if (structure.isNotEmpty()) item {
            val counts = structure.groupingBy(NativeMarkdownBlock::kind).eachCount()
            Text(counts.entries.joinToString(" · ") { "${it.key}: ${it.value}" }, style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant)
        }
        if (!read && node.body.isNotBlank()) item {
            Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                SelectionContainer {
                    Text(node.body, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (doc != null) item {
            Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceVariant.copy(alpha = .5f), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Documento original", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    Text(doc.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row {
                        TextButton(onClick = { read = !read }) { Text(if (read) "Recolher original" else "Ler original") }
                        TextButton(onClick = { onSaveOriginal(doc) }) { Text("Salvar original") }
                    }
                }
            }
        }
        if (read) {
            if (original.isEmpty()) item { BrainSkeleton(rows = 2) }
            loadError?.let { error -> item { Text(error, color = scheme.error) } }
            items(original.take(pages)) { piece ->
                SelectionContainer { Text(piece, style = MaterialTheme.typography.bodyMedium) }
            }
            if (pages < original.size) item { TextButton(onClick = { pages += 2 }) { Text("Continuar lendo") } }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Fontes e relações", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${connections.size}", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
        }
        if (connections.isEmpty()) item {
            BrainEmptyState("Sem relações ainda", "Relacione este conhecimento a outros para vê-lo no grafo.",
                accent = accent)
        }
        items(connections.take(edgeLimit), key = BrainEdge::id) { edge ->
            val outgoing = edge.from == node.id
            val linked = byId.getValue(if (outgoing) edge.to else edge.from)
            val linkedAccent = brainKindColor(linked.kind)
            Surface(onClick = { onSelect(linked.id) }, shape = RoundedCornerShape(18.dp), color = scheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(4.dp).fillMaxHeight().background(linkedAccent))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(linked.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${if (outgoing) "→" else "←"} ${edge.label}", style = MaterialTheme.typography.labelMedium, color = linkedAccent)
                        if (edge.evidence.isNotBlank()) Text(edge.evidence, style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (!edge.generated) TextButton(onClick = { onUnlink(edge.id) }, modifier = Modifier.align(Alignment.CenterVertically)) {
                        Text("Remover")
                    }
                }
            }
        }
        if (connections.size > edgeLimit) item { TextButton(onClick = { edgeLimit += 25 }) { Text("Mais relações") } }
        if (graph.canRemove(node)) item {
            TextButton(onClick = onRemove) { Text("Excluir conhecimento", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun BrainEditor(old: BrainNode?, busy: Boolean, close: () -> Unit, save: (BrainEdit.Write) -> Unit) {
    var title by rememberSaveable(old?.id) { mutableStateOf(old?.title.orEmpty()) }
    var body by rememberSaveable(old?.id) { mutableStateOf(old?.body.orEmpty()) }
    var kind by rememberSaveable(old?.id) { mutableStateOf(old?.kind ?: BrainKind.KNOWLEDGE) }
    var picking by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close, title = { Text(if (old == null) "Novo conhecimento" else "Editar conhecimento") },
        text = { Column(Modifier.heightIn(max = 370.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (old?.kind != BrainKind.DOCUMENT) Box {
                TextButton(onClick = { picking = true }) { Text("Categoria · ${kind.title}") }
                DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                    BrainKind.entries.filterNot { it == BrainKind.DOCUMENT }.forEach { value ->
                        DropdownMenuItem(text = { Text(value.title) }, onClick = { kind = value; picking = false })
                    }
                }
            }
            OutlinedTextField(title, { title = it.filterNot(Char::isISOControl).take(140) },
                label = { Text("Título") }, singleLine = true)
            OutlinedTextField(body, { body = it.take(BrainBodyLimit) }, label = { Text("Conteúdo") },
                minLines = 3, maxLines = 6)
        } },
        confirmButton = { TextButton(enabled = !busy && title.isNotBlank(),
            onClick = { save(BrainEdit.Write(old?.id, kind, title, body)) }) { Text("Salvar") } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancelar") } })
}

@Composable
private fun BrainRelationDialog(
    from: BrainNode, all: List<BrainNode>, busy: Boolean, close: () -> Unit, save: (BrainEdit.Relate) -> Unit
) {
    var query by rememberSaveable(from.id) { mutableStateOf("") }
    var target by rememberSaveable(from.id) { mutableStateOf<String?>(null) }
    var phrase by rememberSaveable(from.id) { mutableStateOf("") }
    var evidence by rememberSaveable(from.id) { mutableStateOf("") }
    val result = all.asSequence().filter { it.id != from.id && normalizedLabel(it.title).contains(normalizedLabel(query)) }.take(12).toList()
    AlertDialog(onDismissRequest = close, title = { Text("Relacionar conhecimento") }, text = {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val other = all.firstOrNull { it.id == target }
            if (other == null) {
                OutlinedTextField(query, { query = it.take(100) }, label = { Text("Buscar destino") }, singleLine = true)
                for (match in result) TextButton(onClick = { target = match.id }) {
                    Text("${match.title} · ${match.kind.title}", maxLines = 2)
                }
            } else {
                TextButton(onClick = { target = null }) { Text("Destino · ${other.title}") }
                OutlinedTextField(phrase, { phrase = it.filterNot(Char::isISOControl).take(64) },
                    label = { Text("Qual é a relação?") }, placeholder = { Text("Depende de") }, singleLine = true)
                OutlinedTextField(evidence, { evidence = it.filterNot(Char::isISOControl).take(240) },
                    label = { Text("Fonte ou motivo da relação") }, singleLine = true)
            }
        }
    }, confirmButton = { TextButton(enabled = !busy && target != null && phrase.isNotBlank() && evidence.isNotBlank(),
        onClick = { target?.let { save(BrainEdit.Relate(from.id, it, phrase, evidence)) } }) { Text("Vincular") } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancelar") } })
}

@Composable
private fun BrainImportDialog(
    incoming: BrainImport, graph: BrainGraph, busy: Boolean, message: String?, close: () -> Unit, import: (String?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var project by rememberSaveable(incoming.content.contentHash) { mutableStateOf<String?>(null) }
    var filter by rememberSaveable(incoming.content.contentHash) { mutableStateOf("") }
    val existing = graph.documents.firstOrNull { it.contentHash == incoming.content.contentHash }
    val projects = graph.nodes.filter { it.kind == BrainKind.PROJECT && normalizedLabel(it.title).contains(normalizedLabel(filter)) }
    val text = remember(incoming.content.contentHash) { runCatching { incoming.bytes.toString(Charsets.UTF_8) }.getOrDefault("") }
    val structure = remember(incoming.content.contentHash) {
        runCatching { markdownStructure(knowledgeSource(text)) }.getOrDefault(emptyList())
    }
    val preview = remember(incoming.content.contentHash) { text.lineSequence().filter(String::isNotBlank).take(6).joinToString("\n") }
    AlertDialog(onDismissRequest = { if (!busy) close() },
        title = { Text("Importar Markdown", style = MaterialTheme.typography.titleLarge.copy(fontFamily = BrainSerif)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("1 · Documento", style = MaterialTheme.typography.labelMedium, color = ActivityLavender)
                Surface(shape = RoundedCornerShape(18.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(incoming.sourceName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${incoming.bytes.size / 1024} KB" + if (structure.isEmpty()) "" else
                            " · " + structure.groupingBy(NativeMarkdownBlock::kind).eachCount().entries.joinToString(" · ") { "${it.key}: ${it.value}" },
                            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        if (preview.isNotBlank()) Surface(shape = RoundedCornerShape(12.dp), color = scheme.surface) {
                            Text(preview, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                maxLines = 6, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Text(if (existing == null) "Conteúdo novo para a memória." else "Este conteúdo já está na memória. Você pode associar o original a outro projeto.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                Text("2 · Destino", style = MaterialTheme.typography.labelMedium, color = ActivityLavender)
                OutlinedTextField(filter, { filter = it.take(100) }, label = { Text("Buscar projeto") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                BrainDestinationRow("Biblioteca geral", "Guarda sem vincular a um projeto", null, project == null) { project = null }
                projects.take(20).forEach { candidate ->
                    BrainDestinationRow(candidate.title, candidate.kind.title, brainIdentityColor(candidate.id), project == candidate.id) {
                        project = candidate.id
                    }
                }
                message?.let { Text(it, color = scheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { import(project) }) { Text("Guardar") } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancelar") } })
}

internal fun brainKindColor(kind: BrainKind): Color = when (kind) {
    BrainKind.PROJECT -> Color(0xFFC7A2F0)
    BrainKind.PERSON -> Color(0xFFB4BFFA)
    BrainKind.KNOWLEDGE -> Color(0xFF9EDCC4)
    BrainKind.TECHNOLOGY -> Color(0xFF8CC8F2)
    BrainKind.CONCEPT -> Color(0xFFE6B2E0)
    BrainKind.DECISION -> Color(0xFFF2C872)
    BrainKind.DOCUMENT -> Color(0xFFD8CFE6)
    BrainKind.GOAL -> Color(0xFFF59AAA)
    BrainKind.EMPLOYEE -> Color(0xFFB0E39A)
    BrainKind.TASK -> Color(0xFFFFB48F)
    BrainKind.RESULT -> Color(0xFF86E3E0)
}

@Composable
private fun BrainMap(
    graph: BrainGraph, center: BrainNode, filter: BrainKind?, choose: () -> Unit,
    navigate: (String) -> Unit, details: (String) -> Unit, library: () -> Unit
) {
    var window by rememberSaveable(center.id, filter) { mutableIntStateOf(0) }
    val pageSize = 12
    val neighborhood = remember(graph, center.id, filter, window) { brainNeighborhood(graph, center.id, filter, pageSize, window * pageSize) }
    val scheme = MaterialTheme.colorScheme
    var zoom by remember(center.id, filter, window) { mutableFloatStateOf(1f) }
    var pan by remember(center.id, filter, window) { mutableStateOf(Offset.Zero) }
    // Entrada única por foco: os vizinhos saem do centro. Um valor animado, sem um Animatable por nó.
    val enter = remember(center.id, filter, window) { Animatable(0f) }
    LaunchedEffect(center.id, filter, window) { enter.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
    val kinds = remember(neighborhood) { neighborhood.nodes.drop(1).groupingBy { it.kind }.eachCount() }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = library) { Text("Escolher nó") }
            TextButton(onClick = choose) { Text(filter?.title ?: "Categorias") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Text("Recentralizar") }
        }
        if (kinds.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                kinds.entries.sortedBy { it.key.ordinal }.forEach { (kind, count) ->
                    Surface(shape = RoundedCornerShape(50), color = scheme.surfaceContainerHigh) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(brainKindColor(kind)))
                            Spacer(Modifier.width(6.dp))
                            Text("${kind.title} $count", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(Brush.radialGradient(listOf(scheme.primary.copy(alpha = .16f), scheme.surfaceContainerLow), radius = 900f))
                .pointerInput(center.id, filter, window) {
                    detectTransformGestures { _, movement, change, _ ->
                        zoom = (zoom * change).coerceIn(.6f, 2.6f)
                        pan += movement
                    }
                }
                .pointerInput(center.id, filter, window) {
                    detectTapGestures(onDoubleTap = { zoom = 1f; pan = Offset.Zero })
                }
        ) {
            val density = LocalDensity.current
            val middle = with(density) { Offset(maxWidth.toPx() / 2f, maxHeight.toPx() / 2f) }
            val ring = with(density) { (minOf(maxWidth, maxHeight) * .36f).toPx() }
            val rx = minOf(middle.x * .74f, ring * 1.3f)
            val ry = minOf(middle.y * .76f, ring)
            // Vizinhos agrupados por categoria: cada tipo ocupa um arco contínuo do anel.
            val orbit = neighborhood.nodes.drop(1).sortedWith(compareBy<BrainNode>({ it.kind.ordinal }, { it.title }))
            val end = HashMap<String, Offset>()
            end[center.id] = middle
            orbit.forEachIndexed { index, node ->
                val angle = -Math.PI / 2 + index * 2 * Math.PI / orbit.size.coerceAtLeast(1)
                end[node.id] = middle + Offset(cos(angle).toFloat() * rx, sin(angle).toFloat() * ry)
            }
            val k = enter.value * zoom
            val positions = end.mapValues { (_, target) -> middle + (target - middle) * k + pan }
            val halfLabel = with(density) { 48.dp.toPx() }

            Canvas(Modifier.matchParentSize()) {
                neighborhood.edges.forEach { edge ->
                    val from = positions[edge.from] ?: return@forEach
                    val to = positions[edge.to] ?: return@forEach
                    val touchesCenter = edge.from == center.id || edge.to == center.id
                    val mid = (from + to) / 2f
                    val normal = Offset(-(to.y - from.y), to.x - from.x)
                    val bend = mid + normal * .08f
                    val path = Path().apply {
                        moveTo(from.x, from.y)
                        quadraticBezierTo(bend.x, bend.y, to.x, to.y)
                    }
                    drawPath(
                        path,
                        color = if (touchesCenter) scheme.primary.copy(alpha = .6f) else scheme.outline.copy(alpha = .3f),
                        style = Stroke(width = if (touchesCenter) 2.dp.toPx() else 1.dp.toPx())
                    )
                }
                neighborhood.nodes.forEach { node ->
                    val point = positions[node.id] ?: return@forEach
                    val isCenter = node.id == center.id
                    val radius = if (isCenter) 26.dp.toPx() else 16.dp.toPx()
                    val color = brainKindColor(node.kind)
                    if (isCenter) drawCircle(color.copy(alpha = .2f), radius = radius * 1.8f, center = point)
                    drawCircle(color, radius = radius, center = point)
                    if (isCenter) drawCircle(scheme.onSurface, radius = radius, center = point, style = Stroke(width = 2.dp.toPx()))
                }
            }
            neighborhood.nodes.forEach { item ->
                val point = positions[item.id] ?: return@forEach
                val isCenter = item.id == center.id
                val hit = if (isCenter) 52.dp else 40.dp
                val hitPx = with(density) { hit.toPx() }
                Box(
                    Modifier.offset { IntOffset((point.x - hitPx / 2f).roundToInt(), (point.y - hitPx / 2f).roundToInt()) }
                        .size(hit).clip(CircleShape)
                        .clickable { if (isCenter) details(item.id) else navigate(item.id) }
                ) {}
                val labelTop = with(density) { ((if (isCenter) 26 else 16) + 6).dp.toPx() }
                Box(
                    Modifier.offset { IntOffset((point.x - halfLabel).roundToInt(), (point.y + labelTop).roundToInt()) }
                        .width(96.dp)
                ) {
                    Text(
                        item.title, modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCenter) scheme.onSurface else scheme.onSurfaceVariant
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { details(center.id) }) { Text("Abrir conteúdo") }
            if (window > 0) TextButton(onClick = { window-- }) { Text("Anterior") }
            if (neighborhood.hidden > 0) TextButton(onClick = { window++ }) { Text("Mais conexões") }
        }
        Text(
            if (neighborhood.nodes.size > 1) "Arraste para mover e pince para ampliar. Toque num nó para explorar e duas vezes no fundo para recentralizar."
            else "Nenhum vizinho neste filtro.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp)
        )
    }
}

@Composable
internal fun MemoryEngineDialog(engines: List<MemoryEngine>, initially: MemoryEngine = MemoryEngine.NATIVE,
    onDismiss: () -> Unit, webWorkers: List<MemoryWebWorker> = emptyList(),
    onWeb: (MemoryWebWorker) -> Unit = {}, start: (MemoryEngine, Boolean, Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var selected by remember(initially) { mutableStateOf(initially) }
    var consent by remember { mutableStateOf(false) }
    var restart by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Quem analisa o original?", style = MaterialTheme.typography.titleLarge.copy(fontFamily = BrainSerif))
                Text("Escolha a inteligência responsável. Nada sai do aparelho sem sua autorização.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                engines.forEach { option ->
                    BrainEngineCard(option, selected = selected == option) { selected = option; consent = false }
                }
                if (webWorkers.isNotEmpty()) {
                    Text("Abas assistidas", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    webWorkers.forEach { worker ->
                        TextButton(onClick = { onWeb(worker) }) { Text("${worker.title} · aba assistida") }
                    }
                }
                if (selected == MemoryEngine.AUTO) Text("Usa a LFM3 instalada ou o importador offline.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (selected.api != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(consent, onCheckedChange = { consent = it })
                    Text("Autorizo enviar trechos deste original e títulos relacionados para ${selected.title}.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(restart, onCheckedChange = { restart = it })
                    Text("Analisar novamente desde a primeira parte", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(enabled = selected in engines && (selected.api == null || consent),
            onClick = { start(selected, consent, restart) }) { Text("Iniciar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Agora não") } })
}

@Composable
private fun BrainProjectCard(project: BrainNode, links: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = brainIdentityColor(project.id)
    Surface(onClick = onClick, shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainer,
        modifier = Modifier.width(176.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth().height(58.dp)
                    .background(Brush.linearGradient(listOf(color.copy(alpha = .8f), color.copy(alpha = .18f)))),
                contentAlignment = Alignment.BottomStart
            ) {
                Text(project.title.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall.copy(fontFamily = BrainSerif),
                    color = scheme.background, modifier = Modifier.padding(12.dp))
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(project.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("$links ${if (links == 1) "relação" else "relações"}", style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BrainDestinationRow(title: String, detail: String, color: Color?, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val border by animateColorAsState(if (selected) ActivityLavender else scheme.outlineVariant, label = "brain-destination")
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = if (selected) scheme.surfaceContainerHigh else scheme.surface,
        border = BorderStroke(1.dp, border), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(color ?: scheme.outline))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
            }
            RadioButton(selected = selected, onClick = onClick)
        }
    }
}
