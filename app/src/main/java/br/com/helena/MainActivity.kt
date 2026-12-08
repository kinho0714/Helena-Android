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
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val Night = Color(0xFF1C1625)
private val Panel = Color(0xFF292034)
private val Selected = Color(0xFF3B2D4C)
private val Lavender = Color(0xFFC7A2F0)
private val Periwinkle = Color(0xFFB4BFFA)
private val Ink = Color(0xFFF2EDF6)
private val Muted = Color(0xFFBFB2CF)
private val Line = Color(0xFF51435F)

class MainActivity : ComponentActivity() {
    private lateinit var browser: AccountBrowser
    private lateinit var chat: HelenaChat
    private lateinit var media: ImageVideoWorkflow
    private var exportVideo = true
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
        if (result.resultCode == RESULT_OK) result.data?.data?.let(chat::importProject)
    }

    private fun pickProject() {
        projectPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val workspace = Workspace(this)
        browser = AccountBrowser(this, workspace, savedInstanceState?.getBundle(BrowserHistory), filePicker::launch)
        chat = ViewModelProvider(this)[HelenaChat::class.java]
        media = ImageVideoWorkflow(this, workspace, browser)
        exportVideo = savedInstanceState?.getBoolean("media-export-video", true) ?: true
        workspace.removedProfiles.forEach { profile ->
            if (browser.deleteProfile(profile)) workspace.forgetRemoved(profile)
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Night, surface = Panel, primary = Lavender, onPrimary = Night,
                    onBackground = Ink, onSurface = Ink, onSurfaceVariant = Muted,
                    secondary = Periwinkle, onSecondary = Night, secondaryContainer = Selected,
                    onSecondaryContainer = Ink, primaryContainer = Selected, onPrimaryContainer = Lavender,
                    surfaceContainerLow = Night, surfaceContainer = Panel, surfaceContainerHigh = Selected,
                    surfaceVariant = Panel, outline = Color(0xFF8D7E9D), outlineVariant = Line
                )
            ) {
                Surface(color = Night, modifier = Modifier.fillMaxSize()) {
                    HelenaWorkspace(
                        workspace, browser, chat, media, ::pickProject,
                        importImage = { mediaImport.launch(arrayOf("image/*")) },
                        exportMedia = ::pickMediaExport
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

    override fun onStop() {
        chat.saveDraft()
        val cookies = browser.cookieManagers()
        lifecycleScope.launch(Dispatchers.IO) {
            cookies.forEach { manager -> manager.flush() }
        }
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(BrowserHistory, browser.saveHistory())
        outState.putBoolean("media-export-video", exportVideo)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        browser.resize()
    }

    override fun onDestroy() {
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
    pickProject: () -> Unit,
    importImage: () -> Unit,
    exportMedia: (Boolean) -> Unit,
    verifySessions: (String) -> Unit
) {
    var section by rememberSaveable {
        mutableStateOf(if (workspace.showAssistant) WorkspaceSection.HELENA else WorkspaceSection.TABS)
    }
    var expandedBrowser by rememberSaveable { mutableStateOf(false) }
    var mediaDialog by rememberSaveable { mutableStateOf(false) }
    var requestedTab by remember { mutableStateOf<String?>(null) }
    var mediaTask by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val selectSection: (WorkspaceSection) -> Unit = { next ->
        if (section != next) {
            section = next
            expandedBrowser = false
            if (next != WorkspaceSection.TABS) requestedTab = null
            if (next != WorkspaceSection.PROJECTS) {
                workspace.setAssistantVisible(next == WorkspaceSection.HELENA)
            }
            chat.saveDraft()
        }
    }
    val openMediaTab: (AccountTab) -> Unit = { tab ->
        workspace.save(workspace.tabs(), tab.id)
        requestedTab = tab.id
        selectSection(WorkspaceSection.TABS)
    }
    val showChat = {
        requestedTab = null
        selectSection(WorkspaceSection.HELENA)
    }

    fun startMedia(plan: suspend () -> ImageVideoPlan) {
        mediaTask = scope.launch { media.start(plan, openMediaTab, showChat) }
    }

    BackHandler(enabled = section == WorkspaceSection.PROJECTS) {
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
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                WorkspaceSection.HELENA -> HelenaChatScreen(
                    chat, browser,
                    openProjects = { selectSection(WorkspaceSection.PROJECTS) },
                    openTabs = { selectSection(WorkspaceSection.TABS) },
                    newMedia = { mediaDialog = true },
                    mediaWorking = media.working,
                    mediaControls = {
                        ImageVideoControls(
                            media = media,
                            resumeJob = { mediaTask = scope.launch { media.resume(openMediaTab, showChat) } },
                            importImage = importImage,
                            exportMedia = exportMedia
                        )
                    }
                ) { prompt ->
                    if (requestsImageVideo(prompt)) {
                        if (!media.working && !chat.busy && chat.progress == null) {
                            val available = media.tabs()
                            chat.recordTabAction("Vou preparar o fluxo Imagem → Vídeo.")
                            startMedia {
                                if (available.size < 2) throw ApiFailure("Abra duas abas internas do ChatGPT antes de iniciar o fluxo.")
                                chat.planImageVideo(prompt.trim(), available)
                            }
                        }
                        true
                    } else if (requestsSessionCheck(prompt)) {
                        verifySessions(prompt)
                        true
                    } else openTabFromChat(prompt, workspace, chat) { selectSection(WorkspaceSection.TABS) }
                }
                WorkspaceSection.TABS -> WebTabs(workspace, browser, expandedBrowser, requestedTab) { expandedBrowser = it }
                WorkspaceSection.PROJECTS -> ProjectWorkspace(
                    chat,
                    pickProject = {
                        showChat()
                        pickProject()
                    },
                    selectProject = { project ->
                        chat.selectProject(project)
                        showChat()
                    }
                )
            }
        }
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!expandedBrowser && !keyboardVisible) {
            WorkspaceDock(
                section, tabsEnabled = !chat.checkingTabs, projectsEnabled = !chat.busy && !chat.importing,
                select = selectSection
            )
        }
    }
    if (mediaDialog) {
        ImageVideoDialog(media.tabs(), dismiss = { mediaDialog = false }) { plan ->
            mediaDialog = false
            startMedia { plan }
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
    setExpanded: (Boolean) -> Unit
) {
    var tabs by remember { mutableStateOf(workspace.tabs()) }
    var selectedId by remember {
        mutableStateOf(tabs.find { it.id == workspace.selectedId }?.id ?: tabs.firstOrNull()?.id)
    }
    val selected = tabs.find { it.id == selectedId }
    var creating by rememberSaveable { mutableStateOf(false) }
    var accountListOpen by rememberSaveable { mutableStateOf(false) }
    var emailListOpen by rememberSaveable { mutableStateOf(false) }
    var savedEmails by remember { mutableStateOf(workspace.savedWebEmails()) }
    var editing by remember { mutableStateOf<AccountTab?>(null) }
    var removing by remember { mutableStateOf<AccountTab?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val tabScroll = rememberLazyListState()

    LaunchedEffect(requestedTab) {
        if (requestedTab != null && tabs.any { it.id == requestedTab }) selectedId = requestedTab
    }

    fun selectAccount(id: String, emails: List<String>? = null) {
        selectedId = id
        setExpanded(false)
        workspace.save(tabs, selectedId, emails = emails)
    }

    SideEffect { if (workspace.selectedId != selectedId) workspace.save(tabs, selectedId) }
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
                    color = Panel, shape = RoundedCornerShape(14.dp),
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
                                    .clip(RoundedCornerShape(10.dp))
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
                            selected.email?.let { email ->
                                val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
                                DropdownMenuItem(text = { Text("Copiar e-mail da aba") }, onClick = {
                                    menuOpen = false
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("E-mail da aba", email))
                                })
                            }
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
                        if (blocked != null) {
                            BrowserBlockedPanel(
                                tab = selected,
                                blocked = blocked,
                                returnToService = { browser.returnToService(selected) },
                                openExternalLink = { browser.openInBrowser(it) }
                            )
                        } else {
                            if (status.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (status.signInRecovery == null && selected.provider == Provider.CHATGPT &&
                                status.host in setOf("auth.openai.com", "auth0.openai.com")
                            ) {
                                Text(
                                    "Se o ChatGPT pedir um código por e-mail, consulte o código e volte ao laCreme pelos Apps recentes.",
                                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    color = Muted, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            status.notice?.let { notice ->
                                Text(
                                    notice, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                    }
                } else if (selected.provider.embeddedHosts.isEmpty()) {
                    AccessPanel(
                        selected.label,
                        "Este serviço está disponível pelo navegador do Android.",
                        "Abrir site no navegador"
                    ) { browser.openInBrowser(selected.home) }
                } else {
                    Text(
                        "Atualize o Android System WebView para usar perfis separados nesta aba.",
                        Modifier.padding(16.dp),
                        color = Muted
                    )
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
