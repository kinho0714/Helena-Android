package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// 0.8.2 · Cartão do plano no chat: compacto, com etapas, origem dos dados, destino e Aprovar / Ajustar / Cancelar.
// A aprovação leva a versão vista: toque duplo ou cartão desatualizado não aprovam duas vezes.

@Composable
internal fun OrchestrationPlanCard(runner: WorkflowRunner, run: WorkflowRun, modifier: Modifier = Modifier) {
    val preview = remember(run.id, run.version, runner.choice) { runner.preview(run) } ?: return
    var adjusting by remember { mutableStateOf(false) }
    OrchestrationPlanContent(preview, runner.busy, modifier, approve = { runner.approvePlan(run) }, adjust = { adjusting = true },
        cancel = { runner.cancelPlan(run) })
    if (adjusting) OrchestrationAdjustDialog(runner, run) { adjusting = false }
}

/** Conteúdo do cartão, sem estado (também usado nos renders de verificação). */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun OrchestrationPlanContent(preview: OrqPreview, busy: Boolean, modifier: Modifier = Modifier,
    approve: () -> Unit, adjust: () -> Unit, cancel: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // 0.8.5 · Mesmo cartão de execução do Codex: quem conduz, o plano em etapas numeradas e as ações, sem texto técnico.
    Visual085RunCard(executor = "Plano da Helena", account = null, project = preview.title, tone = Lavender,
        status = if (preview.approvable) "Esperando sua revisão" else "Precisa de ajuste antes de aprovar", live = false, modifier = modifier) {
        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            preview.steps.forEach { s ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Visual085StepNumber(s.number)
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(s.executor + if (s.receives.isEmpty()) "" else " · recebe " + s.receives.joinToString("; "),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
            Text("Resultado: ${preview.destination}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            preview.warnings.forEach { Visual085Note(it) }
        }
        // Fora da rolagem: o que muda ao aprovar e o que bloqueia ficam sempre visíveis, mesmo com fonte grande.
        if (preview.activations.isNotEmpty()) Text("Aprovar também ativa neste projeto: ${preview.activations.joinToString()}",
            style = MaterialTheme.typography.bodySmall, color = scheme.primary)
        preview.blocking.forEach { Visual085Problem(it) }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = approve, enabled = preview.approvable && !busy,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Aprovar o plano" }) {
                Text(if (preview.activations.isEmpty()) "Aprovar" else "Ativar e aprovar")
            }
            OutlinedButton(onClick = adjust, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ajustar") }
            TextButton(onClick = cancel, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancelar") }
        }
    }
}

/** Ajustar: pedido de cada etapa de equipe e o funcionário que a recebe (só quem pode receber texto agora). */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun OrchestrationAdjustDialog(runner: WorkflowRunner, run: WorkflowRun, close: () -> Unit) {
    val team = remember { runner.currentTeam() }
    val texts = remember { mutableStateMapOf<Int, String>() }
    val people = remember { mutableStateMapOf<Int, String>() }
    var error by remember { mutableStateOf<String?>(null) }
    val editable = run.snapshot.steps.withIndex().filter { it.value.executor == SkillExecutor.TEAM }
    AlertDialog(onDismissRequest = close, title = { Text("Ajustar o plano") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (editable.isEmpty()) Text("Este plano roda só no aparelho e não tem etapas ajustáveis. Cancele e peça de outro jeito, se quiser.",
                style = MaterialTheme.typography.bodySmall)
            editable.forEach { (i, step) ->
                val current = (step.inputs["pedido"] as? WorkflowValue.Text)?.text.orEmpty()
                Text("Etapa ${i + 1}", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(texts[i] ?: current, { texts[i] = it.take(600) }, Modifier.fillMaxWidth(), label = { Text("Pedido") }, maxLines = 5)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    team.filter { memberTextIssue(it) == null }.take(4).forEach { m ->
                        FilterChip(selected = (people[i] ?: step.employeeId) == m.id, onClick = { people[i] = m.id },
                            label = { Text(m.name, maxLines = 1, style = MaterialTheme.typography.labelSmall) })
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = {
        TextButton(onClick = {
            val changes = editable.mapNotNull { (i, step) ->
                val text = texts[i]?.takeIf { it != (step.inputs["pedido"] as? WorkflowValue.Text)?.text }
                val who = people[i]?.takeIf { it != step.employeeId }
                if (text == null && who == null) null else Triple(i, text, who)
            }
            if (changes.isEmpty()) { close(); return@TextButton }
            // Um ajuste por vez: cada um confere a versão do plano; o seguinte usa a versão nova.
            fun apply(rest: List<Triple<Int, String?, String?>>) {
                val (i, text, who) = rest.first()
                val latest = runner.run(run.id) ?: run
                runner.adjustPlan(latest, i, text, who) { outcome ->
                    if (outcome is WorkflowOutcome.Refused) error = outcome.message
                    else if (rest.size > 1) apply(rest.drop(1)) else close()
                }
            }
            apply(changes)
        }) { Text("Salvar ajustes") }
    }, dismissButton = { TextButton(onClick = close) { Text("Voltar") } })
}

/**
 * 0.8.2 · Entrada do chat no Motor Central de Orquestração. Devolve true quando a Helena tratou a frase (escolha,
 * acompanhamento, pergunta objetiva ou plano). Nada aqui envia dados: o plano só registra; envios dependem da aprovação.
 */
internal fun orchestrateFromChat(prompt: String, chat: HelenaChat, scope: kotlinx.coroutines.CoroutineScope): Boolean {
    val runner = chat.workflows
    if (chat.busy || chat.progress != null || chat.routing) return false
    val text = prompt.trim()
    if (text.isEmpty()) return false
    if (containsCredential(text)) {
        if (runner.choice != null || orchestrationFollowUp(text) != null || knownCase(text) != null) { chat.rejectSensitiveCommand(); return true }
        return false
    }
    val projectId = chat.project?.id
    fun answer(reply: suspend () -> String) {
        scope.launch {
            val result = try { reply() } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (error: Exception) { error.message ?: "Não consegui tratar o pedido agora. Nada foi enviado." }
            chat.recordMemoryAction(text, result, tool = "Helena · orquestração")
        }
    }
    val thread = chat.activeThread
    if (runner.isChoiceAnswer(text, projectId, thread)) { answer { runner.answerChoice(text, projectId, thread) ?: "Escolha não reconhecida. Nada foi alterado." }; return true }
    orchestrationFollowUp(text)?.let { follow ->
        val scoped = runner.runs.filter { it.orchestrated && (projectId == null || it.projectId == projectId) }
        val relevant = when (follow) {
            OrqFollow.Running -> scoped.isNotEmpty()
            OrqFollow.NeedsMe -> scoped.any { orchestrationWaiting(it, runner.currentTeam(), tasks = chat.orchestrator.tasks) != null }
            else -> scoped.any { it.state.open }
        }
        if (!relevant) return false
        answer { runner.followUp(follow, projectId, thread) }
        return true
    }
    if (projectId == null) {
        // Sem espaço ativo não há onde registrar o pedido: um aviso objetivo para pedidos que a Helena coordenaria.
        val team = runner.currentTeam()
        if (knownCase(text) == null && parseTeamChain(text, team).size < 2) return false
        if (classifyOrchestration(text, true) != OrqIntent.EXECUTE) return false
        chat.recordMemoryAction(text, "Para eu coordenar este pedido e trazer o resultado aqui, abra o espaço (projeto) dele no menu de espaços " +
            "e peça de novo. Nada foi iniciado.", tool = "Helena · orquestração")
        return true
    }
    val plan = runner.plan(text, projectId, chat.activeThread) ?: return false
    when (plan) {
        is OrqPlanResult.Ask -> chat.recordMemoryAction(text, plan.question +
            plan.options.takeIf { it.isNotEmpty() }?.joinToString("", prefix = "\n") { "\n• $it" }.orEmpty(), tool = "Helena · pergunta objetiva")
        is OrqPlanResult.Plan -> {
            // Registra o pedido antes (a conversa passa a existir), depois o plano; o resultado volta a esta conversa.
            chat.recordMemoryAction(text, "Entendi. Montei um plano para este pedido (abaixo).", tool = "Helena · orquestração")
            val thread = chat.activeThread
            scope.launch {
                val reply = try { runner.propose(plan, thread) } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (error: Exception) { error.message ?: "Não consegui registrar o plano. Nada foi enviado." }
                chat.appendSkillEntries(projectId, thread, listOf(ChatEntry(reply, summary = true, local = true,
                    officeId = "orq:${plan.definition.id}:plano", tool = "Helena · plano")))
            }
        }
        OrqPlanResult.NotMine -> return false
    }
    return true
}
