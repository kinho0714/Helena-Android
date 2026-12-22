package br.com.helena

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

// 0.7.8 · Motor dos fluxos. Sem Android: o registro do fluxo referencia execuções de skills e tarefas do escritório por
// ID (sem fila paralela, sem cópia divergente) e grava cada transição antes e depois de cada efeito. Os efeitos passam
// por [WorkflowPort], que no app é o SkillRunner existente (prepare, confirm, cancel, discard) e o chat da Helena.

internal enum class WorkflowRunState(val title: String, val open: Boolean) {
    RUNNING("Em andamento", true), APPROVAL("Aguardando aprovação", true), REPLY("Aguardando resposta", true),
    PAUSED("Pausado", true), FAILED("Erro", true), CHECK("Conferência necessária", true),
    CANCELLED("Cancelado", false), DONE("Concluído", false)
}

internal enum class WorkflowStepState(val title: String) {
    PENDING("Na fila"), PREPARING("Preparando"), APPROVAL("Aguardando aprovação"), RUNNING("Em execução"),
    REPLY("Aguardando resposta"), DONE("Concluída"), FAILED("Falhou"), STALE("Refazer: entrada mudou"),
    CHECK("Conferir envio"), CANCELLED("Cancelada"), INTERRUPTED("Interrompida"),
    SKIPPED("Pulada: condição não atendida")
}

/** Estados em que uma etapa está ocupada: o motor serializa e nunca começa outra ao mesmo tempo. */
internal val ActiveStepStates = setOf(WorkflowStepState.PREPARING, WorkflowStepState.APPROVAL, WorkflowStepState.RUNNING,
    WorkflowStepState.REPLY, WorkflowStepState.CHECK)
private val RunnableStepStates = setOf(WorkflowStepState.PENDING, WorkflowStepState.STALE, WorkflowStepState.INTERRUPTED)
private val FinishedStepStates = setOf(WorkflowStepState.DONE, WorkflowStepState.SKIPPED)

/** Primeira etapa que pode começar: pendente e com todas as dependências concluídas ou puladas. */
internal fun nextRunnable(run: WorkflowRun): Int? {
    val deps = workflowDependencies(run.snapshot)
    return run.steps.indices.firstOrNull { i -> run.steps[i].state in RunnableStepStates && deps[i].all { run.steps[it].state in FinishedStepStates } }
}

/** Resultado de uma chamada de ferramenta. [Failed.sent]: o servidor pode ter recebido (conferir antes de repetir). */
internal sealed interface McpCallOutcome {
    data class Success(val result: McpToolResult) : McpCallOutcome
    data class Failed(val kind: McpFailureKind, val message: String, val sent: Boolean, val retryAfter: Long? = null) : McpCallOutcome
}

internal enum class WorkflowOrigin(val title: String) {
    WORKSPACE("Workspace"), CHAT("Chat"), SUGGESTION("Sugestão da Helena"), TERMINAL("Terminal"), EVENT("Evento confirmado por você"),
    CLI("CLI pareada, aprovada no app"),
    /** 0.8.2 · Pedido feito no chat e planejado pela Helena (plano temporário, fora da biblioteca de fluxos). */
    HELENA("Pedido no chat da Helena")
}

internal data class WorkflowLog(val at: Long, val text: String)

internal data class WorkflowStepRun(
    val stepId: String,
    val state: WorkflowStepState = WorkflowStepState.PENDING,
    val attempt: Int = 0,
    val skillRunId: String? = null,
    /** Execuções de skill desta etapa, em ordem. Retornos de tentativas antigas são ignorados. */
    val attempts: List<String> = emptyList(),
    val taskId: String? = null,
    /** Valores usados (ou o rascunho em aprovação), já resolvidos a partir das etapas anteriores. */
    val inputs: Map<String, String> = emptyMap(),
    /** Trechos que você retirou na aprovação. */
    val excluded: Set<String> = emptySet(),
    /** Textos alterados nesta execução. A definição salva não muda. */
    val edits: Map<String, String> = emptyMap(),
    val outputs: Map<String, String> = emptyMap(),
    val fingerprint: String? = null,
    val issue: String? = null,
    val failure: String? = null,
    val retryAt: Long? = null,
    val updated: Long = 0,
    /** 0.8.7 · Identidade estável do efeito desta tentativa lógica (orqEffectKey). Ausente em registros antigos. */
    val key: String? = null,
    /** 0.8.7 · SHA-256 do conteúdo efetivo enviado (nunca o texto). */
    val payloadHash: String? = null,
    /** 0.8.7 · Marca gravada imediatamente antes do efeito. Com [key] e sem esta marca, nada foi enviado. */
    val sentAt: Long? = null,
    /** Reserva inicial de SKILL/TEAM antes de conhecer o hash do texto efetivo. Não é uma chamada enviada. */
    val earlyReservation: Boolean = false
) {
    fun encode(): JSONObject = JSONObject().put("step", stepId).put("state", state.name).put("attempt", attempt).put("run", skillRunId)
        .put("attempts", JSONArray(attempts)).put("task", taskId).put("inputs", JSONObject(inputs)).put("excluded", JSONArray(excluded.sorted()))
        .put("edits", JSONObject(edits)).put("outputs", JSONObject(outputs)).put("fingerprint", fingerprint).put("issue", issue)
        .put("failure", failure).put("retryAt", retryAt).put("updated", updated).apply {
            key?.let { put("key", it) }
            payloadHash?.let { put("payloadHash", it) }
            sentAt?.let { put("sentAt", it) }
            if (earlyReservation) put("earlyReservation", true)
        }

    companion object {
        fun decode(j: JSONObject): WorkflowStepRun {
            fun opt(k: String) = if (j.isNull(k)) null else j.optString(k).takeIf(String::isNotEmpty)
            fun map(k: String) = (j.optJSONObject(k) ?: JSONObject()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
            fun list(k: String) = (j.optJSONArray(k) ?: JSONArray()).let { a -> List(a.length(), a::getString) }
            return WorkflowStepRun(j.getString("step"), WorkflowStepState.valueOf(j.getString("state")), j.optInt("attempt"), opt("run"),
                list("attempts"), opt("task"), map("inputs"), list("excluded").toSet(), map("edits"), map("outputs"), opt("fingerprint"),
                opt("issue"), opt("failure"), if (j.has("retryAt") && !j.isNull("retryAt")) j.getLong("retryAt") else null, j.optLong("updated"),
                opt("key")?.takeIf { it.matches(OrqKeyPattern) }, opt("payloadHash")?.takeIf { it.length == 64 },
                if (j.has("sentAt") && !j.isNull("sentAt")) j.getLong("sentAt") else null,
                j.opt("earlyReservation") == true)
        }
    }
}

/**
 * Uma execução de fluxo. Guarda a cópia estável da definição usada ([snapshot]): editar o fluxo depois não altera esta
 * execução. [version] cresce a cada mudança; ações da tela levam a versão vista, e uma ação repetida (toque duplo) ou
 * feita sobre uma tela desatualizada não faz nada.
 */
internal data class WorkflowRun(
    val id: String,
    val snapshot: WorkflowDefinition,
    val projectId: String,
    val projectTitle: String,
    val thread: String?,
    val origin: WorkflowOrigin,
    val event: String? = null,
    val state: WorkflowRunState = WorkflowRunState.RUNNING,
    val steps: List<WorkflowStepRun>,
    val version: Int = 1,
    val pauseRequested: Boolean = false,
    val pause: String? = null,
    val notice: String? = null,
    val result: String? = null,
    val delivered: Boolean = false,
    val created: Long,
    val updated: Long = created,
    val log: List<WorkflowLog> = emptyList(),
    /** 0.8.2 · Pedido original (orquestração pela Helena). Dado, nunca instrução para os executores. */
    val request: String? = null,
    /** 0.8.2 · Plano proposto aguardando Aprovar / Ajustar / Cancelar no chat. Nada roda enquanto for true. */
    val planPending: Boolean = false,
    /** 0.8.2 · Etapas externas cobertas pela aprovação do plano (o que, para quem e com quais dados foi mostrado). */
    val preapproved: Set<String> = emptySet(),
    /** 0.8.3 · Consultas cobertas pela aprovação (ponte do Codex): só esta tarefa, até o prazo mostrado. */
    val follow: BridgeFollow? = null,
    /** 0.8.5 · SHA-256 do pedido integral (dedup acima do limite gravado, AUD-COD-07). */
    val requestHash: String? = null
) {
    // Plans in this format always put iniciar first. Never treat a reviewer waiting for a reply as Codex.
    val codexStage: Boolean get() {
        val f = follow ?: return false
        val i = currentIndex
        if (i != 0 || f.last == "concluido") return false
        val def = snapshot.steps.getOrNull(i) ?: return false
        val step = steps[i]
        return def.kind == WorkflowStepKind.TOOL && def.tool?.tool == "iniciar" && step.stepId == def.id &&
            (step.inputs["tarefa"] ?: (def.inputs["tarefa"] as? WorkflowValue.Text)?.text) == f.tarefa
    }
    val waitingCodex get() = codexStage && state == WorkflowRunState.REPLY && steps[0].state == WorkflowStepState.REPLY
    val definitionId get() = snapshot.id
    val orchestrated get() = origin == WorkflowOrigin.HELENA
    val name get() = snapshot.name
    val done get() = steps.count { it.state == WorkflowStepState.DONE || it.state == WorkflowStepState.SKIPPED }
    val progress get() = "$done/${steps.size}"
    /**
     * Etapa em foco: a ocupada (só há uma por vez), senão a parada (falha, interrupção), senão a primeira não concluída.
     * Em fluxos lineares é exatamente a primeira etapa não concluída, como na 0.7.8.
     */
    val currentIndex get() = steps.indexOfFirst { it.state in ActiveStepStates }.takeIf { it >= 0 }
        ?: steps.indexOfFirst { it.state in setOf(WorkflowStepState.FAILED, WorkflowStepState.INTERRUPTED, WorkflowStepState.CANCELLED) }.takeIf { it >= 0 }
        ?: steps.indexOfFirst { it.state != WorkflowStepState.DONE && it.state != WorkflowStepState.SKIPPED }

    fun encode(): JSONObject = JSONObject().put("id", id).put("snapshot", snapshot.encode()).put("project", projectId)
        .put("projectTitle", projectTitle).put("thread", thread).put("origin", origin.name).put("event", event).put("state", state.name)
        .put("steps", JSONArray(steps.map(WorkflowStepRun::encode))).put("version", version).put("pauseRequested", pauseRequested)
        .put("pause", pause).put("notice", notice).put("result", result).put("delivered", delivered).put("created", created)
        .put("updated", updated).put("log", JSONArray(log.map { JSONObject().put("at", it.at).put("text", it.text) })).apply {
            request?.let { put("request", it) }
            if (planPending) put("planPending", true)
            if (preapproved.isNotEmpty()) put("preapproved", JSONArray(preapproved.sorted()))
            follow?.let { put("follow", it.encode()) }
            requestHash?.let { put("requestHash", it) }
        }

    companion object {
        fun decode(j: JSONObject): WorkflowRun {
            fun opt(k: String) = if (j.isNull(k)) null else j.optString(k).takeIf(String::isNotEmpty)
            val steps = j.getJSONArray("steps")
            val log = j.optJSONArray("log") ?: JSONArray()
            return WorkflowRun(j.getString("id").also(::requireOfficeId), WorkflowDefinition.decode(j.getJSONObject("snapshot")),
                j.getString("project").also(::requireOfficeId), j.getString("projectTitle"), opt("thread"),
                WorkflowOrigin.valueOf(j.getString("origin")), opt("event"), WorkflowRunState.valueOf(j.getString("state")),
                List(steps.length()) { WorkflowStepRun.decode(steps.getJSONObject(it)) }, j.optInt("version", 1),
                j.optBoolean("pauseRequested"), opt("pause"), opt("notice"), opt("result"), j.optBoolean("delivered"),
                j.getLong("created"), j.optLong("updated", j.getLong("created")),
                List(log.length()) { log.getJSONObject(it).let { e -> WorkflowLog(e.getLong("at"), e.getString("text")) } },
                opt("request")?.take(MaxOrchestrationRequest), j.optBoolean("planPending"),
                (j.optJSONArray("preapproved") ?: JSONArray()).let { a -> List(a.length(), a::getString).toSet() },
                j.optJSONObject("follow")?.let { runCatching { BridgeFollow.decode(it) }.getOrNull() },
                opt("requestHash")?.takeIf { it.length == 64 })
        }
    }
}

/**
 * 0.8.3 · Acompanhamento de uma tarefa da ponte (Codex): ID reservado antes do envio, prazo das consultas cobertas pela
 * aprovação, número de consultas e última situação vista. [call]: consulta em andamento (retorno de outra é ignorado).
 */
internal data class BridgeFollow(val tarefa: String, val profile: String, val until: Long, val polls: Int = 0, val last: String? = null,
    val call: String? = null, /** 0.8.5 · epoch da concessao de envio direto que originou; null = aprovacao manual. */
    val directEpoch: Long? = null) {
    fun encode(): JSONObject = JSONObject().put("tarefa", tarefa).put("profile", profile).put("until", until).put("polls", polls)
        .put("last", last ?: JSONObject.NULL).put("call", call ?: JSONObject.NULL)
        .apply { directEpoch?.let { put("directEpoch", it) } }
    companion object {
        fun decode(j: JSONObject) = BridgeFollow(j.getString("tarefa").also { require(CodexTaskId.matches(it)) },
            j.getString("profile").also { require(CodexBridgeId.matches(it)) }, j.getLong("until"), j.optInt("polls"),
            if (j.isNull("last")) null else j.optString("last").take(40), if (j.isNull("call")) null else j.optString("call").take(64),
            if (j.has("directEpoch")) j.optLong("directEpoch").takeIf { it > 0 } else null)
    }
}

internal data class WorkflowSuggestion(val id: String, val definitionId: String, val projectId: String, val event: String,
    val title: String, val created: Long) {
    fun encode(): JSONObject = JSONObject().put("id", id).put("definition", definitionId).put("project", projectId).put("event", event)
        .put("title", title).put("created", created)
    companion object {
        fun decode(j: JSONObject) = WorkflowSuggestion(j.getString("id"), j.getString("definition"), j.getString("project").also(::requireOfficeId),
            j.getString("event"), j.getString("title"), j.getLong("created"))
    }
}

/** Eventos vistos (deduplicação) e sugestões pendentes de confirmação. */
internal data class WorkflowEvents(val baselined: Boolean = false, val seen: Set<String> = emptySet(),
    val handled: Set<String> = emptySet(), val suggestions: List<WorkflowSuggestion> = emptyList()) {
    fun encode(): JSONObject = JSONObject().put("format", "lacreme-workflow-events").put("version", 1).put("baselined", baselined)
        .put("seen", JSONArray(seen.toList().takeLast(400))).put("handled", JSONArray(handled.toList().takeLast(400)))
        .put("suggestions", JSONArray(suggestions.takeLast(20).map(WorkflowSuggestion::encode)))
    companion object {
        fun decode(j: JSONObject): WorkflowEvents {
            fun list(k: String) = (j.optJSONArray(k) ?: JSONArray()).let { a -> List(a.length(), a::getString) }
            val s = j.optJSONArray("suggestions") ?: JSONArray()
            return WorkflowEvents(j.optBoolean("baselined"), list("seen").toSet(), list("handled").toSet(),
                List(s.length()) { s.getJSONObject(it) }.mapNotNull { runCatching { WorkflowSuggestion.decode(it) }.getOrNull() })
        }
    }
}

/** Arquivos privados: definições, execuções e eventos. Escrita atômica (writeBrainFile) e leitura limitada. */
internal class WorkflowStore(private val directory: File,
    /** 0.8.7 · Só para testes de queda: chamado antes de cada gravação das execuções (pode lançar). Nulo no app. */
    private val beforeSave: ((List<WorkflowRun>) -> Unit)? = null) {
    private val definitionsFile = File(directory, "definitions-v1.json")
    private val runsFile = File(directory, "runs-v1.json")
    private val eventsFile = File(directory, "events-v1.json")

    @Synchronized fun library(): WorkflowLibraryState = if (!definitionsFile.isFile) WorkflowLibraryState()
        else WorkflowLibraryState.decode(JSONObject(readBrainBytes(definitionsFile, 2 * 1024 * 1024).toString(Charsets.UTF_8))).first

    @Synchronized fun saveLibrary(state: WorkflowLibraryState) {
        require(state.definitions.size <= MaxWorkflowDefinitions) { "Use até $MaxWorkflowDefinitions fluxos." }
        directory.mkdirs()
        writeBrainFile(definitionsFile, state.encode().toString().toByteArray())
    }

    private val snapshotFile = RunSnapshot(runsFile)
    @Synchronized fun runs(): List<WorkflowRun> = snapshotFile.read()

    @Synchronized fun saveRuns(runs: List<WorkflowRun>) = synchronized(ProjectFence086) {
        runs.filter { it.state.open }.forEach { ProjectFence086.admit(directory, it.projectId) }
        beforeSave?.invoke(runs)
        directory.mkdirs()
        // Execuções em aberto nunca saem; as encerradas mais antigas saem primeiro.
        val open = runs.filter { it.state.open }
        val closed = runs.filterNot { it.state.open }.sortedBy { it.updated }.takeLast((MaxWorkflowRuns - open.size).coerceAtLeast(0))
        snapshotFile.save((open + closed).sortedBy { it.created })
    }

    @Synchronized fun events(): WorkflowEvents = if (!eventsFile.isFile) WorkflowEvents()
        else runCatching { WorkflowEvents.decode(JSONObject(readBrainBytes(eventsFile, 512 * 1024).toString(Charsets.UTF_8))) }.getOrDefault(WorkflowEvents())

    @Synchronized fun saveEvents(events: WorkflowEvents) {
        directory.mkdirs()
        writeBrainFile(eventsFile, events.encode().toString().toByteArray())
    }
}

/** O que o motor precisa do app. No aparelho é o SkillRunner, o escritório e o chat; nos testes, um simulador. */
internal interface WorkflowPort {
    fun now(): Long
    fun library(): SkillLibraryState
    /** Dados do projeto (null se ele foi removido). [excludeTasks]: tarefas criadas pelo próprio fluxo não alteram a impressão. */
    fun projectData(projectId: String, excludeTasks: Set<String> = emptySet()): SkillProjectData?
    fun consent(projectId: String, thread: String?): Boolean
    fun context(skill: SkillDefinition, executor: SkillExecutor, projectId: String, thread: String?): SkillContext
    suspend fun prepare(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, executor: SkillExecutor,
        thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation
    /** Confirmação pelo caminho real do Skills Engine. Devolve o motivo da recusa ou null (execução iniciada). */
    suspend fun confirm(skillRunId: String, projectId: String): String?
    fun skillRuns(): List<SkillRun>
    fun tasks(projectId: String): List<DelegationTask>
    fun cancel(skillRunId: String, projectId: String)
    fun discard(skillRunId: String, projectId: String, reason: String)
    /** Entrega na conversa de origem. Devolve false se a conversa não existe mais. */
    suspend fun deliver(projectId: String, thread: String?, entries: List<ChatEntry>): Boolean
    fun projectTitle(projectId: String): String? = projectData(projectId)?.title
    /** 0.7.9 · Situação da ferramenta MCP para o projeto (ativa, verificada, contrato igual). */
    fun tool(projectId: String, ref: WorkflowToolRef): McpToolCheck = McpToolCheck("As integrações não estão disponíveis aqui.", "—", "—", null)
    /** Chamada real tools/call. Roda fora do bloqueio do motor; [callId] já está gravado antes. */
    suspend fun callTool(projectId: String, ref: WorkflowToolRef, arguments: JSONObject, callId: String): McpCallOutcome =
        McpCallOutcome.Failed(McpFailureKind.UNSUPPORTED, "Cliente MCP indisponível.", false)
    /** Interrompe a chamada em andamento (cancelamento pelo fluxo). */
    fun abortTool(callId: String) {}
    suspend fun cancelBridge(run: WorkflowRun): RemoteStop = RemoteStop.UNKNOWN
    /** 0.8.2 · Equipe atual (nomes, canais e permissões) para planos, avisos e resultado. */
    fun team(): List<TeamMember> = emptyList()
    /** 0.8.2 · Contexto de um funcionário da equipe (executor TEAM): canal real, autorização e disponibilidade. */
    fun teamContext(skill: SkillDefinition, employeeId: String?, projectId: String, thread: String?): SkillContext =
        SkillContext(SkillExecutor.TEAM, consent(projectId, thread), executorReady = false, executorIssue = "A equipe não está disponível aqui.")
    /** 0.8.2 · Preparação com funcionário. Mesmo Skills Engine, mesma prévia, mesmo registro. */
    suspend fun prepareTeam(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, employeeId: String?,
        thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation =
        SkillPreparation.Blocked(listOf("A equipe não está disponível aqui."))
}

/** Prévia da chamada de ferramenta: destino, ferramenta, contrato e os argumentos exatos. [hash] null = bloqueada. */
internal data class WorkflowToolApproval(
    val run: WorkflowRun,
    val index: Int,
    val ref: WorkflowToolRef,
    val check: McpToolCheck,
    val values: Map<String, String>,
    val excerpts: List<WorkflowExcerpt>,
    val arguments: JSONObject?,
    val issues: List<String>,
    val hash: String?,
    val consent: Boolean
) {
    val argumentsText: String get() = arguments?.toString(2) ?: "—"
    val params: List<McpParam> get() = check.tool?.support?.params.orEmpty()
}

/** Trecho mostrado na aprovação. [locked]: não pode ser incluído (ex.: memória sem consentimento da conversa). */
internal data class WorkflowExcerpt(val name: String, val title: String, val value: String, val fromMemory: Boolean,
    val included: Boolean, val locked: String? = null)

/** Prévia da etapa que sai do aparelho: exatamente o texto que será compartilhado, com projeto, destino e alcance. */
internal data class WorkflowApproval(
    val run: WorkflowRun,
    val index: Int,
    val skill: SkillDefinition,
    val executor: SkillExecutor,
    val textInputs: Map<String, String>,
    val excerpts: List<WorkflowExcerpt>,
    val preparation: SkillPreparation,
    val authorizations: List<String>,
    val consent: Boolean
) {
    val outgoing: String? get() = (preparation as? SkillPreparation.Ready)?.run?.outgoing
    val hash: String? get() = outgoing?.let(::sha256Hex)
    val destination: String? get() = (preparation as? SkillPreparation.Ready)?.run?.destination
}

internal sealed interface WorkflowOutcome {
    val message: String
    data class Ok(override val message: String, val run: WorkflowRun? = null) : WorkflowOutcome
    data class Refused(override val message: String) : WorkflowOutcome
}

internal fun workflowPauseTitle(failure: String?): String? = when (failure) {
    "servidor" -> "Provedor indisponível (503)"
    "limite" -> "Limite de uso (429)"
    "rede" -> "Sem conexão de rede"
    "termica" -> "Pausa térmica do aparelho"
    "memoria" -> "Pausa por memória do aparelho"
    else -> null
}

private val WorkflowClock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale("pt", "BR"))
internal fun workflowClock(at: Long): String = synchronized(WorkflowClock) { WorkflowClock.format(java.util.Date(at)) }

/** Prefixo curto ou ID completo, sempre dentro do projeto. */
internal fun findWorkflowRun(runs: List<WorkflowRun>, projectId: String, id: String): WorkflowRun? {
    val key = id.lowercase()
    return runs.filter { it.projectId == projectId && it.id.startsWith(key) }.singleOrNull()
}

/** Resultado final: consolidado de todas as etapas ou a última etapa com acesso às anteriores. */
internal fun composeWorkflowResult(run: WorkflowRun, library: SkillLibraryState): String = buildString {
    val def = run.snapshot
    append("## ${def.name} · ${run.projectTitle}\n\n")
    fun title(i: Int) = stepTitle(def.steps[i], library)
    fun main(i: Int) = if (run.steps[i].state == WorkflowStepState.SKIPPED) "_Pulada: ${run.steps[i].issue ?: "condição não atendida"}._"
        else run.steps[i].outputs[def.steps[i].mainOutput]?.trim()?.ifBlank { null } ?: "_Sem saída registrada._"
    when (def.finish) {
        WorkflowFinish.CONSOLIDATED -> def.steps.indices.forEach { i ->
            append("### ${i + 1}. ${title(i)}\n\n").append(main(i).replace(Regex("(?m)^## "), "#### ")).append("\n\n")
        }
        WorkflowFinish.LAST -> {
            val last = def.steps.indices.lastOrNull { run.steps[it].state == WorkflowStepState.DONE } ?: def.steps.lastIndex
            append(main(last)).append("\n\n### Etapas anteriores\n")
            for (i in def.steps.indices) if (i != last) append("- ${i + 1}. ${title(i)} · ${run.steps[i].state.title}. Confira a saída em Workspace → Fluxos.\n")
        }
    }
    append("\n_Fluxo ${def.name} · ${run.progress} etapas · execução ${run.id.take(8)}._")
}.let { clipWorkflowText(it, MaxWorkflowFinal) }

/**
 * Motor dos fluxos (lineares, com ramos locais, condições e etapas MCP). Todas as operações passam por um único [Mutex]: sem filas paralelas e sem duas
 * transições ao mesmo tempo. Cada mudança é gravada antes do efeito seguinte.
 */
internal class WorkflowEngine(private val store: WorkflowStore, private val port: WorkflowPort,
    /** 0.8.7 · Chave interna da durabilidade comum (reserva → marca → efeito). Desligada por padrão. */
    private val durable: () -> Boolean = { false }) {
    private val lock = Mutex()
    /** 0.8.7 · Chaves de efeito disparando neste processo (proteção contra disparo concorrente da mesma chave). */
    private val firing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    var definitions: WorkflowLibraryState = WorkflowLibraryState()
        private set
    var runs: List<WorkflowRun> = emptyList()
        private set
    var events: WorkflowEvents = WorkflowEvents()
        private set
    private var loaded = false
    /** Chamadas de ferramenta em andamento neste processo. Fora daqui, uma etapa RUNNING de ferramenta é envio incerto. */
    private val inflight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // ---- Carregamento e recuperação ---------------------------------------------------------------------------

    /**
     * Ao abrir o app: execuções que estavam andando viram pausadas (nada é retomado nem reenviado sozinho); etapas são
     * reconciliadas com as execuções de skills e tarefas existentes; resultados concluídos e não entregues são entregues.
     */
    suspend fun load() = lock.withLock {
        if (loaded) return@withLock
        definitions = runCatching { store.library() }.getOrDefault(WorkflowLibraryState())
        events = store.events()
        val now = port.now()
        runs = store.runs().map { run ->
            if (run.state == WorkflowRunState.RUNNING) run.copy(state = WorkflowRunState.PAUSED, version = run.version + 1, updated = now,
                pause = "O app foi encerrado durante o fluxo. Nada foi reenviado automaticamente. Toque em Continuar para seguir.")
                .logged(now, "Execução interrompida pelo encerramento do app.") else run
        }
        persist()
        loaded = true
        for (run in runs.filter { it.state.open }) reconcileRun(run.id)
        for (run in runs.filter { it.state == WorkflowRunState.DONE && !it.delivered }) deliver(run.id)
    }

    private fun persist() = store.saveRuns(runs)

    private fun put(run: WorkflowRun) {
        val next = runs.filterNot { it.id == run.id } + run
        store.saveRuns(next)
        runs = next
    }

    private fun get(id: String) = runs.firstOrNull { it.id == id }

    /** 0.8.7 · Gravação que não lança: falhou, nada muda em memória nem no disco e o efeito não é disparado. */
    private fun tryPut(run: WorkflowRun): Boolean = try { put(run); true }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { false }

    /** 0.8.7 · Gravação falhou antes do envio: para a execução só em memória (o disco guarda o último estado seguro). */
    private fun haltUnwritten(runId: String, index: Int, state: WorkflowStepState) {
        runs = runs.map { r -> if (r.id != runId) r else r.step(index) { it.copy(state = state, skillRunId = null, issue = OrqWriteFailed) }
            .bump(if (state == WorkflowStepState.APPROVAL) WorkflowRunState.APPROVAL else WorkflowRunState.PAUSED)
            .copy(pause = if (state == WorkflowStepState.APPROVAL) null else OrqWriteFailed) }
    }

    private fun WorkflowRun.logged(at: Long, text: String) = copy(log = (log + WorkflowLog(at, text.take(200))).takeLast(30))

    private fun WorkflowRun.step(index: Int, change: (WorkflowStepRun) -> WorkflowStepRun) =
        copy(steps = steps.mapIndexed { i, s -> if (i == index) change(s).copy(updated = port.now()) else s })

    private fun WorkflowRun.bump(state: WorkflowRunState = this.state) = copy(state = state, version = version + 1, updated = port.now())

    fun runsFor(projectId: String?) = runs.filter { it.projectId == projectId }.sortedByDescending { it.created }

    // ---- Definições ------------------------------------------------------------------------------------------

    /** Grava a definição. Bloqueios estruturais impedem salvar; falta de ativação só impede iniciar. */
    suspend fun save(def: WorkflowDefinition): WorkflowOutcome = lock.withLock {
        val data = port.projectData(def.projectId) ?: return@withLock WorkflowOutcome.Refused("O projeto não existe mais. Nada foi salvo.")
        val library = port.library()
        // Etapas revisadas no editor passam a usar a versão atual da skill.
        // Ferramentas revisadas no editor passam a usar o contrato atual (o hash novo invalida aprovações antigas).
        val reviewed = def.copy(name = def.name.trim(), steps = def.steps.map { s -> when (s.kind) {
            WorkflowStepKind.SKILL -> library.find(s.skillId)?.let { s.copy(skillVersion = it.version) } ?: s
            WorkflowStepKind.TOOL -> port.tool(def.projectId, s.tool!!).tool?.let { t -> s.copy(skillVersion = t.schemaHash,
                tool = s.tool.copy(schemaHash = t.schemaHash, outputs = t.outputFields)) } ?: s
            WorkflowStepKind.JOIN -> s
        } })
        val issues = blockingIssues(validateWorkflow(reviewed, library, def.projectId, data.otherProjects, data.title) { port.tool(def.projectId, it) })
            .filter { it.activate == null && !(it.text.contains("não está ativo neste projeto") || it.text.contains("ainda não foi verificado")) }
        if (issues.isNotEmpty()) return@withLock WorkflowOutcome.Refused(issues.joinToString("\n") { it.text })
        val previous = definitions.find(def.projectId, def.id)
        if (previous == null && definitions.definitions.size >= MaxWorkflowDefinitions)
            return@withLock WorkflowOutcome.Refused("Use até $MaxWorkflowDefinitions fluxos. Remova um que não usa mais.")
        if (previous == null && definitions.forProject(def.projectId).any { normalizedLabel(it.name) == normalizedLabel(reviewed.name) })
            return@withLock WorkflowOutcome.Refused("Já existe um fluxo chamado “${reviewed.name}” neste projeto. Escolha outro nome.")
        val now = port.now()
        val saved = reviewed.copy(revision = (previous?.revision ?: 0) + 1, created = previous?.created ?: now, updated = now)
        val next = WorkflowLibraryState(definitions.definitions.filterNot { it.projectId == def.projectId && it.id == def.id } + saved)
        store.saveLibrary(next)
        definitions = next
        WorkflowOutcome.Ok("Fluxo “${saved.name}” salvo (revisão ${saved.revision}). Execuções já iniciadas continuam com a versão delas.")
    }

    suspend fun setEnabled(projectId: String, id: String, enabled: Boolean): WorkflowOutcome = lock.withLock {
        val def = definitions.find(projectId, id) ?: return@withLock WorkflowOutcome.Refused("Fluxo não encontrado neste projeto.")
        val next = WorkflowLibraryState(definitions.definitions.map {
            if (it === def) it.copy(enabled = enabled, triggerActive = if (enabled) it.triggerActive else false, revision = it.revision + 1, updated = port.now()) else it })
        store.saveLibrary(next)
        definitions = next
        WorkflowOutcome.Ok(if (enabled) "Fluxo “${def.name}” ativado." else "Fluxo “${def.name}” desativado. Execuções em andamento continuam; novas não começam.")
    }

    suspend fun remove(projectId: String, id: String): WorkflowOutcome = lock.withLock {
        val def = definitions.find(projectId, id) ?: return@withLock WorkflowOutcome.Refused("Fluxo não encontrado neste projeto.")
        if (runs.any { it.projectId == projectId && it.definitionId == id && it.state.open })
            return@withLock WorkflowOutcome.Refused("Há uma execução em aberto deste fluxo. Conclua ou cancele antes de remover.")
        val next = WorkflowLibraryState(definitions.definitions.filterNot { it === def })
        store.saveLibrary(next)
        definitions = next
        WorkflowOutcome.Ok("Fluxo “${def.name}” removido. O histórico das execuções continua em Fluxos.")
    }

    /** Restauração de backup: nunca cria nem retoma execuções; gatilhos voltam desligados. */
    suspend fun restore(incoming: WorkflowLibraryState, bindings: Map<String, String>): WorkflowRestoreReport = lock.withLock {
        val (merged, report) = mergeWorkflowLibrary(definitions, incoming, bindings, port.library())
        store.saveLibrary(merged)
        definitions = merged
        report
    }

    // ---- Início ----------------------------------------------------------------------------------------------

    /** Inicia um fluxo salvo. Uma execução em aberto por fluxo e projeto: um toque duplo não cria outra. */
    suspend fun start(projectId: String, definitionId: String, thread: String?, origin: WorkflowOrigin, event: String? = null): WorkflowOutcome {
        val outcome = lock.withLock {
            if (runs.count { it.state.open } >= MaxWorkflowRuns)
                return@withLock WorkflowOutcome.Refused("Limite de execuções abertas. Conclua ou cancele uma antes de iniciar.")
            val data = port.projectData(projectId) ?: return@withLock WorkflowOutcome.Refused("O projeto não existe mais. Nada foi iniciado.")
            val def = definitions.find(projectId, definitionId)
                ?: return@withLock WorkflowOutcome.Refused("O fluxo “${definitionId.take(60)}” não existe neste projeto. Digite fluxos para ver os IDs.")
            if (!def.enabled) return@withLock WorkflowOutcome.Refused("“${def.name}” está desativado. Ative no editor de Fluxos.")
            if (event != null && runs.any { it.projectId == projectId && it.definitionId == def.id && it.event == event })
                return@withLock WorkflowOutcome.Refused("Este evento já iniciou “${def.name}”. Nada foi iniciado de novo.")
            runs.firstOrNull { it.projectId == projectId && it.definitionId == def.id && it.state.open }?.let {
                return@withLock WorkflowOutcome.Refused("Já existe uma execução em aberto de “${def.name}” (id ${it.id.take(8)} · ${it.state.title}). Retome-a em vez de começar outra.")
            }
            val issues = blockingIssues(validateWorkflow(def, port.library(), projectId, data.otherProjects, data.title) { port.tool(projectId, it) })
            if (issues.isNotEmpty()) return@withLock WorkflowOutcome.Refused("Não iniciado:\n" + issues.joinToString("\n") { "• ${it.text}" })
            val now = port.now()
            val run = WorkflowRun(UUID.randomUUID().toString(), def, projectId, data.title, thread, origin, event,
                steps = def.steps.map { WorkflowStepRun(it.id, updated = now) }, created = now)
                .logged(now, "Iniciado por ${origin.title} (revisão ${def.revision}).")
            put(run)
            if (event != null) events = events.copy(handled = events.handled + "$event|${def.id}").also(store::saveEvents)
            WorkflowOutcome.Ok("Fluxo “${def.name}” iniciado · id ${run.id.take(8)}.", run)
        }
        val run = (outcome as? WorkflowOutcome.Ok)?.run ?: return outcome
        lock.withLock { advance(run.id) }
        return WorkflowOutcome.Ok(outcome.message, get(run.id))
    }

    // ---- 0.8.2 · Orquestração pela Helena ----------------------------------------------------------------------

    private fun orqContext(projectId: String, thread: String?): OrqContext? {
        val data = port.projectData(projectId) ?: return null
        return OrqContext(projectId, data.title, data.otherProjects, port.team(), port.library(), port.consent(projectId, thread), port.now())
    }

    /**
     * Registra o plano temporário (nunca na biblioteca de fluxos). Sem nada a aprovar (tudo no aparelho, skills ativas),
     * já começa; senão fica aguardando Aprovar / Ajustar / Cancelar. O mesmo pedido aberto na mesma conversa não é
     * duplicado (toque duplo, reenvio).
     */
    suspend fun propose(def: WorkflowDefinition, thread: String?, request: String, approval: Boolean, follow: BridgeFollow? = null): WorkflowOutcome {
        val outcome = lock.withLock {
            if (runs.count { it.state.open } >= MaxWorkflowRuns)
                return@withLock WorkflowOutcome.Refused("Limite de execuções abertas. Conclua ou cancele uma antes de iniciar.")
            val ctx = orqContext(def.projectId, thread) ?: return@withLock WorkflowOutcome.Refused("O projeto não existe mais. Nada foi planejado.")
            val clean = request.trim().take(MaxOrchestrationRequest)
            val fullHash = sha256Hex(request.trim())
            val destino = (def.steps.firstOrNull()?.inputs?.get("destino") as? WorkflowValue.Text)?.text
            // AUD-COD-07 · Identidade: projeto, conversa, perfil, destino e texto integral via hash
            // (legado sem hash cai no criterio antigo, que nunca casa acima do limite gravado).
            runs.firstOrNull { it.orchestrated && it.state.open && it.projectId == def.projectId && it.thread == thread &&
                it.follow?.profile == follow?.profile &&
                (follow == null || (it.snapshot.steps.firstOrNull()?.inputs?.get("destino") as? WorkflowValue.Text)?.text == destino) &&
                ((it.requestHash != null && it.requestHash == fullHash) ||
                    sameOrchestrationRequest(it.request.orEmpty(), request.trim())) }?.let {
                return@withLock WorkflowOutcome.Ok((if (follow != null) "Este pedido ao Codex (perfil ${follow.profile}) já está registrado" else "Este pedido já está registrado") +
                    " (${orchestrationProgress(it, ctx.team)}). Nada foi duplicado. Para enviar outro, cancele este ou mude o texto.", it)
            }
            if (!def.id.startsWith(OrchestrationIdPrefix)) return@withLock WorkflowOutcome.Refused("Plano inválido.")
            val issues = validateOrchestration(def, ctx) { port.tool(def.projectId, it) }
            if (issues.isNotEmpty()) return@withLock WorkflowOutcome.Refused("Não consegui montar um plano válido:\n" + issues.joinToString("\n") { "• $it" })
            val pending = approval || needsActivation(def, ctx).isNotEmpty()
            val now = port.now()
            val run = WorkflowRun(UUID.randomUUID().toString(), def, def.projectId, ctx.projectTitle, thread, WorkflowOrigin.HELENA,
                state = if (pending) WorkflowRunState.APPROVAL else WorkflowRunState.RUNNING,
                steps = def.steps.map { WorkflowStepRun(it.id, updated = now) }, created = now, request = clean, planPending = pending, follow = follow,
                requestHash = fullHash)
                .logged(now, if (pending) "Plano proposto pela Helena; aguardando sua aprovação." else "Plano local iniciado pela Helena (nada sai do aparelho).")
            put(run)
            WorkflowOutcome.Ok(if (pending) "Plano pronto para sua aprovação." else "Plano iniciado no aparelho.", run)
        }
        val run = (outcome as? WorkflowOutcome.Ok)?.run ?: return outcome
        if (run.state == WorkflowRunState.RUNNING && !run.planPending) lock.withLock { advance(run.id) }
        return WorkflowOutcome.Ok(outcome.message, get(run.id))
    }

    /**
     * Aprovar o plano: reconfere estrutura, funcionários e ativações (versão da tela: toque duplo não aprova duas vezes)
     * e passa a cobrir as etapas externas mostradas na prévia. Cada envio ainda passa pelo Skills Engine.
     */
    suspend fun approvePlan(runId: String, projectId: String, version: Int): WorkflowOutcome {
        val outcome = lock.withLock {
            val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Pedido não encontrado neste projeto.")
            stale(run, version)?.let { return@withLock it }
            if (!run.orchestrated || !run.planPending) return@withLock WorkflowOutcome.Refused("Este plano já foi decidido.")
            val ctx = orqContext(projectId, run.thread) ?: run { put(projectGone(run)); return@withLock WorkflowOutcome.Refused("O projeto não existe mais. Nada foi executado.") }
            val issues = validateOrchestration(run.snapshot, ctx) { port.tool(projectId, it) }
            if (issues.isNotEmpty()) return@withLock WorkflowOutcome.Refused("O plano não pode ser aprovado agora:\n" + issues.joinToString("\n") { "• $it" })
            val missing = needsActivation(run.snapshot, ctx)
            if (missing.isNotEmpty()) return@withLock WorkflowOutcome.Refused("Ative ${missing.joinToString { "“${it.name}”" }} neste projeto antes de aprovar.")
            val covered = run.snapshot.steps.filter { it.external && it.kind == WorkflowStepKind.SKILL }.map { it.id }.toSet()
            // 0.8.3 · O prazo das consultas cobertas pela aprovação começa agora (mostrado na prévia como “até 10 min”).
            put(run.bump(WorkflowRunState.RUNNING).copy(planPending = false, preapproved = covered, pause = null,
                follow = run.follow?.copy(until = port.now() + CodexFollowWindow))
                .logged(port.now(), "Plano aprovado por você${if (covered.isEmpty()) "" else " (cobre ${covered.size} envio(s) mostrados na prévia)"}."))
            WorkflowOutcome.Ok("Plano aprovado. Acompanho as etapas e trago o resultado para esta conversa.")
        }
        if (outcome is WorkflowOutcome.Ok) lock.withLock { advance(runId) }
        return if (outcome is WorkflowOutcome.Ok) outcome.copy(run = get(runId)) else outcome
    }

    /**
     * Ajustar antes de aprovar: troca o pedido de uma etapa ou o funcionário de uma etapa de equipe. Só vale enquanto o
     * plano aguarda aprovação; a prévia é refeita e a aprovação continua pendente.
     */
    suspend fun adjustPlan(runId: String, projectId: String, version: Int, stepIndex: Int, request: String?, employeeId: String?): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Pedido não encontrado neste projeto.")
        stale(run, version)?.let { return@withLock it }
        if (!run.planPending) return@withLock WorkflowOutcome.Refused("O plano já foi aprovado; ajustes valem só antes de aprovar.")
        val step = run.snapshot.steps.getOrNull(stepIndex) ?: return@withLock WorkflowOutcome.Refused("Etapa inexistente.")
        val ctx = orqContext(projectId, run.thread) ?: return@withLock WorkflowOutcome.Refused("O projeto não existe mais.")
        var next = step
        if (request != null) {
            if (step.executor != SkillExecutor.TEAM) return@withLock WorkflowOutcome.Refused("Esta etapa roda no aparelho e não tem pedido editável.")
            val text = request.trim()
            if (text.isEmpty() || text.length > 600) return@withLock WorkflowOutcome.Refused("Escreva o pedido da etapa com até 600 caracteres.")
            if (containsCredential(text)) return@withLock WorkflowOutcome.Refused("Remova senhas, códigos ou chaves do pedido.")
            next = next.copy(inputs = LinkedHashMap(next.inputs).apply { put("pedido", WorkflowValue.Text(text)) })
        }
        if (employeeId != null) {
            if (step.executor != SkillExecutor.TEAM) return@withLock WorkflowOutcome.Refused("Só etapas de equipe têm funcionário.")
            val member = ctx.team.firstOrNull { it.id == employeeId } ?: return@withLock WorkflowOutcome.Refused("Funcionário não encontrado na Equipe.")
            memberTextIssue(member)?.let { return@withLock WorkflowOutcome.Refused(it) }
            val task = next.label?.substringAfter(" · ", "")?.takeIf { it.isNotBlank() }
            next = next.copy(employeeId = member.id, label = listOfNotNull(member.name, task).joinToString(" · "))
        }
        val def = run.snapshot.copy(steps = run.snapshot.steps.mapIndexed { i, s -> if (i == stepIndex) next else s }, revision = run.snapshot.revision + 1)
        val issues = validateOrchestration(def, ctx) { port.tool(projectId, it) }
        if (issues.isNotEmpty()) return@withLock WorkflowOutcome.Refused(issues.joinToString("\n") { "• $it" })
        put(run.bump().copy(snapshot = def).logged(port.now(), "Plano ajustado por você (etapa ${stepIndex + 1})."))
        WorkflowOutcome.Ok("Plano ajustado. Confira e aprove.", get(runId))
    }

    /** Pedidos da Helena (todos os projetos): acompanhamento no chat. */
    fun orchestrations(): List<WorkflowRun> = runs.filter { it.orchestrated }

    // ---- Avanço ----------------------------------------------------------------------------------------------

    private fun stepSkill(run: WorkflowRun, index: Int): SkillDefinition? = port.library().find(run.snapshot.steps[index].skillId)

    private fun ownTasks(run: WorkflowRun) = run.steps.mapNotNull { it.taskId }.toSet()

    /**
     * Resolve as entradas da etapa: textos (com alterações desta execução) e saídas mapeadas das etapas anteriores.
     * Skills recebem trechos limitados com aviso de corte. Ferramentas MCP recebem o valor integral (até o teto do
     * fluxo) e a prévia bloqueia o que passar do limite do parâmetro: argumento estruturado nunca é cortado.
     */
    private fun resolve(run: WorkflowRun, index: Int): Pair<Map<String, String>, List<WorkflowExcerpt>> {
        val def = run.snapshot
        val step = def.steps[index]
        val skill = stepSkill(run, index)
        val library = port.library()
        val inputs = linkedMapOf<String, String>()
        val excerpts = mutableListOf<WorkflowExcerpt>()
        val tool = step.kind == WorkflowStepKind.TOOL
        for ((name, value) in step.inputs) {
            val input = skill?.inputs?.firstOrNull { it.name == name }
            when (value) {
                is WorkflowValue.Text -> inputs[name] = run.steps[index].edits[name] ?: value.text
                is WorkflowValue.Ref -> {
                    val source = def.steps.indexOfFirst { it.id == value.stepId }
                    require(source in 0 until index) { "A etapa ${index + 1} depende de uma etapa que não roda antes dela." }
                    val sourceRun = run.steps[source]
                    if (sourceRun.state == WorkflowStepState.SKIPPED) continue
                    require(sourceRun.state == WorkflowStepState.DONE) { "A etapa ${source + 1} ainda não foi concluída." }
                    val raw = (if (tool) run.steps[index].edits[name] else null) ?: sourceRun.outputs[value.output]?.trim().orEmpty()
                    if (raw.isEmpty()) continue
                    val text = when (step.kind) {
                        WorkflowStepKind.SKILL -> clipWorkflowText(raw, input?.limit ?: MaxSkillDataLength)
                        WorkflowStepKind.TOOL -> raw.take(MaxWorkflowFinal)
                        WorkflowStepKind.JOIN -> clipWorkflowText(raw, MaxWorkflowOutput)
                    }
                    val spec = stepOutputs(def.steps[source], library)?.firstOrNull { it.name == value.output }
                    inputs[name] = text
                    excerpts += WorkflowExcerpt(name, "${spec?.title ?: value.output} · etapa ${source + 1}", text, spec?.fromMemory == true, true)
                }
            }
        }
        return inputs to excerpts
    }

    private fun projectGone(run: WorkflowRun): WorkflowRun = run.bump(WorkflowRunState.PAUSED).copy(
        pause = "O projeto ${run.projectTitle} não existe mais. Nada foi executado.").logged(port.now(), "Projeto removido.")

    /** Confere skill, versão congelada e alcance aprovado antes de cada etapa (também na retomada). */
    private fun stepBlock(run: WorkflowRun, index: Int): String? {
        val step = run.snapshot.steps[index]
        when (step.kind) {
            WorkflowStepKind.TOOL -> return port.tool(run.projectId, step.tool!!).reason?.let { "$it Nada foi enviado." }
            WorkflowStepKind.JOIN -> return null
            WorkflowStepKind.SKILL -> Unit
        }
        val library = port.library()
        val skill = library.find(step.skillId) ?: return "A skill ${step.skillId} foi removida da biblioteca. Nada foi executado."
        if (skill.version != step.skillVersion) return "“${skill.name}” mudou de v${step.skillVersion} para v${skill.version} depois do início. " +
            "Cancele e inicie de novo para usar a versão nova. Nada foi executado."
        val activation = library.activation(run.projectId, skill.id)
        if (activation == null || !activation.covers(skill)) return "A autorização de “${skill.name}” em ${run.projectTitle} foi revogada ou mudou. " +
            "Ative de novo em Workspace → Skills e toque em Continuar. Nada foi executado."
        return null
    }

    /**
     * Avança: uma etapa por vez (inferência pesada serializada), sempre a primeira cujas dependências terminaram.
     * Se um ramo falhou e o outro ainda pode andar, o outro segue; a junção espera os dois.
     */
    private suspend fun advance(runId: String) {
        repeat(MaxWorkflowSteps * 4) {
            reconcileRun(runId)
            var run = get(runId) ?: return
            if (run.state != WorkflowRunState.RUNNING) {
                if (!continueOtherBranch(run)) return
                run = get(runId) ?: return
            }
            if (run.steps.any { it.state in ActiveStepStates }) return
            val index = nextRunnable(run)
            if (index == null) {
                if (run.steps.all { it.state in FinishedStepStates }) { complete(runId); return }
                val failed = run.steps.withIndex().filter { it.value.state !in FinishedStepStates }
                val first = failed.firstOrNull { it.value.state == WorkflowStepState.FAILED } ?: failed.first()
                put(run.bump(WorkflowRunState.PAUSED).copy(pause = "Etapa ${first.index + 1} (${first.value.state.title.lowercase()}) impede a junção. " +
                    "Os ramos concluídos foram guardados. Toque em Repetir etapa: só o que falhou será refeito.")
                    .logged(port.now(), "Junção aguardando a etapa ${first.index + 1}."))
                return
            }
            if (run.pauseRequested) {
                put(run.bump(WorkflowRunState.PAUSED).copy(pause = "Pausado por você antes da etapa ${index + 1}.").logged(port.now(), "Pausa entre etapas."))
                return
            }
            // Parou (aprovação, falha, execução assíncrona): a próxima volta decide se outro ramo pode seguir.
            startStep(runId, index)
        }
    }

    /** Falha num ramo (não térmica, não de memória, sem pausa pedida): o outro ramo continua até a junção. */
    private fun continueOtherBranch(run: WorkflowRun): Boolean {
        if (run.state !in setOf(WorkflowRunState.FAILED, WorkflowRunState.PAUSED) || run.pauseRequested) return false
        val failed = run.steps.withIndex().filter { it.value.state == WorkflowStepState.FAILED }
        if (failed.isEmpty() || failed.any { run.snapshot.steps[it.index].branch == null || it.value.failure in setOf("termica", "memoria", "rede") }) return false
        if (run.steps.any { it.state in ActiveStepStates }) return false
        val next = nextRunnable(run) ?: return false
        if (port.projectData(run.projectId) == null) return false
        val f = failed.first()
        put(run.bump(WorkflowRunState.RUNNING).copy(pause = null).logged(port.now(),
            "Ramo ${run.snapshot.steps[f.index].branch} parou na etapa ${f.index + 1}; o ramo ${run.snapshot.steps[next].branch ?: "seguinte"} continua."))
        return true
    }

    /** Começa a etapa. Devolve true se ela terminou na hora e o fluxo pode seguir. */
    private suspend fun startStep(runId: String, index: Int): Boolean {
        var run = get(runId) ?: return false
        if (port.projectData(run.projectId) == null) { put(projectGone(run)); return false }
        stepBlock(run, index)?.let { reason ->
            put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = reason) }.bump(WorkflowRunState.PAUSED).copy(pause = reason)
                .logged(port.now(), "Etapa ${index + 1} bloqueada antes de executar."))
            return false
        }
        val step = run.snapshot.steps[index]
        step.condition?.let { c ->
            val source = run.snapshot.steps.indexOfFirst { it.id == c.stepId }
            val sourceRun = run.steps.getOrNull(source)
            if (sourceRun == null || !c.holds(sourceRun.state, sourceRun.outputs)) {
                val why = "Condição não atendida (${c.describe(source + 1)})."
                put(run.step(index) { it.copy(state = WorkflowStepState.SKIPPED, outputs = emptyMap(), issue = why) }
                    .logged(port.now(), "Etapa ${index + 1} pulada: $why"))
                return true
            }
        }
        val (inputs, excerpts) = try { resolve(run, index) } catch (e: IllegalArgumentException) {
            put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = e.message) }.bump(WorkflowRunState.FAILED)
                .copy(pause = e.message))
            return false
        }
        when (step.kind) {
            WorkflowStepKind.JOIN -> {
                val titles = step.inputs.mapValues { (name, v) ->
                    (v as? WorkflowValue.Ref)?.let { r -> run.snapshot.steps.indexOfFirst { it.id == r.stepId }.let { i ->
                        "${stepTitle(run.snapshot.steps[i], port.library())} · ${r.output}" } } ?: name }
                val text = clipWorkflowText(joinBranches(inputs, titles), MaxWorkflowOutput)
                put(run.step(index) { it.copy(state = WorkflowStepState.DONE, inputs = inputs, outputs = mapOf("resultado" to text), issue = null) }
                    .logged(port.now(), "Etapa ${index + 1}: ramos juntados no aparelho."))
                return true
            }
            WorkflowStepKind.TOOL -> {
                // Ferramenta MCP: sempre externa. Para e mostra destino e argumentos exatos; sem aprovação, nenhuma chamada.
                val consent = port.consent(run.projectId, run.thread)
                val locked = excerpts.filter { it.fromMemory && !consent }.map { it.name }.toSet()
                put(run.step(index) { it.copy(state = WorkflowStepState.APPROVAL, inputs = inputs, excluded = it.excluded + locked, issue = null) }
                    .bump(WorkflowRunState.APPROVAL).copy(pause = null).logged(port.now(), "Etapa ${index + 1} aguardando sua aprovação (ferramenta ${step.tool!!.tool})."))
                return false
            }
            WorkflowStepKind.SKILL -> Unit
        }
        checkNotNull(stepSkill(run, index))
        if (step.executor.external) {
            // Etapa que sai do aparelho: para e mostra exatamente o que será compartilhado. Sem aprovação, nenhum envio.
            val consent = port.consent(run.projectId, run.thread)
            val locked = excerpts.filter { it.fromMemory && !consent }.map { it.name }.toSet()
            val covered = run.orchestrated && !run.planPending && step.id in run.preapproved
            put(run.step(index) { it.copy(state = WorkflowStepState.APPROVAL, inputs = inputs, excluded = it.excluded + locked, issue = null) }
                .bump(WorkflowRunState.APPROVAL).copy(pause = null).logged(port.now(),
                    if (covered) "Etapa ${index + 1} coberta pela aprovação do plano." else "Etapa ${index + 1} aguardando sua aprovação."))
            // 0.8.2 · A aprovação do plano mostrou destino, canal, pedido e de onde vem cada dado. O Skills Engine ainda
            // confere tudo de novo (alcance, credenciais, outros projetos, consentimento); se recusar, a etapa fica
            // aguardando sua aprovação individual e nada é enviado.
            if (covered) return execute(runId, index, inputs.filterKeys { it !in locked }, null)
            return false
        }
        return execute(runId, index, inputs, null)
    }

    /**
     * Prepara e confirma pelo Skills Engine com um ID reservado e gravado antes. Se o app cair no meio, a reconciliação
     * encontra (ou não) a execução com esse ID e nunca prepara duas vezes.
     */
    private suspend fun execute(runId: String, index: Int, inputs: Map<String, String>, expectedHash: String?): Boolean {
        var run = get(runId) ?: return false
        val step = run.snapshot.steps[index]
        val skill = stepSkill(run, index) ?: return false
        val reserved = UUID.randomUUID().toString()
        val durable = durable()
        // 0.8.7 · Reserva que comprovadamente não foi enviada não consome tentativa lógica.
        val attempt = orqNextAttempt(run.steps[index])
        val stateBefore = run.steps[index].state
        // 0.8.2 · Pedido da Helena: no máximo MaxOrchestrationAttempts tentativas por etapa (sem repetição sem progresso).
        if (run.orchestrated && attempt > MaxOrchestrationAttempts) {
            val why = "Etapa ${index + 1} atingiu o limite de $MaxOrchestrationAttempts tentativas sem resultado. Nada foi enviado de novo. " +
                "Confira o motivo e, se quiser, peça de novo com outro funcionário."
            put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = why) }.bump(WorkflowRunState.FAILED).copy(pause = why)
                .logged(port.now(), "Limite de tentativas na etapa ${index + 1}."))
            return false
        }
        // 0.8.2 · Nova tentativa não herda a tarefa da tentativa anterior (o retorno antigo nunca vale para a nova).
        val reservation = run.step(index) { it.copy(state = WorkflowStepState.PREPARING, skillRunId = reserved, attempts = (it.attempts + reserved).takeLast(8),
            attempt = attempt, inputs = inputs, issue = null, failure = null, retryAt = null, taskId = null,
            key = null, payloadHash = null, sentAt = null, earlyReservation = durable) }.bump(WorkflowRunState.RUNNING).copy(pause = null)
        if (!durable) put(reservation)
        else if (!tryPut(reservation)) { haltUnwritten(runId, index, if (stateBefore == WorkflowStepState.APPROVAL) stateBefore else WorkflowStepState.INTERRUPTED); return false }
        val preparation = try {
            if (step.executor == SkillExecutor.TEAM) port.prepareTeam(skill, run.projectId, inputs, step.employeeId, run.thread, reserved, runId)
            else port.prepare(skill, run.projectId, inputs, step.executor, run.thread, reserved, runId)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            SkillPreparation.Blocked(listOf(e.message ?: "Falha ao preparar a etapa."))
        }
        run = get(runId) ?: return false
        if (preparation is SkillPreparation.Blocked) {
            val reason = preparation.reasons.joinToString(" ")
            val back = if (stateBefore == WorkflowStepState.APPROVAL) WorkflowStepState.APPROVAL else WorkflowStepState.FAILED
            put(run.step(index) { it.copy(state = back, skillRunId = null, issue = reason) }
                .bump(if (back == WorkflowStepState.APPROVAL) WorkflowRunState.APPROVAL else WorkflowRunState.PAUSED)
                .copy(pause = if (back == WorkflowStepState.APPROVAL) null else "Etapa ${index + 1} recusada pelo Skills Engine: $reason")
                .logged(port.now(), "Etapa ${index + 1} não preparada."))
            return false
        }
        val ready = preparation as SkillPreparation.Ready
        if (expectedHash != null && sha256Hex(ready.run.outgoing) != expectedHash) {
            port.discard(reserved, run.projectId, "A prévia do fluxo mudou antes da aprovação. Nada foi enviado.")
            put(run.step(index) { it.copy(state = WorkflowStepState.APPROVAL, skillRunId = null,
                issue = "O texto a compartilhar mudou desde a prévia (dados do projeto alterados). Confira de novo antes de aprovar.") }
                .bump(WorkflowRunState.APPROVAL))
            return false
        }
        var effectKey: String? = null
        if (durable) {
            // 0.8.7 · Reserva com o conteúdo efetivo (só hashes), depois marca de envio, só então o disparo.
            val back = if (step.executor.external) WorkflowStepState.APPROVAL else WorkflowStepState.INTERRUPTED
            val payload = orqPayloadHash(ready.run.outgoing)
            val key = orqEffectKey(runId, step.id, attempt, run.projectId,
                listOf(step.executor.key, step.employeeId.orEmpty(), ready.run.engine.orEmpty()).joinToString(":"), ready.run.destination, payload)
            if (orqDuplicate(run.steps[index], key, firing)) {
                port.discard(reserved, run.projectId, "Este conteúdo já foi enviado nesta tentativa. Nada foi enviado de novo.")
                put(run.step(index) { it.copy(state = WorkflowStepState.CHECK, skillRunId = null, issue = "Envio repetido bloqueado.") }
                    .bump(WorkflowRunState.CHECK).copy(pause = "A etapa ${index + 1} já tinha sido enviada com este conteúdo. Confira antes de repetir.")
                    .logged(port.now(), "Disparo repetido bloqueado na etapa ${index + 1}."))
                return false
            }
            if (!tryPut(run.step(index) { it.copy(key = key, payloadHash = payload, sentAt = null, earlyReservation = false) })) {
                port.discard(reserved, run.projectId, OrqWriteFailed); haltUnwritten(runId, index, back); return false
            }
            run = get(runId) ?: return false
            if (!tryPut(run.step(index) { it.copy(state = WorkflowStepState.RUNNING, fingerprint = ready.run.fingerprint, sentAt = port.now()) }
                .logged(port.now(), "Etapa ${index + 1} confirmada · ${skill.name} · ${step.executor.key} · ${key.take(11)}."))) {
                port.discard(reserved, run.projectId, OrqWriteFailed); haltUnwritten(runId, index, back); return false
            }
            effectKey = key
            firing += key
        } else put(run.step(index) { it.copy(state = WorkflowStepState.RUNNING, fingerprint = ready.run.fingerprint) }
            .logged(port.now(), "Etapa ${index + 1} confirmada · ${skill.name} · ${step.executor.key}."))
        var confirmException = false
        val refusal = try { port.confirm(reserved, run.projectId) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { confirmException = true; "Falha ao confirmar a execução." }
            finally { effectKey?.let { firing -= it } }
        run = get(runId) ?: return false
        if (refusal != null) {
            if ((durable || confirmException) && step.executor.external) {
                // Depois da marca, uma falha do port não prova que o efeito deixou de acontecer.
                // Só o recibo PREPARED associado ou uma resposta válida permite sair da incerteza.
                val receipt = port.skillRuns().firstOrNull { it.id == reserved && it.projectId == run.projectId }
                if (receipt?.state in setOf(SkillRunState.DONE, SkillRunState.WAITING)) {
                    reconcileRun(runId)
                    val after = get(runId) ?: return false
                    if (after.steps[index].state in setOf(WorkflowStepState.DONE, WorkflowStepState.REPLY))
                        return after.steps[index].state == WorkflowStepState.DONE && after.state == WorkflowRunState.RUNNING
                    run = after
                }
                if (confirmException || receipt?.state != SkillRunState.PREPARED) {
                    val why = "A confirmação da etapa ${index + 1} falhou depois do registro de envio. O executor pode ter recebido. Confira antes de repetir."
                    put(run.step(index) { it.copy(state = WorkflowStepState.CHECK, issue = why) }.bump(WorkflowRunState.CHECK)
                        .copy(pause = why).logged(port.now(), "Confirmação incerta; nada foi reenviado."))
                    return false
                }
            }
            put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = refusal) }.bump(WorkflowRunState.PAUSED)
                .copy(pause = "Etapa ${index + 1} não iniciada: $refusal").logged(port.now(), "Confirmação recusada."))
            return false
        }
        reconcileRun(runId)
        val after = get(runId) ?: return false
        return after.steps[index].state == WorkflowStepState.DONE && after.state == WorkflowRunState.RUNNING
    }

    // ---- Reconciliação ------------------------------------------------------------------------------------------

    /** Reconcilia todas as execuções abertas com as execuções de skills e as tarefas atuais e avança as que puderem. */
    suspend fun reconcile() = lock.withLock {
        if (!loaded) return@withLock
        for (run in runs.toList()) {
            if (run.state.open) {
                reconcileRun(run.id)
                if (get(run.id)?.state == WorkflowRunState.RUNNING) advance(run.id)
            } else lateReturn(run.id)
        }
    }

    private fun stepText(run: WorkflowRun, index: Int, skillRun: SkillRun): String? {
        val step = run.steps[index]
        val tasks = port.tasks(run.projectId)
        return if (step.taskId != null || skillRun.taskId != null) {
            val id = step.taskId ?: skillRun.taskId
            tasks.firstOrNull { it.id == id }?.stages?.mapNotNull { it.text }?.joinToString("\n\n")?.takeIf(String::isNotBlank)
        } else skillRun.result
    }

    private fun finishStep(run: WorkflowRun, index: Int, skillRun: SkillRun?, text: String) {
        val step = run.snapshot.steps[index]
        val skill = stepSkill(run, index) ?: BuiltinSkills.first()
        val source = skillRun ?: SkillRun(UUID.randomUUID().toString(), skill.id, skill.name, skill.version, run.projectId, run.projectTitle,
            run.thread, SkillOrigin.WORKFLOW, step.executor, destination = "", created = port.now())
        val outputs = workflowStepOutputs(skill, step.executor, source, text)
        val next = run.step(index) { it.copy(state = WorkflowStepState.DONE, outputs = outputs, issue = null, failure = null, retryAt = null) }
        val state = when (run.state) {
            WorkflowRunState.REPLY, WorkflowRunState.CHECK -> WorkflowRunState.RUNNING
            else -> run.state
        }
        put(next.bump(state).copy(pause = if (state == WorkflowRunState.RUNNING) null else next.pause)
            .logged(port.now(), "Etapa ${index + 1} concluída (${outputs.keys.joinToString()})."))
    }

    private fun matchingTasks(run: WorkflowRun, skillRun: SkillRun): List<DelegationTask> =
        port.tasks(run.projectId).filter { it.projectId == run.projectId && it.request == skillRun.outgoing.trim() && it.created >= skillRun.created - 60_000 }

    private fun reconcileRun(runId: String) {
        val run = get(runId) ?: return
        if (!run.state.open) return
        val index = run.currentIndex
        if (index < 0) return
        val step = run.steps[index]
        val skillRun = step.skillRunId?.let { id -> port.skillRuns().firstOrNull { it.id == id } }
        val def = run.snapshot.steps[index]
        val external = def.executor.external
        fun set(state: WorkflowStepState, runState: WorkflowRunState, pause: String?, issue: String? = step.issue, log: String? = null,
            change: (WorkflowStepRun) -> WorkflowStepRun = { it }) {
            var next = run.step(index) { change(it).copy(state = state, issue = issue) }.bump(runState).copy(pause = pause)
            if (log != null) next = next.logged(port.now(), log)
            put(next)
        }
        if (def.kind != WorkflowStepKind.SKILL) {
            // Chamada de ferramenta sem processo vivo (app encerrado no meio): o servidor pode ter recebido. Nunca reenvia.
            if (def.kind == WorkflowStepKind.TOOL && step.state == WorkflowStepState.RUNNING && (step.skillRunId == null || step.skillRunId !in inflight)) {
                // 0.8.7 · Reserva gravada sem marca de envio: a chamada comprovadamente não saiu. Volta à aprovação.
                if (orqRecovery(orqWindow(step), OrqEffectKind.TOOL, OrqReceipt.NONE) == OrqRecovery.NOT_SENT) {
                    set(WorkflowStepState.APPROVAL, WorkflowRunState.APPROVAL, null, "A chamada foi reservada mas não enviada antes da interrupção. " +
                        "Nada saiu do aparelho; aprove de novo para enviar.", "Reserva sem envio na etapa ${index + 1}; nada foi chamado.") { it.copy(skillRunId = null) }
                    return
                }
                set(WorkflowStepState.CHECK, WorkflowRunState.CHECK, "A chamada de ${def.tool!!.tool} (etapa ${index + 1}) estava em andamento quando o app " +
                    "foi encerrado. O servidor pode ter executado. Confira antes de repetir; nada será reenviado sozinho.",
                    "Envio incerto: sem resposta registrada.", "Chamada incerta na etapa ${index + 1}.")
            }
            return
        }
        when (step.state) {
            WorkflowStepState.PREPARING -> when {
                // Nada foi preparado: seguro voltar. Uma preparação gravada sem confirmação é descartada (nada rodou).
                skillRun == null -> set(if (external) WorkflowStepState.APPROVAL else WorkflowStepState.INTERRUPTED,
                    if (external) WorkflowRunState.APPROVAL else if (run.state == WorkflowRunState.RUNNING) WorkflowRunState.RUNNING else run.state,
                    run.pause, null) { it.copy(skillRunId = null) }
                skillRun.state == SkillRunState.PREPARED -> {
                    port.discard(skillRun.id, run.projectId, "Preparação do fluxo interrompida antes da confirmação. Nada foi executado.")
                    set(if (external) WorkflowStepState.APPROVAL else WorkflowStepState.INTERRUPTED,
                        if (external) WorkflowRunState.APPROVAL else run.state, run.pause, null) { it.copy(skillRunId = null) }
                }
                // 0.8.7 · Preparação descartada antes da confirmação (por exemplo, gravação da marca falhou): nada rodou.
                skillRun.state == SkillRunState.CANCELLED && orqWindow(step) == OrqWindow.RESERVED -> set(if (external) WorkflowStepState.APPROVAL else WorkflowStepState.INTERRUPTED,
                    if (external) WorkflowRunState.APPROVAL else if (run.state == WorkflowRunState.RUNNING) WorkflowRunState.PAUSED else run.state,
                    if (external) null else "A etapa ${index + 1} foi preparada mas não enviada. Nada saiu do celular. Toque em Continuar.", null) { it.copy(skillRunId = null) }
                else -> Unit
            }
            WorkflowStepState.RUNNING, WorkflowStepState.REPLY -> {
                if (step.state == WorkflowStepState.REPLY || (skillRun?.taskId ?: step.taskId) != null) {
                    val taskId = step.taskId ?: skillRun?.taskId
                    val task = port.tasks(run.projectId).firstOrNull { it.id == taskId }
                    when {
                        task == null && taskId != null -> set(WorkflowStepState.CHECK, WorkflowRunState.CHECK,
                            "A tarefa do escritório desta etapa foi apagada. Confira se o briefing foi enviado antes de repetir.",
                            "Tarefa apagada.", "Tarefa ${taskId.take(8)} não encontrada.")
                        task?.state == DelegationState.DONE -> finishStep(run.let { r -> r.step(index) { it.copy(taskId = taskId) } }, index, skillRun,
                            task.stages.mapNotNull { it.text }.joinToString("\n\n").ifBlank { "Arquivo registrado na tarefa ${task.id.take(8)}." })
                        // 0.8.2 · Pedido da Helena: falha definitiva da tarefa (autenticação, modelo, resposta inválida) para a
                        // etapa; "Retome" cria nova tentativa só desta etapa, sem refazer as anteriores.
                        run.orchestrated && task?.state == DelegationState.FAILED -> set(WorkflowStepState.FAILED, WorkflowRunState.FAILED,
                            "Etapa ${index + 1} falhou${task.current?.route?.name?.let { " em $it" }.orEmpty()}: ${task.current?.issue?.take(200) ?: "sem detalhe"}. " +
                                "As etapas concluídas foram guardadas. Diga “Retome o pedido” para tentar só esta etapa de novo, ou “Cancele o pedido”.",
                            task.current?.issue?.take(300) ?: "A tarefa falhou.", "Etapa ${index + 1} falhou na tarefa ${task.id.take(8)}.") { it.copy(taskId = taskId) }
                        task?.state == DelegationState.CANCELLED -> set(WorkflowStepState.CANCELLED, WorkflowRunState.PAUSED,
                            "A tarefa do escritório foi cancelada. Nenhum novo envio foi feito. Repita a etapa ou cancele o fluxo.",
                            "Tarefa cancelada no escritório.", "Tarefa cancelada fora do fluxo.") { it.copy(taskId = taskId) }
                        step.state != WorkflowStepState.REPLY -> set(WorkflowStepState.REPLY, WorkflowRunState.REPLY, null, null,
                            "Etapa ${index + 1} aguardando a resposta registrada por você.") { it.copy(taskId = taskId) }
                        else -> Unit
                    }
                    return
                }
                when (skillRun?.state) {
                    null -> if (step.state == WorkflowStepState.RUNNING) when (orqRecovery(orqWindow(step), orqEffectKind(def.kind, def.executor), OrqReceipt.MISSING)) {
                        // 0.8.7 · Sem marca de envio: nada foi confirmado. Só no aparelho: refazer não tem efeito externo.
                        OrqRecovery.NOT_SENT, OrqRecovery.REDO_LOCAL -> set(if (external) WorkflowStepState.APPROVAL else WorkflowStepState.INTERRUPTED,
                            if (external) WorkflowRunState.APPROVAL else WorkflowRunState.PAUSED,
                            if (external) null else "A etapa ${index + 1} roda só no aparelho e foi interrompida. Nada saiu do celular. Toque em Continuar.",
                            null, "Etapa ${index + 1} sem registro de execução; ${if (external) "nada foi enviado" else "refazer é seguro"}.") { it.copy(skillRunId = null) }
                        else -> set(WorkflowStepState.CHECK, WorkflowRunState.CHECK,
                            "O registro da execução desta etapa não foi encontrado. Confira antes de repetir.", "Execução não encontrada.")
                    }
                    SkillRunState.PREPARED -> {
                        port.discard(skillRun.id, run.projectId, "Confirmação do fluxo interrompida. Nada foi executado.")
                        set(if (external) WorkflowStepState.APPROVAL else WorkflowStepState.INTERRUPTED,
                            if (external) WorkflowRunState.APPROVAL else run.state, run.pause, null) { it.copy(skillRunId = null) }
                    }
                    SkillRunState.RUNNING -> Unit
                    SkillRunState.DONE -> finishStep(run, index, skillRun, stepText(run, index, skillRun) ?: skillRun.result.orEmpty())
                    SkillRunState.WAITING -> set(WorkflowStepState.REPLY, WorkflowRunState.REPLY, null, null,
                        "Etapa ${index + 1}: tarefa ${skillRun.taskId?.take(8)} criada; aguardando a resposta.") { it.copy(taskId = skillRun.taskId) }
                    SkillRunState.FAILED -> {
                        val title = workflowPauseTitle(skillRun.failure)
                        val wait = skillRun.retryAt?.takeIf { it > port.now() }?.let { " Aguarde até ${workflowClock(it)}." }.orEmpty()
                        set(WorkflowStepState.FAILED, if (title != null) WorkflowRunState.PAUSED else WorkflowRunState.FAILED,
                            (title?.let { "$it na etapa ${index + 1}." } ?: "Etapa ${index + 1} falhou.") + wait +
                                " Nenhum outro provedor foi usado. Toque em Repetir etapa quando quiser.",
                            skillRun.issue, "Etapa ${index + 1} falhou${title?.let { " · $it" }.orEmpty()}.") {
                            it.copy(failure = skillRun.failure, retryAt = skillRun.retryAt) }
                    }
                    SkillRunState.CANCELLED -> set(WorkflowStepState.CANCELLED, WorkflowRunState.PAUSED,
                        "A etapa ${index + 1} foi cancelada fora do fluxo. Repita a etapa ou cancele o fluxo.", skillRun.issue)
                    SkillRunState.INTERRUPTED -> when {
                        def.executor == SkillExecutor.WEB_ASSISTED -> {
                            val found = matchingTasks(run, skillRun)
                            when (found.size) {
                                0 -> set(WorkflowStepState.INTERRUPTED, WorkflowRunState.PAUSED,
                                    "O app foi encerrado antes de criar a tarefa. Nenhuma tarefa existe; é seguro repetir a etapa.", skillRun.issue)
                                1 -> set(WorkflowStepState.REPLY, WorkflowRunState.REPLY, null, null,
                                    "Tarefa ${found.single().id.take(8)} reencontrada após a interrupção.") { it.copy(taskId = found.single().id) }
                                else -> set(WorkflowStepState.CHECK, WorkflowRunState.CHECK,
                                    "Encontrei ${found.size} tarefas com este briefing. Confira no escritório qual vale antes de continuar.",
                                    "Mais de uma tarefa possível.")
                            }
                        }
                        external -> set(WorkflowStepState.CHECK, WorkflowRunState.CHECK,
                            "Não é possível saber se o texto chegou ao provedor antes do encerramento do app. Confira antes de repetir.",
                            skillRun.issue, "Envio incerto na etapa ${index + 1}.")
                        else -> set(WorkflowStepState.INTERRUPTED, WorkflowRunState.PAUSED,
                            "A etapa ${index + 1} roda só no aparelho e foi interrompida. Nada saiu do celular. Toque em Continuar.", skillRun.issue)
                    }
                }
            }
            else -> Unit
        }
    }

    /** Retorno tardio de uma etapa depois do cancelamento: fica registrado na execução de skill e na tarefa, o fluxo não volta. */
    private fun lateReturn(runId: String) {
        val run = get(runId) ?: return
        if (run.state != WorkflowRunState.CANCELLED || run.notice?.contains("Retorno tardio") == true) return
        val late = run.steps.withIndex().firstOrNull { (_, s) ->
            val sr = s.skillRunId?.let { id -> port.skillRuns().firstOrNull { it.id == id } }
            val task = s.taskId?.let { id -> port.tasks(run.projectId).firstOrNull { it.id == id } }
            s.state != WorkflowStepState.DONE && (sr?.state == SkillRunState.DONE || task?.state == DelegationState.DONE)
        } ?: return
        put(run.copy(notice = listOfNotNull(run.notice, "Retorno tardio da etapa ${late.index + 1} registrado depois do cancelamento. " +
            "Ele ficou na tarefa e em Skills; o fluxo cancelado não foi retomado.").joinToString(" "), updated = port.now()))
    }

    // ---- Conclusão ----------------------------------------------------------------------------------------------

    private suspend fun complete(runId: String) {
        val run = get(runId) ?: return
        val result = if (run.orchestrated) composeOrchestrationResult(run, port.library(), port.team()) else composeWorkflowResult(run, port.library())
        put(run.bump(WorkflowRunState.DONE).copy(result = result, pause = null).logged(port.now(), "Fluxo concluído · ${run.progress}."))
        deliver(runId)
    }

    /** Resultado na conversa de origem, uma única vez (ID estável). Sem a conversa, fica em Resultados do projeto. */
    private suspend fun deliver(runId: String) {
        val run = get(runId) ?: return
        if (run.delivered || run.result == null) return
        var transientFailure = false
        val ok = try {
            port.deliver(run.projectId, run.thread, if (run.orchestrated) listOf(
                ChatEntry(run.result, summary = true, local = true, officeId = "workflow:${run.id}",
                    tool = "Helena · pedido orquestrado · ${run.progress} etapas")) else listOf(
                ChatEntry("Fluxo · ${run.name}", local = true, officeId = "workflow:${run.id}:pedido"),
                ChatEntry(run.result, summary = true, local = true, officeId = "workflow:${run.id}",
                    tool = "Fluxo · ${run.name} · ${run.progress} etapas · ${run.origin.title}")))
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { transientFailure = true; false }
        // AUD-PER-04: falha transitoria de gravacao nao marca entregue; retenta na proxima abertura (load).
        // So thread ausente (false sem excecao) e terminal. officeId estavel impede duplicar na retentativa.
        if (transientFailure) {
            put(run.copy(delivered = false, notice = listOfNotNull(run.notice,
                "A entrega do resultado falhou ao gravar e será tentada de novo ao reabrir o app. Nada foi duplicado.").joinToString(" "),
                updated = port.now()))
            return
        }
        put(run.copy(delivered = true, notice = if (ok) run.notice else listOfNotNull(run.notice,
            "A conversa de origem não existe mais. O resultado ficou guardado em Workspace → Resultados de ${run.projectTitle}.").joinToString(" "),
            updated = port.now()))
    }

    // ---- Ações do usuário ------------------------------------------------------------------------------------------

    private fun stale(run: WorkflowRun, version: Int): WorkflowOutcome.Refused? = when {
        run.version != version -> WorkflowOutcome.Refused("A tela estava desatualizada. Nada foi feito duas vezes; confira o estado atual.")
        !run.state.open -> WorkflowOutcome.Refused("Esta execução já está ${run.state.title.lowercase()}.")
        else -> null
    }

    private fun locate(runId: String, projectId: String): WorkflowRun? = get(runId)?.takeIf { it.projectId == projectId }

    /** Prévia exata da etapa em aprovação. Não grava nada e não concede permissão de envio. */
    suspend fun approval(runId: String, projectId: String, edits: Map<String, String> = emptyMap(), excluded: Set<String>? = null): WorkflowApproval? = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock null
        val index = run.currentIndex
        if (index < 0 || run.steps[index].state != WorkflowStepState.APPROVAL) return@withLock null
        if (run.snapshot.steps[index].kind != WorkflowStepKind.SKILL) return@withLock null
        val skill = stepSkill(run, index) ?: return@withLock null
        val step = run.snapshot.steps[index]
        val draftRun = run.step(index) { it.copy(edits = it.edits + edits) }
        val (inputs, excerpts) = runCatching { resolve(draftRun, index) }.getOrElse { return@withLock null }
        val consent = port.consent(run.projectId, run.thread)
        val chosen = (excluded ?: run.steps[index].excluded) + excerpts.filter { it.fromMemory && !consent }.map { it.name }
        val shown = excerpts.map { e -> e.copy(included = e.name !in chosen,
            locked = if (e.fromMemory && !consent) "Contém memória aprovada. A conversa de origem não autoriza envio; fica fora." else null) }
        val values = inputs.filterKeys { it !in chosen }
        val data = port.projectData(run.projectId, ownTasks(run))
        val preparation = if (data == null) SkillPreparation.Blocked(listOf("O projeto não existe mais."))
            else prepareSkillRun(skill, port.library().activation(run.projectId, skill.id), data, values,
                if (step.executor == SkillExecutor.TEAM) port.teamContext(skill, step.employeeId, run.projectId, run.thread)
                else port.context(skill, step.executor, run.projectId, run.thread), SkillOrigin.WORKFLOW, run.thread, port.now(), PreviewRunId)
        val activation = port.library().activation(run.projectId, skill.id)
        WorkflowApproval(run, index, skill, step.executor, skill.inputs.filter { !it.data }.associate { i -> i.name to (values[i.name] ?: "") },
            shown, preparation, activation?.approved.orEmpty().sortedBy { it.ordinal }.map { "${it.title} (${it.key})" }, consent)
    }

    /**
     * Aprovação explícita: grava as escolhas, prepara pelo Skills Engine com ID reservado, confere que o texto é o mesmo da
     * prévia ([expectedHash]) e confirma. Toque duplo: a segunda chamada traz a versão antiga e não faz nada.
     */
    suspend fun approve(runId: String, projectId: String, version: Int, edits: Map<String, String>, excluded: Set<String>, expectedHash: String): WorkflowOutcome {
        val result = lock.withLock {
            val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada neste projeto.")
            stale(run, version)?.let { return@withLock it }
            val index = run.currentIndex
            if (index < 0 || run.steps[index].state != WorkflowStepState.APPROVAL) return@withLock WorkflowOutcome.Refused("Nenhuma etapa aguarda aprovação.")
            if (port.projectData(run.projectId) == null) { put(projectGone(run)); return@withLock WorkflowOutcome.Refused("O projeto não existe mais. Nada foi enviado.") }
            if (run.snapshot.steps[index].kind != WorkflowStepKind.SKILL) return@withLock WorkflowOutcome.Refused("Esta etapa é uma ferramenta: use a aprovação da ferramenta.")
            stepBlock(run, index)?.let { return@withLock WorkflowOutcome.Refused(it) }
            val skill = checkNotNull(stepSkill(run, index))
            val typed = skill.inputs.filter { !it.data }.map { it.name }.toSet()
            edits.forEach { (k, v) ->
                if (k !in typed) return@withLock WorkflowOutcome.Refused("“$k” não é um texto editável. Remova o trecho em vez de editar.")
                skill.inputs.first { it.name == k }.let { if (v.length > it.limit) return@withLock WorkflowOutcome.Refused("“$k” excede ${it.limit} caracteres.") }
                if (containsCredential(v)) return@withLock WorkflowOutcome.Refused("Remova senhas, códigos ou chaves de “$k”.")
            }
            val withEdits = run.step(index) { it.copy(edits = it.edits + edits) }
            val (inputs, excerpts) = resolve(withEdits, index)
            val consent = port.consent(run.projectId, run.thread)
            val removed = excluded + excerpts.filter { it.fromMemory && !consent }.map { it.name }
            put(withEdits.step(index) { it.copy(excluded = removed) }.logged(port.now(), "Aprovado por você: etapa ${index + 1}."))
            if (!execute(runId, index, inputs.filterKeys { it !in removed }, expectedHash)) {
                val after = get(runId)
                if (after?.steps?.get(index)?.state == WorkflowStepState.APPROVAL)
                    return@withLock WorkflowOutcome.Refused(after.steps[index].issue ?: "A prévia mudou. Confira de novo.")
            }
            WorkflowOutcome.Ok("Etapa ${index + 1} aprovada.", get(runId))
        }
        if (result is WorkflowOutcome.Ok) lock.withLock { advance(runId) }
        return if (result is WorkflowOutcome.Ok) result.copy(run = get(runId)) else result
    }

    // ---- Ferramentas MCP ------------------------------------------------------------------------------------------

    private fun buildToolApproval(run: WorkflowRun, index: Int): WorkflowToolApproval {
        val step = run.snapshot.steps[index]
        val ref = step.tool!!
        val check = port.tool(run.projectId, ref)
        val (inputs, excerpts) = resolve(run, index)
        val consent = port.consent(run.projectId, run.thread)
        val removed = run.steps[index].excluded + excerpts.filter { it.fromMemory && !consent }.map { it.name }
        val values = inputs.filterKeys { it !in removed }
        val issues = mutableListOf<String>()
        check.reason?.let { issues += it }
        if (port.projectData(run.projectId) == null) issues += "O projeto não existe mais."
        val params = check.tool?.support?.params
        val (args, argIssues) = if (params == null) null to emptyList() else mcpArguments(params, values)
        issues += argIssues
        if (unsafePayload(args) || values.values.any(::sensitiveField)) issues += "Remova credenciais dos argumentos antes de enviar."
        val hash = if (issues.isEmpty() && args != null && check.url != null)
            toolApprovalHash(run.projectId, ref.serverId, check.url, ref.tool, ref.schemaHash, args) else null
        val shown = excerpts.map { e -> e.copy(included = e.name !in removed,
            locked = if (e.fromMemory && !consent) "Contém memória aprovada. A conversa de origem não autoriza envio; fica fora." else null) }
        return WorkflowToolApproval(run, index, ref, check, values, shown, if (hash != null) args else null, issues, hash, consent)
    }

    /** Prévia exata da chamada: destino, ferramenta, contrato e argumentos. [edits] escolhe o trecho de cada argumento. */
    suspend fun toolApproval(runId: String, projectId: String, edits: Map<String, String> = emptyMap()): WorkflowToolApproval? = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock null
        val index = run.currentIndex
        if (index < 0 || run.steps[index].state != WorkflowStepState.APPROVAL || run.snapshot.steps[index].kind != WorkflowStepKind.TOOL) return@withLock null
        runCatching { buildToolApproval(run.step(index) { it.copy(edits = it.edits + edits) }, index) }.getOrNull()
    }

    /**
     * Aprovação explícita da chamada. Confere a versão da tela (toque duplo não chama duas vezes) e o hash exato da
     * prévia (projeto, servidor, destino, ferramenta, contrato e argumentos). Grava a chamada com ID reservado antes do
     * envio, chama fora do bloqueio do motor e grava o resultado depois. Nunca reenvia sozinho.
     */
    private data class ToolDispatch(val index: Int, val callId: String, val approval: WorkflowToolApproval, val effectKey: String?)

    suspend fun approveTool(runId: String, projectId: String, version: Int, edits: Map<String, String>, expectedHash: String, viaCodex: Boolean = false,
        guard: (() -> Boolean)? = null): WorkflowOutcome {
        val prepared = lock.withLock {
            val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada neste projeto.")
            stale(run, version)?.let { return@withLock it }
            // 0.8.5 · Tarefa da ponte so aprova pelo caminho Codex (canal, destino e sessao conferidos);
            // a tela generica de fluxos nao fura essa politica, mesmo com hash valido.
            if (run.follow != null && !viaCodex)
                return@withLock WorkflowOutcome.Refused("Este pedido é do Codex: aprove pelo cartão do Codex na conversa. Nada foi enviado.")
            val index = run.currentIndex
            if (index < 0 || run.steps[index].state != WorkflowStepState.APPROVAL || run.snapshot.steps[index].kind != WorkflowStepKind.TOOL)
                return@withLock WorkflowOutcome.Refused("Nenhuma chamada de ferramenta aguarda aprovação.")
            if (port.projectData(run.projectId) == null) { put(projectGone(run)); return@withLock WorkflowOutcome.Refused("O projeto não existe mais. Nada foi enviado.") }
            edits.values.firstOrNull { it.length > MaxWorkflowFinal }?.let { return@withLock WorkflowOutcome.Refused("Trecho grande demais.") }
            val withEdits = run.step(index) { it.copy(edits = it.edits + edits) }
            val a = runCatching { buildToolApproval(withEdits, index) }.getOrElse { return@withLock WorkflowOutcome.Refused(it.message ?: "Prévia indisponível.") }
            if (a.hash == null || a.arguments == null) return@withLock WorkflowOutcome.Refused("Chamada bloqueada:\n" + a.issues.joinToString("\n") { "• $it" })
            if (a.hash != expectedHash) return@withLock WorkflowOutcome.Refused("O destino, a ferramenta, o contrato, o projeto ou os argumentos mudaram " +
                "desde a prévia. Confira de novo antes de aprovar. Nada foi enviado.")
            // Fencing direto: epoch conferido sob o lock, no ato da reserva (antes de transmitir).
            if (guard != null && !guard()) return@withLock WorkflowOutcome.Refused(
                "A autorização de envio direto foi revogada ou mudou. Nada foi enviado; o cartão manual continua disponível.")
            val callId = UUID.randomUUID().toString()
            val useDurability = durable()
            val reserve = withEdits.step(index) { it.copy(state = WorkflowStepState.RUNNING, skillRunId = callId, attempts = (it.attempts + callId).takeLast(8),
                attempt = orqNextAttempt(it), inputs = a.values, fingerprint = a.hash, issue = null, failure = null,
                retryAt = null, key = null, payloadHash = null, sentAt = null, earlyReservation = false) }
                .bump(WorkflowRunState.RUNNING).copy(pause = null)
                .logged(port.now(), "Aprovado por você: etapa ${index + 1} · ${a.ref.tool} → ${a.check.destination} · chamada ${callId.take(8)}.")
            if (useDurability) {
                // 0.8.7 · Reserva (chave + hash dos argumentos exatos), marca de envio, só então a chamada. Falhou gravar: não chama.
                val s = reserve.steps[index]
                val key = orqEffectKey(runId, s.stepId, s.attempt, run.projectId, a.ref.serverId, a.check.destination, a.hash)
                if (orqDuplicate(run.steps[index], key, firing)) return@withLock WorkflowOutcome.Refused("Esta chamada já está em andamento. Nada foi enviado de novo.")
                if (!tryPut(reserve.step(index) { it.copy(key = key, payloadHash = a.hash) }))
                    return@withLock WorkflowOutcome.Refused(OrqWriteFailed)
                if (!tryPut(get(runId)!!.step(index) { it.copy(sentAt = port.now()) })) {
                    haltUnwritten(runId, index, WorkflowStepState.APPROVAL)
                    return@withLock WorkflowOutcome.Refused(OrqWriteFailed)
                }
                // A autorização pode mudar durante as escritas. Neste ponto nenhum callTool foi invocado.
                if (guard != null && !guard()) {
                    val marked = checkNotNull(get(runId))
                    val back = marked.step(index) { it.copy(state = WorkflowStepState.APPROVAL, sentAt = null, skillRunId = null,
                        issue = "O envio direto foi revogado antes da chamada. Nada foi enviado.") }.bump(WorkflowRunState.APPROVAL)
                    if (!tryPut(back)) haltUnwritten(runId, index, WorkflowStepState.APPROVAL)
                    return@withLock WorkflowOutcome.Refused("A autorização mudou antes da chamada. Nada foi enviado.")
                }
                firing += key
            } else put(reserve)
            inflight += callId
            WorkflowOutcome.Ok("Chamando ${a.ref.tool}…", get(runId)) to
                ToolDispatch(index, callId, a, get(runId)?.steps?.getOrNull(index)?.key?.takeIf { it in firing })
        }
        if (prepared is WorkflowOutcome.Refused) return prepared
        @Suppress("UNCHECKED_CAST")
        val call = (prepared as Pair<WorkflowOutcome.Ok, ToolDispatch>).second
        val (index, callId, a, effectKey) = call
        // Fencing de despacho: se cancelamento/revogação venceu antes desta admissão, não chamar.
        // Após admitido, cancelar continua sendo uma operação potencialmente incerta.
        try {
            val admitted = lock.withLock {
                val current = locate(runId, projectId)
                val step = current?.steps?.getOrNull(index)
                if (current == null || step == null || current.state != WorkflowRunState.RUNNING ||
                    step.state != WorkflowStepState.RUNNING || step.skillRunId != callId) false
                else if (guard != null && !guard()) {
                    val back = current.step(index) { it.copy(state = WorkflowStepState.APPROVAL, skillRunId = null,
                        sentAt = null, issue = "O envio direto foi revogado antes da chamada. Nada foi enviado.") }.bump(WorkflowRunState.APPROVAL)
                    if (!tryPut(back)) haltUnwritten(runId, index, WorkflowStepState.APPROVAL)
                    false
                } else true
            }
            if (!admitted) {
                return WorkflowOutcome.Refused("A chamada não foi admitida. Nada foi enviado por esta tentativa.")
            }
            val outcome = try { port.callTool(projectId, a.ref, a.arguments!!, callId) }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (e: Exception) { McpCallOutcome.Failed(McpFailureKind.NETWORK, e.message ?: "Falha na chamada.", true) }
            return lock.withLock {
                inflight -= callId
                effectKey?.let { firing -= it }
                val message = applyToolOutcome(runId, index, callId, a, outcome)
                if (get(runId)?.state == WorkflowRunState.RUNNING) advance(runId)
                WorkflowOutcome.Ok(message, get(runId))
            }
        } finally {
            inflight -= callId
            effectKey?.let { firing -= it }
        }
    }

    // ---- 0.8.3 · Ponte do Codex: prévia antes do plano e consultas cobertas pela aprovação --------------------------------

    /** Prévia exata da chamada de uma etapa de ferramenta enquanto o plano aguarda aprovação (destino, contrato e argumentos). */
    suspend fun previewTool(runId: String, projectId: String, index: Int): WorkflowToolApproval? = lock.withLock {
        val run = locate(runId, projectId)?.takeIf { it.state.open } ?: return@withLock null
        if (run.snapshot.steps.getOrNull(index)?.kind != WorkflowStepKind.TOOL) return@withLock null
        if (!run.planPending && run.steps[index].state != WorkflowStepState.APPROVAL) return@withLock null
        runCatching { buildToolApproval(run, index) }.getOrNull()
    }

    /**
     * Uma consulta coberta pela aprovação: só a tarefa reservada, só enquanto a etapa aguarda resposta e antes do prazo.
     * Usa [consultar] (contrato atual da mesma instância) com destino e tarefa já aprovados. Nunca chama iniciar de novo.
     */
    suspend fun followBridge(runId: String, projectId: String, consultar: WorkflowToolRef): WorkflowOutcome {
        val prepared = lock.withLock {
            val run = locate(runId, projectId) ?: return WorkflowOutcome.Refused("Execução não encontrada neste projeto.")
            val f = run.follow ?: return WorkflowOutcome.Refused("Esta execução não tem consultas autorizadas.")
            val index = run.currentIndex
            if (!run.waitingCodex)
                return WorkflowOutcome.Refused("Nada aguardando o Codex nesta execução.")
            val now = port.now()
            if (now > f.until) {
                val why = "O prazo das consultas automáticas (${workflowClock(f.until)}) acabou sem resposta final. Nada foi reenviado. " +
                    "Toque em Consultar de novo para uma nova janela, ou cancele."
                put(run.step(index) { it.copy(state = WorkflowStepState.CHECK, issue = "Prazo de consultas encerrado.") }.bump(WorkflowRunState.CHECK)
                    .copy(pause = why).logged(now, "Prazo de consultas encerrado."))
                return WorkflowOutcome.Refused(why)
            }
            if (consultar.tool != "consultar" || consultar.serverId != run.snapshot.steps[index].tool!!.serverId)
                return WorkflowOutcome.Refused("Consulta fora do servidor aprovado.")
            port.tool(projectId, consultar).reason?.let { return WorkflowOutcome.Refused(it) }
            val destino = run.steps[index].inputs["destino"] ?: return WorkflowOutcome.Refused("Destino aprovado ausente.")
            val callId = UUID.randomUUID().toString()
            inflight += callId
            put(run.copy(follow = f.copy(polls = f.polls + 1, call = callId), updated = now))
            Triple(index, callId, JSONObject().put("destino", destino).put("tarefa", f.tarefa))
        }
        val (index, callId, args) = prepared
        val outcome = try { port.callTool(projectId, consultar, args, callId) }
            catch (cancel: kotlinx.coroutines.CancellationException) { inflight -= callId; throw cancel }
            catch (e: Exception) { McpCallOutcome.Failed(McpFailureKind.NETWORK, e.message ?: "Falha na consulta.", true) }
        return lock.withLock {
            inflight -= callId
            val message = applyFollow(runId, index, callId, outcome)
            if (get(runId)?.state == WorkflowRunState.RUNNING) advance(runId)
            WorkflowOutcome.Ok(message, get(runId))
        }
    }

    private fun applyFollow(runId: String, index: Int, callId: String, outcome: McpCallOutcome): String {
        val run = get(runId) ?: return "Execução removida."
        val f = run.follow ?: return "Sem acompanhamento."
        val now = port.now()
        if (!run.waitingCodex || index != run.currentIndex || f.call != callId) {
            val note = if (outcome is McpCallOutcome.Success && !outcome.result.isError) "Retorno de consulta depois do cancelamento ou de outra consulta: registrado só aqui."
                else "Consulta antiga ignorada."
            put(run.copy(notice = listOfNotNull(run.notice, note).joinToString(" ").takeLast(600), updated = now).logged(now, note))
            return note
        }
        fun check(why: String, log: String, failure: String? = null): String {
            put(run.step(index) { it.copy(state = WorkflowStepState.CHECK, issue = why, failure = failure) }.bump(WorkflowRunState.CHECK)
                .copy(pause = why, follow = f.copy(call = null)).logged(now, log))
            return why
        }
        fun waiting(situacao: String?): String {
            put(run.copy(follow = f.copy(call = null, last = situacao ?: f.last), updated = now))
            return "Codex: ${situacao ?: "sem novidade"}."
        }
        return when (outcome) {
            is McpCallOutcome.Success -> {
                val r = outcome.result
                if (r.isError) {
                    when (helenaErrorCode(r.text)) {
                        "BUSY" -> return check("Ponte ocupada. Confira antes de repetir.", "Ponte ocupada.", r.busyMarker(f.tarefa))
                        "LIMIT" -> {
                            val why = "Limite do Codex no perfil ${f.profile}. A tarefa ${f.tarefa.takeLast(8)} não terminou. Nada foi trocado de conta nem enviado a outro executor."
                            put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = why, failure = "limite") }.bump(WorkflowRunState.PAUSED)
                                .copy(pause = "$why Espere o limite renovar.", follow = f.copy(call = null, last = "limite")).logged(now, "Limite do Codex."))
                            why
                        }
                        else -> check("A ponte não confirmou resposta para ${f.tarefa.takeLast(8)}: ${mcpCleanText(r.text, 160).ifBlank { "sem detalhes" }}. " +
                            "O Codex pode ter executado. Confira no Termux; nada será reenviado.", "Consulta sem confirmação.")
                    }
                } else {
                    val outputs = r.outputs()
                    when {
                        outputs["tarefa"] != f.tarefa -> check("A ponte respondeu por outra tarefa. Nada foi aceito como resposta.", "Tarefa divergente.")
                        bridgeCheck(f.tarefa, outputs) == null && bridgeFinalText(r) == null ->
                            check("A ponte marcou a tarefa como concluída sem mensagem final em texto. Nada foi aceito como resposta; confira no Termux.", "Concluída sem texto final.")
                        bridgeCheck(f.tarefa, outputs) == null -> {
                            put(run.step(index) { it.copy(state = WorkflowStepState.DONE, outputs = outputs, issue = null) }.bump(WorkflowRunState.RUNNING)
                                .copy(pause = null, follow = null)
                                .logged(now, "Resposta do Codex recebida (tarefa ${f.tarefa.takeLast(8)}, ${f.polls} consulta(s))."))
                            "Resposta do Codex recebida."
                        }
                        outputs["situacao"] in setOf("fila", "executando") -> waiting(outputs["situacao"])
                        outputs["situacao"] == "cancelado" -> check("A ponte informou a tarefa como cancelada. Nenhuma resposta de IA foi entregue.", "Cancelada na ponte.")
                        else -> check("Situação “${mcpCleanText(outputs["situacao"].orEmpty(), 20)}” sem resposta final. O Codex pode ter executado. " +
                            "Confira antes de qualquer novo envio.", "Situação sem resposta final.")
                    }
                }
            }
            is McpCallOutcome.Failed -> when (outcome.kind) {
                // Consulta é só leitura: falha de rede ou servidor ocupado não muda nada; a próxima consulta tenta de novo no prazo.
                McpFailureKind.NETWORK, McpFailureKind.TIMEOUT, McpFailureKind.UNAVAILABLE, McpFailureKind.BUSY, McpFailureKind.LIMIT -> waiting(f.last)
                McpFailureKind.EXPIRED -> check("A sessão MCP da ponte terminou. Confira se há recibo R3. " +
                    "Confira no Termux; nada foi reenviado.", "Sessão da ponte perdida.")
                McpFailureKind.REFUSED -> check("A ponte recusou o acesso (pareamento). Refaça o pareamento em Integrações; a tarefa não foi reenviada.", "Acesso recusado.")
                else -> check("${outcome.kind.title}: ${outcome.message} Nada foi reenviado.", "Consulta falhou (${outcome.kind.title}).")
            }
        }
    }

    /** A resposta não pode mais ser consultada com segurança (app reaberto, ponte reiniciada, canal trocado): conferência. */
    // One durable write before delivery. Replaying a receipt cannot restart a step.
    suspend fun acceptR4(expected: WorkflowRun, receipt: R4CodexReceipt, result: McpToolResult,
        valid: () -> Boolean): WorkflowOutcome = lock.withLock {
        val actual = locate(expected.id, expected.projectId)
            ?: return@withLock WorkflowOutcome.Refused("Execução ausente.")
        val next = actual.r4Recovered(receipt, expected, result, port.now())
            ?: return@withLock WorkflowOutcome.Refused("Execução alterada ou recibo inválido.")
        if (!valid()) return@withLock WorkflowOutcome.Refused("Vínculo ou sessão mudou. Confira novamente.")
        if (next.steps.size == 1) {
            val text = composeOrchestrationResult(next, port.library(), port.team())
            put(next.copy(state = WorkflowRunState.DONE, result = text, delivered = false))
            deliver(next.id)
        } else put(next)
        WorkflowOutcome.Ok(if (next.steps.size == 1) "Resposta recuperada." else "Resposta recuperada. Revisão pausada.", get(next.id))
    }

    suspend fun retryBusy(expected: WorkflowRun): WorkflowOutcome {
        val paused = lock.withLock {
            val r = locate(expected.id, expected.projectId)
            if (r != expected || !r.codexStage || r.state !in setOf(WorkflowRunState.CHECK, WorkflowRunState.FAILED) ||
                r.steps.first().failure != "bridge-busy") return WorkflowOutcome.Refused("Sem confirmação de ponte ocupada.")
            r.step(0) { it.copy(state = WorkflowStepState.INTERRUPTED, issue = null) }
                .bump(WorkflowRunState.PAUSED).copy(pause = "Ponte ocupada. Revise antes de retomar.").also(::put)
        }
        return resume(paused.id, paused.projectId, paused.version)
    }

    suspend fun bridgeLost(runId: String, projectId: String, reason: String, expected: BridgeFollow? = null): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada.")
        val index = run.currentIndex
        if (run.follow == null || !run.waitingCodex || (expected != null && run.follow != expected)) return@withLock WorkflowOutcome.Refused("Nada aguardando.")
        put(run.step(index) { it.copy(state = WorkflowStepState.CHECK, issue = reason) }.bump(WorkflowRunState.CHECK)
            .copy(pause = reason, follow = run.follow.copy(call = null)).logged(port.now(), "Conferência: ${reason.take(120)}"))
        WorkflowOutcome.Ok(reason, get(runId))
    }

    /**
     * Nova janela de consultas pedida por você (prazo vencido, mesma sessão viva). Volta a aguardar a resposta da mesma
     * tarefa; nada é enviado de novo.
     */
    suspend fun extendFollow(runId: String, projectId: String, version: Int): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada.")
        stale(run, version)?.let { return@withLock it }
        val f = run.follow ?: return@withLock WorkflowOutcome.Refused("Esta execução não tem consultas autorizadas.")
        val index = run.currentIndex
        if (!run.codexStage || run.steps[index].state != WorkflowStepState.CHECK || f.last !in setOf("fila", "executando"))
            return@withLock WorkflowOutcome.Refused("Só uma tarefa ainda em fila ou executando pode ganhar nova janela de consultas.")
        val now = port.now()
        put(run.step(index) { it.copy(state = WorkflowStepState.REPLY, issue = null) }.bump(WorkflowRunState.REPLY)
            .copy(pause = null, follow = f.copy(until = now + CodexFollowWindow, call = null)).logged(now, "Nova janela de consultas aprovada por você até ${workflowClock(now + CodexFollowWindow)}."))
        WorkflowOutcome.Ok("Consultando de novo até ${workflowClock(now + CodexFollowWindow)}.", get(runId))
    }

    private fun applyToolOutcome(runId: String, index: Int, callId: String, a: WorkflowToolApproval, outcome: McpCallOutcome): String {
        val run = get(runId) ?: return "Execução removida."
        val step = run.steps[index]
        val n = index + 1
        val now = port.now()
        if (!run.state.open || step.skillRunId != callId || step.state != WorkflowStepState.RUNNING) {
            val note = when (outcome) {
                is McpCallOutcome.Success -> "Retorno tardio da ferramenta ${a.ref.tool} (etapa $n) depois do cancelamento, registrado só aqui; o fluxo não foi retomado."
                is McpCallOutcome.Failed -> if (outcome.sent) "A chamada da etapa $n foi interrompida pelo cancelamento; o servidor pode ter executado (sem confirmação)."
                    else "A chamada da etapa $n não chegou ao servidor."
            }
            put(run.copy(notice = listOfNotNull(run.notice, note).joinToString(" "), updated = now).logged(now, note))
            return note
        }
        return when (outcome) {
            is McpCallOutcome.Success -> if (!outcome.result.isError) {
                val outputs = outcome.result.outputs()
                if (a.check.helenaBridge && a.ref.tool in setOf("iniciar", "consultar", "cancelar")) {
                    val f = run.follow
                    // 0.8.3 · Codex: iniciar aceito (fila ou executando) passa a aguardar a resposta; as consultas cobertas
                    // pela aprovação seguem só esta tarefa, na mesma sessão, até o prazo. iniciar nunca é repetido.
                    if (f != null && a.ref.tool == "iniciar" && outputs["tarefa"] == f.tarefa && outputs["situacao"] in setOf("fila", "executando")) {
                        val note = "O Codex recebeu a tarefa ${f.tarefa.takeLast(8)} (${outputs["situacao"]}). Consultas automáticas até ${workflowClock(f.until)}."
                        put(run.step(index) { it.copy(state = WorkflowStepState.REPLY, issue = null, outputs = emptyMap()) }
                            .bump(WorkflowRunState.REPLY).copy(pause = null, follow = f.copy(last = outputs["situacao"])).logged(now, note))
                        return note
                    }
                    val notice = bridgeCheck(a.arguments?.optString("tarefa"), outputs)
                        ?: if (f != null && bridgeFinalText(outcome.result) == null) "A ponte marcou a tarefa como concluída sem mensagem final em texto. Nada foi aceito como resposta." else null
                    if (notice != null) {
                        put(run.step(index) { it.copy(state = WorkflowStepState.CHECK, issue = notice, outputs = emptyMap()) }
                            .bump(WorkflowRunState.CHECK).copy(pause = notice).logged(now, notice))
                        return notice
                    }
                }
                put(run.step(index) { it.copy(state = WorkflowStepState.DONE, outputs = outputs, issue = null) }
                    .copy(follow = if (run.codexStage) null else run.follow)
                    .logged(now, "Etapa $n concluída: ${a.ref.tool} respondeu (${outputs.keys.joinToString()})."))
                "Etapa $n concluída: ${a.ref.tool} respondeu."
            } else if (run.follow != null && helenaErrorCode(outcome.result.text) == "LIMIT") {
                val why = "Limite do Codex no perfil ${run.follow.profile}. Nada foi trocado de conta nem enviado a outro executor."
                put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = why, failure = "limite", outputs = emptyMap()) }
                    .bump(WorkflowRunState.PAUSED).copy(pause = "$why Espere o limite renovar; repetir pede nova aprovação.").logged(now, "Etapa $n: limite do Codex."))
                why
            } else {
                val busyMarker = run.follow?.let { outcome.result.busyMarker(it.tarefa) }
                val why = "A ferramenta ${a.ref.tool} respondeu com erro: ${mcpCleanText(outcome.result.text, 200).ifBlank { "sem detalhes" }}"
                put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = why, failure = busyMarker, outputs = emptyMap()) }.bump(WorkflowRunState.FAILED)
                    .copy(pause = "$why. Isso não conta como sucesso. Ajuste o trecho e toque em Repetir etapa (nova aprovação).")
                    .logged(now, "Etapa $n: erro da ferramenta."))
                why
            }
            is McpCallOutcome.Failed -> if (outcome.sent) {
                val why = "${outcome.kind.title}: ${outcome.message}"
                put(run.step(index) { it.copy(state = WorkflowStepState.CHECK, issue = why) }.bump(WorkflowRunState.CHECK)
                    .copy(pause = "Não é possível saber se ${a.check.destination} executou a chamada da etapa $n ($why). " +
                        "Confira no servidor antes de repetir; nada será reenviado sozinho.")
                    .logged(now, "Etapa $n: resultado incerto (${outcome.kind.title})."))
                why
            } else {
                val retryAt = outcome.retryAfter?.let { now + it }
                val title = outcome.kind.title
                put(run.step(index) { it.copy(state = WorkflowStepState.FAILED, issue = outcome.message, failure = outcome.kind.workflowFailure, retryAt = retryAt) }
                    .bump(if (outcome.kind.workflowFailure != null) WorkflowRunState.PAUSED else WorkflowRunState.FAILED)
                    .copy(pause = "$title na etapa $n: ${outcome.message} Nada foi executado no servidor." +
                        (retryAt?.let { " Aguarde até ${workflowClock(it)}." } ?: "") + " Repetir pede uma nova aprovação.")
                    .logged(now, "Etapa $n: $title."))
                "$title: ${outcome.message}"
            }
        }
    }

    // ---- Agendamento ----------------------------------------------------------------------------------------------

    /**
     * Gatilho por horário: passado o horário do dia, cria uma única sugestão por fluxo e data (nunca inicia sozinho).
     * O Android pode atrasar a verificação (app fechado, economia de bateria): a sugestão mostra o atraso real.
     * Ativado depois do horário de hoje: começa amanhã. Restaurado de backup: gatilho desligado até você reativar.
     */
    suspend fun observeSchedule(zone: java.util.TimeZone = java.util.TimeZone.getDefault()) = lock.withLock {
        if (!loaded) return@withLock
        val now = port.now()
        var next = events
        for (def in definitions.definitions) {
            if (!def.enabled || def.trigger != WorkflowTrigger.SCHEDULE || !def.triggerActive) continue
            val slot = parseSchedule(def.schedule) ?: continue
            // 0.8.0 · Ocorrência mais recente (hoje ou dias anteriores com o app fechado). Antes, só o horário de hoje
            // contava: quem abria o app antes do horário no dia seguinte perdia a ocorrência anterior sem aviso.
            val occurrence = latestScheduleOccurrence(now, slot, zone)
            if (def.updated > occurrence.at) continue
            val key = "agenda:${occurrence.day}@${def.schedule}"
            if ("$key|${def.id}" in next.handled || next.suggestions.any { it.event == key && it.definitionId == def.id && it.projectId == def.projectId }) continue
            // Uma sugestão pendente por fluxo: a ocorrência nova substitui a antiga (marcada como tratada), sem acumular.
            val older = next.suggestions.filter { it.definitionId == def.id && it.projectId == def.projectId && it.event.startsWith("agenda:") }
            val delay = ((now - occurrence.at) / 60_000).toInt()
            next = next.copy(handled = next.handled + older.map { "${it.event}|${it.definitionId}" },
                suggestions = next.suggestions - older.toSet() + WorkflowSuggestion(UUID.randomUUID().toString(), def.id, def.projectId, key,
                    scheduleSuggestionTitle(def.schedule!!, occurrence.day, delay, older.size), now))
        }
        if (next != events) { events = next; store.saveEvents(events) }
    }

    /** Recusa na aprovação: o fluxo é cancelado e nada sai do aparelho. */
    suspend fun refuse(runId: String, projectId: String, version: Int): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada neste projeto.")
        stale(run, version)?.let { return@withLock it }
        if (run.state != WorkflowRunState.APPROVAL) return@withLock WorkflowOutcome.Refused("Nenhuma etapa aguarda aprovação.")
        cancelLocked(run, "Aprovação recusada por você. Nada foi enviado.")
    }

    /** Pausa entre etapas. Uma etapa em execução termina; a seguinte só começa quando você continuar. */
    suspend fun pause(runId: String, projectId: String, version: Int): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada neste projeto.")
        stale(run, version)?.let { return@withLock it }
        val busy = run.steps.any { it.state in setOf(WorkflowStepState.RUNNING, WorkflowStepState.PREPARING) }
        val next = if (run.state == WorkflowRunState.RUNNING && !busy) run.bump(WorkflowRunState.PAUSED).copy(pauseRequested = true, pause = "Pausado por você entre etapas.")
            else run.bump().copy(pauseRequested = true)
        put(next.logged(port.now(), "Pausa pedida por você."))
        WorkflowOutcome.Ok(if (busy) "A etapa em andamento termina e o fluxo pausa antes da próxima." else "Fluxo pausado.", get(runId))
    }

    /**
     * Continuar ou repetir só a etapa parada. Confere de novo projeto, versão e alcance das skills, respeita a espera
     * indicada pelo provedor e reaproveita etapas concluídas válidas. Etapas locais cujos dados mudaram são refeitas.
     */
    suspend fun resume(runId: String, projectId: String, version: Int? = null): WorkflowOutcome {
        val outcome = lock.withLock {
            reconcileRun(runId)
            val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Nenhuma execução com este ID neste projeto.")
            if (version != null) stale(run, version)?.let { return@withLock it }
            if (!run.state.open) return@withLock WorkflowOutcome.Refused("Esta execução já está ${run.state.title.lowercase()}.")
            when (run.state) {
                WorkflowRunState.APPROVAL -> return@withLock WorkflowOutcome.Ok("A etapa ${run.currentIndex + 1} aguarda sua aprovação. Abra o fluxo para conferir o texto.", run)
                WorkflowRunState.REPLY -> return@withLock WorkflowOutcome.Ok("Aguardando a resposta da etapa ${run.currentIndex + 1}. Registre a resposta na tarefa do escritório.", run)
                WorkflowRunState.CHECK -> return@withLock WorkflowOutcome.Refused("Confira o envio da etapa ${run.currentIndex + 1} antes de continuar.")
                WorkflowRunState.RUNNING -> if (!run.pauseRequested) return@withLock WorkflowOutcome.Ok("O fluxo já está em andamento.", run)
                else -> Unit
            }
            if (port.projectData(run.projectId) == null) { put(projectGone(run)); return@withLock WorkflowOutcome.Refused("O projeto não existe mais. Nada foi executado.") }
            val index = run.currentIndex
            for (i in run.steps.indices) if (run.steps[i].state !in FinishedStepStates) stepBlock(run, i)?.let { return@withLock WorkflowOutcome.Refused(it) }
            val current = run.steps.getOrNull(index)
            run.steps.firstOrNull { it.retryAt != null && it.retryAt > port.now() && it.state == WorkflowStepState.FAILED }?.let { waiting ->
                return@withLock WorkflowOutcome.Refused("${workflowPauseTitle(waiting.failure) ?: "Espera do provedor"}: aguarde até ${workflowClock(waiting.retryAt!!)}. Nada foi reenviado.")
            }
            // Etapas locais concluídas continuam válidas se os dados que elas leram não mudaram.
            val data = port.projectData(run.projectId, ownTasks(run))!!
            val library = port.library()
            val changed = run.steps.indices.filter { i ->
                val s = run.steps[i]
                val d = run.snapshot.steps[i]
                val skill = library.find(d.skillId).takeIf { d.kind == WorkflowStepKind.SKILL }
                s.state == WorkflowStepState.DONE && !d.external && s.fingerprint != null && skill != null &&
                    skillPreviewFingerprint(skill, library.activation(run.projectId, skill.id), data) != s.fingerprint
            }
            var next = run
            val invalid = dependents(run, changed.toSet())
            for (i in invalid) if (!(run.steps[i].state == WorkflowStepState.DONE && run.snapshot.steps[i].external)) next = next.step(i) {
                it.copy(state = WorkflowStepState.STALE, issue = "Os dados de ${run.projectTitle} mudaram; esta etapa será refeita.") }
            // Só o que falhou volta para a fila (em todos os ramos); o que foi concluído é reaproveitado.
            for (i in run.steps.indices) if (next.steps[i].state in setOf(WorkflowStepState.FAILED, WorkflowStepState.INTERRUPTED, WorkflowStepState.CANCELLED))
                next = next.step(i) { it.copy(state = WorkflowStepState.PENDING, issue = null) }
            if (current == null) Unit
            val note = if (invalid.isNotEmpty()) "Dados alterados: etapa(s) ${invalid.joinToString { (it + 1).toString() }} refeita(s) antes da aprovação. " else ""
            put(next.bump(WorkflowRunState.RUNNING).copy(pauseRequested = false, pause = null).logged(port.now(), "Retomado por você. $note".trim()))
            WorkflowOutcome.Ok("${note}Fluxo retomado do ponto em que parou; etapas concluídas válidas foram reaproveitadas.")
        }
        if (outcome is WorkflowOutcome.Ok && get(runId)?.state == WorkflowRunState.RUNNING) lock.withLock { advance(runId) }
        return if (outcome is WorkflowOutcome.Ok) outcome.copy(run = get(runId)) else outcome
    }

    /** Etapas que dependem (direta ou indiretamente) das etapas alteradas, incluindo elas. */
    private fun dependents(run: WorkflowRun, changed: Set<Int>): List<Int> {
        val ids = run.snapshot.steps.map { it.id }
        val marked = changed.toMutableSet()
        for ((i, step) in run.snapshot.steps.withIndex()) {
            if (step.inputs.values.filterIsInstance<WorkflowValue.Ref>().any { ids.indexOf(it.stepId) in marked } ||
                step.condition?.let { ids.indexOf(it.stepId) in marked } == true) marked += i
        }
        return marked.sorted()
    }

    /**
     * Altera um texto de entrada desta execução. Numa etapa local concluída, ela e as dependentes ficam para refazer e o
     * fluxo pausa até você continuar. Etapas já enviadas não mudam.
     */
    suspend fun editInput(runId: String, projectId: String, version: Int, stepIndex: Int, name: String, value: String): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada neste projeto.")
        stale(run, version)?.let { return@withLock it }
        val def = run.snapshot.steps.getOrNull(stepIndex) ?: return@withLock WorkflowOutcome.Refused("Etapa inexistente.")
        if (def.kind != WorkflowStepKind.SKILL) return@withLock WorkflowOutcome.Refused("Argumentos de ferramenta são ajustados na aprovação da própria etapa.")
        val skill = stepSkill(run, stepIndex) ?: return@withLock WorkflowOutcome.Refused("A skill da etapa foi removida.")
        val input = skill.inputs.firstOrNull { it.name == name && !it.data }
            ?: return@withLock WorkflowOutcome.Refused("“$name” não é uma entrada de texto de “${skill.name}”.")
        if (def.inputs[name] is WorkflowValue.Ref) return@withLock WorkflowOutcome.Refused("“$name” vem de uma etapa anterior. Edite o fluxo para mudar a origem.")
        if (value.length > input.limit) return@withLock WorkflowOutcome.Refused("“$name” excede ${input.limit} caracteres.")
        if (containsCredential(value)) return@withLock WorkflowOutcome.Refused("Remova senhas, códigos ou chaves.")
        val step = run.steps[stepIndex]
        if (step.state in setOf(WorkflowStepState.RUNNING, WorkflowStepState.PREPARING, WorkflowStepState.REPLY, WorkflowStepState.CHECK))
            return@withLock WorkflowOutcome.Refused("A etapa ${stepIndex + 1} está em andamento. Aguarde ou cancele antes de alterar.")
        if (step.state == WorkflowStepState.DONE && def.external)
            return@withLock WorkflowOutcome.Refused("A etapa ${stepIndex + 1} já foi enviada. Um envio não é desfeito; inicie outro fluxo se precisar.")
        var next = run.step(stepIndex) { it.copy(edits = it.edits + (name to value.trim())) }
        if (step.state == WorkflowStepState.DONE) {
            for (i in dependents(run, setOf(stepIndex))) if (!(run.steps[i].state == WorkflowStepState.DONE && run.snapshot.steps[i].external))
                next = next.step(i) { it.copy(state = WorkflowStepState.STALE, issue = "Entrada alterada na etapa ${stepIndex + 1}; refazer e revisar.") }
            put(next.bump(WorkflowRunState.PAUSED).copy(pause = "Entrada alterada. As etapas dependentes serão refeitas e revisadas quando você continuar.")
                .logged(port.now(), "Entrada “$name” da etapa ${stepIndex + 1} alterada."))
        } else put(next.bump().logged(port.now(), "Entrada “$name” da etapa ${stepIndex + 1} alterada."))
        WorkflowOutcome.Ok("Entrada alterada.", get(runId))
    }

    /** Conferência humana de um envio incerto. [taskId] escolhe a tarefa certa; sem ela, você declara que nada foi enviado. */
    suspend fun resolveCheck(runId: String, projectId: String, version: Int, taskId: String?): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Execução não encontrada neste projeto.")
        stale(run, version)?.let { return@withLock it }
        val index = run.currentIndex
        if (run.state != WorkflowRunState.CHECK || index < 0) return@withLock WorkflowOutcome.Refused("Nada a conferir.")
        if (run.codexStage && taskId == null) return@withLock WorkflowOutcome.Refused("Use a recuperação do Codex sem reenviar.")
        if (taskId != null && run.snapshot.steps[index].kind != WorkflowStepKind.SKILL) return@withLock WorkflowOutcome.Refused("Esta etapa não tem tarefa do escritório.")
        if (taskId != null) {
            val task = port.tasks(projectId).firstOrNull { it.id == taskId && it.projectId == projectId }
                ?: return@withLock WorkflowOutcome.Refused("Esta tarefa não pertence a este projeto.")
            put(run.step(index) { it.copy(state = WorkflowStepState.REPLY, taskId = task.id, issue = null) }.bump(WorkflowRunState.REPLY)
                .copy(pause = null).logged(port.now(), "Você confirmou a tarefa ${task.id.take(8)}."))
            reconcileRun(runId)
        } else put(run.step(index) { it.copy(state = WorkflowStepState.INTERRUPTED, issue = "Você conferiu: nada foi enviado.") }
            .bump(WorkflowRunState.PAUSED).copy(pause = "Conferido: nada foi enviado. Toque em Continuar para repetir a etapa.")
            .logged(port.now(), "Você conferiu que nada foi enviado."))
        WorkflowOutcome.Ok("Conferência registrada.", get(runId))
    }

    /** Cancela: interrompe etapas futuras e explica o que já saiu do aparelho. */
    suspend fun cancel(runId: String, projectId: String, version: Int? = null): WorkflowOutcome = lock.withLock {
        val run = locate(runId, projectId) ?: return@withLock WorkflowOutcome.Refused("Nenhuma execução com este ID neste projeto.")
        if (version != null) stale(run, version)?.let { return@withLock it }
        if (!run.state.open) return@withLock WorkflowOutcome.Refused("Esta execução já está ${run.state.title.lowercase()}.")
        var outcome = cancelLocked(run, if (run.orchestrated) (if (run.planPending) "Plano cancelado por você. Nada foi executado." else "Pedido cancelado por você.") else null)
        if (run.codexStage && run.steps.first().attempts.isNotEmpty()) {
            // Persist the local stop before any network I/O. Remote confirmation is a separate receipt.
            val receipt = runCatching { port.cancelBridge(run) }.getOrDefault(RemoteStop.UNKNOWN)
            val stopped = checkNotNull(get(run.id))
            val note = outcome.message + " " + receipt.text
            put(stopped.copy(notice = note, follow = null).logged(port.now(), receipt.text))
            outcome = WorkflowOutcome.Ok(note, get(run.id))
        }
        // 0.8.2 · Pedido da Helena com etapas prontas: entrega o que existe e explica o que faltou, uma única vez.
        val after = get(run.id)
        if (after != null && after.orchestrated && after.steps.any { it.state == WorkflowStepState.DONE } && after.result == null) {
            put(after.copy(result = composeOrchestrationResult(after, port.library(), port.team())))
            deliver(run.id)
        }
        outcome
    }

    private fun cancelLocked(run: WorkflowRun, reason: String?): WorkflowOutcome {
        val done = run.steps.withIndex().filter { it.value.state == WorkflowStepState.DONE }.map { it.index + 1 }
        val sent = run.steps.withIndex().filter { (i, s) -> run.snapshot.steps[i].kind == WorkflowStepKind.SKILL && run.snapshot.steps[i].external &&
            (s.taskId != null || s.state == WorkflowStepState.DONE) }
        val calls = run.steps.withIndex().filter { (i, s) -> run.snapshot.steps[i].kind == WorkflowStepKind.TOOL &&
            (s.attempts.isNotEmpty() || s.state in setOf(WorkflowStepState.DONE, WorkflowStepState.RUNNING, WorkflowStepState.REPLY, WorkflowStepState.CHECK)) }
        run.steps.forEachIndexed { i, s ->
            if (s.state !in setOf(WorkflowStepState.RUNNING, WorkflowStepState.REPLY, WorkflowStepState.PREPARING)) return@forEachIndexed
            val id = s.skillRunId ?: return@forEachIndexed
            if (run.snapshot.steps[i].kind == WorkflowStepKind.TOOL) port.abortTool(id) else port.cancel(id, run.projectId)
        }
        val explanation = buildString {
            append(reason ?: "Fluxo cancelado por você.")
            append(if (done.isEmpty()) " Nenhuma etapa havia sido concluída." else " Etapa(s) ${done.joinToString()} concluída(s) e mantida(s) em Fluxos.")
            if (sent.isNotEmpty()) append(" A tarefa do escritório da etapa ${sent.joinToString { (it.index + 1).toString() }} continua registrada. " +
                "Se você já enviou o briefing manualmente na aba, esse envio não é desfeito.")
            else if (calls.isEmpty() && run.steps.all { it.attempts.isEmpty() }) append(" Nenhuma chamada registrada.")
            if (calls.isNotEmpty()) append(" Chamada(s) de ferramenta da etapa ${calls.joinToString { (it.index + 1).toString() }} registrada(s) " +
                "para envio ao servidor: uma chamada enviada não é desfeita; uma interrompida pode ter sido executada.")
        }
        put(run.copy(state = WorkflowRunState.CANCELLED, version = run.version + 1, updated = port.now(), pause = null, notice = explanation,
            steps = run.steps.map { if (it.state == WorkflowStepState.DONE) it else it.copy(state = WorkflowStepState.CANCELLED) })
            .logged(port.now(), "Cancelado."))
        return WorkflowOutcome.Ok(explanation, get(run.id))
    }

    // ---- Gatilho por evento ----------------------------------------------------------------------------------

    /**
     * Conclusão de tarefa no mesmo projeto vira uma sugestão pendente, nunca um início. Deduplicação por evento e fluxo;
     * tarefas criadas pelo próprio fluxo não o disparam; na primeira leitura (e após restaurar) tudo vira linha de base.
     */
    suspend fun observeTasks(all: List<DelegationTask>) = lock.withLock {
        if (!loaded) return@withLock
        val done = all.filter { it.state == DelegationState.DONE && it.projectId != null }
        if (!events.baselined) {
            events = WorkflowEvents(true, done.map { it.id }.toSet(), events.handled, events.suggestions)
            store.saveEvents(events)
            return@withLock
        }
        val fresh = done.filter { it.id !in events.seen }
        if (fresh.isEmpty()) return@withLock
        var next = events.copy(seen = events.seen + fresh.map { it.id })
        for (task in fresh) {
            val key = "task:${task.id}"
            for (def in definitions.forProject(task.projectId)) {
                if (!def.enabled || def.trigger != WorkflowTrigger.TASK_DONE || !def.triggerActive) continue
                // Tarefas criadas por qualquer fluxo não disparam fluxos (evita autodisparo e cadeias A → B → A).
                val own = runs.any { r -> r.projectId == task.projectId && r.steps.any { it.taskId == task.id } }
                if (own) continue
                if ("$key|${def.id}" in next.handled || next.suggestions.any { it.event == key && it.definitionId == def.id }) continue
                next = next.copy(suggestions = next.suggestions + WorkflowSuggestion(UUID.randomUUID().toString(), def.id, task.projectId!!, key,
                    "Tarefa concluída: ${task.request.take(80)}", port.now()))
            }
        }
        events = next
        store.saveEvents(events)
    }

    /** Remove a sugestão (aceita ou descartada). Aceitar só abre a prévia; o início continua explícito. */
    suspend fun dismiss(suggestionId: String): WorkflowSuggestion? = lock.withLock {
        val s = events.suggestions.firstOrNull { it.id == suggestionId } ?: return@withLock null
        events = events.copy(suggestions = events.suggestions - s, handled = events.handled + "${s.event}|${s.definitionId}")
        store.saveEvents(events)
        s
    }

    companion object {
        /** ID fixo das prévias em memória: nunca é gravado como execução. */
        const val PreviewRunId = "00000000-0000-4000-8000-000000000078"
    }
}

/** 0.8.0 · Ocorrência de um horário diário: instante e dia (AAAA-MM-DD) no fuso informado. */
internal data class ScheduleOccurrence(val at: Long, val day: String)

/** Ocorrência mais recente do horário [slot] (minutos do dia) que já passou em [now]: hoje, ou ontem se ainda não chegou. */
internal fun latestScheduleOccurrence(now: Long, slot: Int, zone: java.util.TimeZone): ScheduleOccurrence {
    val cal = java.util.Calendar.getInstance(zone).apply {
        timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, slot / 60); set(java.util.Calendar.MINUTE, slot % 60)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }
    if (cal.timeInMillis > now) cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
    val day = "%04d-%02d-%02d".format(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
    return ScheduleOccurrence(cal.timeInMillis, day)
}

/** Título com horário previsto, atraso real e a restrição (só com o app aberto, nunca inicia sozinho). */
internal fun scheduleSuggestionTitle(schedule: String, day: String, delayMinutes: Int, replaced: Int = 0): String = buildString {
    append("Horário $schedule de $day")
    when {
        delayMinutes >= 120 -> append(" · verificado ${delayMinutes / 60} h ${delayMinutes % 60} min depois (app fechado ou atraso do Android)")
        delayMinutes >= 2 -> append(" · verificado $delayMinutes min depois (atraso do Android ou app fechado)")
    }
    if (replaced > 0) append(" · substitui a sugestão anterior não aberta")
}

/** AUD-COD-07 · Mesmo pedido só se o texto integral coincide; acima do limite gravado nunca é tratado como repetido. */
internal fun sameOrchestrationRequest(stored: String, full: String): Boolean =
    full.length <= MaxOrchestrationRequest && stored.length == full.length && normalizedLabel(stored) == normalizedLabel(full)
