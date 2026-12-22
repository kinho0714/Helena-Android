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
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Key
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

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@android.annotation.SuppressLint("ModifierParameter") // historySwipe é um gesto, não o modifier do layout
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
    openDrawer: () -> Unit = {},
    activityCount: Int = 0,
    openActivities: () -> Unit = {},
    mediaAvailable: Boolean = true,
    openSource: (String) -> Unit = {},
    teamActivity: List<Pair<String, String>> = emptyList(),
    todayNeeds: Int = 0,
    openToday: () -> Unit = {},
    historySwipe: Modifier = Modifier,
    onTabCommand: (String) -> Boolean
) {
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var connections by rememberSaveable { mutableStateOf(false) }
    var openMenu by rememberSaveable { mutableStateOf(false) }
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var routeMenu by rememberSaveable { mutableStateOf(false) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    var control by remember { mutableStateOf(false) }
    // 0.7.6 · Skills no chat: seletor explícito e sugestão que espera confirmação.
    var skillPicker by rememberSaveable { mutableStateOf(false) }
    var skillRun by remember { mutableStateOf<Pair<SkillDefinition, SkillOrigin>?>(null) }
    LaunchedEffect(Unit) { chat.skills.load() }
    if (skillPicker) SkillPickerDialog(chat.skills, chat.project, { skillPicker = false },
        pick = { skillPicker = false; skillRun = it to SkillOrigin.CHAT }, manage = { skillPicker = false; openProjects() })
    chat.project?.let { project -> skillRun?.let { (skill, origin) -> SkillRunDialog(chat.skills, skill, project, origin) { skillRun = null } } }
    val thread = rememberLazyListState()
    val working = chat.busy || chat.routing
    val empty = chat.entries.isEmpty() && delegationTasks.isEmpty() && !working && chat.failure == null
    val scheme = MaterialTheme.colorScheme
    val routes = RouteMode.entries.filter { route ->
        when (route) {
            RouteMode.LOCAL -> chat.localModels.enabled || chat.mode==RouteMode.LOCAL
            RouteMode.AUTO -> true
            RouteMode.COMPARE -> chat.connected.size > 1
            else -> route.engine in chat.connected || route == chat.mode
        }
    }
    val send = {
        // Fecha o teclado ao enviar para liberar a área de leitura.
        keyboard?.hide()
        focusManager.clearFocus()
        if (!onTabCommand(chat.draft)) {
            if (chat.connected.isEmpty() && !chat.localModels.enabled) connections = true else chat.submit()
        }
    }

    LaunchedEffect(chat.needsConnection) {
        if (chat.needsConnection) {
            connections = true
            chat.needsConnection = false
        }
    }
    // Rolar a conversa fecha o teclado.
    LaunchedEffect(thread.isScrollInProgress) {
        if (thread.isScrollInProgress) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }
    LaunchedEffect(chat.project?.id, chat.activeThread, chat.entries.size, delegationTasks.map { it.state }, working, chat.failure) {
        if (chat.entries.isNotEmpty() || delegationTasks.isNotEmpty() || working || chat.failure != null) {
            val hasStatus = working || chat.failure != null
            thread.scrollToItem((chat.entries.size + delegationTasks.size - if (hasStatus) 0 else 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize()) {
        val codexDraft = codexAsk(chat.draft)
        val selected = chat.codex.armedFor(chat.project?.id, chat.activeThread)
        val recipient = if (codexDraft != null) codexDraft.profile ?: chat.project?.let { chat.codex.state.chosenProfile(it.id) } else selected
        val engineLabel = if (recipient != null) "Codex · " + (chat.codex.profileOf(recipient)?.nickname ?: recipient) else if (chat.mode == RouteMode.AUTO && chat.localModels.enabled) "Auto · ${chat.localModels.selected.title}"
            else chat.mode.title
        LaCremeTopBar(
            title = (if (chat.activeThread == LegacyHelenaThread) chat.project?.title else chat.threadTitle)
                ?.takeIf { it.isNotBlank() && it != "Nova conversa" } ?: "Helena",
            // 0.8.1 · Seletor compacto da próxima resposta (toque abre a lista de quem responde).
            subtitle = "Próxima resposta: " + engineLabel + (chat.project?.title?.let { " · $it" } ?: "") +
                if (routes.size > 1 && !working && chat.progress == null) " ▾" else "",
            onMenu = openDrawer,
            onSubtitle = if (routes.size > 1 && !working && chat.progress == null) ({ routeMenu = true }) else null
        ) {
            LaCremeActivityButton(activityCount, openActivities)
            Box {
                LaCremeRoundButton(Icons.Outlined.Tune, "Opções da Helena") { openMenu = true }
                DropdownMenu(expanded = openMenu, onDismissRequest = { openMenu = false }) {
                    DropdownMenuItem(text = { Text(if (todayNeeds > 0) "Hoje · $todayNeeds esperando você" else "Hoje") }, onClick = {
                        openMenu = false
                        openToday()
                    })
                    DropdownMenuItem(text = { Text("Inteligência da Helena") }, onClick = {
                        openMenu = false
                        connections = true
                    })
                    DropdownMenuItem(text = { Text("Contexto, memória e energia") }, onClick = {
                        openMenu = false
                        control = true
                    })
                    DropdownMenuItem(text = { Text("Gerenciar conversas") },
                        enabled = !working && !chat.importing && !mediaWorking, onClick = {
                        openMenu = false
                        history = true
                    })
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
        if(control) AlertDialog(onDismissRequest={control=false},title={Text("Inteligência central")},
            text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("Automático prioriza o modelo local ativo. Escolher uma API permite enviar a conversa e referências do projeto a ela.")
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(chat.useMemory,{chat.toggleMemory()}); Text("Consultar memória aprovada no chat e plano locais")
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(chat.memoryToApi,{chat.toggleMemoryToApi()},enabled=chat.useMemory); Text("Permitir trechos do projeto e da memória nas APIs desta conversa")
                }
                Text("Só nós aprovados, com natureza e origem, até 900 caracteres. Desligado, nada da memória sai do aparelho.",style=MaterialTheme.typography.bodySmall)
                chat.lastMemoryUse?.let { Text(it,style=MaterialTheme.typography.bodySmall) }
                Text("Para consultar sem IA, escreva “Consulte a memória Cyberfield”. O resultado entra no histórico. Confira o histórico antes de trocar para API.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(chat.localModels.economy,{chat.localModels.setEconomical(it)});Text("Modo econômico")
                }
                Text("Até duas threads e pausa antes da próxima inferência se o nível térmico chegar a 2. Fora do modo econômico, aquecimento moderado reduz para duas threads e encurta o contexto. A proteção contra calor intenso e falta de RAM permanece ligada.")
                chat.localModels.diagnostic?.let { Text("Última inferência\n$it",style=MaterialTheme.typography.bodySmall) }
            }},confirmButton={TextButton(onClick={control=false}){Text("Fechar")}})
        val typing=WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
        chat.importError?.let { error ->
            Text(error, Modifier.padding(horizontal = 18.dp), color = scheme.error)
        }
        if (empty) {
            val waiting = delegationTasks.count { it.state == DelegationState.MANUAL }
            val suggestions = buildList {
                // 0.8.0 · Hoje primeiro quando algo espera você; "Onde parei?" responde só com registros locais.
                if (todayNeeds > 0)
                    add(Triple(if (todayNeeds == 1) "1 item precisa de você" else "$todayNeeds itens precisam de você", "Abrir Hoje: aprovações, envios manuais e conferências") { openToday() })
                else if (chat.project != null)
                    add(Triple("Onde parei?", "Resposta local com os registros de ${chat.project?.title}") { onTabCommand("Onde parei?"); Unit })
                if (chat.connected.isEmpty() && !chat.localModels.enabled)
                    add(Triple("Configure uma inteligência", "Gemini, OpenRouter ou a Helena Local offline") { connections = true })
                if (activityCount > 0)
                    add(Triple(plural(activityCount, "atividade em andamento", "atividades em andamento"), "Acompanhe, pause ou retome") { openActivities() })
                if (waiting > 0)
                    add(Triple("Tarefa aguardando você", "Uma etapa da equipe precisa de você") { openTasks() })
                if (chat.project == null && chat.connected.isNotEmpty())
                    add(Triple("Trabalhar em um projeto", "Abra ou crie seu Workspace") { openProjects() })
            }.take(3)
            Column(
                Modifier.weight(1f).fillMaxWidth().then(historySwipe).verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Appear {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LaCremeMark(Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(greetingFor(java.time.LocalTime.now().hour), style = MaterialTheme.typography.headlineSmall)
                        Text("Em que posso ajudar?", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
                        Spacer(Modifier.height(18.dp))
                        suggestions.forEach { (title, detail, action) ->
                            Surface(shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(22.dp))
                                    .clickable(onClick = action)) {
                                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(scheme.primary))
                                    Column(Modifier.weight(1f)) {
                                        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null,
                                        tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = thread, modifier = Modifier.fillMaxWidth().weight(1f).then(historySwipe),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(chat.entries) { message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.engine == null && !message.summary) Arrangement.End else Arrangement.Start) {
                        val user = message.engine == null && !message.summary
                        Surface(
                            shape = if (user) RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp) else MaterialTheme.shapes.large,
                            color = if (user) scheme.surfaceContainerHigh else scheme.background,
                            modifier = Modifier.fillMaxWidth(if (user) .83f else 1f)
                        ) {
                            Column(
                                Modifier.padding(
                                    horizontal = if (user) 15.dp else 0.dp,
                                    vertical = if (user) 12.dp else 4.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // 0.8.1 · Autoria discreta: o usuário é identificado pelo alinhamento; a resposta mostra quem
                                // respondeu. Duração e detalhes técnicos ficam em "Detalhes", sob demanda.
                                if (!user) {
                                    var details by remember(message) { mutableStateOf(false) }
                                    Text(
                                        when {
                                            message.localModel != null -> "Helena Local · ${message.localModel.title}"
                                            message.local -> "Helena"
                                            message.summary -> "Helena · síntese via ${message.engine?.title}"
                                            else -> "Helena · ${message.engine?.title}"
                                        } + if (message.localModel != null) "  ·  Detalhes" else "",
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = if (message.localModel != null) Modifier.clip(RoundedCornerShape(8.dp))
                                            .clickable { details = !details }.semantics { contentDescription = "Ver detalhes da resposta" } else Modifier
                                    )
                                    if (details && message.localModel != null) Text(
                                        "Gerada no aparelho em ${java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(message.elapsedMs / 1000.0)} s",
                                        style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                }
                                message.tool?.let { tool ->
                                    // Execução real de ferramenta da laCreme, distinta de texto gerado pelo modelo.
                                    Text("Ferramenta · $tool", style = MaterialTheme.typography.labelSmall, color = scheme.tertiary)
                                }
                                SelectionContainer {
                                    if (user) Text(message.text, style = MaterialTheme.typography.bodyMedium)
                                    else ChatMarkdown(message.text)
                                }
                                if (message.sources.isNotEmpty()) {
                                    Text("Fontes consultadas", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        message.sources.forEach { source ->
                                            // 0.8.0 · Fonte de registro (fluxo, tarefa, conversa…) abre o registro real; sem ref, memória.
                                            val record = source.ref?.let(OsRef::decode)
                                            AssistChip(onClick = { openSource(source.ref ?: source.nodeId) },
                                                label = { Text("${source.title} · ${source.status}" +
                                                    (if (record != null && source.origin.isNotBlank()) " · ${source.origin}" else ""),
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) },
                                                modifier = Modifier.semantics { contentDescription = if (record != null)
                                                    "Abrir ${record.kind.title.lowercase()} ${source.title}, ${source.status}. Origem: ${source.origin}"
                                                    else "Abrir ${source.title} no Segundo Cérebro. Fonte: ${source.origin}" })
                                        }
                                    }
                                }
                                // 0.8.4.1 · 005 · Plano de tarefa registrado: abre a tarefa real (se ainda existir).
                                message.officeId?.takeIf { it.endsWith(":plano") }?.removeSuffix(":plano")
                                    ?.takeIf { id -> chat.orchestrator.tasks.any { it.id == id } }?.let { id ->
                                        TextButton(onClick = { openTask(id) }) { Text("Ver tarefa") }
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
                    DelegationTaskCard(task, showDetails = task.current != null && !task.cancelled) { openTask(task.id) }
                }
                if (working) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                if (chat.delegationBusy) "A equipe está executando uma etapa…"
                                else if (chat.checkingTabs) "Verificando as sessões das abas…"
                                else if (chat.localChatCancelling) "Cancelando geração local…"
                                else if (!chat.localChatRunning && chat.localModels.running) "Encerrando a geração anterior no aparelho…"
                                else if (chat.localChatRunning || chat.localModels.running) "Helena Local · ${chat.localModels.selected.title}…"
                                else if (chat.activeEngine != null) "Executor · ${chat.activeEngine?.title}…"
                                else "Consultando as ferramentas da laCreme…",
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
                            executionStatus(chat.mode, chat.localModels.enabled, chat.localModels.selected.title, null, false, chat.failure)
                                .pause?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = scheme.primary) }
                            Text(chat.failure.orEmpty(), color = MaterialTheme.colorScheme.error)
                            if(chat.retryPrompt!=null && chat.draft.isBlank()) {
                                Text((chat.alternativeFrom?.let { "${it.title} não concluiu. " } ?: "") +
                                    "A API recebe o pedido e o histórico remoto desta conversa. Trechos do projeto exigem permissão. Pode consumir cota.",style=MaterialTheme.typography.bodySmall)
                                Row(Modifier.horizontalScroll(rememberScrollState())){
                                    if(chat.localAlternative) TextButton(onClick={chat.retryWith(null)}){Text(when {
                                        // 006 · Sob pausa térmica, “repetir” só verifica a temperatura antes (sem gerar se ainda quente).
                                        pauseKind(chat.failure) == PauseKind.THERMAL -> "Verificar temperatura e tentar"
                                        chat.alternativeFrom==null -> "Repetir local"
                                        else -> "Usar Helena Local" })}
                                    chat.fallbackChoices().forEach { engine ->
                                        TextButton(onClick={chat.retryWith(engine)}){Text("Autorizar ${engine.title} uma vez")}
                                    }
                                }
                            }
                            if (chat.progress != null && chat.blockedOrigin != null && chat.blockedOrigin != CredentialOrigin.REQUEST)
                                TextButton(enabled = !chat.connectionBusy, onClick = chat::retryClean) { Text("Tentar só com o pedido") }
                            if (chat.progress != null) {
                                if(chat.progress?.steps?.size==1) TextButton(enabled=!chat.routing,onClick=chat::consultPendingLocally){
                                    Text("Encerrar pedido e consultar memória offline")
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(enabled = !chat.connectionBusy, onClick = chat::runPending) { Text("Retomar pedido") }
                                    TextButton(onClick = chat::endPending) { Text("Encerrar pedido") }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Com o teclado aberto, a área de mídia sai para preservar a leitura.
        if (!typing) Column(Modifier.heightIn(max = 168.dp).verticalScroll(rememberScrollState())) { mediaControls() }
        if (teamActivity.isNotEmpty() && !typing) {
            // Estado real das etapas do escritório (fila persistida), não uma estimativa.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                teamActivity.forEach { (name, state) ->
                    AssistChip(onClick = openTasks, label = { Text("$name · $state", style = MaterialTheme.typography.labelSmall, maxLines = 1) })
                }
            }
        }
        val mediaRelevant = mediaAvailable && (chat.draft.isBlank() ||
            Regex("imag|foto|video|vídeo|anim|clipe", RegexOption.IGNORE_CASE).containsMatchIn(chat.draft))
        chat.lastMemoryUse?.takeIf { chat.useMemory && chat.entries.isNotEmpty() && !typing }?.let {
            Text(it, Modifier.padding(horizontal = 22.dp), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
        // 0.8.2 · Plano da Helena aguardando decisão nesta conversa: Aprovar / Ajustar / Cancelar sem sair do chat.
        val pendingPlan = chat.project?.let { p -> chat.workflows.runs.lastOrNull { it.orchestrated && it.planPending && it.follow == null &&
            it.projectId == p.id && it.thread == chat.activeThread } }
        if (pendingPlan != null && !typing) OrchestrationPlanCard(chat.workflows, pendingPlan)
        // 0.8.3 · Pedido ao Codex desta conversa: prévia exata (Aprovar e enviar / Recusar), espera, conferência ou limite.
        val codexRun = chat.project?.let { p -> chat.workflows.runs.lastOrNull { it.codexStage && it.projectId == p.id &&
            it.thread == chat.activeThread && it.state.open } }
        if (codexRun != null && !typing) CodexRunCard(chat, codexRun)
        if (codexDraft != null && chat.project != null) {
            val dest = chat.project!!
            val account = codexDraft.profile ?: chat.codex.state.chosenProfile(dest.id)
            val nick = chat.codex.profileOf(account)?.nickname ?: account
            val mode = if (directText085(codexDraft) && chat.codex.epoch085(dest.id, account) != null)
                "Pode sair sem prévia · consome cota" else "Revisão antes de enviar"
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Codex · $nick · $mode", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = Lavender)
                TextButton(onClick = { chat.codex.clearDestination(); chat.updateDraft(codexDraft.text) }) { Text("Cancelar destino") }
            }
        } else if (selected != null || !typing) CodexChatChip(chat)
        val suggestion = chat.project?.let { p -> suggestSkill(chat.draft, chat.skills.active(p.id)) }
        // 0.7.8 · Sugestão de fluxo: só abre a prévia no Workspace do projeto. A prévia não autoriza envio.
        LaunchedEffect(chat.project?.id) { if (chat.project != null) chat.workflows.load() }
        val flowSuggestion = if (suggestion == null) chat.project?.let { p -> suggestWorkflow(chat.draft, chat.workflows.definitionsFor(p.id)) } else null
        if (suggestion != null && !working) {
            AssistChip(onClick = { skillRun = suggestion to SkillOrigin.SUGGESTION },
                label = { Text("Sugestão da Helena · executar “${suggestion.name}” com prévia", style = MaterialTheme.typography.labelMedium) },
                modifier = Modifier.padding(horizontal = 16.dp))
        } else if (flowSuggestion != null && !working) {
            AssistChip(onClick = { chat.workflows.open(WorkflowScreen.Preview(flowSuggestion.id, WorkflowOrigin.SUGGESTION)); openProjects() },
                label = { Text("Sugestão da Helena · ver prévia do fluxo “${flowSuggestion.name}”", style = MaterialTheme.typography.labelMedium) },
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        Surface(
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp, top = 4.dp),
            color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(30.dp)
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
                            text = { Text("Delegar à equipe") },
                            leadingIcon = { Icon(Icons.Outlined.Groups, contentDescription = null) },
                            onClick = { toolsOpen = false; newTask() }
                        )
                        DropdownMenuItem(
                            text = { Text("Executar skill") },
                            leadingIcon = { Icon(Icons.Outlined.Psychology, contentDescription = null) },
                            onClick = { toolsOpen = false; skillPicker = true }
                        )
                        if (chat.project != null) DropdownMenuItem(
                            text = { Text("Executar fluxo") },
                            leadingIcon = { Icon(Icons.Outlined.Psychology, contentDescription = null) },
                            onClick = { toolsOpen = false; chat.workflows.open(); openProjects() }
                        )
                        DropdownMenuItem(
                            text = { Text("Consultar a memória") },
                            leadingIcon = { Icon(Icons.Outlined.Memory, contentDescription = null) },
                            enabled = chat.draft.isBlank(),
                            onClick = { toolsOpen = false; chat.updateDraft("Consulte a memória ") }
                        )
                        DropdownMenuItem(
                            text = { Text(if (chat.useMemory) "Memória no chat · ligada" else "Memória no chat · desligada") },
                            leadingIcon = { Icon(Icons.Outlined.Psychology, contentDescription = null) },
                            onClick = { toolsOpen = false; control = true }
                        )
                        if (mediaRelevant) DropdownMenuItem(
                            text = { Text("Imagem → Vídeo") },
                            leadingIcon = { Icon(Icons.Outlined.Movie, contentDescription = null) },
                            enabled = !mediaWorking,
                            onClick = {
                                toolsOpen = false
                                newMedia()
                            }
                        )
                        if (chat.connected.isEmpty()) {
                            DropdownMenuItem(text = { Text("Configurar conexão") },
                                leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) }, onClick = {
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
                                "Pergunte à Helena", color = scheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        inner()
                    }
                }
                FilledIconButton(
                    onClick = send, shape = CircleShape,
                    enabled = !working && chat.draft.isNotBlank() && !chat.routing &&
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
internal fun HelenaThreadHistory(chat: HelenaChat, close: () -> Unit) {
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
internal fun ConnectionsDialog(chat: HelenaChat, browser: AccountBrowser, initial: OfficeLink?, close: () -> Unit) {
    var editing by rememberSaveable(initial?.target) {
        mutableStateOf(initial?.takeIf { it.kind == OfficeKind.API }?.let { Engine.valueOf(it.target) })
    }
    val policy = chat.intelligence
    var consent by rememberSaveable { mutableStateOf(false) }
    val engine = editing
    var localSettings by rememberSaveable(initial?.target) { mutableStateOf(initial?.kind == OfficeKind.LOCAL) }
    var genesisOpen by rememberSaveable { mutableStateOf(false) }
    if (genesisOpen) {
        GenesisScreen(chat.genesis) { genesisOpen=false }
        return
    }
    if (localSettings) {
        LocalModelsDialog(chat.localModels) { localSettings = false }
        return
    }
    if (engine == null) {
        AlertDialog(
            onDismissRequest = close,
            title = { Text("Inteligência da Helena") },
            text = {
                // 0.8.1 · Três blocos: quem responde (preferência + disponibilidade), custos (permissão explícita) e
                // inteligência no aparelho. "Configurar" quando falta chave; "Indisponível" quando o serviço avisou.
                val idleNow = !chat.busy && !chat.connectionBusy
                Column(Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Quem responde", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text("A ordem define a preferência. Desligar tira o serviço da lista sem apagar a chave.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val primary = policy.order.firstOrNull { it in PlanningEngines && it !in policy.disabled }
                    policy.order.forEachIndexed { index, provider ->
                        val configured = provider in chat.connected
                        val unavailable = chat.availability[provider]
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(provider.title + if (provider == primary && configured) " · principal" else "", fontWeight = FontWeight.Medium)
                                Text(when {
                                    !configured -> "Sem chave"
                                    unavailable != null -> "Indisponível: $unavailable"
                                    else -> chat.model(provider)
                                }, style = MaterialTheme.typography.bodySmall,
                                    color = if (unavailable != null && configured) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (!configured) TextButton(enabled = idleNow, onClick = { chat.clearConnectionError(); editing = provider }) { Text("Configurar") }
                            else {
                                if (index > 0) IconButton(enabled = idleNow, onClick = {
                                    val moved = policy.order.toMutableList()
                                    moved.removeAt(index)
                                    moved.add(index - 1, provider)
                                    chat.updateIntelligence(policy.copy(order = moved))
                                }) { Icon(Icons.Outlined.KeyboardArrowUp, "Subir ${provider.title} na ordem") }
                                IconButton(enabled = idleNow, onClick = { chat.clearConnectionError(); editing = provider }) {
                                    Icon(Icons.Outlined.Tune, "Ajustar ${provider.title}")
                                }
                                Switch(checked = provider !in policy.disabled, enabled = idleNow, onCheckedChange = { enabled ->
                                    chat.updateIntelligence(policy.copy(disabled = if (enabled) policy.disabled - provider else policy.disabled + provider))
                                })
                            }
                        }
                    }
                    SettingsToggle("Trocar automaticamente entre serviços gratuitos", policy.fallback, idleNow) {
                        chat.updateIntelligence(policy.copy(fallback = it))
                    }
                    Text("Se o principal atingir o limite ou cair, a Helena usa outro gratuito autorizado. Desligado, você escolhe.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("Custos", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    SettingsToggle("Permitir chamadas pagas", policy.allowPaid, idleNow) {
                        if (it) consent = true else chat.updateIntelligence(policy.copy(allowPaid = false))
                    }
                    SettingsToggle("Confirmo que meu projeto Gemini está sem faturamento",
                        policy.geminiFreeConfirmed, idleNow && Engine.GEMINI in chat.connected) {
                        chat.updateIntelligence(policy.copy(geminiFreeConfirmed = it))
                    }
                    Text("A API Gemini não informa o plano de cobrança aqui. Confira em AI Studio. Última tarefa com API: ${chat.lastIntelligence ?: "nenhuma"}.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (BuildConfig.LOCAL_MODELS) {
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text("No aparelho", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = { localSettings = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (chat.localModels.enabled) "Modelos locais · em uso: ${chat.localModels.selected.title}" else "Modelos locais · desligados",
                                Modifier.fillMaxWidth())
                        }
                        TextButton(onClick = { genesisOpen = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Helena Genesis · identidade e módulos", Modifier.fillMaxWidth())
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
