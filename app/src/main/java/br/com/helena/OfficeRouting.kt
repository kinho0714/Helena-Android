package br.com.helena

// Interpretação de pedidos dirigidos à equipe (texto puro, sem navegador nem chat), separada para teste JVM.

private val officePrefix = Regex("""^\s*(/equipe\b|delegue\s+(?:para|à|a)\s+(?:a\s+)?equipe\b)[\s,:-]*""", RegexOption.IGNORE_CASE)

internal fun delegatedRequest(prompt: String): String? = officePrefix.find(prompt)?.let {
    prompt.substring(it.range.last + 1).trim()
}

internal fun delegationActivity(tasks: List<DelegationTask>, employeeId: String): OfficeActivity {
    val states = tasks.filter { it.current?.route?.employeeId == employeeId }.map(DelegationTask::state)
    return when {
        DelegationState.RUNNING in states -> OfficeActivity.WORKING
        states.any { it in setOf(DelegationState.MANUAL, DelegationState.PAUSED) } -> OfficeActivity.WAITING
        else -> OfficeActivity.IDLE
    }
}

private val useOffice = Regex("""^(?:helena[,: ]+)?(?:use|utilize)\s+(?:(?:o|a)\s+)?(.+?)\s+(?:para|pra)\s+(.+)$""", RegexOption.IGNORE_CASE)
private val directOffice = Regex(
    """^(?:helena[,: ]+)?(?:peça|peca|pergunte|solicite|delegue|encaminhe|mande|envie)\s+(?:isso\s+)?(?:para|pro|pra|ao|à|a)\s+(.+?)(?:\s+(?:para|pra)\s+|[,:]\s*|\s+que\s+)\s*(.+)$""",
    RegexOption.IGNORE_CASE
)

internal data class DirectedOfficeRequest(val target: String, val task: String)

internal fun directOfficeRequest(text: String): DirectedOfficeRequest? =
    (directOffice.matchEntire(text.trim()) ?: useOffice.matchEntire(text.trim()))?.let { DirectedOfficeRequest(normalizedLabel(it.groupValues[1]), it.groupValues[2].trim()) }

internal fun routeMatchesName(route: WorkerRoute, name: String): Boolean {
    val aliases = listOfNotNull(route.name, route.link.target.takeIf { route.link.kind == OfficeKind.API }
        ?.let { value -> Engine.entries.find { it.name == value }?.title })
    return normalizedLabel(route.employeeId) == name || aliases.any { sameOfficeName(it, name) }
}

internal fun localOfficeChoice(raw: String, candidates: List<WorkerRoute>): WorkerRoute? {
    val json = runCatching { strictJsonObject(raw) }.getOrNull() ?: return null
    val value = json.opt("funcionario")
    if (json.length() != 1 || value !is Int) return null
    return candidates.getOrNull(value - 1)
}

// 0.8.4.1 · 004/005 · "Crie uma tarefa para X": registro local com prévia editável (Tarefas), sem modelo e sem
// execução externa. A execução continua sendo um passo separado dentro da tarefa.
private val simpleTask = Regex(
    """^(?:helena[,: ]+)?(?:por\s+favor[,]?\s+)?(?:crie|criar|cria|registre|registrar|abra|abrir|adicione|adicionar|anote|anotar)\s+(?:uma\s+|a\s+|nova\s+|uma\s+nova\s+)?tarefa(?:\s+nova)?\s*(?:para|pra|de|:|-|,)?\s*(.+?)[.!]?$""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)

internal fun simpleTaskRequest(prompt: String): String? =
    simpleTask.matchEntire(prompt.trim())?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 3 }
        ?.replaceFirstChar { it.uppercase() }

/** Tarefa ainda aberta, no mesmo projeto, com o mesmo pedido: abrir a existente em vez de duplicar (retomada/toque duplo). */
internal fun existingOpenTask(tasks: List<DelegationTask>, projectId: String?, request: String): DelegationTask? {
    val key = normalizedLabel(request)
    return tasks.lastOrNull { it.projectId == projectId && !it.cancelled && it.state != DelegationState.DONE && normalizedLabel(it.request) == key }
}
