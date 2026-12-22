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
import androidx.compose.foundation.border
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
            val projects = projectStore.portableProjects()
            val skills = chat.skills.snapshot().takeIf { it.custom.isNotEmpty() || it.activations.isNotEmpty() }
            val projectIds = projects.map { it.id }.toSet()
            val workflows = chat.workflows.snapshot().let { all -> WorkflowLibraryState(all.definitions.filter { it.projectId in projectIds }) }
                .takeIf { it.definitions.isNotEmpty() }
            val snapshot = PortableBackup(projects, tabs, assigned, brainStore.bundle(),
                brainStore.spaceLinks(projects.map { it.id }), skills, workflows)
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
            val bindings = projectStore.projectBindings(snapshot.projects)
            val spaces = try { brainStore.restoreSpaces(snapshot.spaces, bindings) } catch (failure: Exception) {
                withContext(Dispatchers.Main) { chat.refreshProjects(); employees = workspaceStore.employees() }
                throw IllegalStateException("Projetos, abas, equipe e memória foram processados. Resumos e vínculos não foram restaurados: ${failure.message}", failure)
            }
            val skills = snapshot.skills?.let { incoming ->
                try { chat.skills.restore(incoming, bindings) } catch (failure: Exception) {
                    withContext(Dispatchers.Main) { chat.refreshProjects(); employees = workspaceStore.employees() }
                    throw IllegalStateException("Projetos, memória e vínculos foram processados. As skills não foram restauradas: ${failure.message}", failure)
                }
            }
            // 0.7.8 · Fluxos: vínculos conferidos, gatilhos desligados e nenhuma execução retomada sozinha.
            val flows = snapshot.workflows?.let { incoming ->
                try { withContext(Dispatchers.Main) { chat.workflows.restore(incoming, bindings) } } catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) {
                    withContext(Dispatchers.Main) { chat.refreshProjects(); employees = workspaceStore.employees() }
                    throw IllegalStateException("Projetos, memória, vínculos e skills foram processados. Os fluxos não foram restaurados: ${failure.message}", failure)
                }
            }
            withContext(Dispatchers.Main) {
                chat.refreshProjects()
                employees = workspaceStore.employees()
                val skipped = snapshot.employees.size - restored.employeesAdded
                backupMessage = "$projects projeto(s), ${restored.tabsAdded} aba(s) e ${restored.employeesAdded} funcionário(s) adicionados." +
                    if (skipped == 0) "" else " $skipped funcionário(s) já existiam ou estavam sem vínculo seguro."
                if (memory != null) backupMessage = backupMessage.orEmpty() + " Memória mesclada."
                if (snapshot.spaces.isNotEmpty()) backupMessage = backupMessage.orEmpty() +
                    " Resumos e vínculos: ${spaces.spaces} restaurado(s), ${spaces.keptLocal} mantido(s) no aparelho" +
                    (if (spaces.droppedLinks > 0) ", ${spaces.droppedLinks} vínculo(s) sem registro ignorado(s)." else ".")
                skills?.let { backupMessage = backupMessage.orEmpty() + " " + it.summary() }
                flows?.let { backupMessage = backupMessage.orEmpty() + " " + it.summary() }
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
        // 0.8.0 · Volta ao app: reconcilia retornos e horários uma vez (sem rede, sem envio, sem abrir abas).
        if (::chat.isInitialized) chat.workflows.resume()
        // 0.8.3 · App visível: o Termux só é acionado assim; tarefas do Codex são revalidadas (sessão, canal, destino).
        if (::chat.isInitialized) chat.codex.foreground()
    }

    override fun onStop() {
        chat.saveDraft()
        chat.workflows.background()
        chat.codex.background()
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
    var hubOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    val drawerGesture = remember { DrawerGesture() }
    var manageThreads by rememberSaveable { mutableStateOf(false) }
    var intelligenceOpen by rememberSaveable { mutableStateOf(false) }
    var intelligenceLocal by rememberSaveable { mutableStateOf(false) }
    var genesisOpen by rememberSaveable { mutableStateOf(false) }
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
    var memoryFocus by remember { mutableStateOf<String?>(null) }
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
    // Ferramentas pedidas pelo modelo (Gemini/OpenRouter) usam o mesmo retrato e os mesmos efeitos com aprovação.
    DisposableEffect(chat, queue, brain) {
        chat.toolWorld = { buildToolWorld(workspace, browser, chat, media, queue, brain) }
        chat.toolEffects = { result -> applyToolEffect(result, chat, queue, brain, taskCandidates) }
        chat.skills.candidates = taskCandidates
        onDispose { chat.toolWorld = null; chat.toolEffects = null; chat.skills.candidates = null }
    }
    // 0.7.6 · SKILL.md: leitura local com limite e prévia obrigatória; exportação no formato canônico.
    val skillImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                chat.skills.pendingImport = withContext(Dispatchers.IO) {
                    val resolver = appContext.contentResolver
                    val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "SKILL.md"
                    val bytes = checkNotNull(resolver.openInputStream(uri)) { "O Android não abriu o arquivo." }.use { readBrainBytes(it, MaxSkillBytes) }
                    val text = try {
                        Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                    } catch (_: java.nio.charset.CharacterCodingException) { throw IllegalArgumentException("O arquivo não é texto UTF-8.") }
                    name to text
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { chat.skills.message = error.message ?: "Não foi possível ler o arquivo." }
        }
    }
    var skillExporting by remember { mutableStateOf<SkillDefinition?>(null) }
    val skillExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val skill = skillExporting
        skillExporting = null
        if (uri != null && skill != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(appContext.contentResolver.openOutputStream(uri, "wt")) { "O Android não abriu o destino." }
                        .use { it.write(renderSkillMarkdown(skill).toByteArray()) }
                }
                chat.skills.message = "Skill ${skill.title} exportada."
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { chat.skills.message = error.message ?: "Não foi possível exportar." }
        }
    }
    val webWorkers = employees.mapNotNull { member ->
        val tab = workspace.tabs().find { it.id == member.link.target } ?: return@mapNotNull null
        if (member.link.kind != OfficeKind.WEB || !member.enabled || OfficePermission.OFFICE_TEXT !in member.permissions ||
            !tab.usesInternalBrowser(browser.supportsProfiles) ||
            OfficeCapability.WEB_CONVERSATION !in officeWebSource(tab, false).capabilities) null
        else MemoryWebWorker(member.id, tab.id, member.name)
    }
    val selectSection: (WorkspaceSection) -> Unit = { next ->
        if (section != next && memoryCommand == null && !brain.changing086.value) {
            if (section == WorkspaceSection.MEMORY) chat.afterMemoryR4()
            if (section == WorkspaceSection.HELENA) chat.codex.clearDestination()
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
    // 0.8.0 · Personal OS: Hoje, retomada pelo ID e destino ausente explicado.
    val personalOs = chat.personalOs
    LaunchedEffect(personalOs) { personalOs.start() }
    var osNotice by remember { mutableStateOf<String?>(null) }
    var osMissing by remember { mutableStateOf<OsRef?>(null) }
    val showToday = { hubOpen = false; settingsOpen = false; activitiesOpen = false; selectSection(WorkspaceSection.TODAY) }
    // Resposta local às perguntas de continuidade: registros e fontes clicáveis; ambiguidade vira escolha de espaço.
    val answerContinuity: (String, OsAsk) -> Unit = { prompt, ask ->
        if (memoryCommand == null && !chat.busy && chat.progress == null && !chat.connectionBusy && !chat.importing && !chat.routing)
            memoryCommand = scope.launch {
                try {
                    val answer = personalOs.answer(ask)
                    chat.recordMemoryAction(prompt, answer.text,
                        answer.sources.map { it.asChatSource() } + answer.choices.map { it.asChatSource(ask.question) }, "Personal OS · registros locais")
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (failure: Exception) { chat.recordMemoryAction(prompt, failure.message ?: "Não consegui ler os registros locais.") }
                finally { memoryCommand = null }
            }
    }
    val openOs: (OsRef) -> Unit = open@{ ref ->
        if (!personalOs.exists(ref)) { osMissing = ref; return@open }
        personalOs.remember(ref)
        osNotice = null
        // Troca explícita de espaço: o motivo aparece se a Helena estiver ocupada; nada muda nesse caso.
        fun enter(thread: String? = null): Boolean {
            val issue = chat.switchSpace(ref.projectId, thread)
            if (issue != null) osNotice = issue
            return chat.project?.id == ref.projectId
        }
        hubOpen = false; settingsOpen = false; activitiesOpen = false
        when (ref.kind) {
            OsRefKind.PROJECT -> if (enter()) {
                showChat()
                // Escolha feita numa resposta ambígua: a mesma pergunta, agora só com os registros do espaço escolhido.
                OsQuestion.entries.firstOrNull { it.name == ref.extra }?.let { q ->
                    val title = chat.project?.title.orEmpty()
                    answerContinuity(when (q) { OsQuestion.WHERE -> "Onde parei em $title?"; OsQuestion.NEEDS -> "O que precisa de mim em $title?"
                        OsQuestion.NEXT -> "Qual é o próximo passo em $title?" }, OsAsk(q, null))
                }
            }
            OsRefKind.THREAD -> if (enter(ref.id)) showChat()
            OsRefKind.TASK -> openTasks(false, "", ref.id)
            OsRefKind.FLOW -> if (enter()) { chat.workflows.open(WorkflowScreen.Run(ref.id)); selectSection(WorkspaceSection.PROJECTS) }
            OsRefKind.SKILL -> if (enter()) { chat.skills.focus = ref.id; selectSection(WorkspaceSection.PROJECTS) }
            OsRefKind.PROPOSAL -> if (enter()) { chat.integrations.visible = true; selectSection(WorkspaceSection.PROJECTS) }
            OsRefKind.SUGGESTION -> if (enter()) {
                val suggestion = chat.workflows.suggestions.firstOrNull { it.id == ref.id }
                if (suggestion != null) {
                    chat.workflows.open(WorkflowScreen.Preview(suggestion.definitionId, WorkflowOrigin.SUGGESTION, suggestion.event))
                    selectSection(WorkspaceSection.PROJECTS)
                }
            }
        }
    }
    val currentDestination = when {
        hubOpen || settingsOpen || section == WorkspaceSection.PROJECTS || section == WorkspaceSection.MEMORY -> LaCremeDestination.MORE
        section == WorkspaceSection.TABS -> LaCremeDestination.TABS
        section == WorkspaceSection.TODAY -> LaCremeDestination.TODAY
        else -> LaCremeDestination.HELENA
    }
    val navigateTo: (LaCremeDestination) -> Unit = { destination ->
        activitiesOpen = false
        settingsOpen = false
        when (destination) {
            LaCremeDestination.HELENA -> { hubOpen = false; showChat() }
            LaCremeDestination.TODAY -> { hubOpen = false; selectSection(WorkspaceSection.TODAY) }
            LaCremeDestination.TABS -> { hubOpen = false; selectSection(WorkspaceSection.TABS) }
            LaCremeDestination.MORE -> { hubOpen = true }
        }
    }

    suspend fun planMediaRequest(prompt: String): PlannedMedia {
        val available = media.tabs()
        singleImagePlan(prompt, available, employees)?.let { return PlannedMedia(it) }
        val wan = requestsWan(prompt)
        if (available.size < if (wan) 1 else 2) {
            throw ApiFailure(if (wan) "Abra uma aba interna do ChatGPT para gerar a imagem."
                else "Escolha uma segunda aba interna para o vídeo ou peça explicitamente para usar o Wan.")
        }
        return chat.planImageVideo(prompt, available, wan)
    }

    BackHandler(enabled = section == WorkspaceSection.TODAY && !hubOpen && !settingsOpen && !activitiesOpen && !labOpen) { showChat() }
    BackHandler(enabled = (section == WorkspaceSection.PROJECTS || section == WorkspaceSection.MEMORY) && !hubOpen && !settingsOpen) {
        selectSection(if (workspace.showAssistant) WorkspaceSection.HELENA else WorkspaceSection.TABS)
        hubOpen = true
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime))) {
    Column(Modifier.fillMaxSize()) {
        if (media.working && section == WorkspaceSection.TABS) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(media.status.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { mediaTask?.cancel() }) { Text("Pausar") }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val runningCount = chat.activities.records.count { it.status == WorkStatus.RUNNING }
        val openActivities = {
            hubOpen = false
            settingsOpen = false
            activitiesOpen = true
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        val idleForSettings = !chat.busy && !chat.connectionBusy && !chat.importing
        val targets = LaCremeTargets(
            office = { hubOpen = false; settingsOpen = false; officeOpen = true },
            tasks = { hubOpen = false; settingsOpen = false; openTasks(false, "", null) },
            activities = openActivities,
            projects = { hubOpen = false; settingsOpen = false; selectSection(WorkspaceSection.PROJECTS) },
            memory = { hubOpen = false; settingsOpen = false; selectSection(WorkspaceSection.MEMORY) },
            review = { hubOpen = false; settingsOpen = false; openMemoryReview() },
            intelligence = { intelligenceLocal = false; intelligenceOpen = true },
            localModels = { intelligenceLocal = true; intelligenceOpen = true },
            genesis = { genesisOpen = true },
            lab = { hubOpen = false; settingsOpen = false; browser.trimViewsUnderPressure(); labOpen = true },
            backup = { hubOpen = false; settingsOpen = false; openBackup() },
            tabs = { hubOpen = false; settingsOpen = false; selectSection(WorkspaceSection.TABS) }
        )
        val counts = LaCremeCounts(
            employees = employees.count { it.enabled },
            openTasks = queue.tasks.count { it.state !in setOf(DelegationState.DONE, DelegationState.CANCELLED) },
            waitingTasks = queue.tasks.count { it.state == DelegationState.MANUAL },
            runningActivities = runningCount,
            projects = chat.projects.size,
            tabs = workspace.tabs().size,
            apis = chat.connected.size,
            localModel = chat.localModels.selected.title.takeIf { chat.localModels.enabled },
            localModelsAvailable = BuildConfig.LOCAL_MODELS,
            idle = idleForSettings
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            fun reportLabIssue(problem:String?) {
                if(problem!=null) android.widget.Toast.makeText(appContext,problem,android.widget.Toast.LENGTH_LONG).show()
            }
            if (activitiesOpen) ActivityCenter(chat.activities, queue.tasks, { activitiesOpen = false }, { row ->
                val id = row.id.substringAfter(':')
                when {
                    row.id.startsWith("model:") -> LocalModel.catalog.find { it.name == id }?.let(chat.localModels::download)
                    row.id.startsWith("lab:sequence:") -> reportLabIssue(startLabSequence(appContext, chat.localModels, row.id))
                    row.id.startsWith("lab:") -> LocalModel.catalog.find { it.name == id.substringBefore(':') }?.let {
                        reportLabIssue(startLab(appContext, chat.localModels, it, id.substringAfter(':', "").toIntOrNull(), resume = true))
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
            else if (settingsOpen) SettingsHub(laCremeSettings(counts, targets, BuildConfig.VERSION_NAME)) { settingsOpen = false }
            else if (hubOpen) MoreHub(laCremeHubItems(counts, targets), close = { hubOpen = false },
                openSettings = { hubOpen = false; settingsOpen = true })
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
                        it.projectId == chat.project?.id && chat.taskThreadOrNull(it.id) == chat.activeThread
                    }.take(3),
                    openTask = { openTasks(false, "", it) },
                    officeSettings = officeSettings,
                    clearOfficeSettings = { officeSettings = null },
                    newMedia = { mediaDialog = true },
                    mediaWorking = media.working || queue.busy || memoryCommand != null,
                    openDrawer = { drawerOpen = true },
                    // 0.8.1 · Arrastar da esquerda para a direita na conversa abre o mesmo histórico do ☰.
                    historySwipe = Modifier.historySwipe(drawerGesture,
                        enabled = !drawerOpen && !hubOpen && !settingsOpen && !activitiesOpen && !labOpen) { drawerOpen = it },
                    activityCount = runningCount,
                    openActivities = openActivities,
                    mediaAvailable = media.tabs().isNotEmpty(),
                    openSource = { id -> OsRef.decode(id)?.let(openOs) ?: run { memoryFocus = id; selectSection(WorkspaceSection.MEMORY) } },
                    todayNeeds = personalOs.needsHere,
                    openToday = showToday,
                    teamActivity = tasksInSpace(queue.tasks,chat.project?.id).mapNotNull { task ->
                        val route = task.current?.route ?: return@mapNotNull null
                        when (task.state) {
                            DelegationState.RUNNING -> route.name to "trabalhando"
                            DelegationState.MANUAL -> route.name to "aguardando você"
                            DelegationState.QUEUED -> if (task.current?.attempt == Attempt.RETRY) route.name to "pausa por limite" else null
                            else -> null
                        }
                    }.distinct().take(4),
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
                            exportMedia = exportMedia,
                            origin = "${chat.project?.id ?: "geral"}:${chat.activeThread}"
                        )
                    }
                ) { prompt ->
                    // 0.8.2 · Motor Central de Orquestração: escolha pendente, acompanhamento e pedidos de execução que a
                    // Helena planeja, distribui, acompanha e consolida. Conversa comum e perguntas seguem o caminho normal.
                    // 0.8.3 · Pedido ao Codex (prefixo ou seletor da conversa): prévia exata antes de qualquer envio.
                    if (codexFromChat(prompt, chat, scope)) return@HelenaChatScreen true
                    r4Inventory(prompt)?.let { kind ->
                        if (containsCredential(prompt)) chat.rejectSensitiveCommand()
                        else {
                            val result = when (kind) {
                                R4CodexInventory.AI -> {
                                    val local = buildToolWorld(workspace, browser, chat, media, queue, brain)
                                    "Configuração local · sem testar conexão ou cota.\n\n" + executorsOverview(Engine.entries.filter { it in chat.connected }.map { it.title },
                                        local.tabs, local.team, chat.localModels.selected.title.takeIf { chat.localModels.enabled })
                                }
                                R4CodexInventory.PROJECTS -> chat.projects.joinToString("\n") { "• ${it.title}" }
                                    .ifEmpty { "Nenhum projeto cadastrado." }
                                R4CodexInventory.TASKS -> "Escritório · ${chat.project?.title ?: "conversa geral"}\n" + queue.tasks.filter { it.projectId == chat.project?.id }
                                    .joinToString("\n") { "• ${it.state.title} · ${it.request.take(95)}" }
                                    .ifEmpty { "Nenhuma tarefa do escritório neste espaço." }
                            }
                            chat.recordMemoryAction(prompt, result, tool = "Inventário local · sem consulta externa")
                        }
                        return@HelenaChatScreen true
                    }
                    // 0.8.4.1 · 005 · Criar tarefa simples: prévia editável em Tarefas e registro local único ao confirmar.
                    simpleTaskRequest(prompt)?.let { request ->
                        if (containsCredential(prompt)) chat.rejectSensitiveCommand()
                        else {
                            val existing = existingOpenTask(queue.tasks, chat.project?.id, request)
                            if (existing != null) openTasks(false, "", existing.id) else openTasks(true, request, null)
                        }
                        return@HelenaChatScreen true
                    }
                    if (orchestrateFromChat(prompt, chat, scope)) return@HelenaChatScreen true
                    // 0.8.0 · "Onde parei?", "O que precisa de mim?", "Qual é o próximo passo?": resposta local com fontes
                    // clicáveis, sem provedor. Registros e sugestões ficam separados; ambiguidade pede seleção.
                    val continuity = personalQuestion(prompt)
                    if (continuity != null) {
                        if (containsCredential(prompt)) chat.rejectSensitiveCommand() else answerContinuity(prompt, continuity)
                        return@HelenaChatScreen true
                    }
                    // 0.7.4 · Motor de ferramentas: estado interno, delegação dirigida e memória antes do chat livre.
                    val world = buildToolWorld(workspace, browser, chat, media, queue, brain)
                    val state = stateIntent(prompt)
                    // 0.8.4.1 · 008 · Busca explícita em todos os projetos: local, com escopo dito na resposta.
                    globalSearchTerm(prompt)?.let { term ->
                        if (containsCredential(prompt)) chat.rejectSensitiveCommand()
                        else if (routeIdle0841(memoryCommand, chat, queue)) memoryCommand = scope.launch {
                            try {
                                val recall = brain.recall(term, null).copy(projectScoped = false)
                                chat.recordMemoryAction(prompt, memoryAnswer(recall).replaceFirst("_Escopo: memória geral._",
                                    "_Escopo: todos os projetos, só neste aparelho. Nada foi enviado a provedores._"),
                                    recallSources(recall), tool = "Segundo Cérebro · todos os projetos")
                            } finally { memoryCommand = null }
                        }
                        return@HelenaChatScreen true
                    }
                    // 0.8.4.1 · 007 · Pergunta sobre IAs/executores: resposta local separando API, aba, equipe e aparelho.
                    if (state == null && asksExecutors(prompt) && !containsCredential(prompt)) {
                        chat.recordMemoryAction(prompt, executorsOverview(
                            Engine.entries.filter { it in chat.connected }.map { it.title }, world.tabs, world.team,
                            chat.localModels.selected.title.takeIf { chat.localModels.enabled }?.let { "Helena Local · $it" }),
                            tool = "Estado da Helena · lido no aparelho")
                        return@HelenaChatScreen true
                    }
                    val directed = parseDelegation(prompt, knownWorkerNames(world))
                        ?.takeIf { singleImageRequest(prompt) == null && !requestsImageVideo(prompt) }
                    val toolCall = when {
                        state != null -> when (state.first) {
                            HelenaIntent.TEAM -> ToolCall(HelenaTools.ListTeam)
                            HelenaIntent.TEAM_READY -> ToolCall(HelenaTools.ListTeam, mapOf("filtro" to "disponiveis"))
                            HelenaIntent.CAPABILITIES -> ToolCall(HelenaTools.TeamCapabilities, mapOf("nome" to state.second))
                            HelenaIntent.TABS -> ToolCall(HelenaTools.ListTabs)
                            HelenaIntent.ACTIVITIES -> ToolCall(HelenaTools.ListActivities)
                            HelenaIntent.TASK_RESULT -> ToolCall(HelenaTools.TaskResult)
                            HelenaIntent.REORGANIZE -> ToolCall(HelenaTools.MemoryReorganize)
                        }
                        directed != null && (directed.target == null || explicitDelegation(prompt) ||
                            resolveMember(directed.target, world) != TargetMatch.Missing) ->
                            ToolCall(HelenaTools.Delegate, buildMap {
                                put("pedido", directed.task)
                                directed.target?.let { put("funcionario", it) }
                            })
                        else -> null
                    }
                    val routeIdle = memoryCommand == null && !chat.busy && chat.progress == null && !chat.connectionBusy &&
                        !chat.importing && !queue.busy && !chat.routing
                    if (toolCall != null) {
                        if (containsCredential(prompt)) chat.rejectSensitiveCommand()
                        else if (routeIdle) memoryCommand = scope.launch {
                            try { runToolRequest(prompt, toolCall, world, chat, queue, brain, taskCandidates) }
                            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (failure: Exception) { chat.recordMemoryAction(prompt, failure.message ?: "A ferramenta não pôde ser executada.") }
                            finally { memoryCommand = null }
                        }
                        true
                    } else run {
                    val delegated = directedWebText(prompt, employees, workspace.tabs()) ?: delegatedRequest(prompt) ?: directOfficeRequest(prompt)?.takeIf { request ->
                        employees.any { sameOfficeName(it.name, request.target) || normalizedLabel(it.id) == request.target } ||
                            Engine.entries.any { normalizedLabel(it.title) == request.target }
                    }?.let { prompt.trim() } ?: teamOrder(prompt)
                    val memory = memoryIntent(prompt)
                    val lookup=queryMemory(prompt)
                    if(lookup!=null){
                        if(containsCredential(prompt)) chat.rejectSensitiveCommand()
                        else if(routeIdle) memoryCommand=scope.launch {
                            try { chat.answerFromMemory(prompt, MemoryAsk(lookup, true)) }
                            finally {memoryCommand=null}
                        }
                        true
                    } else if (memory != null) {
                        if (containsCredential(prompt)) chat.rejectSensitiveCommand()
                        else if (memoryCommand == null && !chat.busy && chat.progress == null && !chat.connectionBusy && !chat.importing) {
                            val previous = chat.entries.lastOrNull { !it.summary && it.engine == null && it.localModel == null }?.text
                            memoryCommand = scope.launch {
                                try {
                                    val message = withContext(Dispatchers.IO) { brain.reviewCommand(memory, previous, prompt, chat.project?.id) }
                                    chat.recordMemoryAction(prompt, message)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    chat.recordMemoryAction(prompt, failure.message ?: "A proposta não pôde ser preparada.")
                                } finally { memoryCommand = null }
                            }
                        }
                        true
                    } else if (delegated != null && singleImageRequest(prompt) == null) {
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
                                chat.recordTabAction("O que a imagem deve mostrar? Complete o pedido para a aba “${imageRequest.first}”.")
                                chat.updateDraft("Na aba ${imageRequest.first}, gere uma imagem ")
                            } else if (media.hasPendingTask) {
                                chat.recordTabAction("Retome ou encerre a tarefa aberta antes de iniciar outra.")
                            } else {
                                val request = prompt.trim()
                                if (imageRequest != null) {
                                    try {
                                        val plan = checkNotNull(singleImagePlan(request, media.tabs(), employees))
                                        chat.recordTabAction("Vou abrir a aba indicada para enviar o pedido de imagem.")
                                        mediaTask = scope.launch { media.start(plan, openMediaTab, showChat) }
                                    } catch (failure: ApiFailure) {
                                        chat.recordTabAction(failure.message ?: "Confira a aba e as permissões.")
                                    }
                                } else {
                                    chat.recordTabAction("Vou preparar o fluxo Imagem → Vídeo.")
                                    mediaTask = scope.launch {
                                        media.startRequest(request, ::planMediaRequest, openMediaTab, showChat)
                                    }
                                }
                            }
                        }
                        true
                    } else if (requestsSessionCheck(prompt)) {
                        verifySessions(prompt)
                        true
                    } else if (openTabFromChat(prompt, workspace, chat) { selectSection(WorkspaceSection.TABS) }) true
                    else {
                        // Chat livre: antes, confere se é pergunta à memória e se a frase diverge de uma decisão aprovada.
                        if (routeIdle) {
                            chat.routing = true
                            memoryCommand = scope.launch {
                                try {
                                    val graph = withContext(Dispatchers.IO) { runCatching { brain.scopedGraph(chat.project?.id) }.getOrNull() }
                                    val ask = graph?.let { memoryQuestion(prompt, it) }
                                    if (ask?.explicit == true && !containsCredential(prompt)) {
                                        chat.answerFromMemory(prompt, ask)
                                    } else {
                                        if (graph != null && looksLikeDecision(prompt) && !containsCredential(prompt)) {
                                            val (found, staged) = withContext(Dispatchers.IO) {
                                                runCatching { brain.stageDivergence(prompt, chat.project?.id) }.getOrDefault(emptyList<Divergence>() to false)
                                            }
                                            if (found.isNotEmpty()) chat.queueNotice(divergenceNotice(found, staged))
                                        }
                                        chat.routing = false
                                        if (chat.draft.trim() == prompt.trim()) {
                                            if (chat.connected.isEmpty() && !chat.localModels.enabled) chat.needsConnection = true
                                            else chat.submit()
                                        }
                                    }
                                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                catch (_: Exception) { if (chat.draft.trim() == prompt.trim()) chat.submit() }
                                finally {
                                    chat.routing = false
                                    memoryCommand = null
                                    chat.flushNotices()
                                }
                            }
                        }
                        true
                    }
                    }
                }
                WorkspaceSection.TODAY -> TodayScreen(
                    TodayState(personalOs.today, personalOs.general || chat.project == null, chat.project != null,
                        chat.project?.title ?: OsGeneralTitle,
                        chat.threadTitle.ifBlank { "Conversa anterior" },
                        chat.mode.title + if (chat.mode == RouteMode.AUTO && chat.localModels.enabled) " · ${chat.localModels.selected.title}" else "",
                        when {
                            chat.busy || chat.routing -> "A Helena está respondendo; trocar de espaço fica bloqueado até terminar."
                            chat.connected.isEmpty() && !chat.localModels.enabled -> "Sem inteligência configurada: perguntas de continuidade e Hoje funcionam; o chat livre não."
                            else -> null
                        },
                        osNotice ?: personalOs.message, System.currentTimeMillis()),
                    openMenu = { drawerOpen = true },
                    openItem = { openOs(it.ref) },
                    chooseGeneral = { personalOs.chooseGeneral(it) },
                    openChat = showChat,
                    openTabs = { selectSection(WorkspaceSection.TABS) },
                    openProjects = { selectSection(WorkspaceSection.PROJECTS) },
                    ask = { question ->
                        showChat()
                        personalQuestion(question)?.let { answerContinuity(question, it) }
                    }
                )
                WorkspaceSection.TABS -> WebTabs(
                    workspace, browser, expandedBrowser, requestedTab,
                    chat = chat,
                    openApi = { intelligenceLocal = false; intelligenceOpen = true },
                    returnProject = { id ->
                        val error = chat.switchSpace(id)
                        if (error == null) { expandedBrowser = false; selectSection(WorkspaceSection.PROJECTS) }
                        else android.widget.Toast.makeText(appContext,error,android.widget.Toast.LENGTH_LONG).show()
                    },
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
                    memoryReview, { memoryReview = false }, webWorkers, { brainWeb = it },
                    onProjectsChanged = chat::afterMemoryR4, openNode = memoryFocus, consumeNode = { memoryFocus = null }) { project ->
                    if (!chat.busy && !chat.importing && chat.progress == null) {
                        chat.selectProject(project)
                        showChat()
                    }
                }
                WorkspaceSection.PROJECTS -> ProjectDesk(
                    chat, { showChat();pickProject() }, openBackup,
                    !chat.busy && !chat.importing && !media.working && !queue.busy,
                    { id -> memoryFocus=id; selectSection(WorkspaceSection.MEMORY) },
                    { id -> openTasks(id==null,"",id) }, { showChat() },
                    pickSkill = { skillImport.launch(arrayOf("text/markdown", "text/plain", "application/octet-stream")) },
                    exportSkill = { skill -> skillExporting = skill; skillExport.launch("SKILL-${skillSlug(skill.name)}.md") }
                )
            }
        }
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!expandedBrowser && !keyboardVisible && !labOpen) {
            // 0.8.1 · Tocar em Helena na barra é uma intenção própria: abre um composer novo no espaço ativo.
            // Restauração (ícone, recentes, desbloqueio, recriação) e aberturas por ID continuam usando navigateTo/showChat.
            LaCremeNavBar(currentDestination, tabsEnabled = !chat.checkingTabs, activityRunning = runningCount > 0,
                todayNeeds = personalOs.needsHere, select = { destination ->
                    navigateTo(destination)
                    if (destination == LaCremeDestination.HELENA) chat.startFreshChat()?.let { reason ->
                        android.widget.Toast.makeText(appContext, reason, android.widget.Toast.LENGTH_LONG).show()
                    }
                })
        }
    }
    ConversationDrawer(
        visible = drawerOpen, chat = chat, gesture = drawerGesture, setVisible = { drawerOpen = it },
        openHelena = { navigateTo(LaCremeDestination.HELENA) },
        openProjects = { hubOpen = false; settingsOpen = false; selectSection(WorkspaceSection.PROJECTS) },
        manage = { manageThreads = true },
        newChat = { navigateTo(LaCremeDestination.HELENA); chat.startFreshChat()?.let { reason ->
            android.widget.Toast.makeText(appContext, reason, android.widget.Toast.LENGTH_LONG).show() } }
    )
    osMissing?.let { ref ->
        // 0.8.0 · O registro sumiu (apagado, restaurado sem ele, projeto removido): explica e deixa escolher outro destino.
        AlertDialog(onDismissRequest = { osMissing = null },
            title = { Text("Registro não encontrado") },
            text = { Text("${ref.kind.title} não existe mais neste aparelho (pode ter sido apagado, cancelado ou restaurado sem ele). " +
                "Nada foi criado no lugar. Escolha outro destino.") },
            confirmButton = { TextButton(onClick = { osMissing = null; showToday() }) { Text("Ver Hoje") } },
            dismissButton = {
                Row {
                    if (ref.projectId != null && chat.projects.any { it.id == ref.projectId })
                        TextButton(onClick = { osMissing = null; if (chat.switchSpace(ref.projectId) == null) selectSection(WorkspaceSection.PROJECTS) }) { Text("Abrir o projeto") }
                    TextButton(onClick = { osMissing = null; showChat() }) { Text("Conversa atual") }
                }
            })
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
        LaunchedEffect(browser, employees.map { it.link }) {
            val linked = employees.filter { it.link.kind == OfficeKind.WEB }.map { it.link.target }.toSet()
            tabs.filter { it.id in linked }.forEach { browser.probeOpenTab(it) }
        }
        val mediaTabIds = media.tabs().map(AccountTab::id).toSet()
        val sources = tabs.map { officeWebSource(it, it.id in mediaTabIds) } +
            chat.connected.sortedBy { it.title }.map(::officeApiSource) +
            chat.localModels.installed.sortedBy { it.title }.map(::officeLocalSource)
        val officeSnapshot = withTaskActivity(delegationCandidates(employees, tabs, browser, chat, media, queue.tasks), queue.tasks)
        val officeStatus = officeSnapshot.associate { it.employee.id to it.status }
        OfficePanel(
            employees, sources, { member ->
                officeStatus[member.id] ?: run {
                    val base = currentOfficeStatus(member, tabsById, browser, chat, media)
                    val activity = delegationActivity(queue.tasks, member.id)
                    if (base.activity == OfficeActivity.IDLE && activity != OfficeActivity.IDLE) base.copy(activity = activity) else base
                }
            },
            readyIds = readyEmployeeIds(teamMembers(officeSnapshot, employees, tabs)),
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
    if (manageThreads) HelenaThreadHistory(chat) { manageThreads = false }
    if (intelligenceOpen) ConnectionsDialog(chat, browser,
        if (intelligenceLocal) OfficeLink(OfficeKind.LOCAL, LocalModel.LFM.name) else null) {
        intelligenceOpen = false
        intelligenceLocal = false
    }
    if (genesisOpen) GenesisScreen(chat.genesis) { genesisOpen = false }
    if (mediaDialog) {
        ImageVideoDialog(media.tabs(), dismiss = { mediaDialog = false },manualStart={ plan ->
            mediaDialog=false
            mediaTask=scope.launch {media.manual(plan,importImage)}
        }) { plan ->
            mediaDialog = false
            mediaTask = scope.launch { media.start(plan, openMediaTab, showChat) }
        }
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
    chat: HelenaChat,
    openApi: () -> Unit,
    returnProject: (String) -> Unit,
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
    var switcherOpen by rememberSaveable { mutableStateOf(false) }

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
            // 0.8.1 · Cabeçalho compacto: conta e domínio da aba atual, contador que abre o seletor e nova aba.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(onClick = { if (tabs.isNotEmpty()) switcherOpen = true }, shape = RoundedCornerShape(18.dp), color = Panel,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(if (selected != null) Lavender else Muted))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(selected?.let { tabTitle(it) } ?: "Nenhuma aba aberta", style = MaterialTheme.typography.titleSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            selected?.let { Text(tabDomain(it), style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1,
                                overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
                if (tabs.isNotEmpty()) IconButton(onClick = { switcherOpen = true }) {
                    Box(Modifier.size(26.dp).border(2.dp, Lavender, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        Text("${tabs.size}", style = MaterialTheme.typography.labelMedium, color = Lavender)
                    }
                }
                IconButton(onClick = { accountListOpen = !accountListOpen }) {
                    Icon(Icons.Outlined.ManageAccounts, contentDescription = "Contas das abas", tint = if (accountListOpen) Lavender else Muted)
                }
                IconButton(onClick = { accountListOpen = false; creating = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Nova aba", tint = Lavender)
                }
            }
        }
        if (switcherOpen) AlertDialog(onDismissRequest = { switcherOpen = false },
            title = { Text(if (tabs.size == 1) "1 aba" else "${tabs.size} abas") },
            text = {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    items(tabs, key = { it.id }) { tab ->
                        val active = tab.id == selectedId
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (active) Selected else Color.Transparent)
                            .selectable(active, role = Role.Tab, onClick = { selectAccount(tab.id); accountListOpen = false; switcherOpen = false })
                            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(if (active) Lavender else Line))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tabTitle(tab), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (active) Lavender else Ink)
                                Text(tabDomain(tab), style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { switcherOpen = false; accountListOpen = false; creating = true }) { Text("Nova aba") } },
            dismissButton = { TextButton(onClick = { switcherOpen = false }) { Text("Fechar") } })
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
                            selected.originProject?.let { id ->
                                chat.projects.find { it.id == id }?.let { origin ->
                                    DropdownMenuItem(text = { Text("Voltar a " + origin.title) }, onClick = {
                                        menuOpen = false
                                        returnProject(id)
                                    })
                                }
                            }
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
                            if (status.federatedHost == null && status.host != null) status.notice?.let { notice ->
                                Text(
                                    notice, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    color = Muted, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (status.federatedHost != null) {
                                // 002 · Três respostas diretas: suporte interno, onde fica a sessão e a alternativa.
                                val guide = federatedGuide(status.federatedHost, selected.provider.title)
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(guide.support, style = MaterialTheme.typography.bodyMedium)
                                    Text(guide.session, color = Muted, style = MaterialTheme.typography.bodySmall)
                                    Text(guide.alternative, color = Muted, style = MaterialTheme.typography.bodySmall)
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    TextButton(onClick = { browser.returnToService(selected) }) { Text("Voltar à aba") }
                                    TextButton(onClick = { browser.openProviderInBrowser(selected) }) {
                                        Text("Abrir no navegador do aparelho")
                                    }
                                }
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
                                // 003 · Área vazia nunca fica muda: carregamento, retorno do login ou página interrompida
                                // aparecem na hora, com recarregar depois de alguns segundos.
                                val waiting = status.signInRecovery != null || status.loading ||
                                    (status.notice != null && status.host == null && status.federatedHost == null)
                                if (waiting) Surface(Modifier.matchParentSize(), color = Night) {
                                    var slow by remember(selected.id, status.host, status.loading) { mutableStateOf(false) }
                                    LaunchedEffect(selected.id, status.host, status.loading) { kotlinx.coroutines.delay(12_000); slow = true }
                                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        val interrupted = !status.loading && status.signInRecovery == null
                                        if (!interrupted && status.signInRecovery != SignInRecovery.FAILED)
                                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.height(12.dp))
                                        Text(when {
                                            status.signInRecovery == SignInRecovery.FAILED -> "O retorno do login não terminou."
                                            status.signInRecovery != null -> "Voltando para ${selected.label}…"
                                            interrupted -> status.notice.orEmpty()
                                            else -> "Carregando ${status.host ?: selected.host}…"
                                        }, color = Muted, style = MaterialTheme.typography.bodyMedium)
                                        if (slow || interrupted) TextButton(onClick = { browser.reload(selected) }) { Text("Recarregar") }
                                    }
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
                } else if (selected.allowedHosts.isEmpty()) {
                    AccessPanel(
                        selected.label,
                        "Este endereço não pode abrir internamente com segurança. A aba foi preservada; confira o endereço ou abra voluntariamente no navegador do Android.",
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
            gemini = geminiOptions(Engine.GEMINI in chat.connected, chat.intelligence.geminiFreeConfirmed),
            openApi = { creating = false; openApi() },
            openGemini = { creating = false; browser.openInBrowser(Provider.GEMINI.home) },
            initialProvider = selected?.provider ?: Provider.CHATGPT,
            tabs = tabs,
            savedEmails = savedEmails,
            supportsProfiles = browser.supportsProfiles,
            dismiss = { creating = false },
            add = { created ->
                val tab = created.copy(originProject = chat.project?.id)
                tabs = tabs + tab
                tab.email?.let { savedEmails = savedEmails.withWebEmail(it) }
                selectAccount(tab.id, emails = savedEmails)
                if (tab.usesInternalBrowser(browser.supportsProfiles)) browser.startInternalLogin(tab)
                creating = false
            }
        )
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
                                account.allowedHosts.isEmpty() -> "Endereço não interno"
                                !account.usesInternalBrowser(supportsProfiles) -> "Requer WebView atualizada"
                                account.email != null -> "${account.host} • ${account.email}"
                                else -> "${account.host} • Perfil independente"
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
    gemini: List<GeminiOption>,
    openGemini: () -> Unit,
    openApi: () -> Unit,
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
    val home = if (provider == Provider.CUSTOM) customTabAddress(address) else provider.home
    val internalProvider = provider != Provider.CUSTOM || home != null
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
                Visual085ProviderPicker(provider) { provider = it }
                if (provider == Provider.GEMINI) {
                    for (option in gemini) {
                        when (option.access) {
                            GeminiAccess.TAB_NO_LOGIN -> Text("Criar aba isolada", style = MaterialTheme.typography.titleSmall)
                            GeminiAccess.BROWSER_ACCOUNT -> TextButton(onClick = openGemini) { Text(option.title) }
                            GeminiAccess.HELENA_API -> TextButton(onClick = openApi) { Text("Configurar API da Helena") }
                        }
                        Text(option.detail, style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                }
                OutlinedTextField(
                    label, { label = it.take(48) }, label = { Text("Apelido (opcional)") },
                    placeholder = { Text(nextAccountLabel(baseLabel, tabs)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (label.isNotBlank() && label.trim() != suggestedLabel) {
                    Text("Esse apelido já existe. A nova aba será “$suggestedLabel”.", style = MaterialTheme.typography.bodySmall)
                }
                if (provider == Provider.CUSTOM) {
                    OutlinedTextField(
                        address, { address = it.take(2048) }, label = { Text("Endereço HTTPS") },
                        placeholder = { Text("https://exemplo.com") },
                        singleLine = true, isError = address.isNotBlank() && home == null,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                    Text(
                        when {
                            address.isBlank() ->
                                "Informe um endereço HTTPS público. A aba abre internamente, só neste host, com perfil próprio."
                            home == null ->
                                "Endereço recusado: use HTTPS público, sem credenciais, porta alternativa, rede local ou domínio enganoso."
                            else ->
                                "Host desta aba: ${httpsUri(home)?.host}. Outros hosts e subdomínios não serão autorizados automaticamente."
                        },
                        style = MaterialTheme.typography.bodySmall, color = Muted
                    )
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
                        provider == Provider.CUSTOM && address.isBlank() ->
                            "Nenhum endereço foi informado ainda."
                        !internalProvider ->
                            "Este endereço não abre internamente com segurança."
                        supportsProfiles ->
                            "Cada aba guarda uma sessão própria dentro do laCreme."
                        else ->
                            "Sem perfis isolados neste WebView, a aba não abre internamente. Atualize o Android System WebView ou use o navegador externo voluntariamente."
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

/** 0.8.1 · Nome da conta exibido nas abas (sem repetir o serviço). */
internal fun tabTitle(tab: AccountTab): String = when {
    tab.provider == Provider.CHATGPT && tab.label != tab.provider.title && !tab.label.contains("ChatGPT", ignoreCase = true) -> "GPT · ${tab.label}"
    else -> tab.label
}

/** 0.8.1 · Domínio da aba (agrupado com o nome da conta), lido do endereço inicial salvo. */
internal fun tabDomain(tab: AccountTab): String =
    runCatching { android.net.Uri.parse(tab.home).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: tab.provider.title

/** Mesmo critério de ociosidade do roteamento de ferramentas do chat (0.8.4.1). */
internal fun routeIdle0841(command: kotlinx.coroutines.Job?, chat: HelenaChat, queue: HelenaOrchestrator): Boolean =
    command == null && !chat.busy && chat.progress == null && !chat.connectionBusy && !chat.importing && !queue.busy && !chat.routing
