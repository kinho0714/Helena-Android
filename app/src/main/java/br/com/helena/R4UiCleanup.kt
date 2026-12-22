package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

// 0.8.6 PRE R4 · Gerenciar projetos e Zerar memória.
// A tela só pede a prévia e aplica pela interface do contrato (BrainStore.r4Preview / r4Apply, implementadas pela Muse).
// Nada aqui apaga dados por conta própria nem interpreta o texto da prévia como autorização.

/** Exatamente um modo por vez: remover projetos escolhidos OU zerar só a memória. */
internal enum class R4CleanupMode(val title: String) { PROJECTS("Remover projetos"), MEMORY("Zerar memória") }

internal data class R4CleanupRequest(val projectIds: Set<String>, val resetMemory: Boolean)

/** Etapas da limpeza. Só [Previewed] com confirmação explícita habilita Aplicar. */
internal sealed interface R4CleanupStep {
    data object Choosing : R4CleanupStep
    data class Previewing(val request: R4CleanupRequest) : R4CleanupStep
    data class Previewed(val request: R4CleanupRequest, val preview: String) : R4CleanupStep
    data class Applying(val request: R4CleanupRequest, val preview: String) : R4CleanupStep
    data class Done(val request: R4CleanupRequest, val summary: String) : R4CleanupStep
    data class Failed(val request: R4CleanupRequest?, val message: String) : R4CleanupStep
}

/**
 * Monta o pedido do contrato a partir do modo e da seleção. Projetos: só IDs reais presentes na lista atual
 * (ProjectDocument.id, nunca nós), conjunto não vazio, resetMemory = false. Memória: conjunto vazio + true.
 */
internal fun r4CleanupRequest(mode: R4CleanupMode, selected: Set<String>, available: List<ProjectDocument>): R4CleanupRequest? =
    when (mode) {
        R4CleanupMode.MEMORY -> R4CleanupRequest(emptySet(), true)
        R4CleanupMode.PROJECTS -> {
            val ids = selected intersect available.map(ProjectDocument::id).toSet()
            if (ids.isEmpty() || ids.size != selected.size) null else R4CleanupRequest(ids, false)
        }
    }

/** Aplicar só com a prévia vigente para o mesmo pedido e confirmação marcada. */
internal fun r4CanApply(step: R4CleanupStep, current: R4CleanupRequest?, confirmed: Boolean): Boolean =
    step is R4CleanupStep.Previewed && confirmed && current != null && step.request == current && step.preview.isNotBlank()

/** Pode voltar/cancelar a qualquer momento, menos durante a aplicação. */
internal fun r4CanCancel(step: R4CleanupStep): Boolean = step !is R4CleanupStep.Applying

/** Prévia vale só para a seleção vista: mudar a seleção ou o modo descarta a prévia. */
internal fun r4AfterSelectionChange(step: R4CleanupStep, current: R4CleanupRequest?): R4CleanupStep = when (step) {
    is R4CleanupStep.Previewed -> if (step.request == current) step else R4CleanupStep.Choosing
    is R4CleanupStep.Failed -> if (step.request != current) R4CleanupStep.Choosing else step
    else -> step
}

/** Seleção depois de recarregar: apenas IDs que ainda existem na lista lida de novo. */
internal fun r4Reselect(selected: Set<String>, fresh: List<ProjectDocument>): Set<String> =
    selected intersect fresh.map(ProjectDocument::id).toSet()

/** Busca por nome (sem acentos e caixa) ou por trecho do ID real. */
internal fun r4FilterProjects(projects: List<ProjectDocument>, query: String): List<ProjectDocument> {
    val q = query.trim()
    if (q.isEmpty()) return projects.sortedBy { normalizedLabel(it.title) }
    val name = normalizedLabel(q)
    val id = q.lowercase()
    return projects.filter { normalizedLabel(it.title).contains(name) || it.id.lowercase().contains(id) }
        .sortedBy { normalizedLabel(it.title) }
}

/** Seleção legível para a prévia e a falha: nome e ID real, na ordem do nome. */
internal fun r4SelectionLines(ids: Set<String>, projects: List<ProjectDocument>): List<String> {
    val byId = projects.associateBy(ProjectDocument::id)
    return ids.map { id -> byId[id]?.let { "${it.title.ifBlank { "Sem título" }} · ID $id" } ?: "ID $id (fora da lista atual)" }
        .sortedBy(::normalizedLabel)
}

/** Mensagem de erro segura: sem controle, sem credencial, curta; nunca vazia. */
internal fun r4SafeMessage(error: Throwable, fallback: String = "A operação não foi concluída. Nada foi aplicado."): String {
    val raw = error.message.orEmpty().filterNot(Char::isISOControl).trim().take(240)
    return if (raw.isBlank() || containsCredential(raw)) fallback else raw
}

/** Uma ação por vez, mesmo com dois toques no mesmo quadro (antes de a tela recompor). */
internal class R4SingleFlight {
    private val running = AtomicBoolean(false)
    fun tryEnter(): Boolean = running.compareAndSet(false, true)
    fun leave() = running.set(false)
    val busy: Boolean get() = running.get()
}

/** O que a limpeza não toca, conforme o contrato R4. Texto fixo, não depende da prévia. */
internal const val R4CleanupKeeps = "Permanecem: fontes compartilhadas com outros projetos, arquivos fora do app, abas, contas, " +
    "credenciais, conversas, integrações e tarefas. Antes de aplicar é feito um backup privado restaurável; se o backup falhar, nada é limpo."

internal fun r4ModeExplanation(mode: R4CleanupMode): String = when (mode) {
    R4CleanupMode.PROJECTS -> "Tira os projetos escolhidos da lista de projetos e remove da memória o que era exclusivo deles. " +
        "Projeto em execução não é removido."
    R4CleanupMode.MEMORY -> "Limpa a memória do Segundo Cérebro. Nenhum projeto sai da lista de projetos."
}

/** Diferença entre as ações do Segundo Cérebro, na ordem do mais leve ao definitivo. */
internal val R4ActionGuide: List<Pair<String, String>> = listOf(
    "Ocultar do grafo" to "Só some do desenho. Continua na memória, na busca e para a Helena.",
    "Tirar da memória ativa" to "A Helena deixa de usar em buscas e respostas. Continua na Biblioteca; projetos continuam na lista.",
    "Voltar à memória ativa" to "Reativa um item tirado da memória ativa.",
    "Enviar à lixeira" to "Sai da memória e da busca. Pode ser restaurado pela Lixeira.",
    "Excluir definitivamente" to "Apaga da Lixeira sem desfazer.",
    "Gerenciar projetos" to "Remove projetos da lista e o que era exclusivo deles, com prévia, confirmação e backup.",
    "Zerar memória" to "Limpa a memória sem remover projetos.",
)

@Composable
internal fun R4ActionGuideCard(modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            TextButton(onClick = { open = !open }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (open) "Ocultar diferenças entre as ações" else "O que cada ação faz")
            }
            if (open) R4ActionGuide.forEach { (name, what) ->
                Column(Modifier.padding(bottom = 8.dp)) {
                    Text(name, style = MaterialTheme.typography.labelLarge)
                    Text(what, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Entrada evidente na Organização: dois caminhos separados. */
@Composable
internal fun R4CleanupEntry(projectCount: Int?, enabled: Boolean, manage: () -> Unit, reset: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainer, border = BorderStroke(1.dp, Lavender.copy(alpha = .45f)),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Limpeza", style = MaterialTheme.typography.titleMedium)
            Text("Remover projetos e zerar a memória são ações separadas. Ambas mostram uma prévia e pedem confirmação.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            FilledTonalButton(enabled = enabled, onClick = manage, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (projectCount == null) "Gerenciar projetos" else "Gerenciar projetos · $projectCount")
            }
            OutlinedButton(enabled = enabled, onClick = reset, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Zerar memória", color = scheme.error)
            }
        }
    }
}

/**
 * Tela de limpeza. Lista e seleção vêm sempre de [loadProjects] (leitura nova), nunca da lista recebida antes.
 * Depois de aplicar com sucesso chama [onApplied] para recarregar grafo, revisão e projetos.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun R4ProjectManager(
    store: BrainStore, initialMode: R4CleanupMode, graph: BrainGraph, blockedReason: String?,
    loadProjects: suspend () -> List<ProjectDocument>, onApplied: suspend () -> Unit, close: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val flight = remember { R4SingleFlight() }
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var projects by remember { mutableStateOf<List<ProjectDocument>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var step by remember { mutableStateOf<R4CleanupStep>(R4CleanupStep.Choosing) }
    var confirmed by remember { mutableStateOf(false) }
    var previewJob by remember { mutableStateOf<Job?>(null) }
    var reloadNote by remember { mutableStateOf<String?>(null) }

    var backups by remember { mutableStateOf(emptyList<String>()) }
    var pickBackup by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf<String?>(null) }
    var restoreNote by remember { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        backups = withContext(Dispatchers.IO) { store.backups086() }
        try {
            val fresh = withContext(Dispatchers.IO) { loadProjects() }
            projects = fresh
            loadError = null
            selected = r4Reselect(selected.toSet(), fresh).toList()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { loadError = r4SafeMessage(error, "Não foi possível ler a lista de projetos.") }
    }
    LaunchedEffect(Unit) { refresh() }

    val available = projects.orEmpty()
    val request = r4CleanupRequest(mode, selected.toSet(), available)
    // Mudou a seleção ou o modo: a prévia anterior deixa de valer e a confirmação é desmarcada.
    LaunchedEffect(request) {
        val next = r4AfterSelectionChange(step, request)
        if (next != step) { step = next; confirmed = false }
    }

    fun cancelPreview() {
        previewJob?.cancel(); previewJob = null
        if (step is R4CleanupStep.Previewing || step is R4CleanupStep.Previewed || step is R4CleanupStep.Failed) step = R4CleanupStep.Choosing
        confirmed = false
    }

    fun preview() {
        val asked = request ?: return
        if (blockedReason != null || !flight.tryEnter()) return
        step = R4CleanupStep.Previewing(asked)
        confirmed = false
        previewJob = scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { store.r4Preview(asked.projectIds, asked.resetMemory) }
                step = if (text.isBlank()) R4CleanupStep.Failed(asked, "A prévia veio vazia. Nada foi aplicado.")
                    else R4CleanupStep.Previewed(asked, text)
            } catch (cancelled: CancellationException) {
                if (step is R4CleanupStep.Previewing) step = R4CleanupStep.Choosing
                throw cancelled
            } catch (error: Exception) {
                step = R4CleanupStep.Failed(asked, r4SafeMessage(error, "A prévia não pôde ser gerada. Nada foi aplicado."))
            } finally { flight.leave(); previewJob = null }
        }
    }

    fun apply() {
        val current = step as? R4CleanupStep.Previewed ?: return
        if (!r4CanApply(current, request, confirmed) || blockedReason != null || !flight.tryEnter()) return
        step = R4CleanupStep.Applying(current.request, current.preview)
        store.changing086.value = true
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            // A aplicação não é interrompida ao sair da tela: o resultado é sempre lido e a tela recarregada.
            withContext(NonCancellable) {
                try {
                    val summary = withContext(Dispatchers.IO) {
                        store.r4Apply(current.request.projectIds, current.request.resetMemory, current.preview)
                    }
                    step = R4CleanupStep.Done(current.request, summary.ifBlank { "Limpeza aplicada." })
                    selected = emptyList()
                    query = ""
                    reloadNote = null
                    try { onApplied() } catch (error: Exception) {
                        reloadNote = "A limpeza foi aplicada, mas a tela não pôde ser recarregada. Saia e volte à Memória."
                    }
                    refresh()
                } catch (error: Exception) {
                    step = R4CleanupStep.Failed(current.request, r4SafeMessage(error, "A limpeza não foi aplicada."))
                } finally { confirmed = false; store.changing086.value = false; flight.leave() }
            }
        }
    }

    BackHandler(enabled = true) {
        when (step) {
            is R4CleanupStep.Applying -> Unit // aguarda o resultado; nada é interrompido no meio
            is R4CleanupStep.Previewing, is R4CleanupStep.Previewed, is R4CleanupStep.Failed -> cancelPreview()
            else -> close()
        }
    }

    val applying = step is R4CleanupStep.Applying
    val working = applying || step is R4CleanupStep.Previewing || store.changing086.value
    if (store.changing086.value) androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
        Surface(shape = MaterialTheme.shapes.large) {
            Text("Atualizando a memória…", Modifier.padding(24.dp))
        }
    }
    if (pickBackup) AlertDialog(onDismissRequest = { pickBackup = false },
        title = { Text("Backups privados") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                backups.forEach { name ->
                    TextButton(onClick = { pickBackup = false; restore = name }) {
                        Text(name.replaceFirst(Regex("""^(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})-"""),
                            "$3/$2/$1 · $4:$5:$6 · "))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { pickBackup = false }) { Text("Fechar") } })
    restore?.let { name ->
        AlertDialog(onDismissRequest = { restore = null }, title = { Text("Restaurar por mescla?") },
            text = { Text("O backup $name poderá trazer de volta projetos, vínculos, propostas e itens excluídos. Os registros atuais serão mantidos.") },
            dismissButton = { TextButton(onClick = { restore = null }) { Text("Cancelar") } },
            confirmButton = { Button(enabled = !working && blockedReason == null, onClick = {
                if (flight.tryEnter()) {
                    restore = null
                    store.changing086.value = true
                    scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        withContext(NonCancellable) {
                            try {
                                step = R4CleanupStep.Choosing
                                confirmed = false
                                selected = emptyList()
                                restoreNote = withContext(Dispatchers.IO) { store.r4RestoreBackup(name) }
                                onApplied()
                                refresh()
                            } catch (e: Exception) {
                                restoreNote = r4SafeMessage(e, "Confira a memória antes de tentar novamente.")
                            } finally { store.changing086.value = false; flight.leave() }
                        }
                    }
                }
            }) { Text("Restaurar") } })
    }
    Column(modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            R4CleanupMode.entries.forEach { m ->
                FilterChip(mode == m, enabled = !working, onClick = { if (mode != m) { mode = m; confirmed = false } },
                    label = { Text(m.title, maxLines = 1) })
            }
        }
        if (backups.isNotEmpty() && step is R4CleanupStep.Choosing)
            TextButton(enabled = !working && blockedReason == null, onClick = { pickBackup = true; restoreNote = null }) {
                Text("Restaurar backup privado (${backups.size})")
            }
        restoreNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text(r4ModeExplanation(mode), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        blockedReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ActivityAmber) }

        when (val s = step) {
            is R4CleanupStep.Done -> R4ResultPanel("Limpeza concluída", s.summary, ok = true, extra = reloadNote,
                modifier = Modifier.weight(1f)) {
                Button(onClick = { step = R4CleanupStep.Choosing }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ver lista atualizada") }
                TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) { Text("Voltar à Organização") }
            }
            is R4CleanupStep.Previewed, is R4CleanupStep.Applying, is R4CleanupStep.Failed -> {
                val previewText = (s as? R4CleanupStep.Previewed)?.preview ?: (s as? R4CleanupStep.Applying)?.preview
                val count = ((s as? R4CleanupStep.Previewed)?.request ?: (s as? R4CleanupStep.Applying)?.request)?.projectIds?.size ?: 0
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s is R4CleanupStep.Failed) R4Notice(s.message, error = true)
                    if (s is R4CleanupStep.Applying) R4Notice("Aplicando. Aguarde o resultado; não feche o app.", error = false)
                    val chosen = ((s as? R4CleanupStep.Previewed)?.request ?: (s as? R4CleanupStep.Applying)?.request
                        ?: (s as? R4CleanupStep.Failed)?.request)?.projectIds.orEmpty()
                    if (chosen.isNotEmpty()) {
                        Text("Seleção", style = MaterialTheme.typography.titleSmall)
                        r4SelectionLines(chosen, available).forEach { line ->
                            Text(line, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                    if (previewText != null) {
                        Text("Prévia", style = MaterialTheme.typography.titleMedium)
                        Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                            SelectionContainer { Text(previewText, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    Text(R4CleanupKeeps, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    if (previewText != null) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !applying) { confirmed = !confirmed },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(confirmed, null, enabled = !applying)
                        Spacer(Modifier.width(8.dp))
                        Text(if (mode == R4CleanupMode.MEMORY) "Li a prévia e quero zerar a memória." else
                            "Li a prévia e quero remover " + plural(count, "projeto", "projetos") + ".",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = r4CanCancel(s), onClick = ::cancelPreview, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (s is R4CleanupStep.Failed) "Voltar" else "Cancelar")
                    }
                    Spacer(Modifier.weight(1f))
                    if (s is R4CleanupStep.Failed) OutlinedButton(enabled = request != null && blockedReason == null,
                        onClick = ::preview, modifier = Modifier.heightIn(min = 48.dp)) { Text("Nova prévia") }
                    if (s !is R4CleanupStep.Failed) Button(enabled = !applying && r4CanApply(s, request, confirmed) && blockedReason == null,
                        onClick = ::apply, modifier = Modifier.heightIn(min = 48.dp),
                        colors = if (mode == R4CleanupMode.MEMORY) ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
                            else ButtonDefaults.buttonColors()) {
                        Text(if (applying) "Aplicando…" else if (mode == R4CleanupMode.MEMORY) "Zerar memória" else "Aplicar remoção")
                    }
                }
            }
            else -> {
                if (mode == R4CleanupMode.MEMORY) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Memória atual: " + listOf(plural(graph.nodes.size, "conhecimento", "conhecimentos"),
                            plural(graph.edges.size, "relação", "relações"), plural(graph.documents.size, "documento", "documentos"),
                            plural(graph.trash.size, "item na lixeira", "itens na lixeira")).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium)
                        Text(R4CleanupKeeps, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        Text("Para tirar projetos da lista, use Remover projetos.", style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant)
                    }
                } else {
                    LaCremeSearchFieldR4(query, { query = it.take(80) }, onDone = { focus.clearFocus() })
                    val shown = r4FilterProjects(available, query)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (selected.isEmpty()) "Nenhum selecionado" else plural(selected.size, "selecionado", "selecionados"),
                            Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        if (shown.isNotEmpty()) {
                            val ids = shown.map(ProjectDocument::id)
                            val all = selected.containsAll(ids)
                            TextButton(enabled = !working, onClick = { selected = if (all) selected - ids.toSet() else (selected + ids).distinct() },
                                modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(if (all) "Desmarcar" else if (query.isBlank()) "Selecionar todos" else "Selecionar resultados (${shown.size})")
                            }
                        }
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        when {
                            projects == null && loadError == null -> item { BrainSkeleton(rows = 3) }
                            loadError != null -> item {
                                BrainEmptyState("Lista indisponível", loadError.orEmpty(), action = {
                                    TextButton(onClick = { scope.launch { refresh() } }) { Text("Tentar de novo") }
                                })
                            }
                            available.isEmpty() -> item { BrainEmptyState("Nenhum projeto", "Não há projetos na lista do app.") }
                            shown.isEmpty() -> item { BrainEmptyState("Nenhum resultado", "Nada com “${query.trim()}” no nome ou no ID.") }
                        }
                        items(shown, key = ProjectDocument::id) { project ->
                            val on = project.id in selected
                            val inMemory = graph.nodes.count { it.source == project.id }
                            R4ProjectRow(project, on, inMemory, enabled = !working) {
                                selected = if (on) selected - project.id else selected + project.id
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (step is R4CleanupStep.Previewing) cancelPreview() else close() },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancelar") }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = !working && request != null && blockedReason == null, onClick = ::preview,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (step is R4CleanupStep.Previewing) "Gerando prévia…" else "Ver prévia")
                    }
                }
            }
        }
    }
}

@Composable
private fun R4ProjectRow(project: ProjectDocument, selected: Boolean, inMemory: Int, enabled: Boolean, toggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(16.dp), color = if (selected) scheme.surfaceContainerHigh else scheme.surfaceContainer,
        border = if (selected) BorderStroke(1.dp, Lavender) else null, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, onClick = toggle)
            .semantics { contentDescription = (if (selected) "Selecionado: " else "") + project.title + ", ID " + project.id }
            .padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(selected, null, enabled = enabled)
            Column(Modifier.weight(1f).padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(project.title.ifBlank { "Sem título" }, style = MaterialTheme.typography.titleSmall)
                Text("ID " + project.id, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = scheme.onSurfaceVariant)
                if (inMemory > 0) Text(plural(inMemory, "item na memória", "itens na memória"), style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LaCremeSearchFieldR4(value: String, change: (String) -> Unit, onDone: () -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Buscar por nome ou ID") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }, onDone = { onDone() }),
        trailingIcon = { if (value.isNotEmpty()) TextButton(onClick = { change("") }) { Text("Limpar") } })
}

@Composable
private fun R4Notice(text: String, error: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(14.dp), color = if (error) scheme.errorContainer else scheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium,
            color = if (error) scheme.onErrorContainer else scheme.onSurface)
    }
}

@Composable
private fun R4ResultPanel(title: String, body: String, ok: Boolean, extra: String?, modifier: Modifier, actions: @Composable RowScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Visual086StatusTag(if (ok) Visual086Tone.DONE else Visual086Tone.FAILED, title)
        Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            SelectionContainer { Text(body, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        extra?.let { R4Notice(it, error = true) }
        Text(R4CleanupKeeps, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

