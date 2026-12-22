package br.com.helena

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// 0.7.8 · Fluxos do Workspace, no roxo escuro da laCreme. Uma coluna rolável por tela (leve em aparelhos modestos),
// botões de 48 dp, estado sempre escrito (a cor nunca é o único indicador) e voltar por gesto ou botão.

internal fun workflowStateColor(state: WorkflowRunState): Color = when (state) {
    WorkflowRunState.RUNNING -> Periwinkle
    WorkflowRunState.APPROVAL, WorkflowRunState.PAUSED, WorkflowRunState.CHECK -> ActivityAmber
    WorkflowRunState.REPLY -> Lavender
    WorkflowRunState.FAILED -> ActivityRose
    WorkflowRunState.CANCELLED -> Muted
    WorkflowRunState.DONE -> ActivityMint
}

private fun stepColor(state: WorkflowStepState): Color = when (state) {
    WorkflowStepState.DONE -> ActivityMint
    WorkflowStepState.FAILED, WorkflowStepState.INTERRUPTED -> ActivityRose
    WorkflowStepState.APPROVAL, WorkflowStepState.CHECK, WorkflowStepState.STALE -> ActivityAmber
    WorkflowStepState.RUNNING, WorkflowStepState.PREPARING -> Periwinkle
    WorkflowStepState.REPLY -> Lavender
    WorkflowStepState.PENDING, WorkflowStepState.CANCELLED, WorkflowStepState.SKIPPED -> Muted
}

@Composable
internal fun WorkflowsScreen(chat: HelenaChat, close: () -> Unit, openTask: (String) -> Unit, showChat: () -> Unit) {
    val wf = chat.workflows
    val project = chat.project
    LaunchedEffect(Unit) { wf.load() }
    val screen = wf.screen
    BackHandler { if (screen is WorkflowScreen.Home) close() else wf.screen = WorkflowScreen.Home }
    Surface(Modifier.fillMaxSize(), color = Night, contentColor = Ink) {
        Column(Modifier.fillMaxSize()) {
            val title = when (screen) {
                WorkflowScreen.Home -> "Fluxos"
                is WorkflowScreen.Editor -> if (screen.isNew) "Novo fluxo" else "Editar fluxo"
                is WorkflowScreen.Preview -> "Prévia do fluxo"
                is WorkflowScreen.Run -> "Execução do fluxo"
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LaCremeRoundButton(Icons.AutoMirrored.Filled.ArrowBack, if (screen is WorkflowScreen.Home) "Voltar ao Workspace" else "Voltar aos fluxos") {
                    if (screen is WorkflowScreen.Home) close() else wf.screen = WorkflowScreen.Home
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(project?.title ?: "Sem projeto", style = MaterialTheme.typography.bodySmall, color = Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (wf.busy || !wf.loaded) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            wf.message?.let { text ->
                // Aviso some sozinho depois de alguns segundos (e com Ok); o estado da execução fica sempre na tela.
                LaunchedEffect(text) { delay(6000); if (wf.message == text) wf.message = null }
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(14.dp), color = Panel,
                    border = BorderStroke(1.dp, Line)) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(text, Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { wf.message = null }) { Text("Ok") }
                    }
                }
            }
            if (project == null) {
                Column(Modifier.padding(18.dp)) {
                    LaCremeEmptyState("Escolha um projeto", "Fluxos pertencem a um Workspace. Abra um projeto para criar, iniciar ou retomar fluxos.")
                }
                return@Column
            }
            when (screen) {
                WorkflowScreen.Home -> WorkflowHome(chat, project)
                is WorkflowScreen.Editor -> WorkflowEditor(chat, project, screen.draft, screen.isNew)
                is WorkflowScreen.Preview -> WorkflowPreview(chat, project, screen)
                is WorkflowScreen.Run -> WorkflowRunView(chat, project, screen.runId, openTask, showChat)
            }
        }
    }
}

@Composable
private fun WfCard(modifier: Modifier = Modifier, accent: Color = Line, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Panel, border = BorderStroke(1.dp, accent.copy(alpha = .5f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

// ---- Início ------------------------------------------------------------------------------------------------------

@Composable
private fun WorkflowHome(chat: HelenaChat, project: ProjectDocument) {
    val wf = chat.workflows
    val defs = wf.definitionsFor(project.id)
    val runs = wf.runsFor(project.id)
    val open = runs.filter { it.state.open }
    val closed = runs.filter { !it.state.open }.take(8)
    var removing by remember { mutableStateOf<WorkflowDefinition?>(null) }
    removing?.let { def ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remover “${def.name}”?") },
            text = { Text("Remove só a definição deste projeto. Execuções concluídas continuam no histórico; tarefas, memória e resultados não mudam.") },
            confirmButton = { TextButton(onClick = { removing = null; wf.act { remove(project.id, def.id) } }) { Text("Remover") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Voltar") } })
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Sequências de skills e ferramentas deste projeto. O que sai do aparelho espera a sua aprovação.",
                style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        val suggestions = wf.suggestionsFor(project.id)
        if (suggestions.isNotEmpty()) item { LaCremeSectionLabel("Sugestões pendentes", ActivityAmber) }
        items(suggestions, key = { "s-" + it.id }) { s ->
            WfCard(accent = ActivityAmber) {
                Text(s.title, style = MaterialTheme.typography.bodyMedium)
                Text("Nada foi iniciado. Confirme para ver a prévia.", style = MaterialTheme.typography.bodySmall, color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { wf.acceptSuggestion(s) }) { Text("Ver prévia") }
                    TextButton(onClick = { wf.dismissSuggestion(s) }) { Text("Descartar") }
                }
            }
        }
        // 0.8.6 · O que depende de você (revisar, conferir, retomar, ver erro) separado do que só está rodando.
        val yours = open.filter { visual086RunNeedsYou(it.state) }
        val moving = open.filterNot { visual086RunNeedsYou(it.state) }
        if (yours.isNotEmpty()) item { Visual086SectionTitle("Precisam de você", yours.size.toString(), "Toque para revisar, conferir ou ver o erro.") }
        items(yours, key = { "r-" + it.id }) { RunLine(it) { wf.screen = WorkflowScreen.Run(it.id) } }
        if (moving.isNotEmpty()) item { Visual086SectionTitle("Em andamento", moving.size.toString(), "Seguem sozinhos; você acompanha a cada etapa.") }
        items(moving, key = { "r-" + it.id }) { RunLine(it) { wf.screen = WorkflowScreen.Run(it.id) } }
        item {
            Visual086SectionTitle("Seus fluxos", defs.size.takeIf { it > 0 }?.toString(),
                if (defs.isEmpty()) "Nenhum fluxo neste projeto ainda. Comece por um modelo abaixo ou crie do zero." else null)
        }
        items(defs, key = { "d-" + it.id }) { def ->
            var menu by remember { mutableStateOf(false) }
            val issues = remember(def, chat.skills.library) { wf.issues(def) }
            val blocking = blockingIssues(issues)
            WfCard(accent = if (def.enabled) Lavender else Line) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(def.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Versão ${def.revision} · " + plural(def.steps.size, "etapa", "etapas"), style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                    Box {
                        LaCremeRoundButton(Icons.Outlined.MoreVert, "Opções de ${def.name}") { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Editar") }, onClick = { menu = false; wf.screen = WorkflowScreen.Editor(def, false) })
                            DropdownMenuItem(text = { Text("Duplicar") }, onClick = {
                                menu = false
                                wf.screen = WorkflowScreen.Editor(duplicateWorkflow(def, wf.definitions.definitions, System.currentTimeMillis()), true)
                            })
                            DropdownMenuItem(text = { Text(if (def.enabled) "Desativar" else "Reativar") },
                                onClick = { menu = false; wf.act { setEnabled(project.id, def.id, !def.enabled) } })
                            DropdownMenuItem(text = { Text("Remover") }, onClick = { menu = false; removing = def })
                        }
                    }
                }
                if (def.description.isNotBlank()) Text(def.description, style = MaterialTheme.typography.bodySmall, color = Muted)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!def.enabled) LaCremePill("Desativado", Muted)
                    if (def.steps.any { it.external }) LaCremePill("Tem envio com aprovação", ActivityAmber)
                    else LaCremePill("Só no aparelho", ActivityMint)
                    if (def.steps.any { it.kind == WorkflowStepKind.TOOL }) LaCremePill("Ferramenta MCP", Lavender)
                    if (def.steps.any { it.branch != null }) LaCremePill("Ramos A/B", Periwinkle)
                    if (def.trigger == WorkflowTrigger.TASK_DONE) LaCremePill(if (def.triggerActive) "Sugere ao concluir tarefa" else "Gatilho desligado",
                        if (def.triggerActive) Periwinkle else Muted)
                    if (def.trigger == WorkflowTrigger.SCHEDULE) LaCremePill(if (def.triggerActive) "Sugere às ${def.schedule}" else "Horário desligado",
                        if (def.triggerActive) Periwinkle else Muted)
                    if (blocking.isNotEmpty()) LaCremePill("Revisar: " + plural(blocking.size, "problema", "problemas"), ActivityRose)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = def.enabled && !wf.busy, onClick = { wf.screen = WorkflowScreen.Preview(def.id, WorkflowOrigin.WORKSPACE) }) { Text("Iniciar") }
                    OutlinedButton(onClick = { wf.screen = WorkflowScreen.Editor(def, false) }) { Text("Editar") }
                }
            }
        }
        if (closed.isNotEmpty()) item { Visual086SectionTitle("Histórico recente", visual086Count(closed.size, 8)) }
        items(closed, key = { "h-" + it.id }) { RunLine(it) { wf.screen = WorkflowScreen.Run(it.id) } }
        item { Visual086SectionTitle("Modelos da laCreme", caption = "Pontos de partida prontos; nada roda até você iniciar.") }
        items(WorkflowTemplates, key = { "t-" + it.id }) { t ->
            WfCard {
                Text(t.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(t.description, style = MaterialTheme.typography.bodySmall, color = Muted)
                FilledTonalButton(onClick = { wf.newFromTemplate(t, project.id) }) { Text("Usar modelo") }
            }
        }
        item {
            OutlinedButton(onClick = { wf.newBlank(project.id) }, modifier = Modifier.fillMaxWidth()) { Text("Criar fluxo do zero") }
        }
    }
}

@Composable
private fun RunLine(run: WorkflowRun, open: () -> Unit) {
    val tone = visual086Tone(run.state)
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(18.dp), color = Panel,
        border = BorderStroke(1.dp, tone.color.copy(alpha = .4f))) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Visual086ToneIcon(tone)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(run.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Visual086StatusTag(tone, run.state.title, Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Text(run.progress + " etapas", style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1)
                }
                LinearProgressIndicator(progress = { run.done.toFloat() / run.steps.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth(),
                    color = tone.color, trackColor = Line)
                Text("${run.origin.title} · ${workflowClock(run.updated)}", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
    }
}

// ---- Editor ------------------------------------------------------------------------------------------------------

@Composable
private fun WorkflowEditor(chat: HelenaChat, project: ProjectDocument, draft: WorkflowDefinition, isNew: Boolean) {
    val wf = chat.workflows
    val library = chat.skills.library
    var def by remember(draft) { mutableStateOf(draft) }
    var activating by remember { mutableStateOf<SkillDefinition?>(null) }
    var adding by remember { mutableStateOf(false) }
    val issues = remember(def, library) { wf.issues(def) }
    val blocking = blockingIssues(issues)
    activating?.let { skill ->
        SkillActivationDialog(skill, project.title, { activating = null }) { wf.activate(project.id, skill.id); activating = null }
    }
    LazyColumn(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(def.name, { def = def.copy(name = it.take(MaxWorkflowNameLength)) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Nome do fluxo") }, supportingText = { Text("${def.name.length}/$MaxWorkflowNameLength") })
            if (def.template != null) Text("Criado a partir de um modelo da laCreme. Ajuste nome e ordem antes de salvar.",
                style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        item { LaCremeSectionLabel("Etapas (${def.steps.size}/$MaxWorkflowSteps)") }
        items(def.steps.size, key = { def.steps[it].id }) { index ->
            StepEditor(chat, def, index, library, issues.filter { it.step == index }, change = { def = it }, activate = { activating = it })
        }
        item {
            Box {
                OutlinedButton(enabled = def.steps.size < MaxWorkflowSteps, onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Adicionar etapa")
                }
                DropdownMenu(adding, { adding = false }) {
                    library.all.filter { it.manual }.forEach { skill ->
                        DropdownMenuItem(text = { Text(skill.title) }, onClick = {
                            adding = false
                            def = def.copy(steps = def.steps + workflowStepFor(skill))
                        })
                    }
                    DropdownMenuItem(text = { Text("Juntar ramos · no aparelho") }, onClick = {
                        adding = false
                        def = def.copy(steps = def.steps + workflowJoinStep())
                    })
                    val tools = chat.integrations.state.servers.filter { it.activeIn(project.id) && it.status == McpServerStatus.READY }
                        .flatMap { srv -> srv.tools.filter { it.support.supported }.map { srv to it } }
                    if (tools.isEmpty()) DropdownMenuItem(text = { Text("Ferramentas MCP: ative e teste um servidor em Integrações") }, enabled = false, onClick = {})
                    tools.forEach { (srv, tool) ->
                        DropdownMenuItem(text = { Text("Ferramenta ${tool.title.ifBlank { tool.name }} · ${srv.name}") }, onClick = {
                            adding = false
                            def = def.copy(steps = def.steps + workflowToolStep(srv.id, tool))
                        })
                    }
                }
            }
        }
        item {
            LaCremeSectionLabel("Resultado final")
            WorkflowFinish.entries.forEach { f ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(def.finish == f, role = Role.RadioButton) { def = def.copy(finish = f) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(def.finish == f, null)
                    Spacer(Modifier.width(8.dp))
                    Text(f.title, style = MaterialTheme.typography.bodyMedium)
                }
            }
            LaCremeSectionLabel("Gatilho")
            WorkflowTrigger.entries.forEach { t ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(def.trigger == t, role = Role.RadioButton) {
                    def = def.copy(trigger = t, triggerActive = t != WorkflowTrigger.MANUAL, schedule = if (t == WorkflowTrigger.SCHEDULE) def.schedule ?: "08:30" else def.schedule)
                }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(def.trigger == t, null)
                    Spacer(Modifier.width(8.dp))
                    Text(t.title, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (def.trigger == WorkflowTrigger.SCHEDULE) OutlinedTextField(def.schedule.orEmpty(), { def = def.copy(schedule = it.filter { c -> c.isDigit() || c == ':' }.take(5)) },
                Modifier.fillMaxWidth(), singleLine = true, label = { Text("Horário (HH:mm)") },
                supportingText = { Text("Cria uma sugestão por dia, conferida ao abrir o app e a cada minuto com ele aberto. O Android pode atrasar; a sugestão mostra o atraso.") })
            if (def.trigger != WorkflowTrigger.MANUAL) Text("Só cria sugestões pendentes. Nada começa sem você confirmar; tarefas do próprio fluxo não contam.",
                style = MaterialTheme.typography.bodySmall, color = Muted)
            Text("Início manual sempre disponível pelo Workspace, pelo chat e pelo Terminal (fluxo iniciar ${def.id}).",
                style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        val general = issues.filter { it.step == null }
        if (general.isNotEmpty()) item {
            LaCremeSectionLabel("Validação", if (blocking.isNotEmpty()) ActivityRose else ActivityAmber)
            general.forEach { IssueLine(it, library) { s -> activating = s } }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (blocking.isNotEmpty()) Text(if (blocking.size == 1) "Corrija o problema marcado antes de salvar." else "Corrija os ${blocking.size} problemas marcados antes de salvar.", color = ActivityRose,
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !wf.busy && blocking.none { it.activate == null }, onClick = {
                        wf.act({ if (it is WorkflowOutcome.Ok) wf.screen = WorkflowScreen.Home }) { save(def) }
                    }) { Text(if (isNew) "Salvar fluxo" else "Salvar alterações") }
                    TextButton(onClick = { wf.screen = WorkflowScreen.Home }) { Text("Descartar") }
                }
                if (!isNew) Text("Execuções já iniciadas continuam com a versão que usaram.", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
    }
}

@Composable
private fun IssueLine(issue: WorkflowIssue, library: SkillLibraryState, activate: (SkillDefinition) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text((if (issue.blocking) "• " else "◦ ") + issue.text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = if (issue.blocking) ActivityRose else ActivityAmber)
        issue.activate?.let { id -> library.find(id)?.let { skill -> TextButton(onClick = { activate(skill) }) { Text("Ativar") } } }
    }
}

@Composable
private fun StepEditor(chat: HelenaChat, def: WorkflowDefinition, index: Int, library: SkillLibraryState, issues: List<WorkflowIssue>,
    change: (WorkflowDefinition) -> Unit, activate: (SkillDefinition) -> Unit) {
    val step = def.steps[index]
    val skill = library.find(step.skillId).takeIf { step.kind == WorkflowStepKind.SKILL }
    var executorMenu by remember { mutableStateOf(false) }
    var conditionOpen by remember { mutableStateOf(false) }
    fun update(next: WorkflowStep) = change(def.copy(steps = def.steps.mapIndexed { i, s -> if (i == index) next else s }))
    // Uso das saídas desta etapa pelas etapas seguintes (visualização do encadeamento).
    val usedBy = def.steps.withIndex().flatMap { (i, s) ->
        s.inputs.mapNotNull { (name, v) -> if (v is WorkflowValue.Ref && v.stepId == step.id) "${v.output} → etapa ${i + 1} ($name)" else null } +
            listOfNotNull(s.condition?.takeIf { it.stepId == step.id }?.let { "condição da etapa ${i + 1}" })
    }
    if (conditionOpen) ConditionDialog(def, index, library, { conditionOpen = false }) { c -> conditionOpen = false; update(step.copy(condition = c)) }
    WfCard(accent = if (issues.any { it.blocking }) ActivityRose else if (step.kind == WorkflowStepKind.TOOL) ActivityAmber else Line) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Etapa ${index + 1}" + (step.branch?.let { " · ramo $it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = Lavender)
                Text(if (step.kind == WorkflowStepKind.SKILL) skill?.title ?: "${step.skillId} (não encontrada)" else stepTitle(step.copy(branch = null), library),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            LaCremeRoundButton(Icons.Outlined.KeyboardArrowUp, "Mover etapa ${index + 1} para cima", index > 0) { change(moveWorkflowStep(def, index, -1)) }
            LaCremeRoundButton(Icons.Outlined.KeyboardArrowDown, "Mover etapa ${index + 1} para baixo", index < def.steps.lastIndex) {
                change(moveWorkflowStep(def, index, 1))
            }
            LaCremeRoundButton(Icons.Outlined.Delete, "Remover etapa ${index + 1}", def.steps.size > 1) { change(removeWorkflowStep(def, index)) }
        }
        when (step.kind) {
            WorkflowStepKind.SKILL -> if (skill != null) {
                Box {
                    OutlinedButton(onClick = { executorMenu = true }) { Text("Executor: ${step.executor.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    DropdownMenu(executorMenu, { executorMenu = false }) {
                        allowedSkillExecutors(skill).forEach { e ->
                            DropdownMenuItem(text = { Text(e.title + if (e.external) " · pede aprovação" else "") }, onClick = {
                                executorMenu = false
                                update(step.copy(executor = e, branch = if (e.external) null else step.branch))
                            })
                        }
                    }
                }
                if (step.skillVersion != skill.version) TextButton(onClick = { update(step.copy(skillVersion = skill.version)) }) { Text("Usar a versão atual ${skill.version}") }
                skill.inputs.forEach { input ->
                    val value = step.inputs[input.name]
                    fun set(v: WorkflowValue?) = update(step.copy(inputs = if (v == null) step.inputs - input.name else step.inputs + (input.name to v)))
                    if (input.data) DataInputPicker(def, index, input.name, input.description, value as? WorkflowValue.Ref, library, ::set)
                    else OutlinedTextField((value as? WorkflowValue.Text)?.text.orEmpty(), { set(if (it.isEmpty()) null else WorkflowValue.Text(it.take(input.limit))) },
                        Modifier.fillMaxWidth(), label = { Text(input.name + if (input.required) " (obrigatória)" else "") },
                        supportingText = { Text(input.description) }, maxLines = 4)
                }
            }
            WorkflowStepKind.TOOL -> {
                val ref = step.tool!!
                val check = chat.integrations.tool(def.projectId, ref)
                Text("Destino: ${check.destination} · servidor ${check.serverName}", style = MaterialTheme.typography.bodySmall, color = ActivityAmber)
                Text("Sai do aparelho: só os argumentos que você aprovar na hora da chamada.", style = MaterialTheme.typography.labelSmall, color = Muted)
                val params = check.tool?.takeIf { it.schemaHash == ref.schemaHash }?.support?.params.orEmpty()
                params.forEach { p ->
                    val value = step.inputs[p.name]
                    fun set(v: WorkflowValue?) = update(step.copy(inputs = if (v == null) step.inputs - p.name else step.inputs + (p.name to v)))
                    if (p.type == McpParamType.STRING) {
                        DataInputPicker(def, index, p.name, p.description.ifBlank { "texto até ${p.limit} caracteres" }, value as? WorkflowValue.Ref, library, ::set)
                        if (value !is WorkflowValue.Ref) OutlinedTextField((value as? WorkflowValue.Text)?.text.orEmpty(),
                            { set(if (it.isEmpty()) null else WorkflowValue.Text(it.take(p.limit))) }, Modifier.fillMaxWidth(),
                            label = { Text("${p.name} · texto fixo" + if (p.required) " (obrigatório)" else "") }, maxLines = 3)
                    } else OutlinedTextField((value as? WorkflowValue.Text)?.text.orEmpty(), { set(if (it.isEmpty()) null else WorkflowValue.Text(it.take(40))) },
                        Modifier.fillMaxWidth(), singleLine = true, label = { Text("${p.name} (${p.type.title})" + if (p.required) " · obrigatório" else "") })
                }
                if (check.tool != null && check.tool.schemaHash != ref.schemaHash) Text("O contrato da ferramenta mudou. Salvar usa o contrato atual e exige nova aprovação em cada chamada.",
                    style = MaterialTheme.typography.bodySmall, color = ActivityAmber)
            }
            WorkflowStepKind.JOIN -> {
                Text("Reúne no aparelho as saídas escolhidas, cada uma numa seção. Espera os dois ramos.", style = MaterialTheme.typography.bodySmall, color = Muted)
                step.inputs.forEach { (name, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val r = v as? WorkflowValue.Ref
                        Text("$name ← " + (r?.let { ref -> "etapa ${def.steps.indexOfFirst { it.id == ref.stepId } + 1} · ${ref.output}" } ?: "texto"),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { update(step.copy(inputs = step.inputs - name)) }) { Text("Retirar") }
                    }
                }
                DataInputPicker(def, index, "entrada", "Adicionar uma saída de etapa anterior", null, library) { v ->
                    val r = v as? WorkflowValue.Ref ?: return@DataInputPicker
                    val base = r.output.filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "saida" }
                    val name = (listOf(base) + (2..9).map { "${base}_$it" }).first { it !in step.inputs }
                    update(step.copy(inputs = step.inputs + (name to r)))
                }
            }
        }
        if (!step.external && step.kind != WorkflowStepKind.JOIN) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Ramo:", style = MaterialTheme.typography.labelSmall, color = Muted)
            (listOf<String?>(null) + WorkflowBranches).forEach { b ->
                FilterChip(step.branch == b, { update(step.copy(branch = b)) }, { Text(b?.let { "Ramo $it" } ?: "Sem ramo") })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(step.condition?.let { c -> "Só roda se " + c.describe(def.steps.indexOfFirst { it.id == c.stepId } + 1) } ?: "Sem condição: sempre roda.",
                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = if (step.condition != null) Periwinkle else Muted)
            if (index > 0) TextButton(onClick = { conditionOpen = true }) { Text(if (step.condition == null) "Condição" else "Alterar") }
            if (step.condition != null) TextButton(onClick = { update(step.copy(condition = null)) }) { Text("Tirar") }
        }
        stepOutputs(step, library)?.let { outputs ->
            Text("Saídas: " + outputs.joinToString { it.name + if (it.fromMemory) " (memória)" else "" }, style = MaterialTheme.typography.labelSmall, color = Muted)
        }
        if (usedBy.isNotEmpty()) Text("Usada por: " + usedBy.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = Periwinkle)
        issues.forEach { IssueLine(it, library, activate) }
    }
}

/** Condição simples: etapa anterior, campo (estado ou saída tipada), operador e valor. */
@Composable
private fun ConditionDialog(def: WorkflowDefinition, index: Int, library: SkillLibraryState, dismiss: () -> Unit, save: (WorkflowCondition) -> Unit) {
    val current = def.steps[index].condition
    val sources = def.steps.take(index).withIndex().filter { (i, s) -> workflowDependencies(def)[index].contains(i) }
    var source by remember { mutableStateOf(current?.stepId ?: sources.lastOrNull()?.value?.id) }
    var field by remember { mutableStateOf(current?.field ?: ConditionStateField) }
    var op by remember { mutableStateOf(current?.op ?: ConditionOp.EQ) }
    var value by remember { mutableStateOf(current?.value ?: "concluida") }
    var menu by remember { mutableIntStateOf(0) }
    val sourceStep = def.steps.firstOrNull { it.id == source }
    val fields = listOf(ConditionStateField) + (sourceStep?.let { stepOutputs(it, library) }?.map { it.name }.orEmpty())
    AlertDialog(onDismissRequest = dismiss, title = { Text("Condição da etapa ${index + 1}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Se a condição for falsa, a etapa é pulada e o fluxo segue. Use “estado” (concluida ou pulada) ou um campo tipado, como palavras.",
                style = MaterialTheme.typography.bodySmall)
            Box {
                OutlinedButton(onClick = { menu = 1 }) { Text(sourceStep?.let { "Etapa ${def.steps.indexOf(it) + 1} · ${stepTitle(it, library)}" } ?: "Escolha a etapa", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                DropdownMenu(menu == 1, { menu = 0 }) {
                    sources.forEach { (i, s) -> DropdownMenuItem(text = { Text("Etapa ${i + 1} · ${stepTitle(s, library)}") }, onClick = { menu = 0; source = s.id; field = ConditionStateField }) }
                }
            }
            Box {
                OutlinedButton(onClick = { menu = 2 }) { Text("Campo: $field") }
                DropdownMenu(menu == 2, { menu = 0 }) { fields.forEach { f -> DropdownMenuItem(text = { Text(f) }, onClick = { menu = 0; field = f }) } }
            }
            Box {
                OutlinedButton(onClick = { menu = 3 }) { Text("Operador: ${op.title}") }
                DropdownMenu(menu == 3, { menu = 0 }) { ConditionOp.entries.forEach { o -> DropdownMenuItem(text = { Text(o.title) }, onClick = { menu = 0; op = o }) } }
            }
            if (!op.unary) OutlinedTextField(value, { value = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(if (op.numeric) "Número" else "Valor") })
        }
    }, confirmButton = { TextButton(enabled = source != null, onClick = { save(WorkflowCondition(source!!, field, op, if (op.unary) "" else value.trim())) }) { Text("Aplicar") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Voltar") } })
}

@Composable
private fun DataInputPicker(def: WorkflowDefinition, index: Int, name: String, description: String, current: WorkflowValue.Ref?, library: SkillLibraryState,
    set: (WorkflowValue?) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val visible = workflowDependencies(def).getOrNull(index).orEmpty()
    val choices = def.steps.take(index).withIndex().filter { it.index in visible }.flatMap { (i, s) ->
        stepOutputs(s, library).orEmpty().map { o -> Triple(i, s, o) }
    }
    val label = current?.let { ref ->
        val i = def.steps.indexOfFirst { it.id == ref.stepId }
        if (i < 0) "Etapa removida · ${ref.output}" else "Saída da etapa ${i + 1} · ${ref.output}"
    } ?: "Sem dado"
    Column {
        Text("$name (dados): $description", style = MaterialTheme.typography.bodySmall, color = Muted)
        Box {
            OutlinedButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = "Origem de $name: $label" }) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Sem dado") }, onClick = { menu = false; set(null) })
                if (choices.isEmpty()) DropdownMenuItem(text = { Text("Nenhuma etapa anterior compatível") }, enabled = false, onClick = {})
                choices.forEach { (i, s, o) ->
                    DropdownMenuItem(text = { Text("Etapa ${i + 1} · ${o.title}" + if (o.fromMemory) " · memória" else "") },
                        onClick = { menu = false; set(WorkflowValue.Ref(s.id, o.name)) })
                }
            }
        }
    }
}

// ---- Prévia ------------------------------------------------------------------------------------------------------

@Composable
private fun WorkflowPreview(chat: HelenaChat, project: ProjectDocument, screen: WorkflowScreen.Preview) {
    val wf = chat.workflows
    val def = wf.definitions.find(project.id, screen.definitionId)
    if (def == null) {
        Column(Modifier.padding(18.dp)) { LaCremeEmptyState("Fluxo não encontrado", "Este fluxo não existe em ${project.title}. Nada foi iniciado.") }
        return
    }
    val library = chat.skills.library
    val issues = remember(def, library) { wf.issues(def) }
    val blocking = blockingIssues(issues)
    var activating by remember { mutableStateOf<SkillDefinition?>(null) }
    activating?.let { skill -> SkillActivationDialog(skill, project.title, { activating = null }) { wf.activate(project.id, skill.id); activating = null } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(def.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Projeto ${project.title} · rev. ${def.revision} · origem: ${screen.origin.title}", style = MaterialTheme.typography.bodySmall, color = Muted)
        if (def.description.isNotBlank()) Text(def.description, style = MaterialTheme.typography.bodySmall)
        def.steps.forEachIndexed { i, step ->
            WfCard(accent = if (step.external) ActivityAmber else Line) {
                Text("${i + 1}. ${stepTitle(step, library)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(stepExecutorTitle(chat, def.projectId, step), style = MaterialTheme.typography.bodySmall, color = Muted)
                step.condition?.let { c -> Text("Só roda se " + c.describe(def.steps.indexOfFirst { it.id == c.stepId } + 1), style = MaterialTheme.typography.labelSmall, color = Periwinkle) }
                val refs = step.inputs.values.filterIsInstance<WorkflowValue.Ref>()
                if (refs.isNotEmpty()) Text("Recebe: " + refs.joinToString { r -> "etapa ${def.steps.indexOfFirst { it.id == r.stepId } + 1} · ${r.output}" },
                    style = MaterialTheme.typography.labelSmall, color = Periwinkle)
                if (step.external) Text("Sai do aparelho só depois que você conferir o texto exato e aprovar.",
                    style = MaterialTheme.typography.labelSmall, color = ActivityAmber)
            }
        }
        issues.forEach { IssueLine(it, library) { s -> activating = s } }
        Text("Esta prévia não autoriza nenhum envio. Etapas locais rodam no aparelho; cada envio pede aprovação própria.",
            style = MaterialTheme.typography.bodySmall, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = def.enabled && blocking.isEmpty() && !wf.busy, onClick = {
                wf.start(project.id, def.id, screen.origin, screen.event)
            }) { Text("Iniciar fluxo") }
            OutlinedButton(onClick = { wf.screen = WorkflowScreen.Editor(def, false) }) { Text("Editar") }
            TextButton(onClick = { wf.screen = WorkflowScreen.Home }) { Text("Voltar") }
        }
    }
}

// ---- Execução ----------------------------------------------------------------------------------------------------

@Composable
private fun WorkflowRunView(chat: HelenaChat, project: ProjectDocument, runId: String, openTask: (String) -> Unit, showChat: () -> Unit) {
    val wf = chat.workflows
    val run = wf.run(runId)?.takeIf { it.projectId == project.id }
    if (run == null) {
        Column(Modifier.padding(18.dp)) {
            LaCremeEmptyState("Execução não encontrada", "Esta execução não pertence a ${project.title}. Troque para o projeto dela no Workspace.")
        }
        return
    }
    val library = chat.skills.library
    var confirmCancel by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Triple<Int, String, String>?>(null) }
    if (confirmCancel) AlertDialog(onDismissRequest = { confirmCancel = false }, title = { Text("Cancelar “${run.name}”?") },
        text = { Text("As próximas etapas não serão executadas. Etapas concluídas ficam registradas e eu explico o que já saiu do aparelho.") },
        confirmButton = { TextButton(onClick = { confirmCancel = false; wf.act { cancel(run.id, project.id, run.version) } }) { Text("Cancelar fluxo") } },
        dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Continuar") } })
    editing?.let { (index, name, initial) ->
        var text by remember(editing) { mutableStateOf(initial) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Alterar “$name” da etapa ${index + 1}") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(text, { text = it.take(MaxSkillInputLength) }, Modifier.fillMaxWidth(), maxLines = 6)
                Text("Vale só para esta execução. Se a etapa já foi concluída, ela e as dependentes serão refeitas e revisadas.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { editing = null; wf.act { editInput(run.id, project.id, run.version, index, name, text) } }) { Text("Alterar") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Voltar") } })
    }
    val color = workflowStateColor(run.state)
    LazyColumn(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(run.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("${run.projectTitle} · ${run.origin.title} · versão ${run.snapshot.revision}",
                style = MaterialTheme.typography.bodySmall, color = Muted)
            Row(Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LaCremePill("${run.state.title} · ${run.progress} etapas", color)
                if (run.pauseRequested && run.state == WorkflowRunState.RUNNING) LaCremePill("Pausa após a etapa atual", ActivityAmber)
            }
            LinearProgressIndicator(progress = { run.done.toFloat() / run.steps.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth(), color = color)
            run.pause?.let { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = ActivityAmber) }
            run.notice?.let { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall) }
        }
        item { RunControls(chat, project, run, cancel = { confirmCancel = true }) }
        if (run.state == WorkflowRunState.APPROVAL) item(key = "approval-${run.version}") {
            if (run.snapshot.steps.getOrNull(run.currentIndex)?.kind == WorkflowStepKind.TOOL) ToolApprovalCard(chat, project, run) else ApprovalCard(chat, project, run)
        }
        // 0.8.1 · Linha do tempo vertical: trilho com marcadores; a etapa atual vem expandida e destacada.
        items(run.steps.size, key = { "step-" + run.steps[it].stepId }) { i ->
            val stepColor = stepColor(run.steps[i].state)
            val current = i == run.currentIndex && run.state.open
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Column(Modifier.width(22.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(2.dp).height(14.dp).background(if (i == 0) Color.Transparent else Line))
                    Box(Modifier.size(if (current) 14.dp else 10.dp).clip(CircleShape).background(stepColor))
                    Box(Modifier.width(2.dp).weight(1f).background(if (i == run.steps.lastIndex) Color.Transparent else Line))
                }
                Box(Modifier.weight(1f).padding(start = 8.dp)) {
                    StepRunCard(chat, run, i, library, openTask, edit = { name, value -> editing = Triple(i, name, value) })
                }
            }
        }
        if (run.state == WorkflowRunState.CHECK) item { CheckCard(chat, project, run, openTask) }
        run.result?.let { result ->
            item {
                LaCremeSectionLabel("Resultado final", ActivityMint)
                WfCard(accent = ActivityMint) {
                    SelectionContainer { ChatMarkdown(result) }
                    if (run.delivered && run.thread != null && chat.threadExists(project.id, run.thread)) TextButton(onClick = {
                        if (chat.project?.id == run.projectId) { chat.selectThread(run.thread); wf.close(); showChat() }
                    }) { Text("Abrir na conversa de origem") }
                    else Text("Disponível aqui e em Workspace → Resultados.", style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
        }
        if (run.log.isNotEmpty()) item {
            var expanded by remember { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Ocultar registro" else "Ver registro (${run.log.size})") }
            if (expanded) run.log.reversed().forEach {
                Text("${workflowClock(it.at)} · ${it.text}", style = MaterialTheme.typography.labelSmall, color = Muted, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun RunControls(chat: HelenaChat, project: ProjectDocument, run: WorkflowRun, cancel: () -> Unit) {
    val wf = chat.workflows
    if (!run.state.open) return
    val current = run.steps.getOrNull(run.currentIndex)
    val failedStep = current?.state in setOf(WorkflowStepState.FAILED, WorkflowStepState.INTERRUPTED, WorkflowStepState.CANCELLED)
    val wait = current?.retryAt?.takeIf { it > System.currentTimeMillis() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        current?.failure?.let { workflowPauseTitle(it) }?.let { title ->
            Text(title + (wait?.let { " · aguarde até ${workflowClock(it)}" } ?: "") + ". O provedor não é trocado sozinho.",
                style = MaterialTheme.typography.bodySmall, color = ActivityAmber)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (run.state) {
                WorkflowRunState.RUNNING -> if (!run.pauseRequested) OutlinedButton(enabled = !wf.busy,
                    onClick = { wf.act { pause(run.id, project.id, run.version) } }) { Text("Pausar entre etapas") }
                WorkflowRunState.PAUSED, WorkflowRunState.FAILED -> Button(enabled = !wf.busy && wait == null,
                    onClick = { wf.act { resume(run.id, project.id, run.version) } }) { Text(if (failedStep) "Repetir etapa ${run.currentIndex + 1}" else "Continuar") }
                else -> Unit
            }
            TextButton(enabled = !wf.busy, onClick = cancel) { Text("Cancelar fluxo") }
        }
    }
}

@Composable
private fun StepRunCard(chat: HelenaChat, run: WorkflowRun, index: Int, library: SkillLibraryState, openTask: (String) -> Unit,
    edit: (String, String) -> Unit) {
    val step = run.steps[index]
    val def = run.snapshot.steps[index]
    val skill = library.find(def.skillId).takeIf { def.kind == WorkflowStepKind.SKILL }
    var expanded by remember { mutableStateOf(index == run.currentIndex && run.state.open) }
    val color = stepColor(step.state)
    WfCard(accent = if (index == run.currentIndex && run.state.open) color else Line) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${index + 1}. ${stepTitle(def, library)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            LaCremePill(step.state.title, color)
        }
        Text(stepExecutorTitle(chat, run.projectId, def) + (if (step.attempt > 1) " · tentativa ${step.attempt}" else "") +
            "",
            style = MaterialTheme.typography.labelSmall, color = Muted)
        if (def.kind == WorkflowStepKind.TOOL && step.state == WorkflowStepState.DONE) step.outputs.filterKeys { it != "resultado" }.takeIf { it.isNotEmpty() }?.let { o ->
            Text(o.entries.joinToString(" · ") { "${it.key}: ${it.value}" }, style = MaterialTheme.typography.bodyMedium, color = ActivityMint,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        step.issue?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (step.state == WorkflowStepState.DONE) Muted else ActivityAmber) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (step.outputs.isNotEmpty()) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Ocultar saída" else "Conferir saída") }
            step.taskId?.let { id -> TextButton(onClick = { openTask(id) }) { Text("Abrir tarefa") } }
            val editable = step.state !in setOf(WorkflowStepState.APPROVAL, WorkflowStepState.RUNNING, WorkflowStepState.PREPARING,
                WorkflowStepState.REPLY, WorkflowStepState.CHECK)
            if (run.state.open && skill != null && editable && !(def.external && step.state == WorkflowStepState.DONE)) {
                skill.inputs.filter { !it.data && def.inputs[it.name] !is WorkflowValue.Ref }.forEach { input ->
                    val value = step.edits[input.name] ?: (def.inputs[input.name] as? WorkflowValue.Text)?.text.orEmpty()
                    TextButton(onClick = { edit(input.name, value) }) { Text("Alterar ${input.name}") }
                }
            }
        }
        if (step.state == WorkflowStepState.REPLY) Text("Envie manualmente pela aba vinculada e registre a resposta na tarefa. " +
            "Você pode sair, trocar de projeto ou fechar o app: o fluxo continua deste ponto.", style = MaterialTheme.typography.bodySmall, color = Lavender)
        if (expanded) step.outputs.forEach { (name, value) ->
            Text(name.uppercase(), style = MaterialTheme.typography.labelSmall, color = Lavender)
            SelectionContainer { Text(value.take(MaxWorkflowOutput), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun ApprovalCard(chat: HelenaChat, project: ProjectDocument, run: WorkflowRun) {
    val wf = chat.workflows
    val index = run.currentIndex
    val saved = run.steps.getOrNull(index)
    var edits by remember(run.id, index) { mutableStateOf(saved?.edits.orEmpty()) }
    var excluded by remember(run.id, index) { mutableStateOf(saved?.excluded.orEmpty()) }
    var approval by remember(run.id, index) { mutableStateOf<WorkflowApproval?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(run.version, edits, excluded) {
        loading = true
        delay(300) // agrupa digitação: a prévia é recalculada uma vez por pausa.
        approval = wf.approval(run.id, project.id, edits, excluded)
        loading = false
    }
    WfCard(accent = ActivityAmber) {
        Text("Aprovação da etapa ${index + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() })
        val a = approval
        if (a == null) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Text("Não consegui montar a prévia. Atualize ou cancele o fluxo.", color = ActivityRose)
            return@WfCard
        }
        Text("Projeto: ${project.title}", style = MaterialTheme.typography.bodySmall)
        Text("Destino: ${a.destination ?: "—"}", style = MaterialTheme.typography.bodySmall)
        Text("Executor: ${a.executor.title}", style = MaterialTheme.typography.bodySmall)
        Text("Autorizações da skill neste projeto: ${a.authorizations.ifEmpty { listOf("nenhuma") }.joinToString()}", style = MaterialTheme.typography.bodySmall)
        if (!a.consent) Text("A conversa de origem não autoriza envio de memória; trechos de memória ficam fora.", style = MaterialTheme.typography.bodySmall,
            color = ActivityAmber)
        a.textInputs.forEach { (name, value) ->
            val limit = a.skill.inputs.firstOrNull { it.name == name }?.limit ?: MaxSkillInputLength
            OutlinedTextField(edits[name] ?: value, { edits = edits + (name to it.take(limit)) }, Modifier.fillMaxWidth(),
                label = { Text("$name (editável)") }, maxLines = 5)
        }
        if (a.excerpts.isNotEmpty()) Text("Trechos incluídos (toque para retirar):", style = MaterialTheme.typography.labelSmall, color = Lavender)
        a.excerpts.forEach { e ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(e.included, enabled = e.locked == null, role = Role.Checkbox) { on ->
                excluded = if (on) excluded - e.name else excluded + e.name
            }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(e.included, null, enabled = e.locked == null)
                Column(Modifier.weight(1f)) {
                    Text(e.title + if (e.fromMemory) " · memória" else "", style = MaterialTheme.typography.bodySmall)
                    Text(e.locked ?: e.value.replace(Regex("(?m)^#+\\s*"), "").replace("**", "").trim().take(140), style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        when (val p = a.preparation) {
            is SkillPreparation.Blocked -> p.reasons.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = ActivityRose) }
            is SkillPreparation.Ready -> {
                Text("Texto exato que será compartilhado:", style = MaterialTheme.typography.labelSmall, color = Lavender)
                Surface(shape = RoundedCornerShape(12.dp), color = Night, border = BorderStroke(1.dp, Line)) {
                    SelectionContainer {
                        Text(a.outgoing.orEmpty(), Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
                p.notes.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }
            }
        }
        Text("Sem sua aprovação nada é enviado. Aprovar cria a tarefa assistida; o envio na aba continua manual.",
            style = MaterialTheme.typography.bodySmall, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !loading && !wf.busy && a.hash != null, onClick = {
                val hash = a.hash ?: return@Button
                wf.act { approve(run.id, project.id, run.version, edits.filterKeys { it in a.textInputs }, excluded, hash) }
            }) { Text("Aprovar") }
            OutlinedButton(enabled = !wf.busy, onClick = { wf.act { refuse(run.id, project.id, run.version) } }) { Text("Recusar") }
        }
    }
}

@Composable
private fun CheckCard(chat: HelenaChat, project: ProjectDocument, run: WorkflowRun, openTask: (String) -> Unit) {
    val wf = chat.workflows
    val tool = run.snapshot.steps.getOrNull(run.currentIndex)?.takeIf { it.kind == WorkflowStepKind.TOOL }
    val candidates = if (tool != null) emptyList() else tasksInSpace(chat.orchestrator.tasks, project.id).sortedByDescending { it.created }.take(5)
    if (tool != null) {
        WfCard(accent = ActivityAmber) {
            Text("Conferência necessária", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text("A chamada de ${tool.tool!!.tool} (etapa ${run.currentIndex + 1}) pode ter chegado ao servidor sem resposta registrada. " +
                "Confira no servidor. Nada é reenviado sozinho; repetir pede nova aprovação.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled = !wf.busy, onClick = { wf.act { resolveCheck(run.id, project.id, run.version, null) } }) { Text("Conferi: pode repetir") }
        }
        return
    }
    WfCard(accent = ActivityAmber) {
        Text("Conferência necessária", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Não sei com certeza se o envio da etapa ${run.currentIndex + 1} aconteceu. Confira e escolha uma opção; nada é reenviado sozinho.",
            style = MaterialTheme.typography.bodySmall)
        candidates.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${t.request.take(80)} · ${t.state.title}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { openTask(t.id) }) { Text("Ver") }
                TextButton(enabled = !wf.busy, onClick = { wf.act { resolveCheck(run.id, project.id, run.version, t.id) } }) { Text("É esta") }
            }
        }
        OutlinedButton(enabled = !wf.busy, onClick = { wf.act { resolveCheck(run.id, project.id, run.version, null) } }) { Text("Nada foi enviado") }
    }
}

/** Executor escrito para cada tipo de etapa (a cor nunca é o único indicador). */
internal fun stepExecutorTitle(chat: HelenaChat, projectId: String, step: WorkflowStep): String = when (step.kind) {
    WorkflowStepKind.SKILL -> step.executor.title
    WorkflowStepKind.TOOL -> "Ferramenta externa · ${chat.integrations.tool(projectId, step.tool!!).destination}"
    WorkflowStepKind.JOIN -> "Junção no aparelho · nada sai do celular"
}

/**
 * Aprovação da chamada de ferramenta: projeto, servidor, destino, contrato e os argumentos exatos em JSON. Cada
 * argumento de texto pode ser reduzido ao trecho escolhido; acima do limite, a chamada fica bloqueada (nada é cortado).
 */
@Composable
private fun ToolApprovalCard(chat: HelenaChat, project: ProjectDocument, run: WorkflowRun) {
    val wf = chat.workflows
    val index = run.currentIndex
    val saved = run.steps.getOrNull(index)
    var edits by remember(run.id, index) { mutableStateOf(saved?.edits.orEmpty()) }
    var approval by remember(run.id, index) { mutableStateOf<WorkflowToolApproval?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(run.version, edits) {
        loading = true
        delay(300)
        approval = wf.toolApproval(run.id, project.id, edits)
        loading = false
    }
    WfCard(accent = ActivityAmber) {
        Text("Aprovação da chamada · etapa ${index + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() })
        val a = approval
        if (a == null) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Text("Não consegui montar a prévia. Atualize ou cancele o fluxo.", color = ActivityRose)
            return@WfCard
        }
        Text("Projeto: ${project.title}", style = MaterialTheme.typography.bodySmall)
        Text("Servidor: ${a.check.serverName}", style = MaterialTheme.typography.bodySmall)
        Text("Destino: ${a.check.destination}", style = MaterialTheme.typography.bodySmall, color = ActivityAmber)
        Text("Ferramenta: ${a.ref.tool} · contrato ${a.ref.schemaHash}" + (a.check.tool?.let { t ->
            listOfNotNull(if (t.readOnly == true) "declara só leitura" else null, if (t.destructive == true) "declara efeito destrutivo" else null)
                .takeIf { it.isNotEmpty() }?.joinToString(prefix = " · ", postfix = " (declaração do servidor, não garantia)") } ?: ""),
            style = MaterialTheme.typography.bodySmall)
        Text("Sai do aparelho: somente os argumentos abaixo, para o destino acima. Sem aprovação, nenhuma chamada.", style = MaterialTheme.typography.bodySmall, color = Muted)
        a.params.forEach { p ->
            val value = edits[p.name] ?: a.values[p.name].orEmpty()
            val over = p.type == McpParamType.STRING && value.length > p.limit
            val source = a.excerpts.firstOrNull { it.name == p.name }?.title
            OutlinedTextField(value, { edits = edits + (p.name to it.take(MaxWorkflowFinal)) }, Modifier.fillMaxWidth(),
                label = { Text("${p.name} (${p.type.title})") }, maxLines = 6, isError = over,
                supportingText = { Text((source?.let { "Vem de $it · " } ?: "") + if (p.type == McpParamType.STRING) "${value.length}/${p.limit} caracteres · edite para enviar só um trecho" + if (over) " · escolha um trecho menor" else ""
                    else p.description.take(80)) })
        }
        a.issues.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = ActivityRose) }
        Text("Argumentos exatos (JSON):", style = MaterialTheme.typography.labelSmall, color = Lavender)
        Surface(shape = RoundedCornerShape(12.dp), color = Night, border = BorderStroke(1.dp, Line)) {
            SelectionContainer {
                Text(a.argumentsText, Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
        Text("Mudar projeto, ferramenta, contrato, destino ou texto exige nova conferência. A resposta da ferramenta é tratada como dado, nunca como comando.",
            style = MaterialTheme.typography.labelSmall, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !loading && !wf.busy && a.hash != null, onClick = {
                val hash = a.hash ?: return@Button
                wf.act { approveTool(run.id, project.id, run.version, edits, hash) }
            }) { Text("Aprovar chamada") }
            OutlinedButton(enabled = !wf.busy, onClick = { wf.act { refuse(run.id, project.id, run.version) } }) { Text("Recusar") }
        }
    }
}
