package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun HelenaChatScreen(
    chat: HelenaChat,
    browser: AccountBrowser,
    openProjects: () -> Unit,
    openTabs: () -> Unit,
    openOffice: () -> Unit,
    openTasks: () -> Unit,
    openMemoryReview: () -> Unit,
    openLab: () -> Unit,
    newTask: () -> Unit,
    delegationTasks: List<DelegationTask>,
    openTask: (String) -> Unit,
    officeSettings: OfficeLink?,
    clearOfficeSettings: () -> Unit,
    newMedia: () -> Unit,
    mediaWorking: Boolean,
    mediaControls: @Composable () -> Unit,
    onTabCommand: (String) -> Boolean
) {
    var connections by rememberSaveable { mutableStateOf(false) }
    var openMenu by rememberSaveable { mutableStateOf(false) }
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var routeMenu by rememberSaveable { mutableStateOf(false) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    val thread = rememberLazyListState()
    val working = chat.busy
    val empty = chat.entries.isEmpty() && delegationTasks.isEmpty() && !working && chat.failure == null
    val scheme = MaterialTheme.colorScheme
    val routes = RouteMode.entries.filter { route ->
        when (route) {
            RouteMode.AUTO -> true
            RouteMode.COMPARE -> chat.connected.size > 1
            else -> route.engine in chat.connected || route == chat.mode
        }
    }
    val send = {
        if (!onTabCommand(chat.draft)) {
            if (chat.connected.isEmpty() && !chat.localModels.enabled) connections = true else chat.submit()
        }
    }

    LaunchedEffect(chat.project?.id, chat.activeThread, chat.entries.size, delegationTasks.map { it.state }, working, chat.failure) {
        if (chat.entries.isNotEmpty() || delegationTasks.isNotEmpty() || working || chat.failure != null) {
            val hasStatus = working || chat.failure != null
            thread.scrollToItem((chat.entries.size + delegationTasks.size - if (hasStatus) 0 else 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 17.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LaCremeMark(Modifier.size(32.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                LaCremeWordmark(size = 24)
                val contextTitle = if (chat.activeThread == LegacyHelenaThread) chat.project?.title else chat.threadTitle
                contextTitle?.let { title ->
                    Text(
                        title, Modifier.clickable(enabled = !working && !chat.importing, onClick = {
                            if (chat.activeThread == LegacyHelenaThread) openProjects() else history = true
                        }),
                        color = scheme.secondary, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = { history = true }, enabled = !working && !chat.importing && !mediaWorking) {
                Icon(Icons.Outlined.History, contentDescription = "Histórico de conversas", tint = scheme.primary)
            }
            Box {
                IconButton(onClick = { openMenu = true }) {
                    Icon(Icons.Outlined.Tune, contentDescription = "Opções da Helena", tint = scheme.primary)
                }
                DropdownMenu(expanded = openMenu, onDismissRequest = { openMenu = false }) {
                    DropdownMenuItem(text = { Text("Inteligência da Helena") }, onClick = {
                        openMenu = false
                        connections = true
                    })
                    DropdownMenuItem(text = { Text("Equipe da Helena") }, onClick = {
                        openMenu = false
                        openOffice()
                    })
                    DropdownMenuItem(text = { Text("Tarefas da Helena") }, onClick = {
                        openMenu = false
                        openTasks()
                    })
                    if (routes.size > 1) {
                        DropdownMenuItem(
                            text = { Text("Modelo · ${chat.mode.title}") },
                            enabled = chat.progress == null,
                            onClick = {
                                openMenu = false
                                routeMenu = true
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Verificar logins nas abas") },
                        enabled = !working && chat.progress == null && !chat.importing && !chat.connectionBusy,
                        onClick = {
                            openMenu = false
                            onTabCommand("Verificar logins nas abas")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Limpar conversa") },
                        enabled = !working && !chat.importing && !chat.connectionBusy &&
                            chat.progress == null && chat.entries.isNotEmpty(),
                        onClick = {
                            openMenu = false
                            clearing = true
                        }
                    )
                }
                DropdownMenu(expanded = routeMenu, onDismissRequest = { routeMenu = false }) {
                    routes.forEach { route ->
                        DropdownMenuItem(
                            text = { Text(route.title) },
                            trailingIcon = {
                                if (chat.mode == route) Icon(Icons.Outlined.Check, contentDescription = "Selecionado")
                            },
                            enabled = chat.progress == null,
                            onClick = {
                                chat.selectMode(route)
                                routeMenu = false
                            }
                        )
                    }
                }
            }
        }
        // Atalhos do escritório: mesma linguagem visual, cada um com a cor da sua área.
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LaCremeShortcut("Equipe", accent = Periwinkle, onClick = openOffice, modifier = Modifier.weight(1f))
                LaCremeShortcut("Tarefas", accent = Lavender, onClick = openTasks, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LaCremeShortcut("Revisão da memória", accent = ActivityMint, onClick = openMemoryReview,
                    modifier = Modifier.weight(1f))
                if (BuildConfig.LOCAL_MODELS) LaCremeShortcut("Laboratório local", accent = ActivityPeach, onClick = openLab,
                    enabled = !working && !mediaWorking && !chat.connectionBusy && !chat.importing && chat.progress == null,
                    modifier = Modifier.weight(1f))
            }
        }
        chat.importError?.let { error ->
            Text(error, Modifier.padding(horizontal = 18.dp), color = scheme.error)
        }
        if (empty) {
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(scheme.primary.copy(alpha = .13f), androidx.compose.ui.graphics.Color.Transparent),
                            center = Offset(0f, 0f), radius = 1100f
                        )
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Appear {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.width(22.dp).height(2.dp).background(scheme.primary))
                            Text(
                                "HELENA", color = scheme.primary, style = MaterialTheme.typography.labelMedium,
                                letterSpacing = 2.sp
                            )
                        }
                        Text(
                            buildAnnotatedString {
                                append("O que você quer ")
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = scheme.primary)) { append("criar") }
                                append("?")
                            },
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Medium, letterSpacing = (-.9).sp, lineHeight = 44.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        HelenaShortcut(
                            Icons.Outlined.Layers, "Abrir minhas abas",
                            "ChatGPT, Claude, Gemini e outros", openTabs, !chat.checkingTabs
                        )
                        HelenaShortcut(
                            Icons.Outlined.Movie, "Imagem → Vídeo",
                            "Gere uma imagem e transforme em vídeo", newMedia, !mediaWorking
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                state = thread, modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(chat.entries) { message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.engine == null && !message.summary) Arrangement.End else Arrangement.Start) {
                        val user = message.engine == null && !message.summary
                        Surface(
                            shape = if (user) RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp) else MaterialTheme.shapes.large,
                            color = if (user) scheme.secondaryContainer else scheme.background,
                            border = if (user) BorderStroke(1.dp, scheme.outlineVariant) else null,
                            modifier = Modifier.fillMaxWidth(if (user) .83f else 1f)
                        ) {
                            Column(
                                Modifier.padding(
                                    horizontal = if (user) 15.dp else 0.dp,
                                    vertical = if (user) 12.dp else 4.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    when {
                                        user -> "Você"
                                        message.localModel != null ->
                                            "Helena Local · ${message.localModel.title} · " +
                                                "${java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(message.elapsedMs / 1000.0)} s"
                                        message.local -> "Helena"
                                        message.summary -> "Helena · síntese via ${message.engine?.title}"
                                        else -> "Helena · ${message.engine?.title}"
                                    },
                                    color = if (user) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelMedium, letterSpacing = .6.sp
                                )
                                SelectionContainer {
                                    if (user) Text(message.text, style = MaterialTheme.typography.bodyMedium)
                                    else ChatMarkdown(message.text)
                                }
                                if (message.incomplete) {
                                    Text("Resposta parcial", style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSurfaceVariant)
                                    if (chat.canContinueLocal(message)) {
                                        TextButton(enabled = !mediaWorking,
                                            onClick = { chat.continueLocal(message) }) { Text("Continuar") }
                                    }
                                }
                            }
                        }
                    }
                }
                items(delegationTasks.asReversed(), key = { "delegation-${it.id}" }) { task ->
                    DelegationTaskCard(task, showDetails = true) { openTask(task.id) }
                }
                if (working) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                if (chat.delegationBusy) "A equipe está executando uma etapa…"
                                else if (chat.checkingTabs) "Verificando as sessões das abas…"
                                else if (chat.localChatCancelling) "Cancelando geração local…"
                                else if (chat.localChatRunning || chat.localModels.running) "Helena Local · ${chat.localModels.selected.title}…"
                                else "Consultando ${chat.activeEngine?.title}…",
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
                            )
                            if (chat.localChatRunning) {
                                TextButton(enabled = !chat.localChatCancelling, onClick = chat::cancelLocalChat) {
                                    Text("Cancelar")
                                }
                            }
                        }
                    }
                } else if (chat.failure != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(chat.failure.orEmpty(), color = MaterialTheme.colorScheme.error)
                            if (chat.progress != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(enabled = !chat.connectionBusy, onClick = chat::runPending) { Text("Retomar pedido") }
                                    TextButton(onClick = chat::endPending) { Text("Encerrar pedido") }
                                }
                            }
                        }
                    }
                }
            }
        }
        mediaControls()
        Surface(
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 7.dp, top = 4.dp),
            color = scheme.surface, shape = RoundedCornerShape(30.dp),
            border = BorderStroke(1.dp, scheme.outlineVariant)
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 3.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    IconButton(onClick = { toolsOpen = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Atalhos", tint = scheme.primary)
                    }
                    DropdownMenu(expanded = toolsOpen, onDismissRequest = { toolsOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Imagem → Vídeo") }, enabled = !mediaWorking,
                            onClick = {
                                toolsOpen = false
                                newMedia()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delegar à equipe") },
                            onClick = { toolsOpen = false; newTask() }
                        )
                        if (chat.connected.isEmpty()) {
                            DropdownMenuItem(text = { Text("Configurar conexão") }, onClick = {
                                toolsOpen = false
                                connections = true
                            })
                        }
                    }
                }
                BasicTextField(
                    value = chat.draft, onValueChange = chat::updateDraft,
                    minLines = 1, maxLines = 5,
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp)
                        .semantics { contentDescription = "Mensagem para Helena" },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary)
                ) { inner ->
                    Box {
                        if (chat.draft.isEmpty()) {
                            Text(
                                "Fale com a Helena", color = scheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic
                            )
                        }
                        inner()
                    }
                }
                FilledIconButton(
                    onClick = send, shape = CircleShape,
                    enabled = !working && chat.draft.isNotBlank() &&
                        chat.progress == null && !chat.connectionBusy && !chat.importing
                ) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Enviar mensagem", Modifier.size(19.dp))
                }
            }
        }
    }
    if (history) HelenaThreadHistory(chat) { history = false }
    if (connections || officeSettings != null) ConnectionsDialog(chat, browser, officeSettings) {
        connections = false
        clearOfficeSettings()
    }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Limpar conversa?") },
            text = { Text("O histórico e o rascunho serão removidos deste aparelho.") },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancelar") } },
            confirmButton = {
                TextButton(onClick = {
                    chat.clearConversation()
                    clearing = false
                }) { Text("Limpar") }
            }
        )
    }
}

@Composable
private fun HelenaThreadHistory(chat: HelenaChat, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var archived by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<HelenaThread?>(null) }
    var deleting by remember { mutableStateOf<HelenaThread?>(null) }
    val chats = chat.threads.asReversed().filter { it.archived == archived && chat.threadMatches(it, query.trim()) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 20.dp).padding(top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Conversas", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = close) { Text("Fechar") }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                    label = { Text("Buscar conversas") }, singleLine = true)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { archived = !archived }) {
                        Text(if (archived) "Ver conversas ativas" else "Ver arquivadas")
                    }
                    TextButton(onClick = { chat.newThread(); close() }) { Text("Nova conversa") }
                }
                LazyColumn(Modifier.weight(1f)) {
                    if (chats.isEmpty()) item { Text("Nenhuma conversa encontrada.", Modifier.padding(vertical = 16.dp)) }
                    items(chats, key = HelenaThread::id) { item ->
                        var menu by remember { mutableStateOf(false) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.title, Modifier.weight(1f).clickable {
                                chat.selectThread(item.id)
                                close()
                            }.padding(vertical = 14.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = if (item.id == chat.activeThread) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                            Box {
                                IconButton(onClick = { menu = true }) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "Opções de ${item.title}")
                                }
                                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Renomear") }, onClick = { menu = false; editing = item })
                                    DropdownMenuItem(text = { Text(if (archived) "Desarquivar" else "Arquivar") }, onClick = {
                                        menu = false
                                        chat.archiveThread(item.id, !archived)
                                    })
                                    DropdownMenuItem(text = { Text("Excluir") }, onClick = { menu = false; deleting = item })
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
    editing?.let { item ->
        var title by remember(item.id) { mutableStateOf(item.title) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Renomear conversa") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true, label = { Text("Nome") }) },
            confirmButton = {
                TextButton(onClick = { chat.renameThread(item.id, title); editing = null }, enabled = title.isNotBlank()) {
                    Text("Salvar")
                }
            }, dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } })
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Excluir conversa?") },
            text = { Text(item.title) },
            confirmButton = { TextButton(onClick = { chat.deleteThread(item.id); deleting = null }) { Text("Excluir") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun HelenaShortcut(icon: ImageVector, title: String, subtitle: String, action: () -> Unit, enabled: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surface, shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = action)
                .heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(scheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon, contentDescription = null, modifier = Modifier.size(21.dp),
                    tint = if (enabled) scheme.primary else scheme.onSurfaceVariant
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title, style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant
                )
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Icon(
                Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null,
                tint = scheme.onSurfaceVariant, modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
private fun ConnectionsDialog(chat: HelenaChat, browser: AccountBrowser, initial: OfficeLink?, close: () -> Unit) {
    var editing by rememberSaveable(initial?.target) {
        mutableStateOf(initial?.takeIf { it.kind == OfficeKind.API }?.let { Engine.valueOf(it.target) })
    }
    val policy = chat.intelligence
    var consent by rememberSaveable { mutableStateOf(false) }
    val engine = editing
    var localSettings by rememberSaveable(initial?.target) { mutableStateOf(initial?.kind == OfficeKind.LOCAL) }
    if (localSettings) {
        LocalModelsDialog(chat.localModels) { localSettings = false }
        return
    }
    if (engine == null) {
        AlertDialog(
            onDismissRequest = close,
            title = { Text("Inteligência da Helena") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (BuildConfig.LOCAL_MODELS) {
                        TextButton(onClick = { localSettings = true }) {
                            Text(if (chat.localModels.enabled) "Modelos locais · ${chat.localModels.selected.title}"
                                 else "Modelos locais · Helena offline")
                        }
                        HorizontalDivider()
                    }
                    Text("A ordem define a preferência. A alternância se aplica ao planejamento de mídia.")
                    Text("Última tarefa com API · ${chat.lastIntelligence ?: "Nenhuma"}",
                        style = MaterialTheme.typography.bodySmall)
                    SettingsToggle("Alternar no planejamento", policy.fallback, !chat.busy && !chat.connectionBusy) {
                        chat.updateIntelligence(policy.copy(fallback = it))
                    }
                    SettingsToggle("Permitir chamadas pagas", policy.allowPaid, !chat.busy && !chat.connectionBusy) {
                        if (it) consent = true else chat.updateIntelligence(policy.copy(allowPaid = false))
                    }
                    SettingsToggle("Confirmo que meu projeto Gemini está sem faturamento",
                        policy.geminiFreeConfirmed, !chat.busy && !chat.connectionBusy && Engine.GEMINI in chat.connected) {
                        chat.updateIntelligence(policy.copy(geminiFreeConfirmed = it))
                    }
                    Text("A API Gemini não confirma o plano de cobrança nesta tela. Confira em AI Studio.",
                        style = MaterialTheme.typography.bodySmall)
                    val primary = policy.order.firstOrNull { it in PlanningEngines && it !in policy.disabled }
                    policy.order.forEachIndexed { index, provider ->
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (provider == primary) "${provider.title} · Principal" else provider.title,
                                    fontWeight = FontWeight.Medium)
                                Text(if (provider in chat.connected) chat.model(provider) else "Sem chave",
                                    style = MaterialTheme.typography.bodySmall)
                                chat.availability[provider]?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Switch(
                                checked = provider !in policy.disabled,
                                enabled = !chat.busy && !chat.connectionBusy,
                                onCheckedChange = { enabled ->
                                    chat.updateIntelligence(policy.copy(disabled =
                                        if (enabled) policy.disabled - provider else policy.disabled + provider))
                                }
                            )
                        }
                        Row {
                            TextButton(enabled = !chat.busy && !chat.connectionBusy, onClick = {
                                chat.clearConnectionError()
                                editing = provider
                            }) { Text("Configurar") }
                            if (index > 0) TextButton(enabled = !chat.busy && !chat.connectionBusy, onClick = {
                                val moved = policy.order.toMutableList()
                                moved.removeAt(index)
                                moved.add(index - 1, provider)
                                chat.updateIntelligence(policy.copy(order = moved))
                            }) { Text("Subir na ordem") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Fechar") } }
        )
        if (consent) AlertDialog(
            onDismissRequest = { consent = false },
            title = { Text("Autorizar chamadas que podem gerar cobrança?") },
            text = { Text("As chamadas usam o faturamento do projeto associado à chave. A alternância automática para planejamento tenta apenas alternativas gratuitas configuradas.") },
            confirmButton = { TextButton(onClick = {
                chat.updateIntelligence(policy.copy(allowPaid = true))
                consent = false
            }) { Text("Autorizar") } },
            dismissButton = { TextButton(onClick = { consent = false }) { Text("Voltar") } }
        )
        return
    }

    key(engine) {
        val configured = engine in chat.connected
        var model by rememberSaveable { mutableStateOf(chat.model(engine)) }
        var secret by remember { mutableStateOf("") }
        var limit by rememberSaveable { mutableStateOf(policy.dailyLimits[engine]?.toString().orEmpty()) }
        val daily = limit.toIntOrNull()
        val goBack = {
            if (!chat.connectionBusy) {
                chat.clearConnectionError()
                editing = null
            }
        }
        AlertDialog(
            onDismissRequest = goBack,
            title = { Text("API de ${engine.title}") },
            text = {
                Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { browser.openInBrowser(engine.keyPage) }) { Text("Abrir página de chaves") }
                    OutlinedTextField(
                        value = secret, onValueChange = { secret = it.take(4096) },
                        label = { Text(if (configured) "Nova chave (opcional)" else "Chave de API") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !chat.connectionBusy, singleLine = true
                    )
                    OutlinedTextField(value = model, onValueChange = { model = it.take(200) },
                        label = { Text("Modelo") }, singleLine = true, enabled = !chat.connectionBusy)
                    if (engine == Engine.GEMINI && model.isNotBlank()) {
                        geminiModelReview(model.trim())?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("A chave fica protegida no aparelho e é usada para chamar o provedor.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = limit, onValueChange = { limit = it.filter(Char::isDigit).take(5) },
                        label = { Text("Limite diário local de pedidos") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    Text("Tentativas hoje neste aparelho · ${chat.localAttempts(engine)}. O contador vira à meia-noite UTC. Saldo da API não consultado.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !chat.connectionBusy && (limit.isEmpty() || (daily != null && daily in 1..10000)), onClick = {
                        val values = if (daily == null) policy.dailyLimits - engine else policy.dailyLimits + (engine to daily)
                        chat.updateIntelligence(policy.copy(dailyLimits = values))
                    }) { Text("Salvar limite") }
                    if (configured && engine in PlanningEngines) {
                        TextButton(enabled = !chat.connectionBusy, onClick = { chat.testIntelligence(engine) }) {
                            Text("Testar conexão salva")
                        }
                        TextButton(enabled = !chat.connectionBusy, onClick = { chat.testIntelligence(engine, refreshModels = true) }) {
                            Text("Atualizar catálogo")
                        }
                        chat.catalog[engine]?.let { catalog ->
                            if (catalog.isEmpty()) Text("Nenhum modelo elegível encontrado.")
                            catalog.take(12).forEach { candidate ->
                                TextButton(onClick = { model = candidate }, modifier = Modifier.fillMaxWidth()) {
                                    Text(candidate)
                                }
                            }
                        }
                        chat.connectionTests[engine]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (configured) {
                        TextButton(enabled = !chat.connectionBusy, onClick = { chat.removeConnection(engine) { editing = null } }) {
                            Text("Remover chave")
                        }
                    }
                    chat.connectionError?.let { error -> Text(error, color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(enabled = !chat.connectionBusy, onClick = goBack) { Text("Voltar") } },
            confirmButton = {
                val credential = secret.trim()
                TextButton(
                    enabled = !chat.connectionBusy && validModel(engine, model.trim()) &&
                        (configured || credential.isNotEmpty()) && credential.all { it in '!'..'~' },
                    onClick = { chat.saveConnection(engine, model.trim(), credential) { editing = null } }
                ) { Text(if (chat.connectionBusy) "Salvando…" else "Salvar") }
            }
        )
    }
}


@Composable
private fun SettingsToggle(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange, modifier = Modifier.semantics {
            contentDescription = label
        })
    }
}

// Modelos locais agora ocupam a tela inteira. A tela e suas ações estão em LocalModelsScreen.kt.
@Composable
private fun LocalModelsDialog(state: LocalModels, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), color = MaterialTheme.colorScheme.background) {
            LocalModelsScreen(state, close)
        }
    }
}
