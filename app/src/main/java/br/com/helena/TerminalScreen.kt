@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// 0.7.7 · Tela do Terminal, no roxo escuro da laCreme. Saída selecionável em monoespaçada, exemplos e IDs tocáveis
// que só preenchem o campo, prévia do Skills Engine na própria tela e ações alcançáveis com o teclado aberto.

private val TerminalInk = Color(0xFFE9E1F2)
private val TerminalSurface = Color(0xFF16121C)

@Composable
private fun terminalLineColor(kind: TerminalLineKind): Color = when (kind) {
    TerminalLineKind.COMMAND -> Lavender
    TerminalLineKind.ERROR -> ActivityRose
    TerminalLineKind.NOTICE -> Muted
    TerminalLineKind.RESULT -> ActivityMint
    TerminalLineKind.OUTPUT -> TerminalInk
}

@Composable
internal fun TerminalScreen(chat: HelenaChat, close: () -> Unit, openNode: (String) -> Unit, openTask: (String) -> Unit) {
    val terminal = chat.terminal
    val project = chat.project
    DisposableEffect(terminal) {
        terminal.openNode = openNode
        terminal.openTask = openTask
        onDispose { terminal.openNode = null; terminal.openTask = null }
    }
    LaunchedEffect(Unit) { terminal.open() }
    // Trocar de projeto no app leva o Terminal junto, sem herdar autorização, texto, prévia ou saída.
    LaunchedEffect(project?.id, terminal.loaded) { terminal.follow(project) }
    BackHandler(onBack = close)
    val space = terminal.space?.takeIf { it.projectId == project?.id }
    TerminalContent(project?.title, chat.projects.filter { it.id != project?.id }, !chat.busy, space, terminal.history,
        space?.let { terminal.drafts[it.projectId] }.orEmpty(), terminal, close, selectProject = { chat.selectProject(it) })
}

/** Conteúdo sem estado do Terminal: recebe o espaço publicado e devolve intenções. Renderizável sem o ViewModel. */
@Composable
internal fun TerminalContent(projectTitle: String?, otherProjects: List<ProjectDocument>, canSwitch: Boolean, space: TerminalSpace?,
    history: List<String>, draft: String, actions: TerminalActions, close: () -> Unit, selectProject: (ProjectDocument) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var confirmErase by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    if (confirmErase && space != null) AlertDialog(onDismissRequest = { confirmErase = false },
        title = { Text("Apagar histórico de ${space.title}?") },
        text = { Text("Remove só os comandos guardados deste projeto. A saída, as tarefas, a memória e os resultados não mudam. " +
            "Para limpar só a tela, use limpar.") },
        confirmButton = { TextButton(onClick = { confirmErase = false; actions.eraseHistory() }) { Text("Apagar histórico") } },
        dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Voltar") } })

    // Surface fixa a cor do conteúdo (Ink): sem ela, textos sem cor explícita saíam pretos sobre o fundo Night.
    Surface(Modifier.fillMaxSize(), color = Night, contentColor = Ink) {
    Column(Modifier.fillMaxSize()) {
        // Cabeçalho: voltar, título serifado, projeto e opções.
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LaCremeRoundButton(Icons.AutoMirrored.Filled.ArrowBack, "Voltar ao Workspace", onClick = close)
            Column(Modifier.weight(1f)) {
                Text("Terminal", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text((projectTitle ?: "Sem projeto") + " · comandos internos no aparelho", style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (space != null) Box {
                LaCremeRoundButton(Icons.Outlined.MoreVert, "Opções do Terminal") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    if (space.access == TerminalAccess.GRANTED) DropdownMenuItem(text = { Text("Revogar autorização") },
                        onClick = { menu = false; actions.revoke() })
                    else DropdownMenuItem(text = { Text("Autorizar nesta sessão") }, onClick = { menu = false; actions.authorize() })
                    DropdownMenuItem(text = { Text("Limpar saída") }, onClick = { menu = false; actions.clear() })
                    DropdownMenuItem(text = { Text("Apagar histórico deste projeto") }, enabled = history.isNotEmpty(),
                        onClick = { menu = false; confirmErase = true })
                    if (otherProjects.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Trocar projeto", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant)
                    }
                    otherProjects.forEach { p ->
                        DropdownMenuItem(text = { Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            enabled = canSwitch, onClick = { menu = false; selectProject(p) })
                    }
                }
            }
        }

        if (projectTitle == null) {
            TerminalProjectPicker(otherProjects, canSwitch, selectProject)
            return@Column
        }
        if (space == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            return@Column
        }

        // 0.8.4 · Estado em uma linha: autorização (sempre escrita) e, quando houver, o que espera você ou está em execução.
        // 0.8.6 · Etiquetas com ícone e palavra; quebram linha em 360 dp e fonte grande em vez de se espremer.
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (space.access) {
                TerminalAccess.GRANTED -> Visual086StatusTag(Visual086Tone.DONE, "Leitura autorizada nesta sessão")
                TerminalAccess.DENIED -> Visual086StatusTag(Visual086Tone.FAILED, "Autorização negada")
                TerminalAccess.ASK -> Visual086StatusTag(Visual086Tone.ATTENTION, "Aguardando autorização")
            }
            when (space.pending) {
                is TerminalPending.Preparing -> Visual086StatusTag(Visual086Tone.ACTIVE, "Preparando prévia")
                is TerminalPending.Preview, is TerminalPending.WorkflowStart -> Visual086StatusTag(Visual086Tone.REVIEW, "Prévia aguardando você")
                is TerminalPending.CancelRequest, is TerminalPending.WorkflowCancel -> Visual086StatusTag(Visual086Tone.REVIEW, "Cancelamento a confirmar")
                null -> if (space.watched.isNotEmpty() || space.flows.isNotEmpty())
                    Visual086StatusTag(Visual086Tone.ACTIVE, "${space.watched.size + space.flows.size} em execução")
            }
        }

        if (space.access != TerminalAccess.GRANTED) TerminalScopeCard(space, actions)

        // Saída: painel escuro, monoespaçado, selecionável. Rola para a última linha.
        val listState = rememberLazyListState()
        LaunchedEffect(space.output.lastOrNull()?.id) { if (space.output.isNotEmpty()) listState.animateScrollToItem(space.output.lastIndex) }
        // 0.8.4 · Com o teclado aberto a saída encolhe: a última linha volta a ficar visível acima do campo.
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        LaunchedEffect(imeOpen) { if (imeOpen && space.output.isNotEmpty()) listState.scrollToItem(space.output.lastIndex) }
        Surface(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(18.dp),
            color = TerminalSurface, contentColor = TerminalInk, border = BorderStroke(1.dp, scheme.outlineVariant)) {
            if (space.output.isEmpty()) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Comandos internos em português, um por vez.", style = MaterialTheme.typography.bodyMedium)
                Text("Toque num exemplo para preencher o campo. Nada é executado sem você enviar, e skills sempre passam pela prévia.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            } else SelectionContainer {
                LazyColumn(Modifier.fillMaxSize().semantics { liveRegion = LiveRegionMode.Polite }, state = listState,
                    contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(space.output, key = { it.id }) { line -> TerminalLineView(line, actions) }
                }
            }
        }

        space.pending?.let { TerminalPendingCard(it, actions) }

        // Exemplos tocáveis: só preenchem. Somem com texto no campo para não ocupar a tela do A14.
        if (draft.isEmpty() && space.pending == null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TerminalExamples.forEach { example ->
                AssistChip(onClick = { actions.fill(example) }, label = { Text(example, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }

        // Entrada em pílula. Enviar fica ao lado do campo; anterior, seguinte, copiar e limpar logo abaixo, visíveis com o teclado aberto.
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(draft, { actions.type(it) }, Modifier.weight(1f).semantics { contentDescription = "Comando do Terminal" },
                singleLine = true, shape = RoundedCornerShape(28.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                prefix = { Text("› ", color = Lavender, fontFamily = FontFamily.Monospace) },
                placeholder = { Text("ajuda", fontFamily = FontFamily.Monospace) },
                supportingText = if (draft.length > MaxTerminalInput - 80) {
                    { Text("${draft.length}/$MaxTerminalInput", color = if (draft.length > MaxTerminalInput) ActivityRose else scheme.onSurfaceVariant) }
                } else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { actions.submit(draft) }))
            Surface(onClick = { actions.submit(draft) }, enabled = draft.isNotBlank(), shape = CircleShape,
                color = if (draft.isNotBlank()) Lavender else scheme.surfaceContainerHigh, modifier = Modifier.size(48.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Enviar comando", tint = if (draft.isNotBlank()) Night else scheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TerminalToolButton(Icons.Outlined.KeyboardArrowUp, "Comando anterior", "Anterior", history.isNotEmpty()) { actions.recall(true) }
            TerminalToolButton(Icons.Outlined.KeyboardArrowDown, "Comando seguinte", "Seguinte", space.cursor != null) { actions.recall(false) }
            TerminalToolButton(Icons.Outlined.ContentCopy, "Copiar a saída do Terminal", if (copied) "Copiado" else "Copiar saída",
                space.output.isNotEmpty()) {
                clipboard.setText(AnnotatedString(space.output.joinToString("\n") { l ->
                    (if (l.kind.prefix.isNotEmpty()) l.kind.prefix + " " else "") + l.text }))
                copied = true
            }
            TextButton(onClick = { actions.clear() }, enabled = space.output.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) { Text("Limpar") }
        }
        LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1800); copied = false } }
    }
    }
}

@Composable
private fun TerminalToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, label: String,
    enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(50), color = scheme.surfaceContainerHigh,
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = description }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = .5f))
            Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = .5f))
        }
    }
}

@Composable
private fun TerminalLineView(line: TerminalLine, terminal: TerminalActions) {
    val color = terminalLineColor(line.kind)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (line.kind == TerminalLineKind.RESULT || line.kind == TerminalLineKind.ERROR)
            Box(Modifier.width(2.dp).heightIn(min = 18.dp).background(color.copy(alpha = .7f)))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Resultado de skill: cabeçalho de estado em monoespaçada e o corpo em Markdown, como no chat.
            val split = if (line.kind == TerminalLineKind.RESULT) line.text.indexOf("\n\n") else -1
            Text((if (line.kind.prefix.isNotEmpty()) line.kind.prefix + " " else "") + (if (split > 0) line.text.substring(0, split) else line.text),
                color = color, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = if (line.kind == TerminalLineKind.COMMAND) FontWeight.SemiBold else FontWeight.Normal)
            if (split > 0) Surface(shape = RoundedCornerShape(14.dp), color = Panel, contentColor = Ink) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { ChatMarkdown(line.text.substring(split + 2)) }
            }
            if (line.actions.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.actions.forEach { action ->
                    val accent = when (action.kind) {
                        TerminalAction.Kind.FILL -> Lavender
                        TerminalAction.Kind.OPEN_NODE -> ActivityMint
                        TerminalAction.Kind.OPEN_TASK, TerminalAction.Kind.OPEN_WORKFLOW -> Periwinkle
                    }
                    LaCremeShortcut(action.label, accent, onClick = { terminal.tap(action) })
                }
            }
        }
    }
}

@Composable
private fun TerminalScopeCard(space: TerminalSpace, terminal: TerminalActions) {
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(22.dp),
        color = scheme.surfaceContainerHigh, contentColor = Ink, border = BorderStroke(1.dp, ActivityAmber.copy(alpha = .45f))) {
        // 0.8.4 · Ação primeiro, texto do alcance logo abaixo (rolável): os botões nunca ficam cortados.
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LaCremeSectionLabel("Alcance do Terminal", ActivityAmber)
            Text("Leitura local de ${space.title}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { terminal.authorize() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Autorizar nesta sessão") }
                if (space.access == TerminalAccess.ASK) TextButton(onClick = { terminal.deny() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Agora não") }
            }
            Text(TerminalScopeText, Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

/** Prévia real do Skills Engine, pedido de cancelamento ou preparação em andamento, acima do campo. */
@Composable
private fun TerminalPendingCard(pending: TerminalPending, terminal: TerminalActions) {
    val scheme = MaterialTheme.colorScheme
    var sent by remember(pending) { mutableStateOf(false) }
    val accent by animateColorAsState(if (pending is TerminalPending.Preparing) Lavender else ActivityAmber, tween(180), label = "pending")
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(22.dp),
        color = scheme.surfaceContainerHigh, contentColor = Ink, border = BorderStroke(1.dp, accent.copy(alpha = .55f))) {
        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (pending) {
                is TerminalPending.Preparing -> {
                    LaCremeSectionLabel("Preparando prévia", Lavender)
                    Text(pending.skillName, fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is TerminalPending.Preview -> {
                    val run = pending.run
                    LaCremeSectionLabel("Prévia · confirme para executar", ActivityAmber)
                    Text("${run.skillName} · v${run.skillVersion}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TerminalField("Projeto", run.projectTitle)
                    TerminalField("Executor", run.executor.title + run.engine?.let { " ($it)" }.orEmpty())
                    TerminalField("Destino", run.destination)
                    if (run.inputs.isNotEmpty()) TerminalField("Entradas", run.inputs.entries.joinToString(" · ") { "${it.key}: ${it.value.take(80)}" })
                    Text("Dados compartilhados", style = MaterialTheme.typography.labelLarge, color = Lavender)
                    run.selected.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    pending.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = ActivityAmber) }
                    if (run.outgoing.isNotBlank()) {
                        Text("Texto que sairá do aparelho", style = MaterialTheme.typography.labelLarge, color = Lavender)
                        Surface(shape = RoundedCornerShape(12.dp), color = TerminalSurface, contentColor = TerminalInk) {
                            SelectionContainer { Text(run.outgoing, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
                        }
                    } else Text("Nada sai do aparelho.", style = MaterialTheme.typography.bodySmall, color = ActivityMint)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !sent, onClick = { sent = true; terminal.confirmPreview() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Confirmar e executar") }
                        TextButton(enabled = !sent, onClick = { sent = true; terminal.discardPreview() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Descartar") }
                    }
                }
                is TerminalPending.WorkflowStart -> {
                    LaCremeSectionLabel("Prévia do fluxo · confirmar só inicia", ActivityAmber)
                    Text(pending.definition.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TerminalField("ID", pending.definition.id)
                    TerminalField("Revisão", pending.definition.revision.toString())
                    Text("Etapas", style = MaterialTheme.typography.labelLarge, color = Lavender)
                    pending.steps.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (pending.approvals.isEmpty()) Text("Todas as etapas rodam no aparelho. Nada sai do celular.", style = MaterialTheme.typography.bodySmall, color = ActivityMint)
                    pending.approvals.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = ActivityAmber) }
                    Text("Esta prévia não concede permissão de envio.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !sent, onClick = { sent = true; terminal.confirmPreview() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Iniciar fluxo") }
                        TextButton(enabled = !sent, onClick = { sent = true; terminal.discardPreview() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Descartar") }
                    }
                }
                is TerminalPending.WorkflowCancel -> {
                    val run = pending.run
                    LaCremeSectionLabel("Cancelar fluxo?", ActivityAmber)
                    Text("${run.name} · ${run.state.title} · ${run.progress} · id ${shortRunId(run.id)}", fontWeight = FontWeight.SemiBold)
                    Text("As etapas futuras não rodam. Etapas concluídas ficam registradas. " +
                        (if (run.steps.any { it.taskId != null }) "Um envio manual já feito na aba não é desfeito; a tarefa do escritório continua registrada."
                        else "Nada saiu do aparelho até agora."), style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !sent, onClick = { sent = true; terminal.confirmCancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Confirmar cancelamento") }
                        TextButton(enabled = !sent, onClick = { sent = true; terminal.keepRunning() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Manter") }
                    }
                }
                is TerminalPending.CancelRequest -> {
                    val run = pending.run
                    LaCremeSectionLabel("Cancelar execução?", ActivityAmber)
                    Text("${run.skillName} · ${run.state.title} · id ${shortRunId(run.id)}", fontWeight = FontWeight.SemiBold)
                    Text(if (run.state == SkillRunState.WAITING) "Cancelar aqui não desfaz um envio manual já feito na aba. A tarefa do escritório continua registrada."
                        else "A execução para e fica registrada como cancelada. Nada é reenviado.", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !sent, onClick = { sent = true; terminal.confirmCancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Confirmar cancelamento") }
                        TextButton(enabled = !sent, onClick = { sent = true; terminal.keepRunning() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Manter") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalField(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

/** Sem projeto ativo: o Terminal oferece a seleção, nunca a conversa geral. */
@Composable
private fun TerminalProjectPicker(projects: List<ProjectDocument>, enabled: Boolean, select: (ProjectDocument) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LaCremeSectionLabel("Escolha um projeto")
        Text("O Terminal trabalha dentro de um espaço e só lê dados dele. Escolha onde abrir.", style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant)
        if (projects.isEmpty()) LaCremeEmptyState("Nenhum projeto", "Crie um projeto no Workspace para usar o Terminal.")
        projects.forEach { p ->
            Surface(onClick = { select(p) }, enabled = enabled, shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(brainIdentityColor(p.id)))
                    Text(p.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Abrir", color = Lavender, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
