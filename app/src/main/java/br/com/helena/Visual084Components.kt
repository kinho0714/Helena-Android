package br.com.helena

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// 0.8.4 · Componentes da conclusão da reforma visual (Workspace, Skills, Terminal, Integrações, Equipe e Tarefas).
// Só apresentação e regras puras de ordenação/rotulagem: nenhum estado persistido, nenhuma chamada de motor.

// ───────────────────────────── Componentes ─────────────────────────────

/** Opção do menu de três pontos de uma tela (ações secundárias, uma vez só por tela). */
internal data class V84MenuItem(val label: String, val enabled: Boolean = true, val danger: Boolean = false, val run: () -> Unit)

/**
 * Barra superior das telas internas: voltar, título, apoio de uma linha e ações à direita.
 * O título é marcado como cabeçalho para leitores de tela.
 */
@Composable
internal fun V84TopBar(title: String, subtitle: String?, back: (() -> Unit)?, backLabel: String = "Voltar",
    menu: List<V84MenuItem> = emptyList(), trailing: @Composable RowScope.() -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (back != null) LaCremeRoundButton(Icons.AutoMirrored.Filled.ArrowBack, backLabel, onClick = back)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() })
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2,
                overflow = TextOverflow.Ellipsis) }
        }
        trailing()
        if (menu.isNotEmpty()) V84Menu(menu)
    }
}

/** Menu de três pontos. */
@Composable
internal fun V84Menu(items: List<V84MenuItem>, description: String = "Mais opções") {
    var open by remember { mutableStateOf(false) }
    Box {
        LaCremeRoundButton(Icons.Outlined.MoreVert, description) { open = true }
        DropdownMenu(open, { open = false }) {
            items.forEach { item ->
                DropdownMenuItem(text = { Text(item.label, color = if (item.danger) MaterialTheme.colorScheme.error else Color.Unspecified) },
                    enabled = item.enabled, onClick = { open = false; item.run() })
            }
        }
    }
}

/** Ponto de estado + texto. A cor nunca é o único indicador: o texto sempre diz o estado. */
@Composable
internal fun V84Status(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Cabeçalho de seção com contagem discreta opcional (sem painel de contadores). */
@Composable
internal fun V84Section(title: String, count: Int? = null, accent: Color? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.labelLarge,
            color = accent ?: MaterialTheme.colorScheme.primary)
        count?.let { Text("$it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * Bloco recolhível para detalhes avançados ("sob demanda"). Fechado por padrão; o título diz o que há dentro.
 * Nunca usar para erros, destinos, custos ou aprovações: esses ficam sempre visíveis fora dele.
 */
@Composable
internal fun V84Details(title: String, initiallyOpen: Boolean = false, key: String = title, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(key) { mutableStateOf(initiallyOpen) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = { open = !open }).heightIn(min = 48.dp).padding(horizontal = 4.dp)
            .semantics { stateDescription = if (open) "aberto" else "fechado" },
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = scheme.onSurfaceVariant)
        }
        AnimatedVisibility(open) { Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = content) }
    }
}

/** Faixa de mensagem com botão Ok (substitui textos soltos de aviso). */
@Composable
internal fun V84Message(text: String, tone: Color = Lavender, dismiss: (() -> Unit)? = null) {
    LaCremeNotice(text, tone = tone, action = if (dismiss != null) "Ok" else null, onAction = dismiss)
}

/** Passo de um roteiro de configuração. */
@Composable
internal fun V84StepRow(index: Int, step: V84Step, action: (@Composable () -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val color = when (step.state) {
        V84StepState.DONE -> ActivityMint
        V84StepState.CURRENT -> Lavender
        V84StepState.BLOCKED -> ActivityRose
        V84StepState.TODO -> scheme.onSurfaceVariant
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(color.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Text(if (step.state == V84StepState.DONE) "✓" else "$index", style = MaterialTheme.typography.labelLarge, color = color,
                fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f)) {
            Text(step.title, style = MaterialTheme.typography.bodyLarge,
                color = if (step.state == V84StepState.TODO) scheme.onSurfaceVariant else scheme.onSurface)
            Text(step.state.label + (step.detail?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = color)
        }
        action?.invoke()
    }
}

// ───────────────────────────── Regras puras (testadas em Visual084Test) ─────────────────────────────

internal enum class V84StepState(val label: String) { DONE("Feito"), CURRENT("Próximo passo"), TODO("Depois"), BLOCKED("Precisa de atenção") }
internal data class V84Step(val id: String, val title: String, val state: V84StepState, val detail: String? = null)

/**
 * Roteiro do Codex via Termux: separa instalar/exportar, permitir, conectar, parear, verificar e usar.
 * Só lê o estado já publicado pelo CodexRunner; não deduz nada que o app não saiba (a instalação no Termux é
 * considerada feita apenas depois que o control.js respondeu).
 */
internal fun codexSetupSteps(readiness: TermuxReadiness, channel: CodexChannel?): List<V84Step> {
    val state = channel?.state
    val answered = channel != null && state != CodexChannelState.OFF && state != CodexChannelState.STARTING
    val connected = state in setOf(CodexChannelState.READY, CodexChannelState.PAIRING, CodexChannelState.VERIFIED, CodexChannelState.DIVERGENT) &&
        channel?.serverId != null
    val paired = channel?.paired == true
    val verified = state == CodexChannelState.VERIFIED
    val raw = mutableListOf<Pair<String, Pair<String, Pair<Boolean, String?>>>>() // id → (título, (feito, bloqueio))
    raw += "install" to ("Instalar ou atualizar a ponte no Termux" to (answered to null))
    raw += "permit" to ("Permitir que a laCreme acione o Termux" to ((readiness == TermuxReadiness.READY) to when (readiness) {
        TermuxReadiness.MISSING -> "Termux não encontrado neste aparelho"
        TermuxReadiness.HIDDEN -> "abra a laCreme na tela para acionar"
        else -> null
    }))
    raw += "connect" to ("Conectar este projeto e perfil" to (connected to when (state) {
        CodexChannelState.ERROR -> channel?.note ?: "a ponte respondeu com erro"
        CodexChannelState.UNKNOWN -> "sem retorno do Termux: verifique"
        else -> null
    }))
    raw += "pair" to ("Parear com o segredo do arquivo privado" to (paired to null))
    raw += "verify" to ("Verificar ponte, destino e conta" to (verified to if (state == CodexChannelState.DIVERGENT) channel?.note ?: "divergência" else null))
    var currentGiven = false
    return raw.map { (id, v) ->
        val (title, rest) = v
        val (done, issue) = rest
        val st = when {
            done -> V84StepState.DONE
            issue != null -> V84StepState.BLOCKED.also { currentGiven = true }
            !currentGiven -> V84StepState.CURRENT.also { currentGiven = true }
            else -> V84StepState.TODO
        }
        V84Step(id, title, st, issue)
    }
}

/** Uma frase de estado do canal Codex, para a linha principal (serviço · perfil · estado). */
internal fun codexStateSentence(channel: CodexChannel?): String = when {
    channel == null -> "Não configurado neste projeto"
    channel.usable -> "Pronto para pedidos no chat"
    else -> channel.state.title
}

// ── Tarefas ──

internal enum class V84TaskBucket(val title: String) { ACTION("Aguardam você"), PROGRESS("Em andamento"), DONE("Concluídas"), CANCELLED("Canceladas") }

/** Prioridade da lista de Tarefas: o que pede ação primeiro, depois o que anda, depois o encerrado. */
internal fun taskBucket(task: DelegationTask): V84TaskBucket = when (task.state) {
    DelegationState.PLANNING, DelegationState.MANUAL, DelegationState.FAILED, DelegationState.PAUSED -> V84TaskBucket.ACTION
    DelegationState.RUNNING, DelegationState.QUEUED, DelegationState.DEPENDENCY -> V84TaskBucket.PROGRESS
    DelegationState.DONE -> V84TaskBucket.DONE
    DelegationState.CANCELLED -> V84TaskBucket.CANCELLED
}

/** Grupos na ordem de prioridade, mais recentes primeiro dentro de cada grupo; grupos vazios ficam de fora. */
internal fun groupTasks(tasks: List<DelegationTask>): List<Pair<V84TaskBucket, List<DelegationTask>>> =
    V84TaskBucket.entries.mapNotNull { b -> tasks.filter { taskBucket(it) == b }.sortedByDescending { it.created }.takeIf { it.isNotEmpty() }?.let { b to it } }

/** Funcionários envolvidos (na ordem das etapas, sem repetição). */
internal fun taskAgents(task: DelegationTask): List<String> = task.stages.mapNotNull { it.route?.name }.distinct()

/** O que a tarefa precisa ou o que ela entregou, em uma linha. Erros e bloqueios aparecem com o texto real. */
internal fun taskLine(task: DelegationTask): String {
    val current = task.current
    val step = current?.let { "etapa ${task.stages.indexOf(it) + 1} de ${task.stages.size} · ${it.kind.title.lowercase()}" }
    return when (task.state) {
        DelegationState.PLANNING -> if (task.stages.any { it.route == null && it.attempt != Attempt.DONE }) "Escolha quem executa e aprove o plano"
            else "Revise e aprove o plano"
        DelegationState.MANUAL -> "Sua intervenção · ${step.orEmpty()}"
        DelegationState.FAILED -> current?.issue?.let { "Bloqueada: $it" } ?: "Falhou · ${step.orEmpty()}"
        DelegationState.PAUSED -> "Pausada por você · ${step.orEmpty()}"
        DelegationState.RUNNING -> "Em execução · ${step.orEmpty()}"
        DelegationState.QUEUED -> "Na fila · ${step.orEmpty()}"
        DelegationState.DEPENDENCY -> "Esperando a etapa anterior · ${step.orEmpty()}"
        DelegationState.DONE -> taskResult(task)?.let { "Resultado: $it" } ?: "Concluída"
        DelegationState.CANCELLED -> "Cancelada"
    }.trimEnd(' ', '·')
}

/** Resultado registrado mais recente (texto resumido ou o tipo do arquivo). */
internal fun taskResult(task: DelegationTask): String? = task.stages.lastOrNull { it.attempt == Attempt.DONE && (it.text != null || it.artifact != null) }
    ?.let { s -> s.text?.replace(Regex("\\s+"), " ")?.trim()?.take(140) ?: "${s.kind.title} recebida" }

// ── Equipe ──

/** Ordem da equipe: trabalhando, aguardando você, precisando de atenção, disponíveis, demais. */
internal fun teamRank(status: OfficeStatus): Int = when {
    status.activity == OfficeActivity.WORKING -> 0
    status.activity == OfficeActivity.WAITING -> 1
    status.availability == OfficeAvailability.UNAVAILABLE || status.availability == OfficeAvailability.UNKNOWN -> 2
    status.availability == OfficeAvailability.AVAILABLE -> 3
    else -> 4
}

/** Resumo de uma linha no lugar do painel de contadores. Vazio quando não há nada a destacar. */
internal fun teamSummary(statuses: Collection<OfficeStatus>, ready: Int): String {
    val working = statuses.count { it.activity == OfficeActivity.WORKING }
    val waiting = statuses.count { it.activity == OfficeActivity.WAITING }
    val parts = buildList {
        if (working > 0) add("$working trabalhando")
        if (waiting > 0) add(if (waiting == 1) "1 aguarda você" else "$waiting aguardam você")
        add(if (ready == 1) "1 pronto para texto" else "$ready prontos para texto")
    }
    return parts.joinToString(" · ")
}

/** Permissões em português claro (o que pode fazer e se recebe atribuições). */
internal fun permissionSummary(employee: Employee): String {
    val text = OfficePermission.OFFICE_TEXT in employee.permissions
    val files = OfficePermission.OFFICE_FILES in employee.permissions
    val what = when {
        text && files -> "Texto e arquivos selecionados"
        text -> "Só tarefas de texto"
        files -> "Só arquivos selecionados"
        else -> "Sem permissões de tarefa"
    }
    return what + if (employee.enabled) " · recebe atribuições" else " · não recebe atribuições"
}

// ── Skills ──

/** Busca por nome, descrição ou ID, sem acento e sem caixa. */
internal fun skillMatches(skill: SkillDefinition, query: String): Boolean {
    val q = normalizedLabel(query).trim()
    return q.isEmpty() || q in normalizedLabel(skill.name + " " + skill.description + " " + skill.id)
}

// ── Workspace ──

/** Arquivos (documentos) mais recentes do espaço, pelo registro de atualização. */
internal fun recentDocuments(nodes: List<BrainNode>, limit: Int = 4): List<BrainNode> =
    nodes.filter { it.kind == BrainKind.DOCUMENT }.sortedByDescending { maxOf(it.updated, it.created) }.take(limit)

/** Próxima ação do espaço: a escrita por você; sem ela, o pedido mais antigo ainda aberto; sem nada, null. */
internal fun workspaceNextAction(links: SpaceLinks, tasks: List<DelegationTask>): String? =
    links.next.takeIf { it.isNotBlank() } ?: tasks.filter { it.state != DelegationState.DONE && it.state != DelegationState.CANCELLED }
        .minByOrNull { it.created }?.request?.replace(Regex("\\s+"), " ")?.take(160)

// ── Tarefas: linha da lista ──

/** Tarefa em uma linha: estado escrito, pedido, o que precisa/entregou, agentes, projeto e progresso. */
@Composable
internal fun V84TaskRow(task: DelegationTask, projectTitle: String?, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = delegationStateColor(task.state, scheme)
    val done = task.stages.count { it.attempt == Attempt.DONE }
    val agents = taskAgents(task)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = open)
        .heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            V84Status(task.state.title, color, Modifier.weight(1f))
            if (task.stages.isNotEmpty()) Text("$done/${task.stages.size} etapas", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        }
        Text(task.request.replace(Regex("\\s+"), " ").take(160), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(taskLine(task), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (task.state == DelegationState.FAILED) scheme.error else if (taskBucket(task) == V84TaskBucket.ACTION) ActivityAmber else scheme.onSurfaceVariant)
        Text(listOf(agents.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "Sem agente definido", projectTitle ?: "Conversa geral").joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
