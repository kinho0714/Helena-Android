package br.com.helena

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// 0.7.6 · Interface das Helena Skills, em português, no tema roxo escuro da laCreme.
// Biblioteca e execuções no Workspace; seletor e sugestão no chat. Toda execução passa pela prévia.

private val dateFormat = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))

internal val SkillTemplate = """
---
id: custom.minha_skill
nome: Minha skill
descricao: O que a skill entrega, em uma frase.
versao: 1.0.0
capacidades: projeto.ler, memoria.ler
saida: markdown
executor: aparelho
entradas:
  - foco (opcional): Assunto a destacar
---

Escreva aqui, em Markdown, como o resultado deve ser organizado.
""".trimIndent()

/**
 * 0.8.4 · Seção “Skills” do Workspace. Encontrar (busca), executar (ativas no topo, com Executar na própria linha),
 * entender (toque abre o detalhe com o que faz, alcance e executor) e consultar o histórico. A gestão (editar,
 * duplicar, exportar, desativar, remover) fica no detalhe, separada da execução.
 */
internal fun LazyListScope.skillItems(
    runner: SkillRunner, project: ProjectDocument, enabled: Boolean, tasks: List<DelegationTask>,
    query: String, onQuery: (String) -> Unit,
    create: () -> Unit, import: () -> Unit, open: (SkillDefinition) -> Unit,
    review: (SkillDefinition) -> Unit, run: (SkillDefinition) -> Unit, openRun: (SkillRun) -> Unit, openTask: (String) -> Unit
) {
    val free = enabled && !runner.busy
    val shown = runner.library.all.filter { skillMatches(it, query) }
    val active = shown.filter { runner.library.activation(project.id, it.id)?.covers(it) == true }
    val others = shown - active.toSet()
    item {
        LaCremeSearchField(query, onQuery, "Buscar skill por nome ou assunto")
        if (!runner.loaded) LaCremeProgress("Carregando a biblioteca")
        runner.message?.let { Spacer(Modifier.height(8.dp)); V84Message(it) { runner.message = null } }
    }
    item { V84Section("Ativas em ${project.title}", active.size.takeIf { it > 0 }) }
    if (active.isEmpty()) item {
        Text(if (query.isBlank()) "Nenhuma skill ativa aqui. Ative uma da biblioteca abaixo: você revisa o alcance antes."
            else "Nenhuma skill ativa corresponde à busca.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp))
    } else item {
        LaCremeGroup {
            active.forEachIndexed { i, skill ->
                if (i > 0) LaCremeDivider(inset = false)
                LaCremeRow(skill.name, skill.description, onClick = { open(skill) }, end = {
                    FilledTonalButton(enabled = free, onClick = { run(skill) }, modifier = Modifier.heightIn(min = 40.dp)) { Text("Executar") }
                })
            }
        }
    }
    item {
        V84Section("Biblioteca", others.size.takeIf { it > 0 })
        if (others.isEmpty()) Text(if (query.isBlank()) "Todas as skills da biblioteca estão ativas neste projeto." else "Nada na biblioteca corresponde à busca.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        else LaCremeGroup {
            others.forEachIndexed { i, skill ->
                if (i > 0) LaCremeDivider(inset = false)
                val activation = runner.library.activation(project.id, skill.id)
                val stale = activation != null && activation.enabled
                LaCremeRow(skill.name, (if (stale) "Nova versão: revise o alcance · " else "") + skill.description +
                    (if (skill.builtin) " · da laCreme" else " · própria"), onClick = { open(skill) }, end = {
                        TextButton(enabled = free, onClick = { review(skill) }) { Text(if (stale) "Revisar" else "Ativar") }
                    })
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = free, onClick = create) { Text("Criar skill") }
            TextButton(enabled = free, onClick = import) { Text("Importar SKILL.md") }
        }
        Text("Skills são procedimentos revisados por você. Arquivos importados são dados: não executam scripts nem ganham permissões.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
    val runs = runner.runsFor(project.id)
    // 0.8.6 · Execuções em aberto (confirmar, retomar, ver erro) antes do histórico encerrado.
    val openRuns = runs.filter { it.state.open }
    val closedRuns = runs.filterNot { it.state.open }
    if (openRuns.isNotEmpty()) {
        item { V84Section("Em aberto", openRuns.size) }
        items(openRuns, key = { "run-${it.id}" }) { item -> SkillRunLine(item, runner, enabled, tasks, openRun, openTask) }
    }
    item { V84Section("Histórico de execuções", closedRuns.size.takeIf { it > 0 }) }
    if (closedRuns.isEmpty()) item { Text(if (runs.isEmpty()) "Nenhuma execução neste projeto. Ative uma skill acima e toque em Executar para ver a prévia."
        else "Nada encerrado ainda.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp)) }
    items(closedRuns, key = { "run-${it.id}" }) { item -> SkillRunLine(item, runner, enabled, tasks, openRun, openTask) }
}

internal fun skillRunColor(state: SkillRunState): androidx.compose.ui.graphics.Color = when (state) {
    SkillRunState.DONE -> ActivityMint
    SkillRunState.RUNNING -> ActivityLavender
    SkillRunState.PREPARED, SkillRunState.WAITING -> ActivityAmber
    SkillRunState.FAILED, SkillRunState.INTERRUPTED -> ActivityRose
    SkillRunState.CANCELLED -> Muted
}

/** Linha do histórico: skill, estado escrito, executor e data; erro sempre visível; ações só as que valem agora. */
@Composable
internal fun SkillRunLine(item: SkillRun, runner: SkillRunner, enabled: Boolean, tasks: List<DelegationTask>,
    openRun: (SkillRun) -> Unit, openTask: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val canOpen = skillRunResult(item, tasks) != null || item.state == SkillRunState.PREPARED
    Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // 0.8.6 · Nome inteiro em cima e estado com ícone e palavra logo abaixo (a cor não é o único sinal).
            Text(item.skillName, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Visual086StatusTag(visual086Tone(item.state), item.state.title)
            Text("${item.executor.title} · ${item.origin.title} · ${dateFormat.format(java.util.Date(item.created))}" +
                (if (item.attempt > 1) " · tentativa ${item.attempt}" else "") + " · v${item.skillVersion}",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            item.issue?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                if (canOpen) TextButton(onClick = { openRun(item) }) { Text(if (item.state == SkillRunState.PREPARED) "Abrir prévia" else "Ver resultado") }
                item.taskId?.let { id -> TextButton(onClick = { openTask(id) }) { Text("Abrir tarefa") } }
                if (item.state in setOf(SkillRunState.FAILED, SkillRunState.INTERRUPTED))
                    TextButton(enabled = enabled, onClick = { runner.retry(item.id) { openRun(it) } }) { Text("Refazer com prévia") }
                if (item.state.open) TextButton(enabled = enabled, onClick = { runner.cancel(item.id) }) { Text("Cancelar") }
                if (!item.state.open) TextButton(enabled = enabled, onClick = { runner.erase(item.id) }) { Text("Apagar registro") }
            }
        }
    }
}

/**
 * 0.8.4 · Detalhe de uma skill: o que faz, alcance pedido, executor e entradas; a ação principal (Executar ou Ativar)
 * e, separada dela, a gestão (editar, duplicar, exportar, desativar, remover).
 */
@Composable
internal fun SkillDetailDialog(skill: SkillDefinition, runner: SkillRunner, project: ProjectDocument, enabled: Boolean,
    close: () -> Unit, run: () -> Unit, review: () -> Unit, edit: () -> Unit, export: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val activation = runner.library.activation(project.id, skill.id)
    val active = activation?.covers(skill) == true
    val stale = activation != null && activation.enabled && !active
    val free = enabled && !runner.busy
    val recent = runner.runsFor(project.id).filter { it.skillId == skill.id }.take(3)
    var confirmRemove by remember { mutableStateOf(false) }
    if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false }, title = { Text("Remover “${skill.name}”?") },
        text = { Text("Sai da biblioteca e de todos os projetos. O histórico de execuções continua registrado.") },
        confirmButton = { TextButton(onClick = { confirmRemove = false; runner.remove(skill); close() }) { Text("Remover") } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Voltar") } })
    AlertDialog(onDismissRequest = close, title = { Text(skill.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            V84Status(when { active -> "Ativa em ${project.title}"; stale -> "Nova versão: revise o alcance"; else -> "Inativa em ${project.title}" },
                if (active) ActivityMint else if (stale) ActivityAmber else Muted)
            Text(skill.description, style = MaterialTheme.typography.bodyMedium)
            Text("Alcance pedido", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            skill.capabilities.sortedBy { it.ordinal }.forEach { Text("• ${it.title}", style = MaterialTheme.typography.bodySmall) }
            Text("Executor sugerido · ${skill.executor.title} · saída ${skill.output.title.lowercase()}", style = MaterialTheme.typography.bodySmall)
            if (skill.inputs.isNotEmpty()) Text("Pede: " + skill.inputs.joinToString { it.name + if (it.required) " (obrigatória)" else "" },
                style = MaterialTheme.typography.bodySmall)
            Text("v${skill.version} · ${if (skill.builtin) "da laCreme" else "própria"} · ${skill.id}", style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant)
            if (recent.isNotEmpty()) {
                Text("Últimas execuções aqui", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                recent.forEach { r -> Text("${r.state.title} · ${dateFormat.format(java.util.Date(r.created))}", style = MaterialTheme.typography.bodySmall,
                    color = skillRunColor(r.state)) }
            }
            HorizontalDivider(color = scheme.outlineVariant)
            Text("Gerenciar", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                if (!skill.builtin) TextButton(enabled = free, onClick = { close(); edit() }) { Text("Editar") }
                TextButton(enabled = free, onClick = { runner.duplicate(skill); close() }) { Text("Duplicar") }
                TextButton(enabled = !runner.busy, onClick = { close(); export() }) { Text("Exportar") }
                if (active) TextButton(enabled = free, onClick = { runner.setActive(project.id, skill, false); close() }) { Text("Desativar") }
                if (!skill.builtin) TextButton(enabled = free, onClick = { confirmRemove = true }) { Text("Remover", color = scheme.error) }
            }
        }
    }, confirmButton = {
        if (active) Button(enabled = free, onClick = { close(); run() }) { Text("Executar") }
        else FilledTonalButton(enabled = free, onClick = { close(); review() }) { Text(if (stale) "Revisar alcance" else "Ativar neste projeto") }
    }, dismissButton = { TextButton(onClick = close) { Text("Fechar") } })
}

/** Revisão do alcance antes de ativar num projeto. A skill não se autoriza: quem aprova é você. */
@Composable
internal fun SkillActivationDialog(skill: SkillDefinition, project: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("Ativar em $project?") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${skill.name} · v${skill.version}", fontWeight = FontWeight.SemiBold)
            Text(skill.description, style = MaterialTheme.typography.bodySmall)
            Text("Alcance pedido", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            skill.capabilities.sortedBy { it.ordinal }.forEach { Text("• ${it.title} (${it.key}) · ${it.detail}", style = MaterialTheme.typography.bodySmall) }
            Text("Executor sugerido · ${skill.executor.title}", style = MaterialTheme.typography.bodySmall)
            Text("Fora do alcance de qualquer skill: outros projetos, credenciais, envio de arquivos, aprovação de memória, scripts e comandos. " +
                "Envio externo depende também da autorização desta conversa, desligada por padrão.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = confirm) { Text("Aprovar e ativar") } },
        dismissButton = { TextButton(onClick = close) { Text("Voltar") } })
}

/** Editor do SKILL.md completo. A gravação passa pela mesma prévia da importação. */
@Composable
internal fun SkillEditorDialog(initial: String, close: () -> Unit, preview: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = close, title = { Text("Editar SKILL.md") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cabeçalho entre --- com nome, descrição, versão e capacidades; depois as instruções em Markdown. " +
                "Para atualizar, aumente a versão.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(text, { text = it.take(MaxSkillBytes) }, Modifier.fillMaxWidth().heightIn(min = 240.dp),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), label = { Text("SKILL.md") })
        }
    }, confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { preview(text) }) { Text("Revisar") } },
        dismissButton = { TextButton(onClick = close) { Text("Voltar") } })
}

/** Prévia de importação: mostra conflitos e exige confirmação para atualizar. Nada é salvo antes. */
@Composable
internal fun SkillImportDialog(text: String, name: String, runner: SkillRunner, close: () -> Unit) {
    val parsed = remember(text, runner.library) { parseSkillMarkdown(text, name) }
    val plan = remember(parsed, runner.library) { planSkillImport(runner.library.all, parsed) }
    val skill = (parsed as? SkillParse.Valid)?.skill
    AlertDialog(onDismissRequest = { if (!runner.busy) close() }, title = { Text(when (plan) {
        is SkillImportPlan.New -> "Salvar nova skill?"
        is SkillImportPlan.Update -> "Atualizar skill?"
        is SkillImportPlan.Conflict -> "Conflito de versão"
        is SkillImportPlan.Identical -> "Já está na biblioteca"
        is SkillImportPlan.Rejected -> "Arquivo recusado"
    }) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(plan.message, color = if (plan is SkillImportPlan.Rejected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (skill != null) {
                Text("${skill.name} · v${skill.version} · ${skill.id}", fontWeight = FontWeight.SemiBold)
                Text(skill.description, style = MaterialTheme.typography.bodySmall)
                Text("Capacidades: " + skill.capabilities.joinToString { it.key }, style = MaterialTheme.typography.bodySmall)
                Text("Executor: ${skill.executor.title} · Saída: ${skill.output.title}", style = MaterialTheme.typography.bodySmall)
                if (skill.inputs.isNotEmpty()) Text("Entradas: " + skill.inputs.joinToString { it.name + if (it.required) " (obrigatória)" else "" },
                    style = MaterialTheme.typography.bodySmall)
            }
            (parsed as? SkillParse.Valid)?.warnings?.forEach { Text("Aviso · $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
            if (runner.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = {
        when (plan) {
            is SkillImportPlan.New -> TextButton(enabled = !runner.busy, onClick = { runner.save(plan); close() }) { Text("Salvar") }
            is SkillImportPlan.Update -> TextButton(enabled = !runner.busy, onClick = { runner.save(plan); close() }) { Text("Confirmar atualização") }
            is SkillImportPlan.Conflict -> TextButton(enabled = !runner.busy, onClick = { runner.save(plan, asCopy = true); close() }) { Text("Salvar como cópia") }
            else -> TextButton(onClick = close) { Text("Fechar") }
        }
    }, dismissButton = if (plan is SkillImportPlan.New || plan is SkillImportPlan.Update || plan is SkillImportPlan.Conflict) {
        { TextButton(enabled = !runner.busy, onClick = close) { Text("Cancelar") } }
    } else null)
}

/**
 * Execução com prévia obrigatória: projeto, dados selecionados, executor, destino e texto enviado.
 * O botão Executar some após o primeiro toque; o registro já impede um segundo envio.
 */
@Composable
internal fun SkillRunDialog(runner: SkillRunner, skill: SkillDefinition, project: ProjectDocument, origin: SkillOrigin,
    existing: SkillRun? = null, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val inputs = remember(skill.id) { mutableStateMapOf<String, String>().apply { existing?.inputs?.let(::putAll) } }
    val workers = remember { runner.webWorkers() }
    val allowed = remember(skill) { allowedSkillExecutors(skill) }
    var executor by remember { mutableStateOf(existing?.executor ?: skill.executor.takeIf { it in allowed } ?: SkillExecutor.DEVICE) }
    var worker by remember { mutableStateOf(workers.firstOrNull { normalizedLabel(it.employee.name).contains("zeric") } ?: workers.firstOrNull()) }
    var prepared by remember { mutableStateOf(existing?.takeIf { it.state == SkillRunState.PREPARED }) }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    var blocked by remember { mutableStateOf<List<String>>(emptyList()) }
    var working by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    val live = prepared?.let { p -> runner.runs.firstOrNull { it.id == p.id } } ?: existing
    val result = live?.let { skillRunResult(it, runner.chatTasks()) }
    AlertDialog(onDismissRequest = { if (!working) close() }, title = { Text(skill.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (live != null && live.state != SkillRunState.PREPARED) {
                Text("${live.state.title} · ${live.executor.title}", color = MaterialTheme.colorScheme.primary)
                live.issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (live.state == SkillRunState.RUNNING) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (live.state == SkillRunState.WAITING) Text("Aprove a tarefa, use “Copiar pedido e abrir aba”, envie manualmente e cole a resposta em “Registrar resultado”.",
                    style = MaterialTheme.typography.bodySmall)
                result?.let { SelectionContainer { ChatMarkdown(it) } }
                if (live.sources.isNotEmpty()) Text("Fontes: " + live.sources.joinToString { "${it.title} (${it.origin})" }, style = MaterialTheme.typography.bodySmall)
            } else if (prepared == null) {
                Text("Projeto · ${project.title}", fontWeight = FontWeight.SemiBold)
                skill.inputs.forEach { input ->
                    OutlinedTextField(inputs[input.name].orEmpty(), { inputs[input.name] = it.take(input.maxLength) }, Modifier.fillMaxWidth(),
                        label = { Text(input.name + if (input.required) " *" else "") }, supportingText = { Text(input.description) }, maxLines = 4)
                }
                Text("Executor", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    allowed.forEach { option -> FilterChip(executor == option, { executor = option }, { Text(option.title) }) }
                }
                if (executor == SkillExecutor.WEB_ASSISTED) {
                    if (workers.isEmpty()) Text("Nenhuma aba cadastrada com permissão de texto. Cadastre em Mais → Equipe.", color = MaterialTheme.colorScheme.error)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        workers.forEach { w -> FilterChip(worker == w, { worker = w }, { Text(w.employee.name) }) }
                    }
                }
                if (executor.external) Text(if (runner.consent()) "Envio externo autorizado nesta conversa: memória aprovada pode ir no texto."
                    else "Envio externo desta conversa desligado: memória aprovada não vai no texto.", style = MaterialTheme.typography.bodySmall)
                blocked.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            } else {
                val p = prepared!!
                Text("Projeto · ${p.projectTitle}", fontWeight = FontWeight.SemiBold)
                Text("Executor · ${p.executor.title}${p.engine?.let { " ($it)" }.orEmpty()}")
                Text("Destino · ${p.destination}")
                Text("Dados selecionados", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                p.selected.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
                if (p.outgoing.isNotBlank()) {
                    Text("Texto que sairá do aparelho", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        SelectionContainer { Text(p.outgoing, Modifier.padding(10.dp).semantics { contentDescription = "Texto a enviar" },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
                    }
                } else Text("Nada sai do aparelho.", style = MaterialTheme.typography.bodySmall)
            }
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = {
        when {
            live != null && live.state != SkillRunState.PREPARED -> TextButton(onClick = close) { Text("Fechar") }
            prepared == null -> TextButton(enabled = !working, onClick = {
                working = true
                scope.launch {
                    try {
                        when (val r = runner.prepare(skill, project.id, inputs.toMap(), executor, worker, origin)) {
                            is SkillPreparation.Ready -> { prepared = r.run; notes = r.notes; blocked = emptyList() }
                            is SkillPreparation.Blocked -> blocked = r.reasons
                        }
                    } catch (error: Exception) { blocked = listOf(error.message ?: "Não foi possível preparar.") }
                    finally { working = false }
                }
            }) { Text("Ver prévia") }
            else -> TextButton(enabled = !sent, onClick = {
                sent = true
                // 0.7.7 · A confirmação reconfere projeto, alcance, prévia e consentimento antes de executar.
                runner.confirm(prepared!!.id, project.id) { reason -> blocked = listOf(reason); prepared = null; sent = false }
            }) { Text("Executar") }
        }
    }, dismissButton = {
        if (live == null || live.state == SkillRunState.PREPARED) TextButton(enabled = !working, onClick = {
            prepared?.let { if (!sent) runner.cancel(it.id) }
            close()
        }) { Text(if (prepared != null && !sent) "Cancelar execução" else "Voltar") }
    })
}

/** Seletor do chat: skills ativas no projeto da conversa. */
@Composable
internal fun SkillPickerDialog(runner: SkillRunner, project: ProjectDocument?, close: () -> Unit, pick: (SkillDefinition) -> Unit, manage: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("Executar skill") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (project == null) Text("Skills rodam dentro de um projeto. Abra um espaço em Workspace para continuar.")
            else {
                val active = runner.active(project.id).filter { it.manual }
                if (active.isEmpty()) Text("Nenhuma skill ativa em ${project.title}. Ative em Workspace → Skills.")
                active.forEach { skill ->
                    OutlinedButton(onClick = { pick(skill) }, Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(skill.name, fontWeight = FontWeight.SemiBold)
                            Text(skill.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Fechar") } },
        dismissButton = { TextButton(onClick = manage) { Text("Gerenciar skills") } })
}
