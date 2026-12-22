package br.com.helena

import org.json.JSONObject

/** A sessão e o destino podem mudar. Projeto, perfil, servidor vinculado e tarefa não. */
internal data class R4CodexReceipt(val project: String, val profile: String, val server: String, val task: String) {
    fun query(ch: CodexChannel, tool: McpTool?): JSONObject? {
        val destination = ch.destino ?: return null
        if (!ch.usable || ch.projectId != project || ch.profile != profile || ch.status?.profile != profile ||
            ch.serverId != server || !CodexTaskId.matches(task) || !CodexDestinoPattern.matches(destination) ||
            !destination.startsWith("$project-") || (ch.instance != null && ch.instance != "manual" && destination != "$project-${ch.instance}") ||
            tool == null || tool.name != "recuperar" || tool.readOnly != true || tool.destructive != false ||
            tool.openWorld != false || tool.support.issue != null) return null
        return runCatching {
            val schema = JSONObject(tool.inputSchema)
            val props = schema.getJSONObject("properties")
            val dest = props.getJSONObject("destino")
            val only = dest.getJSONArray("enum")
            require(props.length() == 2 && only.length() == 1 && only.getString(0) == destination &&
                dest.getString("type") == "string" && props.getJSONObject("tarefa").getString("type") == "string")
            JSONObject().put("destino", destination).put("tarefa", task)
        }.getOrNull()
    }

    fun read(result: McpToolResult): Answer? {
        val data = result.structured ?: return null
        if (result.isError || result.omitted != 0 || data.opt("tarefa") != task) return null
        val text = bridgeFinalText(result)?.takeUnless { containsCredential(it) } ?: return null
        return when {
            data.opt("situacao") == "concluido" && data.opt("pronto") == true -> Answer(text, true)
            data.opt("situacao") == "incerto" && data.opt("pronto") == false -> Answer(text, false)
            else -> null
        }
    }
    data class Answer(val text: String, val confirmed: Boolean)
}

internal data class R4CodexStamp(val channel: CodexChannel, val session: String, val at: Long) {
    fun fresh(ch: CodexChannel, current: String?, now: Long) =
        ch == channel && current == session && now - at in 0L until 30_000L
}

// Só os dois formatos que o motor persiste para BUSY de admissão/quarentena da R3.
internal fun r4Busy(issue: String?) = issue?.matches(Regex(
    """^(?:A ferramenta iniciar respondeu com erro|A ponte não confirmou resposta para [^:]+): HELENA:BUSY indisponivel\b.*""",
    RegexOption.DOT_MATCHES_ALL)) == true

internal fun r4Recent(status: CodexStatus, now: Long) = runCatching {
    now - java.time.Instant.parse(status.observedAt).toEpochMilli() in 0L until 30_000L
}.getOrDefault(false)

internal fun r4ProbeIssue(code: Int?) = when (code) {
    null -> "Serviço do perfil inacessível. Confira o processo e o endereço no Termux."
    401,403 -> "O endereço recusou a autenticação da ponte. Confira o pareamento."
    200 -> "A resposta não comprovou a identidade do perfil, projeto e instância."
    else -> "Resposta HTTP $code na descoberta. Confira endereço e compatibilidade do serviço."
}

internal enum class R4CodexInventory { AI, PROJECTS, TASKS }

internal fun r4Inventory(text: String): R4CodexInventory? {
    val t = normalizedLabel(text).removePrefix("helena").trimStart(' ', ',').trimEnd('.', '?', '!')
    if (codexAsk(text) != null || t.startsWith("@") || Regex("""\b(envie|mande|peca|delegue|gere|crie|escreva|abra|compare|resuma|explique|execute|pesquise|busque|apague)\b""").containsMatchIn(t)) return null
    if (asksExecutors(text)) return R4CodexInventory.AI
    if (!Regex("""^(quais|quant[oa]s|liste|listar|mostr[ae]|me (mostr[ae]|diga)|que|tenho|temos|inventario|minh[ao]s|projetos|tarefas|ias)\b""").containsMatchIn(t)) return null
    return when {
        Regex("""\b(ias|inteligencias artificiais|modelos de ia)\b""").containsMatchIn(t) -> R4CodexInventory.AI
        Regex("""\btarefas\b""").containsMatchIn(t) -> R4CodexInventory.TASKS
        Regex("""\bprojetos\b""").containsMatchIn(t) -> R4CodexInventory.PROJECTS
        else -> null
    }
}

/** Um único destino transitório. Consumir antes de validar o texto, inclusive nas recusas. */
internal class R4CodexSelection {
    private val value = androidx.compose.runtime.mutableStateOf<Triple<String,String?,String>?>(null)
    fun select(project: String, thread: String?, profile: String?) {
        value.value = profile?.let { Triple(project,thread,it) }
    }
    fun clear() { value.value = null }
    fun peek(project: String?, thread: String?) = value.value?.takeIf { it.first == project && it.second == thread }?.third
    fun take(project: String?, thread: String?, text: String): CodexAsk? {
        val profile = peek(project,thread)
        clear()
        return codexAsk(text) ?: profile?.let { CodexAsk(it,text) }
    }
}

/**
 * Transição pura para o integrador aplicar dentro do lock de WorkflowEngine.
 * Nunca grava o store por fora. A revisão continua separada do recibo da primeira etapa.
 */
internal fun WorkflowRun.r4Recovered(receipt: R4CodexReceipt, expected: WorkflowRun,
    result: McpToolResult, now: Long): WorkflowRun? {
    if (this != expected || !orchestrated || state != WorkflowRunState.CHECK || planPending ||
        projectId != receipt.project || snapshot.projectId != projectId || follow?.profile != receipt.profile ||
        follow.tarefa != receipt.task || follow.call != null || steps.isEmpty() || !codexStage ||
        snapshot.steps.first().tool?.serverId != receipt.server) return null
    val step = steps.first()
    if (step.attempts.isEmpty() || step.inputs["tarefa"] != receipt.task || step.state != WorkflowStepState.CHECK ||
        receipt.read(result)?.confirmed != true) return null
    val done = step.copy(state = WorkflowStepState.DONE, outputs = result.outputs(), issue = null,
        failure = null, retryAt = null, updated = now)
    val review = steps.size > 1
    return copy(steps = listOf(done) + steps.drop(1), version = version + 1, updated = now, follow = null,
        state = if (review) WorkflowRunState.PAUSED else WorkflowRunState.RUNNING,
        pause = if (review) "Resposta recuperada. Confira as etapas seguintes antes de continuar." else null,
        log = (log + WorkflowLog(now,"Resposta recuperada pela ponte, sem reenvio.")).takeLast(30))
}

internal fun McpToolResult.busyMarker(task: String): String? =
    if (isError && helenaErrorCode(text) == "BUSY" && structured?.opt("tarefa") == task &&
        structured.opt("situacao") == "indisponivel" && structured.opt("pronto") == false) "bridge-busy" else null
