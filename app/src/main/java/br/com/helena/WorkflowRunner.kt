package br.com.helena

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// 0.7.8 · Ponte Android dos fluxos. Vive no ViewModel da Helena, como SkillRunner e Terminal. O motor (WorkflowEngine)
// é puro; aqui ele recebe o SkillRunner existente como porta de efeitos: a mesma prévia, a mesma confirmação, o mesmo
// registro de execuções e o mesmo escritório. A tela lê cópias imutáveis publicadas na thread principal.

/** 0.8.2 · Seleção pendente de pedido (retomar ou cancelar). */
/** AUD-ORQ-03 · A escolha vale só no projeto e na conversa em que foi pedida, por até 10 minutos. */
internal data class OrqChoice(val cancel: Boolean, val runIds: List<String>, val projectId: String? = null, val thread: String? = null,
    val created: Long = System.currentTimeMillis()) {
    fun matches(projectId: String?, thread: String?, now: Long = System.currentTimeMillis()) =
        this.projectId == projectId && this.thread == thread && now - created in 0..ChoiceTtl
    companion object { const val ChoiceTtl = 10 * 60_000L }
}

/** Tela dos fluxos dentro do Workspace. */
internal sealed interface WorkflowScreen {
    data object Home : WorkflowScreen
    data class Editor(val draft: WorkflowDefinition, val isNew: Boolean) : WorkflowScreen
    data class Preview(val definitionId: String, val origin: WorkflowOrigin, val event: String? = null) : WorkflowScreen
    data class Run(val runId: String) : WorkflowScreen
}

internal class WorkflowRunner(directory: File, private val chat: HelenaChat, private val scope: CoroutineScope) {
    private val port = object : WorkflowPort {
        override fun now() = System.currentTimeMillis()
        override fun library() = chat.skills.library
        override fun projectData(projectId: String, excludeTasks: Set<String>): SkillProjectData? {
            if (chat.projects.none { it.id == projectId }) return null
            val data = runCatching { chat.skills.projectData(projectId) }.getOrNull() ?: return null
            return if (excludeTasks.isEmpty()) data else data.copy(tasks = data.tasks.filter { it.id !in excludeTasks })
        }
        override fun consent(projectId: String, thread: String?) = chat.consentFor(projectId, thread)
        override fun context(skill: SkillDefinition, executor: SkillExecutor, projectId: String, thread: String?): SkillContext =
            chat.skills.context(skill, executor, if (executor == SkillExecutor.WEB_ASSISTED) chat.skills.assistedWorker() else null)
                .copy(consent = chat.consentFor(projectId, thread))
        override suspend fun prepare(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, executor: SkillExecutor,
            thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation {
            val worker = if (executor == SkillExecutor.WEB_ASSISTED) chat.skills.assistedWorker() else null
            return chat.skills.prepare(skill, projectId, inputs, executor, worker, SkillOrigin.WORKFLOW, skillRunId, thread, workflowRunId,
                context(skill, executor, projectId, thread))
        }
        override suspend fun confirm(skillRunId: String, projectId: String): String? =
            withContext(Dispatchers.Main) { chat.skills.confirmAndStart(skillRunId, projectId) }
        override fun skillRuns(): List<SkillRun> = chat.skills.runs
        override fun tasks(projectId: String): List<DelegationTask> = tasksInSpace(chat.orchestrator.tasks, projectId)
        override fun cancel(skillRunId: String, projectId: String) { scope.launch { chat.skills.cancel(skillRunId, projectId) } }
        override fun discard(skillRunId: String, projectId: String, reason: String) { scope.launch { chat.skills.discard(skillRunId, projectId, reason) } }
        override suspend fun deliver(projectId: String, thread: String?, entries: List<ChatEntry>): Boolean = withContext(Dispatchers.Main) {
            if (chat.conversationCorrupt(projectId, thread))
                throw IllegalStateException("Conversa de origem corrompida e preservada; entrega pendente.")
            if (chat.projects.none { it.id == projectId } || !chat.threadExists(projectId, thread)) false
            else { chat.appendSkillEntries(projectId, thread, entries); true }
        }
        override fun tool(projectId: String, ref: WorkflowToolRef): McpToolCheck = chat.integrations.tool(projectId, ref)
        override suspend fun callTool(projectId: String, ref: WorkflowToolRef, arguments: org.json.JSONObject, callId: String): McpCallOutcome =
            chat.integrations.callTool(projectId, ref, arguments, callId)
        override suspend fun cancelBridge(run: WorkflowRun) = withContext(Dispatchers.Main) { chat.codex.cancelRemote(run) }
        override fun abortTool(callId: String) = chat.integrations.abortTool(callId)
        override fun team(): List<TeamMember> = currentTeam()
        override fun teamContext(skill: SkillDefinition, employeeId: String?, projectId: String, thread: String?): SkillContext =
            chat.skills.teamContext(employeeId, chat.consentFor(projectId, thread))
        override suspend fun prepareTeam(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, employeeId: String?,
            thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation =
            chat.skills.prepare(skill, projectId, inputs, SkillExecutor.TEAM, null, SkillOrigin.WORKFLOW, skillRunId, thread, workflowRunId,
                teamContext(skill, employeeId, projectId, thread))
    }

    /** 0.8.2 · Equipe vista pela Helena (mesma do motor de ferramentas). Sem a tela principal, lista vazia. */
    fun currentTeam(): List<TeamMember> = runCatching { chat.toolWorld?.invoke()?.team }.getOrNull().orEmpty()

    private val store = WorkflowStore(directory)
    // 0.8.7 PRE R1 · Durabilidade dos efeitos atrás de chave interna (desligada por padrão), lida a cada envio.
    private val engine = WorkflowEngine(store, port, durable = { Orq087Flag.read(chat.getApplication()) })

    var definitions by mutableStateOf(WorkflowLibraryState())
        private set
    var runs by mutableStateOf<List<WorkflowRun>>(emptyList())
        private set
    var suggestions by mutableStateOf<List<WorkflowSuggestion>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    /** Fluxos abertos no Workspace (como o Terminal). */
    var visible by mutableStateOf(false)
    var screen by mutableStateOf<WorkflowScreen>(WorkflowScreen.Home)
    /** Abertura de tarefas e conversas pelos fluxos que já existem no app (fornecida pela tela). */
    var openTask: ((String) -> Unit)? = null
    /** Avisos para o Terminal (execução, novo estado), entregues ao espaço de origem. */
    var listener: ((WorkflowRun) -> Unit)? = null

    private var loading = false
    /** 0.8.0 · App visível. Fora dele, nada é verificado (nem horários); o retorno chama [resume]. */
    @Volatile var foreground = true
        private set
    private var resuming: Job? = null

    /** 0.8.0 · Volta ao app (após recentes, tela apagada ou recriação): reconcilia retornos e horários uma vez. */
    fun resume() {
        foreground = true
        if (resuming?.isActive == true) return
        resuming = scope.launch {
            try {
                load()
                withContext(Dispatchers.IO) {
                    engine.reconcile()
                    if (chat.orchestrator.ready) engine.observeTasks(chat.orchestrator.tasks)
                    engine.observeSchedule()
                }
                publish()
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { message = "Fluxos: ${error.message ?: "falha ao retomar"}." }
        }
    }

    fun background() { foreground = false }

    fun definitionsFor(projectId: String?) = definitions.forProject(projectId).sortedBy { normalizedLabel(it.name) }
    fun runsFor(projectId: String?) = runs.filter { it.projectId == projectId }.sortedByDescending { it.created }
    fun suggestionsFor(projectId: String?) = suggestions.filter { it.projectId == projectId }
    fun run(id: String) = runs.firstOrNull { it.id == id }

    private suspend fun publish() = withContext(Dispatchers.Main) {
        val before = runs.associateBy { it.id }
        definitions = engine.definitions
        runs = engine.runs
        suggestions = engine.events.suggestions
        loaded = true
        runs.filter { before[it.id]?.let { old -> old.state != it.state || old.done != it.done } ?: false }.forEach { listener?.invoke(it) }
        // 0.8.2 · Pedido da Helena que precisa de você: um aviso por estado na conversa de origem (ID estável, sem repetição).
        val open = runs.filter { it.orchestrated && it.state.open && !it.planPending }
        if (open.isEmpty()) return@withContext
        val team = currentTeam()
        val tasks = chat.orchestrator.tasks
        open.forEach { run ->
            val (id, text) = orchestrationNotice(run, team, tasks) ?: return@forEach
            if (chat.projects.any { it.id == run.projectId } && chat.threadExists(run.projectId, run.thread))
                chat.appendSkillEntries(run.projectId, run.thread, listOf(ChatEntry(text, summary = true, local = true, officeId = id,
                    tool = "Helena · pedido aguardando você")))
        }
    }

    // ---- 0.8.2 · Orquestração pelo chat -------------------------------------------------------------------------

    /** Seleção pendente ("Retome a revisão" com mais de um candidato): a próxima resposta escolhe por número ou nome. */
    var choice by mutableStateOf<OrqChoice?>(null)

    fun orqContext(projectId: String, thread: String?): OrqContext? {
        val data = runCatching { chat.skills.projectData(projectId) }.getOrNull() ?: return null
        return OrqContext(projectId, data.title, data.otherProjects, currentTeam(), chat.skills.library, chat.consentFor(projectId, thread),
            System.currentTimeMillis())
    }

    /** Planeja o pedido. null = não é um pedido de execução para a Helena coordenar (segue o chat normal). */
    fun plan(request: String, projectId: String, thread: String?): OrqPlanResult? {
        val ctx = orqContext(projectId, thread) ?: return null
        return planOrchestration(request, ctx).takeIf { it !is OrqPlanResult.NotMine }
    }

    /** Registra o plano (ou inicia, se for só no aparelho) e devolve a resposta da Helena no chat. */
    suspend fun propose(plan: OrqPlanResult.Plan, thread: String?): String {
        load()
        val outcome = withContext(Dispatchers.IO) { engine.propose(plan.definition, thread, plan.request, plan.approval) }
        publish()
        val run = (outcome as? WorkflowOutcome.Ok)?.run ?: return outcome.message
        if (outcome.message.startsWith("Este pedido já está registrado")) return outcome.message
        val ctx = orqContext(run.projectId, run.thread) ?: return outcome.message
        val preview = orchestrationPreview(run, ctx) { chat.integrations.tool(run.projectId, it) }
        return buildString {
            append(preview.text())
            plan.notes.forEach { append("\n• $it") }
            append(if (run.planPending) "\n\nToque em **Aprovar**, **Ajustar** ou **Cancelar** no cartão do plano." +
                (if (preview.activations.isNotEmpty()) " Aprovar também ativa ${preview.activations.joinToString()} neste projeto." else "")
                else "\n\nJá comecei no aparelho; o resultado chega nesta conversa.")
        }
    }

    fun preview(run: WorkflowRun): OrqPreview? = orqContext(run.projectId, run.thread)?.let { ctx ->
        orchestrationPreview(run, ctx) { chat.integrations.tool(run.projectId, it) }
    }

    /** Aprovar no cartão. Com ativação pendente, o mesmo toque ativa as skills listadas (escolha explícita) e aprova. */
    fun approvePlan(run: WorkflowRun, done: (WorkflowOutcome) -> Unit = {}) {
        if (busy) return
        scope.launch {
            val ctx = orqContext(run.projectId, run.thread)
            val missing = ctx?.let { needsActivation(run.snapshot, it) }.orEmpty()
            if (missing.isNotEmpty()) chat.skills.activateNow(run.projectId, missing)
            act({ outcome -> reply(run, outcome.message); done(outcome) }) { approvePlan(run.id, run.projectId, run.version) }
        }
    }

    fun adjustPlan(run: WorkflowRun, stepIndex: Int, request: String?, employeeId: String?, done: (WorkflowOutcome) -> Unit = {}) =
        act(done) { adjustPlan(run.id, run.projectId, run.version, stepIndex, request, employeeId) }

    fun cancelPlan(run: WorkflowRun) = act({ reply(run, it.message) }) { cancelOrchestration(run) }

    private suspend fun WorkflowEngine.cancelOrchestration(run: WorkflowRun): WorkflowOutcome {
        val current = this.runs.firstOrNull { it.id == run.id } ?: return WorkflowOutcome.Refused("Pedido não encontrado.")
        // 0.8.3 · Tarefa do Codex aguardando: um cancelar na mesma sessão da ponte (pedido seu). Não desfaz o que já rodou.

        val outcome = cancel(current.id, current.projectId)
        // Tarefas do escritório ainda abertas deste pedido param aqui; um envio já feito não é desfeito.
        val tasks = current.steps.mapNotNull { it.taskId }
        if (tasks.isNotEmpty()) withContext(Dispatchers.Main) {
            tasks.forEach { id -> if (chat.orchestrator.tasks.firstOrNull { it.id == id }?.state?.let { it != DelegationState.DONE && it != DelegationState.CANCELLED } == true)
                chat.orchestrator.control(id, DelegationState.CANCELLED) }
        }
        return outcome
    }

    // ---- 0.8.3 · Codex: mesmo motor, mesmo registro (Hoje, acompanhamento e cancelamento já veem estas execuções) -------

    suspend fun proposeCodex(plan: OrqPlanResult.Plan, thread: String?, follow: BridgeFollow): WorkflowOutcome {
        load()
        val outcome = withContext(Dispatchers.IO) { engine.propose(plan.definition, thread, plan.request, true, follow) }
        publish()
        return outcome
    }

    suspend fun previewTool(run: WorkflowRun, index: Int): WorkflowToolApproval? = withContext(Dispatchers.IO) { engine.previewTool(run.id, run.projectId, index) }

    /** Um toque: aprova o plano (cobre as consultas desta tarefa até o prazo) e a chamada iniciar com o hash exato mostrado. */
    suspend fun approveCodex(run: WorkflowRun, expectedHash: String, guard: (() -> Boolean)? = null): WorkflowOutcome {
        load()
        val ctx = orqContext(run.projectId, run.thread)
        val missing = ctx?.let { needsActivation(run.snapshot, it) }.orEmpty()
        if (missing.isNotEmpty()) chat.skills.activateNow(run.projectId, missing)
        val plan = if (guard == null && !run.planPending && run.needsCodexReview085) WorkflowOutcome.Ok("Retomar revisão", run) else withContext(Dispatchers.IO) { engine.approvePlan(run.id, run.projectId, run.version) }
        val after = (plan as? WorkflowOutcome.Ok)?.run
        if (after == null) { publish(); return plan }
        val call = withContext(Dispatchers.IO) { engine.approveTool(after.id, after.projectId, after.version, emptyMap(), expectedHash, viaCodex = true, guard = guard) }
        publish()
        return call
    }

    suspend fun followBridge(run: WorkflowRun, consultar: WorkflowToolRef): WorkflowOutcome {
        val outcome = withContext(Dispatchers.IO) { engine.followBridge(run.id, run.projectId, consultar) }
        publish()
        return outcome
    }

    suspend fun recoverReceipt(run: WorkflowRun, receipt: R4CodexReceipt, result: McpToolResult,
        valid: () -> Boolean): WorkflowOutcome {
        val outcome = withContext(Dispatchers.IO) { engine.acceptR4(run, receipt, result, valid) }
        publish()
        return outcome
    }

    suspend fun bridgeLost(run: WorkflowRun, reason: String) {
        withContext(Dispatchers.IO) { engine.bridgeLost(run.id, run.projectId, reason, run.follow) }
        publish()
    }

    suspend fun extendFollow(run: WorkflowRun): WorkflowOutcome {
        val current = this.run(run.id) ?: run
        val outcome = withContext(Dispatchers.IO) { engine.extendFollow(current.id, current.projectId, current.version) }
        publish()
        return outcome
    }

    fun replyFor(run: WorkflowRun, text: String) = reply(run, text)

    /** Resposta curta da Helena na conversa de origem do pedido (ID estável por versão: toque duplo não repete). */
    private fun reply(run: WorkflowRun, text: String) {
        if (chat.projects.none { it.id == run.projectId } || !chat.threadExists(run.projectId, run.thread)) { message = text; return }
        chat.appendSkillEntries(run.projectId, run.thread, listOf(ChatEntry(text, summary = true, local = true,
            officeId = "workflow:${run.id}:acao:${run.version}", tool = "Helena · pedido")))
    }

    /** "O que está rodando?" / "O que falta de mim?" no espaço ativo (ou em todos, no contexto geral). */
    fun status(kind: OrqFollow, projectId: String?): String {
        val scoped = runs.filter { it.orchestrated && (projectId == null || it.projectId == projectId) }
        val scope = projectId?.let { id -> chat.projects.firstOrNull { it.id == id }?.title } ?: "todos os espaços"
        return orchestrationStatusText(kind, scoped, currentTeam(), scope, System.currentTimeMillis(), chat.orchestrator.tasks)
    }

    /**
     * "Retome …" / "Cancele …". Um candidato: age. Vários: pede seleção. Nenhum: explica. Devolve o texto da resposta.
     * Abrir outra conversa não cancela nada; cancelar não desfaz envio já feito.
     */
    suspend fun followUp(kind: OrqFollow, projectId: String?, thread: String? = null): String {
        load()
        val target = when (kind) { is OrqFollow.Resume -> kind.target; is OrqFollow.Cancel -> kind.target; else -> return status(kind, projectId) }
        val scoped = runs.filter { it.orchestrated && (projectId == null || it.projectId == projectId) }
        val found = pickOrchestration(target, scoped, currentTeam())
        return when (found.size) {
            0 -> if (scoped.none { it.state.open }) "Nenhum pedido em aberto para ${if (kind is OrqFollow.Cancel) "cancelar" else "retomar"} aqui."
                else "Não achei um pedido que combine com “${target.orEmpty()}”. " + status(OrqFollow.Running, projectId)
            1 -> act1(kind, found.single())
            else -> {
                choice = OrqChoice(kind is OrqFollow.Cancel, found.map { it.id }, projectId, thread)
                buildString {
                    append("Qual pedido você quer ${if (kind is OrqFollow.Cancel) "cancelar" else "retomar"}? Responda com o número:\n")
                    found.forEachIndexed { i, r -> append("${i + 1}. ${r.name.removePrefix("Pedido · ")} — ${orchestrationProgress(r, currentTeam())}\n") }
                }.trim()
            }
        }
    }

    /** A frase responde à seleção pendente? (número da lista, “nenhum”, ou parte do nome com 4+ letras). */
    fun isChoiceAnswer(text: String, projectId: String? = null, thread: String? = null): Boolean {
        val pending = choice ?: return false
        // Outro projeto, outra conversa ou escolha vencida: a escolha expira e a frase segue como conversa comum.
        if (!pending.matches(projectId, thread)) { choice = null; return false }
        val t = normalizedLabel(text).trim().trimEnd('.', '!')
        if (t.length > 60) return false
        val n = t.toIntOrNull()
        return (n != null && n in 1..pending.runIds.size) || Regex("""^(?:nenhum|deixa|esquece|cancela a escolha)$""").matches(t) ||
            (t.length >= 4 && pending.runIds.mapNotNull { id -> runs.firstOrNull { it.id == id } }.count { normalizedLabel(it.name).contains(t) } == 1)
    }

    /** Resposta à seleção pendente ("1", "2" ou parte do nome). null = a frase não é uma escolha. */
    suspend fun answerChoice(text: String, projectId: String? = null, thread: String? = null): String? {
        val pending = choice ?: return null
        if (!pending.matches(projectId, thread)) { choice = null; return null }
        val t = normalizedLabel(text).trim().trimEnd('.', '!')
        val options = pending.runIds.mapNotNull { id -> runs.firstOrNull { it.id == id && it.projectId == pending.projectId } }
        val picked = t.toIntOrNull()?.let { options.getOrNull(it - 1) }
            ?: options.filter { normalizedLabel(it.name).contains(t) && t.length >= 4 }.singleOrNull()
            ?: return if (Regex("""^(?:nenhum|deixa|esquece|cancela a escolha)$""").matches(t)) { choice = null; "Certo, nada foi alterado." } else null
        choice = null
        return act1(if (pending.cancel) OrqFollow.Cancel(null) else OrqFollow.Resume(null), picked)
    }

    private suspend fun act1(kind: OrqFollow, run: WorkflowRun): String {
        val name = run.name.removePrefix("Pedido · ")
        if (kind is OrqFollow.Cancel) {
            val outcome = withContext(Dispatchers.IO) { engine.cancelOrchestration(run) }
            publish()
            return outcome.message
        }
        if (run.planPending) return "O plano “$name” aguarda sua aprovação: use Aprovar, Ajustar ou Cancelar no cartão do plano."
        val current = engine.runs.firstOrNull { it.id == run.id } ?: run
        val index = current.currentIndex
        val step = current.steps.getOrNull(index)
        val task = step?.taskId?.let { id -> chat.orchestrator.tasks.firstOrNull { it.id == id } }
        if (current.state == WorkflowRunState.REPLY && task != null) {
            return when (task.state) {
                DelegationState.QUEUED, DelegationState.FAILED -> if (task.current?.retryAt?.let { it > System.currentTimeMillis() } == true)
                    "A integração de ${task.current?.route?.name ?: "o funcionário"} está em pausa por limite até ${workflowClock(task.current!!.retryAt!!)}. Nada foi reenviado; peça de novo depois desse horário."
                    else withContext(Dispatchers.Main) { chat.orchestrator.start(task.id) { chat.skills.candidates?.invoke().orEmpty() }
                        "Retomei a etapa ${index + 1} de “$name” com ${task.current?.route?.name ?: "o funcionário"}." }
                DelegationState.MANUAL -> { withContext(Dispatchers.Main) { openTask?.invoke(task.id) }
                    "A etapa ${index + 1} espera você na tarefa do escritório: ${task.current?.issue ?: "envie na aba e cole a resposta em “Registrar resultado”"}." }
                DelegationState.PAUSED -> { withContext(Dispatchers.Main) { chat.orchestrator.control(task.id, DelegationState.QUEUED)
                    chat.orchestrator.start(task.id) { chat.skills.candidates?.invoke().orEmpty() } }
                    "Retomei a tarefa pausada da etapa ${index + 1}." }
                DelegationState.PLANNING -> { withContext(Dispatchers.Main) { openTask?.invoke(task.id) }; "Aprove a tarefa da etapa ${index + 1} no escritório." }
                else -> "A etapa ${index + 1} está ${task.state.title.lowercase()}."
            }
        }
        if (current.state == WorkflowRunState.APPROVAL) {
            open(WorkflowScreen.Run(current.id))
            return "A etapa ${index + 1} de “$name” precisa da sua aprovação individual (${step?.issue ?: "conferência do texto"}). Abri o pedido em Workspace → Fluxos."
        }
        val outcome = withContext(Dispatchers.IO) { engine.resume(current.id, current.projectId) }
        publish()
        return outcome.message
    }

    @OptIn(FlowPreview::class)
    suspend fun load() {
        if (loaded || loading) return
        loading = true
        try {
            chat.skills.load()
            chat.orchestrator.initialize()
            chat.integrations.load()
            withContext(Dispatchers.IO) { engine.load() }
            publish()
            // Acompanha execuções de skills e tarefas do escritório em qualquer tela: retornos (inclusive tardios) vão
            // para a execução de origem pelo ID. O atraso curto agrupa mudanças em rajada (aparelhos modestos).
            scope.launch {
                snapshotFlow { chat.skills.runs to chat.orchestrator.tasks }.debounce(250).collect { (_, tasks) ->
                    try {
                        withContext(Dispatchers.IO) {
                            engine.reconcile()
                            if (chat.orchestrator.ready) engine.observeTasks(tasks)
                        }
                        publish()
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) { message = "Fluxos: ${error.message ?: "falha ao atualizar"}." }
                }
            }
            // Gatilho por horário: verificado ao abrir e a cada minuto com o app aberto. O Android pode atrasar (a sugestão diz quanto).
            // 0.8.0 · Só em primeiro plano: em segundo plano o laço não lê disco nem gera sugestões; ao voltar, resume()
            // reconcilia na hora. Nada é iniciado sozinho; a sugestão só abre a prévia.
            scope.launch {
                while (true) {
                    if (foreground) {
                        try { withContext(Dispatchers.IO) { engine.observeSchedule() }; publish() }
                        catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
                    }
                    kotlinx.coroutines.delay(60_000)
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { message = "Não consegui abrir os fluxos: ${error.message ?: "arquivo inválido"}." }
        finally { loading = false }
    }

    /** Executa uma operação do motor fora da thread principal e publica o resultado. Toques repetidos ficam bloqueados. */
    fun act(done: (WorkflowOutcome) -> Unit = {}, block: suspend WorkflowEngine.() -> WorkflowOutcome) {
        if (busy) { done(WorkflowOutcome.Refused("Outra ação do fluxo está em andamento. Nada foi feito duas vezes; tente de novo em instantes.")); return }
        busy = true
        scope.launch {
            val outcome = try {
                load()
                withContext(Dispatchers.IO) { engine.block() }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { WorkflowOutcome.Refused(error.message ?: "Falha ao atualizar o fluxo.") }
            finally { busy = false }
            publish()
            message = outcome.message
            done(outcome)
        }
    }

    suspend fun approval(runId: String, projectId: String, edits: Map<String, String>, excluded: Set<String>?): WorkflowApproval? =
        withContext(Dispatchers.IO) { engine.approval(runId, projectId, edits, excluded) }

    suspend fun toolApproval(runId: String, projectId: String, edits: Map<String, String>): WorkflowToolApproval? =
        withContext(Dispatchers.IO) { engine.toolApproval(runId, projectId, edits) }

    fun issues(def: WorkflowDefinition): List<WorkflowIssue> {
        val data = chat.projects.firstOrNull { it.id == def.projectId }
        return validateWorkflow(def, chat.skills.library, def.projectId, chat.projects.filter { it.id != def.projectId }.map { it.title }, data?.title.orEmpty()) {
            chat.integrations.tool(def.projectId, it)
        }
    }

    /** Início pedido por outra superfície (CLI aprovada no app): mesmo motor, mesma validação, sem abrir a tela. */
    suspend fun startNow(projectId: String, definitionId: String, origin: WorkflowOrigin): WorkflowOutcome {
        load()
        val thread = withContext(Dispatchers.Main) { if (chat.project?.id == projectId) chat.activeThread else null }
        val outcome = withContext(Dispatchers.IO) { engine.start(projectId, definitionId, thread, origin) }
        publish()
        return outcome
    }

    /** Fluxo de demonstração a partir de uma ferramenta: resumo local → ferramenta com o resumo como argumento. */
    fun newFromTool(projectId: String, serverId: String, tool: McpTool) {
        val summary = chat.skills.library.find(SummarySkillId) ?: return
        val first = workflowStepFor(summary, SkillExecutor.DEVICE)
        val param = tool.support.params.firstOrNull { it.type == McpParamType.STRING }
        val call = workflowToolStep(serverId, tool).let { s -> if (param == null) s else s.copy(inputs = linkedMapOf(param.name to WorkflowValue.Ref(first.id, "resumo"))) }
        val name = "${tool.title.ifBlank { tool.name }} do resumo".take(MaxWorkflowNameLength)
        val now = System.currentTimeMillis()
        open(WorkflowScreen.Editor(WorkflowDefinition(uniqueWorkflowId(name, projectId, definitions.definitions), name, projectId, listOf(first, call),
            finish = WorkflowFinish.CONSOLIDATED, description = "Resumo no aparelho → ${tool.name} (MCP) com o trecho que você aprovar.", created = now), true))
    }

    // ---- Atalhos usados pela tela, pelo chat e pelo Terminal -----------------------------------------------------

    fun open(screen: WorkflowScreen = WorkflowScreen.Home) {
        this.screen = screen
        visible = true
        scope.launch { load() }
    }

    fun close() { visible = false; screen = WorkflowScreen.Home }

    fun newFromTemplate(template: WorkflowTemplate, projectId: String) {
        open(WorkflowScreen.Editor(instantiateTemplate(template, projectId, chat.skills.library, definitions.definitions, System.currentTimeMillis()), true))
    }

    fun newBlank(projectId: String) {
        val summary = chat.skills.library.find(SummarySkillId) ?: return
        val now = System.currentTimeMillis()
        open(WorkflowScreen.Editor(WorkflowDefinition(uniqueWorkflowId("Meu fluxo", projectId, definitions.definitions), "Meu fluxo", projectId,
            listOf(workflowStepFor(summary, SkillExecutor.DEVICE)), created = now), true))
    }

    fun start(projectId: String, definitionId: String, origin: WorkflowOrigin, event: String? = null, showRun: Boolean = true,
        done: (WorkflowOutcome) -> Unit = {}) {
        val thread = if (chat.project?.id == projectId) chat.activeThread else null
        act({ outcome -> if (showRun) (outcome as? WorkflowOutcome.Ok)?.run?.let { screen = WorkflowScreen.Run(it.id) }; done(outcome) }) {
            start(projectId, definitionId, thread, origin, event)
        }
    }

    /** Ativação de skill por escolha explícita (mesmo efeito da aba Skills: aprova o alcance atual neste projeto). */
    fun activate(projectId: String, skillId: String) {
        val skill = chat.skills.library.find(skillId) ?: return
        chat.skills.setActive(projectId, skill, true)
    }

    fun acceptSuggestion(suggestion: WorkflowSuggestion) {
        scope.launch {
            withContext(Dispatchers.IO) { engine.dismiss(suggestion.id) }
            publish()
            open(WorkflowScreen.Preview(suggestion.definitionId, WorkflowOrigin.EVENT, suggestion.event))
        }
    }

    fun dismissSuggestion(suggestion: WorkflowSuggestion) {
        scope.launch { withContext(Dispatchers.IO) { engine.dismiss(suggestion.id) }; publish(); message = "Sugestão descartada. Nada foi iniciado." }
    }

    suspend fun restore(incoming: WorkflowLibraryState, bindings: Map<String, String>): WorkflowRestoreReport {
        load()
        val report = withContext(Dispatchers.IO) { engine.restore(incoming, bindings) }
        publish()
        return report
    }

    /** Definições gravadas (lidas do arquivo: funciona mesmo antes de abrir a tela de fluxos). */
    fun snapshot(): WorkflowLibraryState = store.library()
}
