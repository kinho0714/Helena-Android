package br.com.helena

// 0.7.4 · Ponte entre o motor de ferramentas (HelenaTools, puro) e o estado real da laCreme no aparelho.
// Monta o retrato de equipe, abas, tarefas, atividades e memória, e realiza efeitos aprovados pelo motor:
// criar tarefa no escritório (que só executa após aprovação) e preparar propostas de memória (que só mudam
// o grafo após revisão).

internal fun teamMembers(candidates: List<WorkerCandidate>, registered: List<Employee>, tabs: List<AccountTab>): List<TeamMember> {
    val labels = tabs.associate { it.id to it.label }
    return candidates.map { c ->
        val caps = c.source.capabilities
        val kind = c.employee.link.kind
        TeamMember(
            id = c.employee.id, name = c.employee.name, kind = kind, provider = c.source.provider,
            enabled = c.employee.enabled, permissions = c.employee.permissions,
            availability = c.status.availability, activity = c.status.activity, detail = c.status.detail,
            specialties = c.employee.specialties,
            tabLabel = if (kind == OfficeKind.WEB) labels[c.employee.link.target] else null,
            canText = candidateCanText(c),
            canMedia = OfficeCapability.MEDIA_WORKFLOW in caps, cost = c.possiblyPaid,
            registered = registered.any { it.id == c.employee.id }
        )
    }
}

/** 0.7.6 · Mesma regra de texto para o escritório, o chat e o roteamento (074-04). */
internal fun candidateCanText(c: WorkerCandidate): Boolean {
    val caps = c.source.capabilities
    return if (c.employee.link.kind == OfficeKind.WEB) OfficeCapability.WEB_CONVERSATION in caps else OfficeCapability.TEXT in caps && c.allowsApi
}

/** Atividade das tarefas do escritório sobre o estado observado, como o painel do escritório já mostrava. */
internal fun withTaskActivity(candidates: List<WorkerCandidate>, tasks: List<DelegationTask>): List<WorkerCandidate> = candidates.map { c ->
    val activity = delegationActivity(tasks, c.employee.id)
    if (c.status.activity == OfficeActivity.IDLE && activity != OfficeActivity.IDLE) c.copy(status = c.status.copy(activity = activity)) else c
}

/** Funcionários cadastrados prontos para texto. Título, lista e contagem saem deste mesmo conjunto. */
internal fun readyEmployeeIds(members: List<TeamMember>): Set<String> = members.filter { it.registered && it.ready }.map(TeamMember::id).toSet()

internal fun buildToolWorld(
    workspace: Workspace, browser: AccountBrowser, chat: HelenaChat, media: ImageVideoWorkflow,
    queue: HelenaOrchestrator, brain: BrainStore
): ToolWorld {
    val projectId=chat.project?.id
    val employees = workspace.employees()
    val tabs = workspace.tabs()
    val candidates = withTaskActivity(delegationCandidates(employees, tabs, browser, chat, media, queue.tasks), queue.tasks)
    return ToolWorld(
        team = teamMembers(candidates, employees, tabs),
        tabs = tabs.map { tab ->
            TabInfo(tab.id, tab.label, tab.provider.title, (browser.checkedSession(tab.id) ?: TabSession.UNKNOWN).label,
                employees.firstOrNull { it.link.kind == OfficeKind.WEB && it.link.target == tab.id }?.name)
        },
        tasks = tasksInSpace(queue.tasks,chat.project?.id),
        activities = chat.activities.records.filter { chat.project==null || it.id.startsWith("chat-api:${chat.project?.id}:") }.map { record ->
            val stalled = stalledNotice(record, System.currentTimeMillis())
            ActivityInfo(record.id, record.title, record.status, stalled?.let { "${record.detail} · $it" } ?: record.detail)
        },
        memory = { query -> brain.recall(query, projectId) }
    )
}

/** Nomes pelos quais o usuário pode citar funcionários e abas num pedido. */
internal fun knownWorkerNames(world: ToolWorld): List<String> =
    (world.team.flatMap(::memberAliases) + world.tabs.map(TabInfo::label)).filter { it.isNotBlank() }.distinct()

/** Delegação explícita: o verbo "delegue/encaminhe" indica intenção mesmo quando o nome não é reconhecido. */
internal fun explicitDelegation(prompt: String) =
    Regex("""^(?:helena[,:! ]+)?(?:delegue|encaminhe|/equipe)\b""").containsMatchIn(normalizedLabel(prompt))

/** Realiza o efeito permitido pelo motor (plano ou proposta, nunca execução sem aprovação) e devolve o resultado final. */
internal suspend fun applyToolEffect(
    result: ToolResult, chat: HelenaChat, queue: HelenaOrchestrator, brain: BrainStore, candidates: () -> List<WorkerCandidate>
): ToolResult = when (val effect = result.effect) {
    is ToolEffect.CreateTask -> {
        var created: String? = null
        queue.add(effect.request, chat.project?.id, candidates(), effect.employeeId, announce = false) { created = it }
        if (created == null) result.copy(outcome = ToolOutcome.FAILED,
            text = queue.error ?: "O escritório está ocupado ou carregando. Tente novamente em instantes.")
        else result
    }
    is ToolEffect.ProposeMemory -> {
        val message = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { brain.reviewCommand(MemoryIntent("memorize", effect.content), null, effect.content, chat.project?.id) }
                .getOrElse { it.message ?: "A proposta não pôde ser preparada." }
        }
        result.copy(text = message)
    }
    ToolEffect.Reorganize -> {
        val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { brain.reorganize() } }
        report.fold({ result.copy(text = reorganizeMessage(it)) },
            { result.copy(outcome = ToolOutcome.FAILED, text = it.message ?: "A reorganização não pôde ser concluída.") })
    }
    null -> result
}

internal fun reorganizeMessage(report: ReorganizeReport): String = "**Reorganização da memória**\n\n" + report.summary() +
    report.orphans.take(8).takeIf { it.isNotEmpty() }?.joinToString("\n", "\n\nSem relação:\n") { "- ${it.title} · ${it.kind.title}" }.orEmpty() +
    "\n\nNada foi alterado: aprove ou descarte cada relação em Memória → Revisão."

/** Executa a ferramenta pedida em linguagem natural, aplica o efeito e registra na conversa com o rótulo da ferramenta. */
internal suspend fun runToolRequest(
    prompt: String, call: ToolCall, world: ToolWorld, chat: HelenaChat, queue: HelenaOrchestrator,
    brain: BrainStore, candidates: () -> List<WorkerCandidate>
) {
    val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { executeTool(call, world) }
    chat.recordToolResult(prompt, applyToolEffect(result, chat, queue, brain, candidates))
}
