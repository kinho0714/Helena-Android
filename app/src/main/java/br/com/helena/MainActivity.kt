package br.com.helena

import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    private lateinit var browser: AccountBrowser
    private lateinit var chat: HelenaChat
    private lateinit var media: ImageVideoWorkflow
    private var exportVideo = true
    private var tabExport: Pair<String, TabDownload>? = null
    private lateinit var workspaceStore: Workspace
    private lateinit var projectStore: ProjectStore
    private lateinit var brainStore: BrainStore
    private lateinit var memoryAnalysis: BrainAnalysisRunner
    private var backupOpen by mutableStateOf(false)
    private var backupBusy by mutableStateOf(false)
    private var backupMessage by mutableStateOf<String?>(null)
    private var backupPreview by mutableStateOf<PortableBackup?>(null)
    private var backupStaging: File? = null
    private var employees by mutableStateOf<List<Employee>>(emptyList())
    private var officeMessage by mutableStateOf<String?>(null)

    private fun updateOffice(change: (List<Employee>) -> List<Employee>): Boolean {
        if (backupBusy) return false
        val current = employees
        val next = change(current)
        if (next == current) return true
        return try {
            workspaceStore.saveEmployees(next)
            employees = next
            officeMessage = null
            true
        } catch (_: IllegalStateException) {
            officeMessage = "Não foi possível salvar a equipe. Tente de novo."
            false
        }
    }

    private val backupExportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) runBackup("Backup salvo.") {
            val tabs = workspaceStore.tabs().mapNotNull { it.toPortableTab(includeId = true) }
            val ids = tabs.mapNotNull(PortableTab::sourceId).toSet()
            val assigned = workspaceStore.employees().filter { it.link.kind != OfficeKind.WEB || it.link.target in ids }
            val snapshot = PortableBackup(projectStore.portableProjects(), tabs, assigned, brainStore.bundle())
            // Build the ZIP privately first so a damaged source never overwrites the selected document.
            val staged = File.createTempFile("backup-export-", ".zip", cacheDir)
            try {
                BackupArchive.write(staged.outputStream(), snapshot)
                checkNotNull(contentResolver.openOutputStream(uri, "wt")) { "O Android não abriu o destino." }.use { output ->
                    staged.inputStream().use { it.copyTo(output) }
                }
            } finally {
                staged.delete()
            }
        }
    }

    private val backupImportPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !backupBusy) {
            clearBackupPreview()
            backupBusy = true
            backupOpen = true
            backupMessage = null
            lifecycleScope.launch {
                try {
                    val stage = java.nio.file.Files.createTempDirectory(cacheDir.toPath(), "backup-import-").toFile()
                    backupStaging = stage
                    backupPreview = withContext(Dispatchers.IO) {
                        checkNotNull(contentResolver.openInputStream(uri)) { "O Android não abriu o arquivo." }.use {
                            BackupArchive.read(it, stage)
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    clearBackupPreview()
                    backupMessage = if (error is IllegalArgumentException) error.message else "Backup inválido ou arquivo indisponível."
                } finally {
                    backupBusy = false
                    if (isDestroyed) clearBackupPreview()
                }
            }
        }
    }

    private fun runBackup(success: String? = null, action: suspend () -> Unit) {
        if (backupBusy) return
        backupOpen = true
        backupBusy = true
        backupMessage = null
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                if (success != null) backupMessage = success
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                backupMessage = if (error is IllegalArgumentException || error is IllegalStateException) error.message
                    else "Não consegui concluir o backup. Confira o arquivo e o espaço disponível."
            } finally {
                backupBusy = false
                if (isDestroyed) clearBackupPreview()
            }
        }
    }

    private fun restoreBackup() {
        val snapshot = backupPreview ?: return
        val stage = backupStaging ?: return
        backupPreview = null
        runBackup {
            val projects = projectStore.mergePortableProjects(snapshot.projects)
            val restored = try {
                workspaceStore.mergePortableWorkspace(snapshot)
            } catch (failure: Exception) {
                withContext(Dispatchers.Main) { chat.refreshProjects() }
                throw IllegalStateException("$projects projeto(s) recuperado(s). Não consegui salvar as abas e a equipe.", failure)
            }
            val memory = try {
                snapshot.brain?.let { brainStore.restore(it, projectStore.projectBindings(snapshot.projects)) }
            } catch (failure: Exception) {
                withContext(Dispatchers.Main) { chat.refreshProjects(); employees = workspaceStore.employees() }
                throw IllegalStateException("Projetos, abas e equipe foram processados. A memória não foi mesclada: ${failure.message}", failure)
            }
            withContext(Dispatchers.Main) {
                chat.refreshProjects()
                employees = workspaceStore.employees()
                val skipped = snapshot.employees.size - restored.employeesAdded
                backupMessage = "$projects projeto(s), ${restored.tabsAdded} aba(s) e ${restored.employeesAdded} funcionário(s) adicionados." +
                    if (skipped == 0) "" else " $skipped funcionário(s) já existiam ou estavam sem vínculo seguro."
                if (memory != null) backupMessage = backupMessage.orEmpty() + " Memória mesclada."
                if (backupStaging == stage) clearBackupPreview()
            }
        }
    }

    private fun clearBackupPreview() {
        backupPreview = null
        backupStaging?.deleteRecursively()
        backupStaging = null
    }

    private val tabExportPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = tabExport
        tabExport = null
        if (pending != null) lifecycleScope.launch {
            val (tabId, download) = pending
            val uri = result.data?.data
            try {
                if (result.resultCode == RESULT_OK && uri != null) {
                    withContext(Dispatchers.IO) {
                        checkNotNull(contentResolver.openOutputStream(uri)).use { output ->
                            download.file.inputStream().use { input -> input.copyTo(output) }
                        }
                    }
                    browser.finishDownloadExport(tabId, "Arquivo salvo • ${download.name}", saved = true)
                } else {
                    browser.finishDownloadExport(tabId, "O download não foi salvo. Você pode baixá-lo novamente.", saved = false)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                browser.finishDownloadExport(tabId, "Não consegui salvar o arquivo no local selecionado.", saved = false)
            } finally {
                download.file.delete()
            }
        }
    }

    private fun pickTabDownload(tabId: String, download: TabDownload) {
        check(tabExport == null)
        tabExport = tabId to download
        try {
            tabExportPicker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = download.mime
                putExtra(Intent.EXTRA_TITLE, download.name)
            })
        } catch (failure: Exception) {
            tabExport = null
            throw failure
        }
    }
    private val mediaImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch { media.importImage(uri) }
    }
    private val mediaExport = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        val file = if (exportVideo) media.savedVideo() else media.savedImage()
        if (result.resultCode == RESULT_OK && uri != null && file != null) {
            lifecycleScope.launch { media.export(file, uri) }
        }
    }
    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        browser.completeFileRequest(result.resultCode, result.data)
    }

    private val projectPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) result.data?.data?.let { uri ->
            chat.importProject(uri) { memoryAnalysis.chooseForProject(it.id) }
        }
    }

    private fun pickProject() {
        projectPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        })
    }

    private var activityRequest by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open-activities", false)) activityRequest++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("open-activities", false)) activityRequest++
        val workspace = Workspace(this)
        workspaceStore = workspace
        employees = workspace.employees()
        projectStore = ProjectStore(applicationContext)
        browser = AccountBrowser(this, workspace, savedInstanceState?.getBundle(BrowserHistory), filePicker::launch, ::pickTabDownload)
        savedInstanceState?.getStringArray("tab-export")?.takeIf { it.size == 4 }?.let {
            val pending = java.io.File(cacheDir, it[0])
            if (pending.isFile) tabExport = it[3] to TabDownload(pending, it[1], it[2])
        }
        chat = ViewModelProvider(this)[HelenaChat::class.java]
        brainStore = chat.brainStore
        memoryAnalysis = chat.memoryAnalysis
        media = ImageVideoWorkflow(this, workspace, browser)
        exportVideo = savedInstanceState?.getBoolean("media-export-video", true) ?: true
        workspace.removedProfiles.forEach { profile ->
            if (browser.deleteProfile(profile)) workspace.forgetRemoved(profile)
        }
        setContent {
            LaCremeTheme {
                Surface(color = Night, modifier = Modifier.fillMaxSize()) {
                    HelenaWorkspace(
                        workspace, browser, chat, media, brainStore, memoryAnalysis, ::pickProject,
                        importImage = { mediaImport.launch(arrayOf("image/*")) },
                        exportMedia = ::pickMediaExport,
                        openBackup = { backupOpen = true; backupMessage = null },
                        employees = employees, officeMessage = officeMessage, updateOffice = ::updateOffice, activityRequest = activityRequest
                    ) { prompt ->
                        if (chat.beginSessionCheck(prompt)) {
                            lifecycleScope.launch {
                                try {
                                    chat.finishSessionCheck(browser.checkSessions(workspace.tabs()))
                                } catch (cancel: CancellationException) {
                                    chat.finishSessionCheck("A verificação das abas foi interrompida. Você pode pedir de novo.")
                                    throw cancel
                                } catch (_: Exception) {
                                    chat.finishSessionCheck("Não consegui concluir a verificação das abas. Tente novamente.")
                                }
                            }
                        }
                    }
                    if (backupOpen) BackupPanel(
                        backupBusy, backupPreview, backupMessage,
                        close = { clearBackupPreview(); backupOpen = false },
                        export = { backupExportPicker.launch("laCreme-backup.zip") },
                        import = { backupImportPicker.launch(arrayOf("application/zip", "application/octet-stream")) },
                        restore = ::restoreBackup
                    )
                }
            }
        }
    }

    private fun pickMediaExport(video: Boolean) {
        val file = if (video) media.savedVideo() else media.savedImage()
        val type = if (video) media.job?.videoType else media.job?.imageType
        if (file == null || type == null) return
        exportVideo = video
        mediaExport.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            this.type = type
            putExtra(Intent.EXTRA_TITLE, file.name)
        })
    }

    override fun onStart() {
        super.onStart()
        browser.setBackground(false)
    }

    override fun onStop() {
        chat.saveDraft()
        browser.setBackground(true)
        browser.flushCookies()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && ::browser.isInitialized) {
            browser.trimViewsUnderPressure()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(BrowserHistory, browser.saveHistory())
        tabExport?.let { (tabId, download) ->
            outState.putStringArray("tab-export", arrayOf(download.file.name, download.name, download.mime, tabId))
        }
        outState.putBoolean("media-export-video", exportVideo)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        browser.resize()
    }

    override fun onDestroy() {
        if (!backupBusy) clearBackupPreview()
        browser.destroy()
        super.onDestroy()
    }

    private companion object {
        const val BrowserHistory = "helena.browser.history"
    }
}

@Composable
private fun HelenaWorkspace(
    workspace: Workspace,
    browser: AccountBrowser,
    chat: HelenaChat,
    media: ImageVideoWorkflow,
    brain: BrainStore,
    memoryAnalysis: BrainAnalysisRunner,
    pickProject: () -> Unit,
    importImage: () -> Unit,
    exportMedia: (Boolean) -> Unit,
    openBackup: () -> Unit,
    employees: List<Employee>,
    officeMessage: String?,
    updateOffice: ((List<Employee>) -> List<Employee>) -> Boolean,
    activityRequest: Int,
    verifySessions: (String) -> Unit
) {
    var section by rememberSaveable {
        mutableStateOf(if (workspace.showAssistant) WorkspaceSection.HELENA else WorkspaceSection.TABS)
    }
    var expandedBrowser by rememberSaveable { mutableStateOf(false) }
    var mediaDialog by rememberSaveable { mutableStateOf(false) }
    var memoryReview by rememberSaveable { mutableStateOf(false) }
    var labOpen by rememberSaveable { mutableStateOf(false) }
    var activitiesOpen by rememberSaveable { mutableStateOf(false) }
    var lastActivityRequest by rememberSaveable { mutableIntStateOf(0) }
    var brainWeb by remember { mutableStateOf<BrainWebRequest?>(null) }
    var memoryResume by remember { mutableStateOf<Pair<BrainDocument, MemoryEngine>?>(null) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(activityRequest) {
        if (activityRequest > lastActivityRequest) {
            lastActivityRequest = activityRequest
            activitiesOpen = true
        }
    }
    var memoryCommand by remember { mutableStateOf<Job?>(null) }
    var officeOpen by rememberSaveable { mutableStateOf(false) }
    var officeSettings by remember { mutableStateOf<OfficeLink?>(null) }
    var requestedTab by remember { mutableStateOf<String?>(null) }
    var mediaTask by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    val queue = chat.orchestrator
    LaunchedEffect(queue) { queue.initialize() }
    var taskOpen by rememberSaveable { mutableStateOf(false) }
    var taskNew by rememberSaveable { mutableStateOf(false) }
    var taskPreset by rememberSaveable { mutableStateOf("") }
    var taskSelected by rememberSaveable { mutableStateOf<String?>(null) }
    val openTasks: (Boolean, String, String?) -> Unit = { create, request, selected ->
        taskNew = create
        taskPreset = request
        taskSelected = selected
        taskOpen = true
    }
    val taskCandidates: () -> List<WorkerCandidate> = {
        delegationCandidates(workspace.employees(), workspace.tabs(), browser, chat, media, queue.tasks)
    }
    val webWorkers = employees.mapNotNull { member ->
        val tab = workspace.tabs().find { it.id == member.link.target } ?: return@mapNotNull null
        if (member.link.kind != OfficeKind.WEB || !member.enabled || OfficePermission.OFFICE_TEXT !in member.permissions ||
            !tab.usesInternalBrowser(browser.supportsProfiles) ||
            OfficeCapability.WEB_CONVERSATION !in officeWebSource(tab, false).capabilities) null
        else MemoryWebWorker(member.id, tab.id, member.name)
    }
    val selectSection: (WorkspaceSection) -> Unit = { next ->
        if (section != next && memoryCommand == null) {
            section = next
            expandedBrowser = false
            if (next != WorkspaceSection.TABS) requestedTab = null
            if (next == WorkspaceSection.HELENA || next == WorkspaceSection.TABS) {
                workspace.setAssistantVisible(next == WorkspaceSection.HELENA)
            }
            chat.saveDraft()
        }
    }
    val openMemoryReview = { memoryReview = true; selectSection(WorkspaceSection.MEMORY) }
    val openMediaTab: (AccountTab) -> Unit = { tab ->
        workspace.save(workspace.tabs(), tab.id)
        requestedTab = tab.id
        selectSection(WorkspaceSection.TABS)
    }
    val showChat = {
        requestedTab = null
        selectSection(WorkspaceSection.HELENA)
    }

    suspend fun planMediaRequest(prompt: String): PlannedMedia {
        val available = media.tabs()
        singleImagePlan(prompt, available)?.let { return PlannedMedia(it) }
        val wan = requestsWan(prompt)
        if (available.size < if (wan) 1 else 2) {
            throw ApiFailure(if (wan) "Abra uma aba interna do ChatGPT para gerar a imagem."
                else "Escolha uma segunda aba interna para o vídeo ou peça explicitamente para usar o Wan.")
        }
        return chat.planImageVideo(prompt, available, wan)
    }

    BackHandler(enabled = section == WorkspaceSection.PROJECTS || section == WorkspaceSection.MEMORY) {
        selectSection(if (workspace.showAssistant) WorkspaceSection.HELENA else WorkspaceSection.TABS)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        if (media.working && section == WorkspaceSection.TABS) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(media.status.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { mediaTask?.cancel() }) { Text("Pausar") }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (!expandedBrowser && !activitiesOpen && !labOpen) {
            val count = chat.activities.records.count { it.status == WorkStatus.RUNNING }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                LaCremeShortcut(if (count == 0) "Atividades" else "Atividades · $count",
                    accent = if (count > 0) ActivityLavender else Outline, onClick = {
                    activitiesOpen = true
                    if (android.os.Build.VERSION.SDK_INT >= 33 &&
                        androidx.core.content.ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.POST_NOTIFICATIONS) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (activitiesOpen) ActivityCenter(chat.activities, queue.tasks, { activitiesOpen = false }, { row ->
                val id = row.id.substringAfter(':')
                when {
                    row.id.startsWith("model:") -> LocalModel.catalog.find { it.name == id }?.let(chat.localModels::download)
                    row.id.startsWith("lab:sequence:") -> startLabSequence(appContext, chat.localModels, row.id)
                    row.id.startsWith("lab:") -> LocalModel.catalog.find { it.name == id.substringBefore(':') }?.let {
                        startLab(appContext, chat.localModels, it, id.substringAfter(':', "").toIntOrNull(), resume = true)
                    }
                    row.id.startsWith("brain-web:") -> {
                        val parts = id.split(':')
                        val worker = webWorkers.find { it.id == parts.getOrNull(1) }
                        if (worker != null) scope.launch {
                            val doc = withContext(Dispatchers.IO) { brain.load().documents.find { it.nodeId == parts.firstOrNull() } }
                            if (doc != null) brainWeb = BrainWebRequest(doc, worker)
                        }
                    }
                    row.id.startsWith("brain:") -> memoryAnalysis.resume(row.id) { doc, engine -> memoryResume = doc to engine }
                    row.id.startsWith("office:") -> openTasks(false, "", id)
                    row.id.startsWith("download:") -> workspace.tabs().find { it.id == id.substringBefore(':') }?.let {
                        activitiesOpen = false
                        openMediaTab(it)
                    }
                    row.id.startsWith("chat-api:") -> {
                        val projectId = id.substringBefore(':')
                        val threadId = id.substringAfter(':', LegacyHelenaThread)
                        val target = chat.projects.find { it.id == projectId }
                        if (projectId == "geral" || target != null) {
                            if (chat.project != target) chat.selectProject(target)
                            if (chat.project == target) {
                                chat.selectThread(threadId)
                                if (chat.activeThread == threadId) chat.runPending()
                            }
                        }
                        activitiesOpen = false
                        showChat()
                    }
                }
            }) { openTasks(false, "", it) }
            else if (labOpen) LocalLabScreen(chat.localModels, chat.busy || queue.busy || media.working || memoryAnalysis.running) { labOpen = false }
            else when (section) {
                WorkspaceSection.HELENA -> HelenaChatScreen(
                    chat, browser,
                    openProjects = { selectSection(WorkspaceSection.PROJECTS) },
                    openTabs = { selectSection(WorkspaceSection.TABS) },
                    openOffice = { officeOpen = true },
                    openTasks = { openTasks(false, "", null) },
                    openMemoryReview = openMemoryReview,
                    openLab = {
                        browser.trimViewsUnderPressure()
                        labOpen = true
                    },
                    newTask = { openTasks(true, chat.draft.trim(), null) },
                    delegationTasks = queue.tasks.filter {
                        it.projectId == chat.project?.id && chat.taskThread(it.id) == chat.activeThread
                    }.take(3),
                    openTask = { openTasks(false, "", it) },
                    officeSettings = officeSettings,
                    clearOfficeSettings = { officeSettings = null },
                    newMedia = { mediaDialog = true },
                    mediaWorking = media.working || queue.busy || memoryCommand != null,
                    mediaControls = {
                        ImageVideoControls(
                            media = media,
                            resumeJob = { if (!chat.busy && !chat.connectionBusy) {
                                mediaTask = scope.launch { media.resume(::planMediaRequest, openMediaTab, showChat) }
                            } },
                            pauseJob = { mediaTask?.cancel() },
                            endJob = { scope.launch { media.endTask(showChat) } },
                            generateWan = { mediaTask = scope.launch { media.switchToWan(showChat) } },
                            importImage = importImage,
                            exportMedia = exportMedia
                        )
                    }
                ) { prompt ->
                    val delegated = delegatedRequest(prompt) ?: directOfficeRequest(prompt)?.takeIf { request ->
                        employees.any { normalizedLabel(it.name) == request.target } ||
                            Engine.entries.any { normalizedLabel(it.title) == request.target }
                    }?.let { prompt.trim() }
                    val memory = memoryIntent(prompt)
                    if (memory != null) {
                        if (containsCredential(prompt)) chat.rejectSensitiveCommand()
                        else if (memoryCommand == null && !chat.busy && chat.progress == null && !chat.connectionBusy && !chat.importing) {
                            val previous = chat.entries.lastOrNull { !it.summary && it.engine == null && it.localModel == null }?.text
                            memoryCommand = scope.launch {
                                try {
                                    val message = withContext(Dispatchers.IO) { brain.reviewCommand(memory, previous) }
                                    chat.recordMemoryAction(prompt, message)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    chat.recordMemoryAction(prompt, failure.message ?: "A proposta não pôde ser preparada.")
                                } finally { memoryCommand = null }
                            }
                        }
                        true
                    } else if (delegated != null) {
                        if (containsCredential(delegated)) chat.rejectSensitiveCommand()
                        else {
                            openTasks(true, delegated, null)
                        }
                        true
                    } else if (requestsImageVideo(prompt) || singleImageRequest(prompt) != null) {
                        if (!media.working && !chat.busy && !chat.connectionBusy && chat.progress == null) {
                            val imageRequest = singleImageRequest(prompt)
                            if (containsCredential(prompt)) {
                                chat.rejectSensitiveCommand()
                            } else if (imageRequest != null && imageRequest.second.isBlank()) {
                                chat.recordTabAction("Diga o que a imagem deve mostrar na aba “${imageRequest.first}”.")
                            } else if (media.hasPendingTask) {
                                chat.recordTabAction("Retome ou encerre a tarefa aberta antes de iniciar outra.")
                            } else {
                                chat.recordTabAction(if (imageRequest != null) "Vou enviar o pedido de imagem à aba indicada." else "Vou preparar o fluxo Imagem → Vídeo.")
                                val request = prompt.trim()
                                mediaTask = scope.launch {
                                    media.startRequest(request, ::planMediaRequest, openMediaTab, showChat)
                                }
                            }
                        }
                        true
                    } else if (requestsSessionCheck(prompt)) {
                        verifySessions(prompt)
                        true
                    } else openTabFromChat(prompt, workspace, chat) { selectSection(WorkspaceSection.TABS) }
                }
                WorkspaceSection.TABS -> WebTabs(
                    workspace, browser, expandedBrowser, requestedTab,
                    onTabRequestConsumed = { requestedTab = null },
                    canUseImage = { tab, saved -> media.canUseDownloadedImage(tab, saved) },
                    useImage = { saved ->
                        scope.launch {
                            media.importImage(saved.uri)
                            showChat()
                        }
                    }
                ) { expandedBrowser = it }
                WorkspaceSection.MEMORY -> BrainScreen(brain, chat.projects, memoryAnalysis,
                    memoryReview, { memoryReview = false }, webWorkers, { brainWeb = it }) { project ->
                    if (!chat.busy && !chat.importing && chat.progress == null) {
                        chat.selectProject(project)
                        showChat()
                    }
                }
                WorkspaceSection.PROJECTS -> ProjectWorkspace(
                    chat,
                    pickProject = {
                        showChat()
                        pickProject()
                    },
                    openBackup = openBackup,
                    backupEnabled = !chat.busy && !chat.importing && !media.working && !queue.busy,
                    selectProject = { project ->
                        chat.selectProject(project)
                        showChat()
                    }
                )
            }
        }
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!expandedBrowser && !keyboardVisible && !labOpen) {
            WorkspaceDock(
                section, tabsEnabled = !chat.checkingTabs, projectsEnabled = !chat.busy && !chat.importing,
                select = selectSection
            )
        }
    }
    brainWeb?.let { request ->
        if (webWorkers.any { it.id == request.worker.id }) BrainWebDialog(brain, request, openTab = {
            workspace.tabs().find { it.id == request.worker.tabId }?.let {
                activitiesOpen = false
                openMediaTab(it)
            }
        }, close = { brainWeb = null })
    }
    LaunchedEffect(memoryAnalysis.suggestedDocument) {
        memoryAnalysis.suggestedDocument?.let {
            memoryResume = it to MemoryEngine.NATIVE
            memoryAnalysis.consumeSuggested()
        }
    }
    memoryResume?.let { (doc, engine) ->
        MemoryEngineDialog(memoryAnalysis.available(), engine, { memoryResume = null },
            webWorkers = webWorkers, onWeb = { worker -> memoryResume = null; brainWeb = BrainWebRequest(doc, worker) }) { choice, consent, restart ->
            memoryResume = null
            memoryAnalysis.start(doc, choice, consent, restart)
        }
    }
    if (taskOpen) {
        DelegationPanel(
            queue, chat.project?.id, taskPreset, taskNew, taskSelected,
            blocked = chat.busy || chat.connectionBusy || chat.progress != null || media.working,
            candidates = taskCandidates,
            openWorker = { route ->
                val member = taskCandidates().firstOrNull { it.employee.id == route.employeeId && it.employee.link == route.link }?.employee
                if (member != null) {
                    when (route.link.kind) {
                        OfficeKind.WEB -> workspace.tabs().firstOrNull { it.id == route.link.target }?.let {
                            taskOpen = false
                            openMediaTab(it)
                        }
                        OfficeKind.API -> RouteMode.entries.firstOrNull { it.engine?.name == route.link.target }?.let {
                            if (it.engine in chat.connected) {
                                taskOpen = false
                                chat.selectMode(it)
                            }
                        }
                        OfficeKind.LOCAL -> {
                            taskOpen = false
                            officeSettings = route.link
                        }
                    }
                }
            },
            media = media,
            onCreated = {
                if (taskPreset.isNotBlank() && (chat.draft.trim() == taskPreset || delegatedRequest(chat.draft) == taskPreset)) {
                    chat.updateDraft("")
                    chat.saveDraft()
                }
            },
            dismiss = { taskOpen = false; taskPreset = "" }
        )
    }
    val latestEmployees by rememberUpdatedState(employees)
    LaunchedEffect(workspace, chat, media) {
        var previous = emptyMap<String, OfficeActivity>()
        snapshotFlow {
            latestEmployees.associate { member ->
                val active = officeWork(member.link, chat, media)
                member.id to (if (active == OfficeActivity.IDLE) delegationActivity(queue.tasks, member.id)
                    else active)
            }
        }.collect { activity ->
            val events = activity.mapNotNull { (id, next) ->
                officeActivityEvent(previous[id] ?: OfficeActivity.IDLE, next)?.let { id to it }
            }.toMap()
            previous = activity
            if (events.isNotEmpty()) {
                updateOffice { team -> team.map { member -> events[member.id]?.let { member.record(it) } ?: member } }
            }
        }
    }
    if (officeOpen) {
        val tabs = workspace.tabs()
        val tabsById = tabs.associateBy(AccountTab::id)
        val mediaTabIds = media.tabs().map(AccountTab::id).toSet()
        val sources = tabs.map { officeWebSource(it, it.id in mediaTabIds) } +
            chat.connected.sortedBy { it.title }.map(::officeApiSource) +
            chat.localModels.installed.sortedBy { it.title }.map(::officeLocalSource)
        OfficePanel(
            employees, sources, { member ->
                val base = currentOfficeStatus(member, tabsById, browser, chat, media)
                val activity = delegationActivity(queue.tasks, member.id)
                if (base.activity == OfficeActivity.IDLE && activity != OfficeActivity.IDLE) base.copy(activity = activity)
                else base
            },
            usage = queue::usageLines,
            operationBusy = chat.busy || chat.connectionBusy || media.working || chat.progress != null,
            message = officeMessage,
            dismiss = { officeOpen = false },
            add = { source ->
                val name = source.title.filterNot(Char::isISOControl).take(60).ifBlank { source.provider }
                val employee = Employee(java.util.UUID.randomUUID().toString(), source.link, name).record(OfficeEvent.ADDED)
                val added = updateOffice { team ->
                    if (team.size >= MaxOfficeStaff || team.any { it.link == source.link }) team else team + employee
                }
                employee.id.takeIf { added }
            },
            save = { employee -> updateOffice { team ->
                team.map { if (it.id == employee.id) employee.copy(history = it.history).record(OfficeEvent.UPDATED) else it }
            } },
            remove = { id -> updateOffice { team -> team.filterNot { it.id == id } } },
            verifyWeb = { source ->
                tabsById[source.link.target]?.let { tab ->
                    scope.launch { browser.checkSessions(listOf(tab)) }
                }
            },
            converseApi = { source ->
                val route = RouteMode.entries.firstOrNull { it.engine?.name == source.link.target }
                if (route != null && chat.progress == null && !chat.busy && !chat.connectionBusy) {
                    updateOffice { team -> team.map { if (it.link == source.link) it.record(OfficeEvent.OPENED) else it } }
                    chat.selectMode(route)
                    officeOpen = false
                }
            },
            open = { source ->
                val tab = tabsById[source.link.target]
                if (source.link.kind == OfficeKind.WEB && tab != null) {
                    updateOffice { team -> team.map { if (it.link == source.link) it.record(OfficeEvent.OPENED) else it } }
                    officeOpen = false
                    openMediaTab(tab)
                } else if (source.link.kind != OfficeKind.WEB) {
                    officeOpen = false
                    officeSettings = source.link
                }
            }
        )
    }
    if (mediaDialog) {
        ImageVideoDialog(media.tabs(), dismiss = { mediaDialog = false }) { plan ->
            mediaDialog = false
            mediaTask = scope.launch { media.start(plan, openMediaTab, showChat) }
        }
    }
}

private fun openTabFromChat(prompt: String, workspace: Workspace, chat: HelenaChat, showTabs: () -> Unit): Boolean {
    val target = requestedTab(prompt) ?: return false
    val tabs = workspace.tabs()
    val selection = chooseTab(target, tabs)
    val tab = when (selection) {
        is TabChoice.Existing -> selection.tab
        is TabChoice.New -> newTab(selection.provider, nextAccountLabel(selection.provider.title, tabs))
        is TabChoice.Guidance -> {
            if (!selection.ambiguous && !explicitTabCommand(prompt)) return false
            chat.recordTabAction(selection.message)
            return true
        }
    }
    workspace.save(if (selection is TabChoice.New) tabs + tab else tabs, tab.id)
    chat.recordTabAction("Selecionei a aba ${tab.label}.")
    showTabs()
    return true
}

@Composable
private fun WebTabs(
    workspace: Workspace,
    browser: AccountBrowser,
    expanded: Boolean,
    requestedTab: String?,
    onTabRequestConsumed: () -> Unit,
    canUseImage: (AccountTab, PublishedTabDownload) -> Boolean,
    useImage: (PublishedTabDownload) -> Unit,
    setExpanded: (Boolean) -> Unit
) {
    var tabs by remember { mutableStateOf(workspace.tabs()) }
    var selectedId by rememberSaveable {
        mutableStateOf(tabs.find { it.id == workspace.selectedId }?.id ?: tabs.firstOrNull()?.id)
    }
    val selected = tabs.find { it.id == selectedId }
    val context = LocalContext.current
    val quotas = remember(context) { QuotaBook(context.applicationContext) }
    val quotaScope = rememberCoroutineScope()
    var quotasOpen by rememberSaveable { mutableStateOf(false) }
    var refreshingQuota by remember { mutableStateOf(false) }
    var quotaReadings by remember { mutableStateOf<Map<String, QuotaReading>>(emptyMap()) }

    fun loadQuotas() {
        quotaReadings = (tabs.map { it.id } + WanQuotaKey).mapNotNull { id ->
            quotas.last(id)?.let { id to it }
        }.toMap()
    }

    var creating by rememberSaveable { mutableStateOf(false) }
    var accountListOpen by rememberSaveable { mutableStateOf(false) }
    var emailListOpen by rememberSaveable { mutableStateOf(false) }
    var savedEmails by remember { mutableStateOf(workspace.savedWebEmails()) }
    var editing by remember { mutableStateOf<AccountTab?>(null) }
    var removing by remember { mutableStateOf<AccountTab?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val tabScroll = rememberLazyListState()

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            if (tabs.any { it.id == requestedTab }) selectedId = requestedTab
            onTabRequestConsumed()
        }
    }

    fun selectAccount(id: String, emails: List<String>? = null) {
        selectedId = id
        setExpanded(false)
        workspace.save(tabs, selectedId, emails = emails)
    }

    SideEffect {
        if (selected == null && tabs.isNotEmpty()) {
            selectedId = tabs.find { it.id == workspace.selectedId }?.id ?: tabs.first().id
        } else {
            workspace.selectTab(selectedId)
        }
    }
    val selectedStatus = selected?.let { browser.state(it.id) }
    val canReturnToSite = selectedStatus?.blocked != null || selectedStatus?.signInRecovery != null
    BackHandler(enabled = accountListOpen || expanded || selectedStatus?.canGoBack == true || canReturnToSite) {
        when {
            accountListOpen -> accountListOpen = false
            canReturnToSite -> browser.returnToService(selected)
            selectedStatus?.canGoBack == true -> browser.back(selected)
            expanded -> setExpanded(false)
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!expanded) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LaCremeMark(Modifier.size(29.dp))
                Spacer(Modifier.width(9.dp))
                Text("Abas", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { accountListOpen = !accountListOpen }) {
                    Icon(
                        Icons.Outlined.ManageAccounts, contentDescription = "Contas das abas",
                        tint = if (accountListOpen) Lavender else Muted
                    )
                }
                IconButton(onClick = {
                    accountListOpen = false
                    creating = true
                }) {
                    Icon(Icons.Default.Add, contentDescription = "Nova aba", tint = Lavender)
                }
            }
            if (tabs.isNotEmpty()) {
                Surface(
                    color = Panel, shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
                ) {
                    LazyRow(
                        state = tabScroll,
                        modifier = Modifier.selectableGroup(),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(tabs, key = { it.id }) { tab ->
                            val active = tab.id == selectedId
                            Row(
                                Modifier.widthIn(max = 210.dp).heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (active) Selected else Panel)
                                    .selectable(active, role = Role.Tab, onClick = {
                                        selectAccount(tab.id)
                                        accountListOpen = false
                                    })
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                if (active) {
                                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(Lavender))
                                }
                                val label = when {
                                    tab.provider == Provider.CHATGPT && tab.label != tab.provider.title &&
                                        !tab.label.contains("ChatGPT", ignoreCase = true) -> "GPT · ${tab.label}"
                                    else -> tab.label
                                }
                                Text(
                                    label, color = if (active) Lavender else Muted,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth()) {
            if (selected == null) {
                AccessPanel("Abra sua primeira aba", "Escolha um serviço para começar.", "Nova aba") { creating = true }
            } else {
                val embedded = selected.usesInternalBrowser(browser.supportsProfiles)
                val status = browser.state(selected.id)
                HorizontalDivider(color = Line)
                Row(
                    Modifier.fillMaxWidth().padding(start = if (embedded) 4.dp else 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (expanded) {
                        TextButton(onClick = { setExpanded(false) }) { Text("Voltar às abas") }
                    } else if (embedded) {
                        IconButton(
                            enabled = status.canGoBack || canReturnToSite,
                            onClick = {
                                if (canReturnToSite) browser.returnToService(selected) else browser.back(selected)
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar na página")
                        }
                    }
                    Icon(
                        Icons.Default.Language, contentDescription = null,
                        modifier = Modifier.size(15.dp), tint = Muted
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        status.host ?: selected.host, Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium, color = Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (embedded && !expanded) {
                        IconButton(onClick = {
                            accountListOpen = false
                            setExpanded(true)
                        }) {
                            Icon(Icons.Default.Fullscreen, contentDescription = "Expandir navegador")
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Opções da aba")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (expanded) {
                                DropdownMenuItem(text = { Text("Contas das abas") }, onClick = {
                                    menuOpen = false
                                    setExpanded(false)
                                    accountListOpen = true
                                })
                            }
                            DropdownMenuItem(text = { Text("Cotas das abas") }, onClick = {
                                menuOpen = false
                                loadQuotas()
                                quotasOpen = true
                            })
                            selected.email?.let { email ->
                                val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
                                DropdownMenuItem(text = { Text("Copiar e-mail da aba") }, onClick = {
                                    menuOpen = false
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("E-mail da aba", email))
                                })
                            }
                            DropdownMenuItem(text = {
                                Text(if (browser.supportsProfiles) "WebView com perfis isolados" else "WebView sem perfis isolados")
                            }, enabled = false, onClick = {})
                            DropdownMenuItem(text = { Text(browser.webViewDescription()) }, enabled = false, onClick = {})
                            if (embedded) {
                                DropdownMenuItem(
                                    text = { Text("Recarregar página") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        browser.reload(selected)
                                    }
                                )
                                DropdownMenuItem(text = { Text("Entrar nesta aba") }, onClick = {
                                    menuOpen = false
                                    setExpanded(true)
                                    browser.startInternalLogin(selected)
                                })
                            }
                            DropdownMenuItem(text = { Text("Adicionar outra conta") }, onClick = {
                                menuOpen = false
                                accountListOpen = false
                                creating = true
                            })
                            DropdownMenuItem(text = { Text("Renomear aba") }, onClick = {
                                menuOpen = false
                                editing = selected
                            })
                            DropdownMenuItem(text = { Text("Remover aba") }, onClick = {
                                menuOpen = false
                                removing = selected
                            })
                        }
                    }
                }

                if (embedded) {
                    key(selected.id) {
                        val blocked = status.blocked
                        if (status.profileFailed) {
                            AccessPanel(
                                "Perfil da aba indisponível",
                                "O WebView não conseguiu iniciar este perfil. Reinicie o laCreme ou atualize o provedor WebView. A sessão do navegador externo é separada.",
                                "Abrir no navegador"
                            ) { browser.openProviderInBrowser(selected) }
                        } else if (blocked != null) {
                            BrowserBlockedPanel(
                                tab = selected,
                                blocked = blocked,
                                returnToService = { browser.returnToService(selected) },
                                openExternalLink = { browser.openInBrowser(it) }
                            )
                        } else {
                            if (status.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (status.loginInterrupted) {
                                Row(Modifier.padding(horizontal = 8.dp)) {
                                    TextButton(onClick = { browser.startInternalLogin(selected) }) {
                                        Text("Iniciar novo login")
                                    }
                                    TextButton(onClick = { browser.returnToService(selected) }) {
                                        Text("Abrir site")
                                    }
                                }
                            }
                            if (status.signInRecovery == null && selected.provider == Provider.CHATGPT &&
                                status.host in setOf("auth.openai.com", "auth0.openai.com")
                            ) {
                                Text(
                                    "Se o ChatGPT pedir um código por e-mail, consulte o código e volte ao laCreme pelos Apps recentes.",
                                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    color = Muted, style = MaterialTheme.typography.bodySmall
                                )
                                if (android.os.Build.VERSION.SDK_INT >= 32) {
                                    TextButton(onClick = browser::openGmailAlongside) { Text("Gmail ao lado") }
                                }
                            }
                            status.notice?.let { notice ->
                                Text(
                                    notice, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    color = Muted, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (status.federatedHost != null) {
                                TextButton(onClick = { browser.openProviderInBrowser(selected) }) {
                                    Text("Entrar com ${externalIdentityName(status.federatedHost)} no navegador")
                                }
                                Text(
                                    "Escolha o método de entrada no site. Use Voltar para retornar à aba. A sessão externa fica separada.",
                                    Modifier.padding(horizontal = 12.dp),
                                    color = Muted, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (status.signInRecovery == SignInRecovery.FAILED) {
                                TextButton(
                                    onClick = { browser.returnToService(selected) },
                                    modifier = Modifier.padding(start = 4.dp)
                                ) { Text("Reabrir o site") }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                AndroidView(
                                    factory = { context -> android.widget.FrameLayout(context).also { browser.attach(it, selected) } },
                                    modifier = Modifier.fillMaxSize(),
                                    onRelease = browser::detach
                                )
                                if (status.signInRecovery != null) {
                                    Surface(Modifier.matchParentSize(), color = Night) {}
                                }
                            }
                        }
                        browser.downloadNote(selected.id)?.let { download ->
                            val image = download.saved?.takeIf { canUseImage(selected, it) }
                            DownloadStatusBar(
                                download,
                                useImage = image?.let { saved -> { useImage(saved) } }
                            ) { browser.dismissDownload(selected.id) }
                        }
                    }
                } else if (selected.provider.embeddedHosts.isEmpty()) {
                    AccessPanel(
                        selected.label,
                        "Este serviço está disponível pelo navegador do Android.",
                        "Abrir site no navegador"
                    ) { browser.openInBrowser(selected.home) }
                } else {
                    AccessPanel(
                        "Perfis isolados indisponíveis",
                        "${browser.webViewDescription()}\nAtualize o Android System WebView para usar sessões separadas. O navegador externo usa a própria sessão.",
                        "Abrir no navegador"
                    ) { browser.openProviderInBrowser(selected) }
                }
            }
        }
        if (!expanded && accountListOpen) {
            AccountPanel(
                tabs, selectedId, browser.supportsProfiles, Modifier.weight(1f, fill = false),
                close = { accountListOpen = false },
                editEmails = {
                    accountListOpen = false
                    emailListOpen = true
                },
                openChrome = {
                    accountListOpen = false
                    browser.openChatGptInChrome()
                },
                select = { account ->
                    selectAccount(account.id)
                    accountListOpen = false
                }
            )
        }
    }

    if (quotasOpen) {
        TabQuotaDialog(tabs, selected, browser.supportsProfiles, quotaReadings, refreshingQuota, refresh = {
            val tab = selected ?: return@TabQuotaDialog
            refreshingQuota = true
            quotaScope.launch {
                try {
                    val reading = browser.inspectQuota(tab)
                        ?: QuotaReading(null, "Página indisponível para consulta. Abra a conta e tente novamente.")
                    quotas.record(tab.id, reading)
                    loadQuotas()
                } finally {
                    refreshingQuota = false
                }
            }
        }, close = { quotasOpen = false })
    }
    if (emailListOpen) {
        SavedWebEmailDialog(
            emails = savedEmails,
            close = { emailListOpen = false },
            add = { email ->
                savedEmails = savedEmails.withWebEmail(email)
                workspace.save(tabs, selectedId, emails = savedEmails)
            },
            remove = { email ->
                savedEmails = savedEmails.filterNot { it == email }
                tabs = tabs.map { tab ->
                    if (tab.email.equals(email, ignoreCase = true)) tab.copy(email = null) else tab
                }
                workspace.save(tabs, selectedId, emails = savedEmails)
            }
        )
    }
    if (creating) {
        NewTabDialog(
            initialProvider = selected?.provider ?: Provider.CHATGPT,
            tabs = tabs,
            savedEmails = savedEmails,
            supportsProfiles = browser.supportsProfiles,
            dismiss = { creating = false },
            add = { tab ->
                tabs = tabs + tab
                tab.email?.let { savedEmails = savedEmails.withWebEmail(it) }
                selectAccount(tab.id, emails = savedEmails)
                if (tab.usesInternalBrowser(browser.supportsProfiles)) browser.startInternalLogin(tab)
                creating = false
            }
        )
    }
    LaunchedEffect(selectedId, tabs.size, expanded) {
        val index = tabs.indexOfFirst { it.id == selectedId }
        if (!expanded && index >= 0 && tabScroll.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            tabScroll.scrollToItem(index)
        }
    }

    editing?.let { tab ->
        var label by remember(tab.id) { mutableStateOf(tab.label) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Renomear aba") },
            text = { OutlinedTextField(label, { label = it.take(48) }, label = { Text("Nome da aba") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = label.isNotBlank(), onClick = {
                    tabs = tabs.map { if (it.id == tab.id) it.copy(label = label.trim()) else it }
                    workspace.save(tabs, selectedId)
                    editing = null
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } }
        )
    }

    removing?.let { tab ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remover ${tab.label}?") },
            text = { Text("O laCreme removerá a aba e os dados de sessão guardados no perfil interno.") },
            confirmButton = {
                TextButton(onClick = {
                    val index = tabs.indexOf(tab)
                    tabs = tabs.filter { it.id != tab.id }
                    if (selectedId == tab.id) selectedId = tabs.getOrNull(index)?.id ?: tabs.lastOrNull()?.id
                    workspace.save(tabs, selectedId, removed = tab.profile)
                    setExpanded(false)
                    quotas.forget(tab.id)
                    browser.drop(tab.id)
                    if (browser.deleteProfile(tab.profile)) workspace.forgetRemoved(tab.profile)
                    removing = null
                }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun DownloadStatusBar(download: DownloadNotice, useImage: (() -> Unit)?, dismiss: () -> Unit) {
    val failed = download.phase == DownloadPhase.FAILED
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (failed) MaterialTheme.colorScheme.errorContainer else Selected
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
            Text(
                text = download.message,
                modifier = if (download.percent == null) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                style = MaterialTheme.typography.bodyMedium,
                color = if (failed) MaterialTheme.colorScheme.onErrorContainer else Ink,
                fontWeight = FontWeight.Medium
            )
            if (download.running) {
                val progress = download.percent
                if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    download.retry?.let { retry -> TextButton(onClick = retry) { Text("Tentar de novo") } }
                    useImage?.let { action -> TextButton(onClick = action) { Text("Usar no fluxo") } }
                    TextButton(onClick = dismiss) { Text("Fechar") }
                }
            }
        }
    }
}

@Composable
private fun BrowserBlockedPanel(
    tab: AccountTab,
    blocked: BlockedNavigation,
    returnToService: () -> Unit,
    openExternalLink: (String) -> Unit
) {
    val service = tab.provider.title
    val detail = if (blocked.route == BrowserRoute.EXTERNAL_LINK) {
        "O destino ${blocked.host.orEmpty()} fica fora da aba de $service."
    } else "Esse endereço não pode ser aberto no navegador interno."
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("A página saiu do endereço de $service", style = MaterialTheme.typography.titleLarge)
        Text(detail, color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (blocked.externalLink != null) {
            OutlinedButton(onClick = { openExternalLink(blocked.externalLink) }) {
                Text("Abrir link no navegador externo")
            }
        }
        TextButton(onClick = returnToService) { Text("Voltar para $service") }
    }
}

@Composable
private fun AccessPanel(title: String, detail: String, action: String, open: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(detail, color = Muted, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = open) { Text(action) }
        }
    }
}

@Composable
private fun AccountPanel(
    tabs: List<AccountTab>,
    selectedId: String?,
    supportsProfiles: Boolean,
    modifier: Modifier,
    close: () -> Unit,
    editEmails: () -> Unit,
    openChrome: () -> Unit,
    select: (AccountTab) -> Unit
) {
    val provider = tabs.firstOrNull { it.id == selectedId }?.provider
    val grouped = remember(tabs, provider) {
        tabs.groupBy(AccountTab::provider).entries.sortedBy { it.key != provider }
    }
    var options by remember { mutableStateOf(false) }
    Appear(modifier.fillMaxWidth().heightIn(max = 300.dp)) {
        Surface(
            color = Panel, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (provider == Provider.CHATGPT) "Contas do ChatGPT" else "Contas das abas",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Box {
                        IconButton(onClick = { options = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Opções de contas")
                        }
                        DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                            DropdownMenuItem(text = { Text("E-mails salvos") }, onClick = {
                                options = false
                                editEmails()
                            })
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Abrir ChatGPT no Chrome")
                                        Text("Usa a sessão do Chrome", style = MaterialTheme.typography.bodySmall)
                                    }
                                },
                                onClick = {
                                    options = false
                                    openChrome()
                                }
                            )
                        }
                    }
                    IconButton(onClick = close) {
                        Icon(Icons.Default.Close, contentDescription = "Fechar contas")
                    }
                }
                LazyColumn(
                    Modifier.weight(1f, fill = false).selectableGroup(),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    grouped.forEach { (service, accounts) ->
                        if (service != Provider.CHATGPT || provider != Provider.CHATGPT) {
                            item(key = service.name) {
                                Text(
                                    service.title, color = Periwinkle,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                                )
                            }
                        }
                        items(accounts, key = { it.id }) { account ->
                            val active = account.id == selectedId
                            val detail = when {
                                account.provider.embeddedHosts.isEmpty() -> "Navegador do Android"
                                !account.usesInternalBrowser(supportsProfiles) -> "Requer WebView atualizada"
                                account.email != null -> account.email
                                else -> "Perfil independente"
                            }
                            HorizontalDivider(color = Line)
                            Row(
                                Modifier.fillMaxWidth().selectable(active, role = Role.Tab, onClick = { select(account) })
                                    .heightIn(min = 52.dp).padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(shape = RoundedCornerShape(9.dp), color = Selected) {
                                    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                        Text(account.label.take(2).uppercase(), color = Lavender,
                                            style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(account.label, style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (active) {
                                    Surface(shape = RoundedCornerShape(12.dp), color = Selected) {
                                        Text("Ativa", Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                            color = Lavender, style = MaterialTheme.typography.labelSmall)
                                    }
                                } else {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null,
                                        modifier = Modifier.size(15.dp).rotate(180f), tint = Muted)
                                }
                            }
                        }
                    }
                }
            }
    }
    }
}

@Composable
private fun NewTabDialog(
    initialProvider: Provider,
    tabs: List<AccountTab>,
    savedEmails: List<String>,
    supportsProfiles: Boolean,
    dismiss: () -> Unit,
    add: (AccountTab) -> Unit
) {
    var provider by rememberSaveable { mutableStateOf(initialProvider) }
    var label by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var emailDraft by rememberSaveable { mutableStateOf("") }
    var showEmails by remember { mutableStateOf(false) }
    val email = webEmailOrNull(emailDraft)
    val validEmail = emailDraft.isBlank() || email != null
    val internalProvider = provider.embeddedHosts.isNotEmpty()
    val home = if (provider == Provider.CUSTOM) httpsUri(address.trim())?.toString() else provider.home
    val baseLabel = if (provider == Provider.CUSTOM) home?.let { httpsUri(it)?.host } ?: provider.title else provider.title
    val suggestedLabel = nextAccountLabel(label.trim().ifBlank { baseLabel }, tabs)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Nova aba") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Provider.entries.forEach { option ->
                        FilterChip(selected = provider == option, onClick = { provider = option }, label = { Text(option.title) })
                    }
                }
                OutlinedTextField(
                    label, { label = it.take(48) }, label = { Text("Apelido (opcional)") },
                    placeholder = { Text(nextAccountLabel(baseLabel, tabs)) }, singleLine = true
                )
                if (label.isNotBlank() && label.trim() != suggestedLabel) {
                    Text("Esse apelido já existe. A nova aba será “$suggestedLabel”.", style = MaterialTheme.typography.bodySmall)
                }
                if (provider == Provider.CUSTOM) {
                    OutlinedTextField(address, { address = it }, label = { Text("Endereço HTTPS") },
                        singleLine = true, isError = address.isNotBlank() && home == null)
                }
                OutlinedTextField(
                    emailDraft, { emailDraft = it.take(254) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("E-mail da conta (opcional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true, isError = !validEmail
                )
                if (savedEmails.isNotEmpty()) {
                    Box {
                        TextButton(onClick = { showEmails = true }) { Text("Escolher e-mail salvo") }
                        DropdownMenu(expanded = showEmails, onDismissRequest = { showEmails = false }) {
                            savedEmails.forEach { saved ->
                                DropdownMenuItem(
                                    text = { Text(saved, maxLines = 2) },
                                    onClick = {
                                        emailDraft = saved
                                        showEmails = false
                                    }
                                )
                            }
                        }
                    }
                }
                Text("O e-mail identifica a aba. Entre pelo site do serviço.",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
                Text(
                    when {
                        !internalProvider -> "Este serviço abre pelo navegador do Android."
                        supportsProfiles -> "Cada aba guarda uma sessão própria dentro do laCreme."
                        else -> "Atualize o Android System WebView para usar contas separadas."
                    },
                    style = MaterialTheme.typography.bodySmall, color = Muted
                )
            }
        },
        confirmButton = {
            TextButton(enabled = home != null && validEmail, onClick = {
                val url = home ?: return@TextButton
                val savedAddress = email?.let { entered ->
                    savedEmails.firstOrNull { it.equals(entered, ignoreCase = true) } ?: entered
                }
                add(newTab(provider, suggestedLabel, url, savedAddress))
            }) { Text("Adicionar") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun SavedWebEmailDialog(
    emails: List<String>,
    close: () -> Unit,
    add: (String) -> Unit,
    remove: (String) -> Unit
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val email = webEmailOrNull(draft)
    AlertDialog(
        onDismissRequest = close,
        title = { Text("E-mails salvos") },
        text = {
            Column {
                OutlinedTextField(
                    draft, { draft = it.take(254) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Novo e-mail") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    isError = draft.isNotBlank() && email == null
                )
                TextButton(enabled = email != null, onClick = {
                    email?.let(add)
                    draft = ""
                }) { Text("Salvar e-mail") }
                LazyColumn(Modifier.heightIn(max = 200.dp)) {
                    items(emails, key = { it }) { saved ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(saved, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { remove(saved) }) { Text("Remover") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Fechar") } }
    )
}
