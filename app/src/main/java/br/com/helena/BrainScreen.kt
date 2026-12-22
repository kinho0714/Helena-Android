package br.com.helena

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.outlined.Delete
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

private enum class BrainPage(val label: String) { LIBRARY("Biblioteca"), MAP("Grafo"), REVIEW("Revisão"), HOME("Organização"), HISTORY("Histórico"), TRASH("Lixeira"), MANAGE("Gerenciar projetos") }
private data class BrainPreview(val directory: File, val bundle: BrainBundle)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrainScreen(store: BrainStore, projects: List<ProjectDocument>, runner: BrainAnalysisRunner,
    openReview: Boolean, consumeReview: () -> Unit, webWorkers: List<MemoryWebWorker>,
    openWebAnalysis: (BrainWebRequest) -> Unit, openNode: String? = null, consumeNode: () -> Unit = {},
    onProjectsChanged: () -> Unit = {}, openProject: (ProjectDocument) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var graph by remember { mutableStateOf(BrainGraph()) }
    var page by rememberSaveable { mutableStateOf(BrainPage.LIBRARY) }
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
    var actionNode by remember { mutableStateOf<String?>(null) }
    var removalIds by remember { mutableStateOf<Set<String>?>(null) }
    var purgeIds by remember { mutableStateOf<Set<String>?>(null) }
    var marked by remember { mutableStateOf(emptySet<String>()) }
    var lastTrashed by remember { mutableStateOf(emptySet<String>()) }
    var selectionMode by remember { mutableStateOf(false) }
    var spaceProtected by remember { mutableStateOf(emptySet<String>()) }
    var readOrigin by rememberSaveable { mutableStateOf<String?>(null) }
    var unlink by rememberSaveable { mutableStateOf<String?>(null) }
    var transfer by rememberSaveable { mutableStateOf(false) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    // 0.8.6 R2 · Estado da memória como filtro explícito da Biblioteca (só leitura do estado já gravado).
    var memoryView by rememberSaveable { mutableStateOf(Visual086MemoryView.ALL) }
    // 0.8.1 · Grafo global: filtros, sugestões e tela cheia ficam guardados ao alternar Tudo/Foco.
    var atlasKinds by rememberSaveable { mutableStateOf(listOf<String>()) }
    var atlasSuggestions by rememberSaveable { mutableStateOf(true) }
    var atlasFull by rememberSaveable { mutableStateOf(false) }
    var atlasFilterOpen by rememberSaveable { mutableStateOf(false) }
    val atlasMemory = remember { AtlasMemory() }
    // 0.8.6 PRE R4 · Limpeza: lista de projetos lida de novo do ProjectStore (nunca a lista antiga do parâmetro após aplicar).
    val projectStore = remember(context) { ProjectStore(context.applicationContext) }
    var liveProjects by remember { mutableStateOf<List<ProjectDocument>?>(null) }
    val knownProjects = liveProjects ?: projects
    var cleanupMode by rememberSaveable { mutableStateOf(R4CleanupMode.PROJECTS) }
    var dismissedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var savedAnalyses by remember { mutableStateOf<List<R4SavedAnalysis>>(emptyList()) }
    var analysisEngine by remember { mutableStateOf(MemoryEngine.NATIVE) }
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
        val state = withContext(Dispatchers.IO) { Triple(store.load(), store.review(), store.protectedSpaceNodes()) }
        graph = state.first
        proposals = state.second
        spaceProtected = state.third
        liveProjects = withContext(Dispatchers.IO) { runCatching { projectStore.list() }.getOrNull() } ?: liveProjects
        ready = true
    }

    // Depois de uma limpeza aplicada: tudo recarregado do armazenamento e seleções antigas descartadas.
    suspend fun reloadAfterCleanup() {
        onProjectsChanged()
        val state = withContext(Dispatchers.IO) { Triple(store.load(), store.review(), store.protectedSpaceNodes()) }
        graph = state.first
        proposals = state.second
        spaceProtected = state.third
        liveProjects = withContext(Dispatchers.IO) { projectStore.list() }
        selected = null; focus = null; actionNode = null
        marked = emptySet(); lastTrashed = emptySet(); selectionMode = false
        removalIds = null; purgeIds = null
        message = null; failed = false
        ready = true
    }

    fun goTo(next: BrainPage) {
        page = next
        if (!busy) { message = null; failed = false }
    }

    fun reorganize() = work {
        val report = withContext(Dispatchers.IO) { store.reorganize() }
        val state = withContext(Dispatchers.IO) { store.load() to store.review() }
        graph = state.first
        proposals = state.second
        message = report.summary()
        if (report.proposals.isNotEmpty()) page = BrainPage.REVIEW
    }

    fun commit(edit: BrainEdit, after: () -> Unit = {}) = work {
        val state = withContext(Dispatchers.IO) { store.edit(edit) to store.review() }
        graph = state.first
        proposals = state.second
        after()
    }

    fun restoreItems(ids: Set<String>) = work {
        val result = withContext(Dispatchers.IO) { store.restoreTrash(ids) }
        graph = result.graph
        lastTrashed = lastTrashed - ids
        message = buildString {
            append("${result.restored} item(ns) restaurado(s).")
            if (result.skippedLinks > 0) append(" ${result.skippedLinks} vínculo(s) não restaurado(s): destino ausente ou conflito.")
            if (result.deferredLinks > 0) append(" ${result.deferredLinks} vínculo(s) aguardam outro item da lixeira.")
            if (result.missingSources > 0) append(" ${result.missingSources} origem(ns) não estão mais na memória.")
        }
        val refreshed = withContext(Dispatchers.IO) { runCatching { store.review() } }
        proposals = refreshed.getOrDefault(emptyList())
        if (refreshed.isFailure) message = message.orEmpty() + " A revisão não pôde ser recarregada."
    }

    fun originAction(target: BrainNode): (() -> Unit)? {
        val docId = when {
            target.kind == BrainKind.DOCUMENT -> target.id
            target.origin == BrainOrigin.SECTION -> target.source
            target.source.startsWith("Markdown ") -> target.source.removePrefix("Markdown ")
            else -> null
        }
        val doc = graph.documents.find { it.nodeId == docId }
        val projectSource = if (target.origin == BrainOrigin.PROJECT_STORE) target.source else doc?.legacyId ?: graph.edges
            .firstOrNull { it.to == docId && it.generated && it.evidence == "Documento original no ProjectStore" }
            ?.let { edge -> graph.nodes.find { it.id == edge.from }?.source }
        val project = knownProjects.find { it.id == projectSource }
        return when {
            project != null -> { { openProject(project) } }
            doc != null -> { { selected = doc.nodeId; readOrigin = doc.nodeId } }
            else -> null
        }
    }

    LaunchedEffect(store, projects, runner.running) {
        if (!runner.running || !ready) reload()
    }
    // Análises salvas com partes pendentes (por exemplo, depois de reabrir o app): só leitura.
    LaunchedEffect(page, graph, runner.running) {
        if (page != BrainPage.REVIEW || runner.running) return@LaunchedEffect
        savedAnalyses = withContext(Dispatchers.IO) {
            graph.documents.flatMap { doc -> MemoryEngine.entries.filter { it != MemoryEngine.AUTO }.mapNotNull { engine ->
                runCatching { store.pendingParts(doc, engine).size }.getOrDefault(0).takeIf { it > 0 }
                    ?.let { R4SavedAnalysis(doc.nodeId, doc.name, engine, it) }
            } }
        }
    }
    // Fonte tocada no chat: abre o conhecimento correspondente.
    LaunchedEffect(openNode) {
        if (openNode != null) {
            selected = openNode
            consumeNode()
        }
    }
    LaunchedEffect(openReview) {
        if (openReview) {
            selected = null
            page = BrainPage.REVIEW
            consumeReview()
        }
    }
    BackHandler(enabled = selected != null || atlasFull || page != BrainPage.LIBRARY || selectionMode) {
        when {
            selected != null -> selected = null
            atlasFull -> atlasFull = false
            selectionMode -> { selectionMode = false; marked = emptySet() }
            else -> page = BrainPage.LIBRARY
        }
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
        MemoryEngineDialog(runner.available(), analysisEngine, onDismiss = { analysisDocument = null; analysisEngine = MemoryEngine.NATIVE },
            webWorkers = webWorkers, onWeb = { worker -> analysisDocument = null; openWebAnalysis(BrainWebRequest(doc, worker)) }) { choice, consent, restart ->
            analysisDocument = null
            analysisEngine = MemoryEngine.NATIVE
            dismissedNotice = null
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
        if (!(atlasFull && page == BrainPage.MAP && selected == null)) Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null || page == BrainPage.TRASH) {
                IconButton(onClick = { if (selected != null) selected = null else goTo(BrainPage.LIBRARY) }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar à memória")
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 3.dp)) {
                Text(if (page == BrainPage.TRASH && node == null) "Lixeira" else if (page == BrainPage.MANAGE && node == null) cleanupMode.title
                    else if (node == null) "Segundo Cérebro" else node.kind.title, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis) // 130%: quebra em vez de cortar
            }
            if (page != BrainPage.MANAGE) IconButton(enabled = ready && !busy, onClick = { selected = null; goTo(BrainPage.TRASH); atlasFull = false }) {
                Icon(Icons.Outlined.Delete, "Abrir lixeira, ${graph.trash.size} itens")
            }
            if (page != BrainPage.MANAGE) IconButton(enabled = ready && !busy, onClick = { transfer = true }) {
                Icon(Icons.Outlined.Download, "Exportar ou restaurar a memória")
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (runner.running) {
            BrainAnalysisCard(runner.engine.title, runner.state, onCancel = runner::cancel)
        }
        // 0.8.6 PRE R4 · O aviso da última análise só aparece na Revisão, junto do estado. Fora dela, um atalho quando parou.
        val reviewStatus = r4ReviewStatus(proposals.size, runner.state, runner.running, savedAnalyses)
        if (page != BrainPage.REVIEW && page != BrainPage.MANAGE && selected == null && !runner.running &&
            reviewStatus.phase in setOf(R4ReviewPhase.FAILED, R4ReviewPhase.PAUSED) && runner.notice != dismissedNotice)
            TextButton(onClick = { goTo(BrainPage.REVIEW) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(reviewStatus.title + " · ver na Revisão", maxLines = 2)
            }
        message?.let { Text(it, modifier = Modifier.padding(vertical = 8.dp),
            color = if (failed) scheme.error else scheme.primary, style = MaterialTheme.typography.bodySmall) }
        if ((lastTrashed intersect graph.trash.map { it.id }.toSet()).isNotEmpty()) {
            TextButton(enabled = !busy, onClick = { restoreItems(lastTrashed intersect graph.trash.map { it.id }.toSet()) }) { Text("Desfazer envio à lixeira") }
        }
        if (!ready) {
            // 0.8.1 · A memória carrega sozinha ao abrir; só há botão quando a leitura falhou.
            if (!failed) BrainSkeleton()
            else BrainEmptyState("Não foi possível ler a memória",
                "Os dados continuam no aparelho. Tente de novo; se persistir, use Exportar ou restaurar.",
                action = { TextButton(onClick = ::reload) { Text("Tentar de novo") } })
        } else if (selected != null && node == null) {
            val deleted = graph.trash.any { it.nodes.any { saved -> saved.id == selected } }
            BrainEmptyState(if (deleted) "Conhecimento na lixeira" else "Conhecimento indisponível",
                if (deleted) "A fonte está fora da memória ativa. Abra a lixeira para restaurar."
                else "A referência pode ter sido removida ou ainda não estar neste aparelho.",
                action = { TextButton(onClick = { selected = null; page = if (deleted) BrainPage.TRASH else BrainPage.LIBRARY }) {
                    Text(if (deleted) "Abrir lixeira" else "Voltar à biblioteca")
                } })
        } else if (node != null) {
            BrainDetails(
                graph, node, original, store,
                onSelect = { selected = it },
                onMap = { focus = node.id; selected = null; page = BrainPage.MAP },
                onEdit = { editor = node.id }, onRelate = { relating = true }, onUnlink = { unlink = it },
                onMenu = { actionNode = node.id }, openOriginal = readOrigin == node.id, consumeOriginal = { readOrigin = null }, onAnalyze = original?.let { doc -> { analysisDocument = doc } },
                onSaveOriginal = { doc ->
                    savedOriginalRequest.value = doc.digest
                    saveOriginal.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("text/markdown").putExtra(Intent.EXTRA_TITLE, doc.name))
                },
                openProject = knownProjects.find { it.id == node.source && node.origin == BrainOrigin.PROJECT_STORE }?.let {
                    { openProject(it) }
                }
            )
        } else {
            if (page != BrainPage.TRASH && page != BrainPage.MANAGE && !(atlasFull && page == BrainPage.MAP)) LaCremeSegments(BrainPage.entries.filter { it != BrainPage.TRASH && it != BrainPage.MANAGE }.map {
                if (it == BrainPage.REVIEW && proposals.isNotEmpty()) "${it.label} · ${proposals.size}" else it.label
            }, BrainPage.entries.indexOf(page)) { goTo(BrainPage.entries[it]) }
            when (page) {
                BrainPage.TRASH -> BrainTrashPage(graph, busy, restore = ::restoreItems, purge = { purgeIds = it },
                    modifier = Modifier.weight(1f))
                BrainPage.MANAGE -> R4ProjectManager(store, cleanupMode, graph,
                    blockedReason = when {
                        runner.running -> "Há uma análise da memória em andamento. Interrompa ou aguarde antes de limpar."
                        busy -> "Aguarde a operação atual terminar."
                        else -> null
                    },
                    loadProjects = { projectStore.list() }, onApplied = { reloadAfterCleanup() },
                    close = { goTo(BrainPage.HOME) }, modifier = Modifier.weight(1f).padding(bottom = 8.dp))
                BrainPage.HOME -> BrainOverview(graph, busy,
                    manageProjects = { cleanupMode = R4CleanupMode.PROJECTS; goTo(BrainPage.MANAGE) },
                    resetMemory = { cleanupMode = R4CleanupMode.MEMORY; goTo(BrainPage.MANAGE) },
                    projectCount = liveProjects?.size,
                    create = { editor = "new" }, import = { chooseMarkdown.launch(arrayOf("*/*")) },
                    projects = { filter = BrainKind.PROJECT; page = BrainPage.LIBRARY },
                    documents = { filter = BrainKind.DOCUMENT; page = BrainPage.LIBRARY },
                    history = { page = BrainPage.HISTORY }, recent = { selected = it }, reorganize = ::reorganize, openMap = { page = BrainPage.MAP })
                BrainPage.REVIEW -> BrainReviewPage(proposals, graph.revisions, graph, busy,
                    batch = { ids, yes -> work {
                        val result=withContext(Dispatchers.IO){ store.batch(ids,yes) to store.review() }
                        graph=result.first
                        proposals=result.second
                    } },
                    revise = { p -> work { proposals=withContext(Dispatchers.IO){store.revise(p);store.review()} } },
                    approve = { approval = it },
                    discard = { id -> work { proposals = withContext(Dispatchers.IO) { store.discard(id); store.review() } } },
                    revert = { undo = it }, openNode = { selected = it }, analysis = runner.state,
                    statusCard = { r4Status ->
                        val target = r4AnalysisTarget(runner.state, graph)?.takeIf { runner.state != null }
                            ?: savedAnalyses.firstOrNull { it.pendingParts > 0 }?.let { s -> graph.documents.find { it.nodeId == s.documentId }?.let { it to s.engine } }
                        R4ReviewStatusCard(r4Status, runner.state.takeIf { runner.running || r4Status.phase != R4ReviewPhase.SAVED_INCOMPLETE },
                            notice = runner.notice.takeIf { r4ShowRunnerNotice(true, runner.running, it, dismissedNotice) },
                            resume = target?.takeIf { !runner.running && !busy }?.let { (doc, engine) -> {
                                analysisEngine = engine.takeIf { it in runner.available() } ?: MemoryEngine.NATIVE
                                analysisDocument = doc
                            } },
                            resumeBlocked = if (runner.running) null else "O original não está mais na memória ativa; não há o que retomar.",
                            dismissNotice = runner.notice?.let { n -> { dismissedNotice = n } })
                    }, status = reviewStatus)
                BrainPage.HISTORY -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (graph.history.isNotEmpty()) item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    // 0.8.1 · Biblioteca começa por busca, adicionar e recentes; categoria num único seletor.
                    LaCremeSearchField(query, { query = it.take(100) }, "Buscar em títulos e conteúdo")
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (graph.nodes.isNotEmpty()) FilterChip(selected = filter != null, onClick = { filterOpen = true },
                            // 0.8.4.1 · Em 360 dp o rótulo longo empurrava “Novo” para duas linhas.
                            label = { Text(filter?.title ?: "Filtrar", maxLines = 1, softWrap = false) },
                            leadingIcon = filter?.let { k -> { Box(Modifier.size(8.dp).clip(CircleShape).background(brainKindColor(k))) } })
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { chooseMarkdown.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Importar", maxLines = 1, softWrap = false) }
                        FilledTonalButton(onClick = { editor = "new" }, enabled = !busy) { Text("Novo", maxLines = 1, softWrap = false) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { selectionMode = !selectionMode; marked = emptySet() }) {
                            Text(if (selectionMode) "Cancelar seleção" else "Selecionar")
                        }
                        if (selectionMode) {
                            Text(if (marked.size == 1) "1 selecionado" else "${marked.size} selecionados", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            TextButton(enabled = marked.isNotEmpty() && !busy, onClick = { removalIds = marked }) { Text("Lixeira") }
                        }
                    }
                    if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                    // Estado da memória: chips com contagem real; "Todos" mantém o comportamento anterior.
                    if (graph.nodes.isNotEmpty() && (graph.inactiveNodes.isNotEmpty() || graph.hiddenNodes.isNotEmpty() || memoryView != Visual086MemoryView.ALL))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Visual086MemoryView.entries.forEach { v ->
                                val n = visual086MemoryCount(graph, v)
                                if (v == Visual086MemoryView.ALL || n > 0 || v == memoryView)
                                    FilterChip(memoryView == v, { memoryView = v }, label = { Text("${v.title} · $n", maxLines = 1) })
                            }
                        }
                    val browsing = query.isBlank() && filter == null && memoryView == Visual086MemoryView.ALL
                    val shown = (if (query.isBlank() && filter == null) graph.nodes.sortedByDescending(BrainNode::updated)
                        else matches.filter { match -> graph.nodes.any { it.id == match.id } })
                        .filter { visual086MemoryMatches(graph, it.id, memoryView) }
                    if (selectionMode && shown.isNotEmpty()) TextButton(enabled = !searching, onClick = {
                        val ids = shown.map { it.id }.toSet()
                        marked = if (marked.containsAll(ids)) marked - ids else marked + ids
                    }) { Text(if (marked.containsAll(shown.map { it.id })) "Desmarcar resultados" else "Selecionar resultados (${shown.size})") }
                    if (!searching && shown.isNotEmpty()) Text(if (browsing) "Recentes" else "${shown.size} ${if (shown.size == 1) "resultado" else "resultados"}",
                        style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (graph.nodes.isEmpty()) item {
                            BrainEmptyState("Sua memória começa aqui",
                                "Crie um conhecimento ou importe um Markdown. Tudo fica neste aparelho.")
                        } else if (shown.isEmpty() && !searching) item {
                            BrainEmptyState("Nenhum resultado", when {
                                query.isNotBlank() -> "Nada com “${query.trim()}”" + (if (memoryView != Visual086MemoryView.ALL) " em “${memoryView.title}”." else ".") + " Tente outro termo."
                                memoryView != Visual086MemoryView.ALL -> "Nenhum item em “${memoryView.title}”" + (filter?.let { " na categoria ${it.title}." } ?: ".")
                                else -> "Nenhum item nesta categoria."
                            })
                        }
                        // 0.8.4.1 · Em “Recentes”, árvore compacta projeto → documento → seção (cada item uma vez).
                        val rows = if (browsing) libraryTree(shown, graph.edges) else shown.map { LibraryRow(it, 0, null) }
                        items(rows.take(limit), key = { it.node.id }) { row ->
                            val item = row.node
                            BrainListNode(item, item.id in graph.hiddenNodes, selectionMode, item.id in marked, depth = row.depth,
                                inactive = item.id in graph.inactiveNodes,
                                parentTitle = row.parentTitle,
                                onMenu = { actionNode = item.id }, onClick = {
                                    if (selectionMode) marked = if (item.id in marked) marked - item.id else marked + item.id
                                    else selected = item.id
                                })
                        }
                        if (shown.size > limit) item { TextButton(onClick = { limit += 25 }) { Text("Mostrar mais") } }
                    }
                }
                BrainPage.MAP -> BrainAtlas(graph.graphView(), proposals.filterNot { p -> p.relation?.let { r ->
                    graph.edges.any { e -> e.id in graph.hiddenEdges &&
                        ((e.from == r.from && e.to == r.to) || (e.from == r.to && e.to == r.from)) }
                } == true }, focus?.takeIf { f -> graph.nodes.any { it.id == f } && f !in graph.hiddenNodes },
                    atlasKinds.mapNotNull { k -> BrainKind.entries.firstOrNull { it.name == k } }.toSet(), atlasSuggestions, atlasFull, atlasMemory,
                    setFocus = { focus = it }, openFilters = { atlasFilterOpen = true }, toggleSuggestions = { atlasSuggestions = !atlasSuggestions },
                    toggleFullscreen = { atlasFull = !atlasFull }, open = { selected = it }, review = { page = BrainPage.REVIEW },
                    create = { editor = "new" }, modifier = Modifier.weight(1f).padding(bottom = 8.dp), manage = { actionNode = it })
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
    if (atlasFilterOpen) AlertDialog(onDismissRequest = { atlasFilterOpen = false }, title = { Text("Filtros do grafo") },
        text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            Text("Categorias visíveis. Nenhuma marcada mostra todas.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            BrainKind.entries.forEach { kind ->
                val on = kind.name in atlasKinds
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { atlasKinds = if (on) atlasKinds - kind.name else atlasKinds + kind.name },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null); Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(10.dp).clip(CircleShape).background(brainKindColor(kind))); Spacer(Modifier.width(8.dp))
                    Text(kind.title)
                }
            }
            if (graph.hiddenNodes.isNotEmpty() || graph.hiddenEdges.isNotEmpty()) {
                Text("${graph.nodes.count { it.id in graph.hiddenNodes }} item(ns) e ${graph.edges.count { it.id in graph.hiddenEdges }} relação(ões) ocultos do grafo. Para mostrar novamente, use o menu na biblioteca ou nos detalhes.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { atlasFilterOpen = false; atlasFull = false; page = BrainPage.LIBRARY }) { Text("Abrir biblioteca") }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { atlasSuggestions = !atlasSuggestions }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mostrar sugestões")
                    Text("Linhas pontilhadas: propostas ainda não aprovadas. Não fazem parte dos fatos.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                Switch(atlasSuggestions, null)
            }
        } },
        confirmButton = { TextButton(onClick = { atlasFilterOpen = false }) { Text("Pronto") } },
        dismissButton = { if (atlasKinds.isNotEmpty()) TextButton(onClick = { atlasKinds = emptyList() }) { Text("Limpar") } })
    editor?.let { id ->
        val old = graph.nodes.firstOrNull { it.id == id }
        BrainEditor(old, busy, close = { editor = null }) { edit ->
            if(old==null && edit.kind==BrainKind.DOCUMENT) work {
                val bytes=("# "+edit.title+"\n\n"+edit.body).toByteArray()
                pending=BrainImport("Documento.md",bytes,inspectBrainMarkdown(bytes))
                editor=null
            } else commit(edit) { editor = null }
         }
    }
    if (relating && node != null) BrainRelationDialog(node, graph.nodes, busy, close = { relating = false }) {
        commit(it) { relating = false }
    }
    actionNode?.let { id -> graph.nodes.find { it.id == id }?.let { target ->
        BrainNodeActions(graph, target, spaceProtected, busy, close = { actionNode = null },
            hide = { work { graph = withContext(Dispatchers.IO) { store.hideNode(id, id !in graph.hiddenNodes) } } },
            trash = { removalIds = setOf(id) }, origin = originAction(target),
            activate = { work { graph = withContext(Dispatchers.IO) { store.setActive(id, id in graph.inactiveNodes) } } },
            select = { selected = null; atlasFull = false; page = BrainPage.LIBRARY; selectionMode = true; marked = marked + id })
    } }
    removalIds?.let { ids ->
        BrainTrashConfirmation(graph, ids, spaceProtected, busy, close = { removalIds = null },
            manageProjects = { removalIds = null; selectionMode = false; marked = emptySet(); cleanupMode = R4CleanupMode.PROJECTS; goTo(BrainPage.MANAGE) },
            deactivate = { blocked ->
            work {
                removalIds = null
                graph = withContext(Dispatchers.IO) { blocked.fold(store.load()) { _, id -> store.setActive(id, false) } }
                marked = marked - blocked
                message = plural(blocked.size, "item saiu", "itens saíram") + " da memória ativa. Reverta pelo menu do item. " +
                    "Projetos continuam na lista; para removê-los use Organização › Gerenciar projetos."
            }
        }) { eligible ->
            work {
                removalIds = null
                graph = withContext(Dispatchers.IO) { store.trash(eligible) }
                val refreshed = withContext(Dispatchers.IO) { runCatching { store.review() } }
                proposals = refreshed.getOrDefault(emptyList())
                lastTrashed = eligible; marked = marked - eligible
                if (selected != null && graph.nodes.none { it.id == selected }) selected = null
                removalIds = null
                message = plural(eligible.size, "item enviado", "itens enviados") + " à lixeira." + if (refreshed.isFailure) " A revisão não pôde ser recarregada." else ""
            }
        }
    }
    purgeIds?.let { ids ->
        AlertDialog(onDismissRequest = { if (!busy) purgeIds = null }, title = { Text("Excluir definitivamente?") },
            text = { Text(plural(ids.size, "item perderá", "itens perderão") + " o conteúdo recuperável da lixeira. Não será possível desfazer. Referências, cópias externas, conversas e backups antigos podem continuar existindo.") },
            confirmButton = { TextButton(enabled = !busy, onClick = { work {
                val result = withContext(Dispatchers.IO) { store.purgeTrash(ids) }
                graph = result.first
                val refreshed = withContext(Dispatchers.IO) { runCatching { store.review() } }
                proposals = refreshed.getOrDefault(emptyList())
                lastTrashed = lastTrashed - ids; purgeIds = null
                message = if (result.second && refreshed.isSuccess) "Itens excluídos definitivamente da lixeira." else "Itens descartados; alguns arquivos auxiliares ou a revisão não puderam ser limpos."
            } }) { Text("Excluir definitivamente", color = scheme.error) } },
            dismissButton = { TextButton(onClick = { purgeIds = null }) { Text("Cancelar") } })
    }
    unlink?.let { id ->
        graph.edges.find { it.id == id }?.let { edge ->
            val hidden = edge.id in graph.hiddenEdges
            AlertDialog(onDismissRequest = { unlink = null }, title = { Text("Relação: ${edge.label}") },
                text = { Column {
                    Text("Ocultar altera somente o grafo. Os dois conhecimentos continuam na memória.")
                    if (edge.generated) Text("Relação gerada pela origem. Não pode ser removida aqui.")
                    TextButton(enabled = !busy, onClick = { work {
                        graph = withContext(Dispatchers.IO) { store.hideEdge(id, !hidden) }; unlink = null
                    } }) { Text(if (hidden) "Mostrar no grafo" else "Ocultar do grafo") }
                    if (!edge.generated) TextButton(enabled = !busy, onClick = { commit(BrainEdit.Unlink(id)) { unlink = null } }) {
                        Text("Remover relação")
                    }
                } }, confirmButton = { TextButton(onClick = { unlink = null }) { Text("Cancelar") } })
        }
    }
    pending?.let { incoming -> BrainImportDialog(incoming, graph, busy, message, runner.available(), close = { pending = null }) { guide, engine, consent ->
        work {
            val (next, duplicate) = withContext(Dispatchers.IO) { store.import(incoming, null) }
            graph = next
            pending = null
            selected = brainDocumentId(incoming.content.contentHash)
            message = if (duplicate) "Conteúdo já guardado. O original foi preservado." else "Original importado."
            if(guide.purpose!=ImportPurpose.ARCHIVE) {
                val doc=next.documents.single { it.nodeId==selected }
                if (duplicate) {
                    message = "Documento já importado. Confira o analisador antes de retomar ou reiniciar."
                    analysisDocument = doc
                } else runner.start(doc,engine,consent,restart=false,guide=guide)
                selected=null
                page=BrainPage.REVIEW
            }
        }
    } }
    approval?.let { id ->
        AlertDialog(onDismissRequest = { if (!busy) approval = null }, title = { Text("Aprovar proposta?") },
            text = { Column {
                Text(if (proposals.find { it.id == id }?.removes == true) "O conhecimento irá para a lixeira, fora da memória ativa. Pode ser restaurado." else "A alteração entra no grafo e sua origem fica no histórico de versões.")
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
                    proposals = withContext(Dispatchers.IO) { runCatching { store.review() }.getOrDefault(emptyList()) }
                    undo = null
                }
            }) { Text("Desfazer alteração") } }, dismissButton = { TextButton(onClick = { undo = null }) { Text("Voltar") } })
    }
    if (transfer) AlertDialog(onDismissRequest = { if (!busy) transfer = false },
        title = { Text("Portabilidade da memória") }, text = {
            Column {
                Text("O ZIP reúne JSON, Markdown, originais e lixeira recuperável, com verificação de integridade. O Markdown contém apenas itens ativos. Guarde o arquivo em local privado.")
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
                Text("${restore.bundle.graph.nodes.size} conhecimentos ativos, ${restore.bundle.graph.documents.size} documentos e ${restore.bundle.graph.trash.size} itens na lixeira. Em conflito, o estado local tem prioridade.")
                if (failed) message?.let { Text(it, color = scheme.error) }
            }
        }, confirmButton = { TextButton(enabled = !busy, onClick = {
            work {
                graph = withContext(Dispatchers.IO) { store.restore(restore.bundle) }
                proposals = withContext(Dispatchers.IO) { runCatching { store.review() }.getOrDefault(emptyList()) }
                close()
                message = "Memória mesclada."
            }
        }) { Text("Mesclar") } }, dismissButton = { TextButton(enabled = !busy, onClick = ::close) { Text("Cancelar") } })
    }
}

@Composable
private fun BrainOverview(
    graph: BrainGraph, busy: Boolean, create: () -> Unit, import: () -> Unit, projects: () -> Unit,
    documents: () -> Unit, history: () -> Unit, recent: (String) -> Unit, reorganize: () -> Unit = {}, openMap: () -> Unit = {},
    manageProjects: () -> Unit = {}, resetMemory: () -> Unit = {}, projectCount: Int? = null
) {
    val scheme = MaterialTheme.colorScheme
    val kinds = remember(graph) { graph.nodes.groupingBy(BrainNode::kind).eachCount() }
    val links = remember(graph) {
        val counts = HashMap<String, Int>()
        graph.edges.forEach { counts.merge(it.from, 1, Int::plus); counts.merge(it.to, 1, Int::plus) }
        counts
    }
    val projectNodes = remember(graph) { graph.nodes.filter { it.kind == BrainKind.PROJECT }.sortedBy { it.title } }
    val orphans = remember(graph) { orphanNodes(graph) }
    val duplicates = remember(graph) { duplicateGroups(graph) }
    LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            // 0.8.1 · Organização: números, órfãos e duplicatas saem da entrada da memória.
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(listOf(plural(graph.nodes.size, "conhecimento", "conhecimentos"), plural(graph.edges.size, "relação", "relações"),
                    plural(graph.documents.size, "documento", "documentos")).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                // Estado da memória em números reais, quando há algo fora do padrão.
                val inactive = graph.nodes.count { it.id in graph.inactiveNodes }
                val hidden = graph.nodes.count { it.id in graph.hiddenNodes }
                if (inactive > 0 || hidden > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (inactive > 0) Visual086StatusTag(Visual086Tone.PAUSED, plural(inactive, "fora da memória ativa", "fora da memória ativa"))
                    if (hidden > 0) Visual086StatusTag(Visual086Tone.CANCELLED, plural(hidden, "oculto do grafo", "ocultos do grafo"))
                }
                if (graph.nodes.isNotEmpty()) OutlinedButton(onClick = openMap, modifier = Modifier.heightIn(min = 48.dp)) { Text("Explorar no grafo") }
                if (kinds.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BrainKind.entries.filter { (kinds[it] ?: 0) > 0 }.forEach { kind -> BrainKindTile(kind, kinds.getValue(kind)) }
                }
            }
        }
        // 0.8.6 PRE R4 · Acesso evidente à limpeza e à diferença entre as ações.
        item { R4CleanupEntry(projectCount, enabled = !busy, manage = manageProjects, reset = resetMemory) }
        item { R4ActionGuideCard() }
        if (graph.nodes.size > 1) item {
            // 0.7.4 · Organização sem reimportar: relações com evidência, órfãos e duplicatas.
            Surface(shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Organização", style = MaterialTheme.typography.titleMedium)
                    Text(plural(orphans.size, "item sem relação", "itens sem relação") + " · " + plural(duplicates.size, "possível duplicata", "possíveis duplicatas") + " pelo nome",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Text("Sugere relações sustentadas por citação, seção de origem ou documento. Nada muda sem sua aprovação.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    FilledTonalButton(onClick = reorganize, enabled = !busy) { Text("Sugerir relações") }
                    duplicates.take(3).forEach { group ->
                        Text("Duplicata? " + group.joinToString(" · ") { "${it.title} (${it.kind.title})" }, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, modifier = Modifier.clickable { recent(group.first().id) })
                    }
                    if (orphans.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        orphans.take(12).forEach { orphan ->
                            AssistChip(onClick = { recent(orphan.id) }, label = { Text(orphan.title.take(28), maxLines = 1) })
                        }
                    }
                }
            }
        }
        if (graph.nodes.isEmpty()) item {
            BrainEmptyState("Nada para organizar ainda",
                "Quando houver conhecimentos, aqui aparecem itens sem relação e possíveis duplicatas.")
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
        if (graph.documents.isNotEmpty()) item {
            OutlinedButton(onClick = documents, modifier = Modifier.fillMaxWidth()) {
                Text("Ver documentos · ${graph.documents.size}", maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrainListNode(node: BrainNode, hidden: Boolean, selecting: Boolean, marked: Boolean, depth: Int = 0,
    parentTitle: String? = null, inactive: Boolean = false, onMenu: () -> Unit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = brainKindColor(node.kind)
    Surface(color = if (depth == 0) scheme.surfaceContainer else scheme.surfaceContainerLow, shape = RoundedCornerShape(if (depth == 0) 18.dp else 14.dp),
        modifier = Modifier.fillMaxWidth().padding(start = (depth * 18).dp)) {
        Row(Modifier.height(IntrinsicSize.Min).combinedClickable(onClick = onClick, onLongClick = onMenu), verticalAlignment = Alignment.CenterVertically) {
            if (selecting) Checkbox(marked, { onClick() })
            Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Mesmo título do pai: mostra o papel (“Documento de …”) em vez de repetir o nome.
                if (parentTitle != null && normalizedLabel(parentTitle) == normalizedLabel(node.title))
                    Text("${node.kind.title} de ${node.title}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Text(node.title, style = if (depth == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrainKindPill(node.kind)
                    Text("Origem: " + node.origin.title, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                // 0.8.6 R2 · Estado da memória com ícone e palavra (antes, texto colado à origem).
                if (hidden || inactive) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (inactive) Visual086StatusTag(Visual086Tone.PAUSED, "Fora da memória ativa")
                    if (hidden) Visual086StatusTag(Visual086Tone.CANCELLED, "Oculto do grafo")
                }
            }
            BrainMore("Ações de ${node.title}", action = onMenu)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrainDetails(
    graph: BrainGraph, node: BrainNode, doc: BrainDocument?, store: BrainStore, onSelect: (String) -> Unit,
    onMap: () -> Unit, onEdit: () -> Unit, onRelate: () -> Unit, onUnlink: (String) -> Unit,
    onMenu: () -> Unit, openOriginal: Boolean, consumeOriginal: () -> Unit, onSaveOriginal: (BrainDocument) -> Unit, openProject: (() -> Unit)?, onAnalyze: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    val accent = brainKindColor(node.kind)
    var read by rememberSaveable(node.id) { mutableStateOf(false) }
    LaunchedEffect(openOriginal) {
        if (openOriginal && doc != null) { read = true; consumeOriginal() }
    }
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
                    .combinedClickable(onClick = onMenu, onLongClick = onMenu).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrainKindPill(node.kind)
                    Spacer(Modifier.weight(1f))
                    BrainMore("Ações de ${node.title}", action = onMenu)
                }
                Text(node.title, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = BrainSerif), letterSpacing = (-.4).sp)
                Text("${node.origin.title} · ${DateFormat.getDateInstance().format(Date(node.updated))}",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (node.id in graph.hiddenNodes) Text("Oculto do grafo · ainda na memória", style = MaterialTheme.typography.labelMedium)
                if (node.origin != BrainOrigin.SECTION) Text("Fonte: " + readableSource(graph, node), style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant)
                if (node.kind != BrainKind.DOCUMENT) Text(knowledgeStatus(graph, node).title, style = MaterialTheme.typography.labelMedium,
                    color = if (knowledgeStatus(graph, node) == KnowledgeStatus.FACT) scheme.primary else ActivityAmber)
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
            Surface(shape = RoundedCornerShape(18.dp), color = scheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.height(IntrinsicSize.Min).combinedClickable(onClick = { onSelect(linked.id) }, onLongClick = { onUnlink(edge.id) })) {
                    Box(Modifier.width(4.dp).fillMaxHeight().background(linkedAccent))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(linked.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${if (outgoing) "→" else "←"} ${edge.label}" + if (edge.id in graph.hiddenEdges) " · Oculta do grafo" else "", style = MaterialTheme.typography.labelMedium, color = linkedAccent)
                        if (edge.evidence.isNotBlank()) Text(edge.evidence, style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    BrainMore("Ações da relação ${edge.label}", action = { onUnlink(edge.id) })
                }
            }
        }
        if (connections.size > edgeLimit) item { TextButton(onClick = { edgeLimit += 25 }) { Text("Mais relações") } }
        item { TextButton(onClick = onMenu) { Text("Gerenciar conhecimento") } }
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
                    BrainKind.entries.filterNot { old!=null && it == BrainKind.DOCUMENT }.forEach { value ->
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
    incoming: BrainImport, graph: BrainGraph, busy: Boolean, message: String?, engines:List<MemoryEngine>, close: () -> Unit, import: (ImportGuide,MemoryEngine,Boolean) -> Unit
) {
    val scheme=MaterialTheme.colorScheme
    var guide by remember(incoming){mutableStateOf(ImportGuide())}
    var engine by remember(incoming){mutableStateOf(MemoryEngine.NATIVE)}
    var consent by remember(incoming,engine){mutableStateOf(false)}
    val existing=graph.documents.firstOrNull { it.contentHash==incoming.content.contentHash }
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
                Text(if (existing == null) "Conteúdo novo para a memória." else "Este conteúdo já está na memória. A análise reaproveita o original e mantém as sugestões pendentes.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                Text("2 · Orientação", style=MaterialTheme.typography.labelMedium,color=ActivityLavender)
                ChoiceField("Finalidade",guide.purpose,ImportPurpose.entries,{it.title}){guide=guide.copy(purpose=it)}
                if(guide.purpose!=ImportPurpose.ARCHIVE) {
                    ChoiceField<BrainKind?>("Natureza",guide.nature,listOf(null)+BrainKind.entries,{it?.title?:"Automática"}){guide=guide.copy(nature=it)}
                    ChoiceField<String?>("Destino",if(guide.global) "" else guide.destination,
                        listOf(null,"")+graph.nodes.map{it.id},{ id -> when(id) {
                            null -> "Por seção"
                            "" -> "Sem vínculo"
                            else -> graph.nodes.find{it.id==id}?.let{it.title+" · "+it.kind.title} ?: "Indisponível"
                        } }){ guide=guide.copy(destination=it?.ifBlank{null},global=it=="") }
                    Text("Os tipos e projetos explícitos têm prioridade. Você revisa cada vínculo antes de aplicar.",style=MaterialTheme.typography.bodySmall)
                    Text("3 · Análise",style=MaterialTheme.typography.labelMedium,color=ActivityLavender)
                    ChoiceField("Analisador",engine,engines,{it.title}) { engine=it }
                    if(engine.api!=null) Row(verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(consent,{consent=it})
                        Text("Autorizo enviar trechos, títulos relacionados e módulos liberados para ${engine.title} nesta análise. Pode consumir cota ou gerar custos.")
                    }
                }
                message?.let { Text(it, color = scheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = !busy && (guide.purpose==ImportPurpose.ARCHIVE || engine in engines && (engine.api==null || consent)), onClick = { import(guide,engine,consent) }) { Text(if(guide.purpose==ImportPurpose.ARCHIVE) "Guardar" else "Guardar e analisar") } },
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
    BrainKind.STATE -> Color(0xFFFFCD94)
    BrainKind.REFERENCE -> Color(0xFFB4BFFA)
    BrainKind.TOOL -> Color(0xFF9EDCC4)
    BrainKind.RESULT -> Color(0xFF86E3E0)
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
                    Text("Recomeçar da primeira parte. Desmarque para retomar somente as pendentes.", style = MaterialTheme.typography.bodySmall)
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
