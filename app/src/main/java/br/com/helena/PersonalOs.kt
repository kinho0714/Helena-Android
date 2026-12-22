package br.com.helena

import java.util.Calendar
import java.util.TimeZone

// 0.8.0 · Personal OS: camada de continuidade sobre o que já existe. Nada aqui executa, envia ou cria registros:
// o núcleo só lê projetos, conversas, tarefas do escritório, execuções de fluxos e de skills, propostas da CLI e
// sugestões, e devolve itens que apontam para o registro real pelo ID. O mesmo ID aparece em Hoje, Escritório, chat,
// Terminal e Workspace. Puro (sem Android) para ser testado com conjuntos de dados diferentes.

/** Tipo do registro de destino. A chave é gravada nas fontes do chat. */
internal enum class OsRefKind(val key: String, val title: String) {
    PROJECT("projeto", "Projeto"), THREAD("conversa", "Conversa"), TASK("tarefa", "Tarefa"), FLOW("fluxo", "Fluxo"),
    SKILL("skill", "Skill"), PROPOSAL("proposta", "Proposta da CLI"), SUGGESTION("sugestao", "Sugestão de fluxo");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

/** Ponteiro para o registro real. [projectId] nulo = contexto geral. */
internal data class OsRef(val kind: OsRefKind, val id: String, val projectId: String?, val threadId: String? = null, val extra: String? = null) {
    fun encode(): String = listOf(kind.key, id, projectId ?: "", threadId ?: "", extra ?: "").joinToString("|")
    companion object {
        fun decode(raw: String?): OsRef? {
            val parts = raw?.split('|') ?: return null
            if (parts.size != 5) return null
            val kind = OsRefKind.of(parts[0]) ?: return null
            if (!osIdOk(kind, parts[1]) || parts[2].isNotEmpty() && !isUuid(parts[2])) return null
            return OsRef(kind, parts[1], parts[2].ifEmpty { null }, parts[3].ifEmpty { null }, parts[4].ifEmpty { null })
        }
    }
}

internal fun isUuid(value: String) = runCatching { java.util.UUID.fromString(value).toString() == value }.getOrDefault(false)

/** IDs aceitos por tipo: UUID, exceto a conversa legada e os IDs de fluxo salvos (sugestões). */
internal fun osIdOk(kind: OsRefKind, id: String) = when (kind) {
    OsRefKind.THREAD -> id == LegacyHelenaThread || isUuid(id)
    else -> isUuid(id)
}

/** Ordem de Hoje: primeiro o que exige você, depois o que anda sozinho, depois o histórico. */
internal enum class OsItemKind(val title: String, val needsUser: Boolean) {
    CHECK("Conferência necessária", true),
    APPROVAL("Aguardando sua aprovação", true),
    MANUAL("Aguardando você", true),
    PROPOSAL("Proposta da CLI", true),
    FAILED("Parou com erro", true),
    INTERRUPTED("Interrompido", true),
    SUGGESTION("Sugestão de fluxo", true),
    WAITING("Aguardando retorno", false),
    RUNNING("Em andamento", false),
    RESULT("Resultado recente", false),
    CONVERSATION("Conversa recente", false)
}

internal data class OsItem(
    val ref: OsRef,
    val kind: OsItemKind,
    val title: String,
    /** Estado do registro, com o mesmo texto das outras telas. */
    val status: String,
    val detail: String?,
    val origin: String,
    val at: Long
) {
    val key get() = ref.kind.key + ":" + ref.id
}

internal data class OsProject(val id: String, val title: String, val summary: String = "", val next: String = "")
internal data class OsThread(val projectId: String?, val id: String, val title: String, val updated: Long?, val archived: Boolean = false)

internal data class OsInput(
    val now: Long,
    val projects: List<OsProject>,
    val threads: List<OsThread> = emptyList(),
    val tasks: List<DelegationTask> = emptyList(),
    val taskThread: (String) -> String? = { null },
    val flows: List<WorkflowRun> = emptyList(),
    val skills: List<SkillRun> = emptyList(),
    val suggestions: List<WorkflowSuggestion> = emptyList(),
    val flowNames: Map<String, String> = emptyMap(),
    val proposals: List<BridgeProposal> = emptyList()
)

internal const val OsGeneralTitle = "Geral"
private const val OsRecentWindow = 7L * 24 * 3600_000
private const val OsMaxList = 8

/** Itens de todos os espaços. Cada item leva a origem; filtrar por projeto nunca mistura conteúdo. */
internal fun personalOsItems(input: OsInput): List<OsItem> {
    val titles = input.projects.associate { it.id to it.title }
    fun origin(projectId: String?) = if (projectId == null) OsGeneralTitle else titles[projectId] ?: "Projeto removido"
    val known = { projectId: String? -> projectId == null || projectId in titles }
    val items = mutableListOf<OsItem>()

    // Fluxos: o fluxo é o registro de topo. Execuções de skill e tarefas criadas por ele não aparecem em duplicidade.
    val flowTasks = input.flows.flatMap { r -> r.steps.mapNotNull { it.taskId } }.toSet()
    val flowSkillRuns = input.flows.flatMap { r -> r.steps.flatMap { s -> s.attempts + listOfNotNull(s.skillRunId) } }.toSet()
    for (r in input.flows) {
        if (!known(r.projectId)) continue
        val kind = when (r.state) {
            WorkflowRunState.CHECK -> OsItemKind.CHECK
            WorkflowRunState.APPROVAL -> OsItemKind.APPROVAL
            WorkflowRunState.FAILED -> OsItemKind.FAILED
            WorkflowRunState.PAUSED -> OsItemKind.INTERRUPTED
            // Esperando uma tarefa do escritório: o fluxo herda o que a tarefa pede (plano a aprovar, envio manual,
            // conferência de envio incerto, falha). Um único item, o fluxo, com o mesmo ID nas outras telas.
            WorkflowRunState.REPLY -> linkedTaskKind(r, input.tasks) ?: OsItemKind.WAITING
            WorkflowRunState.RUNNING -> OsItemKind.RUNNING
            WorkflowRunState.DONE -> if (input.now - r.updated <= OsRecentWindow) OsItemKind.RESULT else null
            WorkflowRunState.CANCELLED -> null
        } ?: continue
        val step = r.currentIndex.takeIf { it >= 0 && r.state.open }
        val linked = step?.let { r.steps[it].taskId }?.let { id -> input.tasks.firstOrNull { it.id == id } }
        val detail = listOfNotNull(
            step?.let { "Etapa ${it + 1}: ${r.steps[it].state.title}" },
            linked?.let { t -> "Tarefa: ${t.state.title}" + (t.current?.route?.name?.let { " com $it" } ?: "") },
            (r.pause ?: r.notice)?.take(160)
        ).joinToString(" · ").ifBlank { null }
        items += OsItem(OsRef(OsRefKind.FLOW, r.id, r.projectId, r.thread), kind, "Fluxo “${r.name}”",
            "${r.state.title} · ${r.progress}", detail, origin(r.projectId), r.updated)
    }
    for (t in input.tasks) {
        if (t.id in flowTasks || !known(t.projectId)) continue
        val last = t.history.lastOrNull()?.at ?: t.created
        val kind = when (t.state) {
            DelegationState.MANUAL -> if (t.current?.attempt == Attempt.UNCERTAIN) OsItemKind.CHECK else OsItemKind.MANUAL
            DelegationState.PLANNING -> OsItemKind.APPROVAL
            DelegationState.FAILED -> OsItemKind.FAILED
            DelegationState.PAUSED -> OsItemKind.INTERRUPTED
            DelegationState.RUNNING, DelegationState.QUEUED, DelegationState.DEPENDENCY -> OsItemKind.RUNNING
            DelegationState.DONE -> if (input.now - last <= OsRecentWindow) OsItemKind.RESULT else null
            DelegationState.CANCELLED -> null
        } ?: continue
        val stage = t.current
        items += OsItem(OsRef(OsRefKind.TASK, t.id, t.projectId, input.taskThread(t.id)), kind,
            "Tarefa “${t.request.lineSequence().first().take(70)}”", t.state.title,
            stage?.route?.name?.let { "Com $it" + (stage.issue?.let { i -> " · ${i.take(120)}" } ?: "") }, origin(t.projectId), last)
    }
    for (s in input.skills) {
        if (s.id in flowSkillRuns || s.workflow != null || !known(s.projectId) || s.taskId != null && s.taskId in input.tasks.map { it.id }) continue
        val kind = when (s.state) {
            SkillRunState.PREPARED -> OsItemKind.APPROVAL
            SkillRunState.RUNNING -> OsItemKind.RUNNING
            SkillRunState.WAITING -> OsItemKind.WAITING
            SkillRunState.FAILED -> OsItemKind.FAILED
            SkillRunState.INTERRUPTED -> OsItemKind.INTERRUPTED
            SkillRunState.DONE -> if (input.now - s.updated <= OsRecentWindow) OsItemKind.RESULT else null
            SkillRunState.CANCELLED -> null
        } ?: continue
        items += OsItem(OsRef(OsRefKind.SKILL, s.id, s.projectId, s.thread), kind, "Skill “${s.skillName}”", s.state.title,
            s.issue?.take(160), origin(s.projectId), s.updated)
    }
    for (p in input.proposals) {
        if (p.state != ProposalState.PENDING || !known(p.projectId)) continue
        items += OsItem(OsRef(OsRefKind.PROPOSAL, p.id, p.projectId), OsItemKind.PROPOSAL,
            "CLI propõe “${input.flowNames[p.definitionId] ?: p.definitionId}”", p.state.title, p.note.takeIf { it.isNotBlank() }?.let { "Nota (dado): ${it.take(120)}" },
            origin(p.projectId), p.created)
    }
    for (s in input.suggestions) {
        if (!known(s.projectId) || s.definitionId !in input.flowNames) continue
        items += OsItem(OsRef(OsRefKind.SUGGESTION, s.id, s.projectId, extra = s.definitionId), OsItemKind.SUGGESTION,
            "Sugestão: “${input.flowNames.getValue(s.definitionId)}”", "Só abre a prévia", s.title.take(160), origin(s.projectId), s.created)
    }
    for (c in input.threads) {
        if (c.archived || !known(c.projectId)) continue
        items += OsItem(OsRef(OsRefKind.THREAD, c.id, c.projectId, c.id), OsItemKind.CONVERSATION, "Conversa “${c.title}”",
            "Conversa", null, origin(c.projectId), c.updated ?: 0)
    }
    return items.sortedWith(compareBy<OsItem> { it.kind.ordinal }.thenByDescending { it.at })
}

private fun linkedTaskKind(run: WorkflowRun, tasks: List<DelegationTask>): OsItemKind? {
    val task = run.steps.filter { it.state == WorkflowStepState.REPLY }.firstNotNullOfOrNull { s -> tasks.firstOrNull { it.id == s.taskId } } ?: return null
    return when (task.state) {
        DelegationState.MANUAL -> if (task.current?.attempt == Attempt.UNCERTAIN) OsItemKind.CHECK else OsItemKind.MANUAL
        DelegationState.PLANNING -> OsItemKind.APPROVAL
        DelegationState.FAILED -> OsItemKind.FAILED
        DelegationState.PAUSED -> OsItemKind.INTERRUPTED
        else -> null
    }
}

internal data class OsToday(
    val projectId: String?,
    val title: String,
    val needs: List<OsItem>,
    val active: List<OsItem>,
    val results: List<OsItem>,
    val conversations: List<OsItem>,
    val next: String?,
    val summary: String?
) {
    val empty get() = needs.isEmpty() && active.isEmpty() && results.isEmpty() && conversations.isEmpty() && next.isNullOrBlank()
}

/** Hoje para um projeto (só itens dele) ou para o geral (todos os espaços, cada item com a origem). */
internal fun personalOsToday(input: OsInput, projectId: String?): OsToday {
    val all = personalOsItems(input)
    val scoped = if (projectId == null) all else all.filter { it.ref.projectId == projectId }
    // No geral, conversas são só as do contexto geral; as de projetos ficam no próprio projeto.
    val conversations = scoped.filter { it.kind == OsItemKind.CONVERSATION && (projectId != null || it.ref.projectId == null) }
        .sortedByDescending { it.at }.take(3)
    val project = input.projects.firstOrNull { it.id == projectId }
    return OsToday(projectId, project?.title ?: OsGeneralTitle,
        scoped.filter { it.kind.needsUser }.take(OsMaxList),
        scoped.filter { it.kind == OsItemKind.RUNNING || it.kind == OsItemKind.WAITING }.take(OsMaxList),
        scoped.filter { it.kind == OsItemKind.RESULT }.sortedByDescending { it.at }.take(5),
        conversations, project?.next?.takeIf { it.isNotBlank() }, project?.summary?.takeIf { it.isNotBlank() })
}

// ---- Perguntas da Helena ------------------------------------------------------------------------------------------

internal enum class OsQuestion { WHERE, NEEDS, NEXT }

internal data class OsAsk(val question: OsQuestion, val mention: String?)

private val WhereCue = Regex("""^(?:onde|em que ponto|ate onde) (?:eu )?(?:parei|paramos|estava|estavamos|fiquei|ficamos)\b(?:\s+(?:em|no|na|com|do|da)\s+(.+))?$""")
private val NeedsCue = Regex("""^o que (?:precisa|depende|espera|aguarda) (?:de mim|da minha (?:acao|aprovacao|decisao))\b(?:\s+(?:em|no|na)\s+(.+))?$|^(?:o que esta|o que ta) (?:esperando|aguardando) (?:por mim|voce|eu)\b(?:\s+(?:em|no|na)\s+(.+))?$|^(?:tem|ha) algo (?:esperando|aguardando|pendente) (?:por mim|de mim|pra mim)\b(?:\s+(?:em|no|na)\s+(.+))?$|^(?:quais sao )?(?:minhas|as minhas) pendencias\b(?:\s+(?:em|no|na)\s+(.+))?$""")
private val NextCue = Regex("""^(?:qual (?:e |eh )?(?:o )?|e o |o )?proximo passo\b(?:\s+(?:em|no|na|do|da|para|pra)\s+(.+))?$|^o que (?:eu )?(?:faco|devo fazer) agora\b(?:\s+(?:em|no|na)\s+(.+))?$""")

/** Reconhece as três perguntas de continuidade. Outras perguntas seguem para memória ou provedores como antes. */
internal fun personalQuestion(text: String): OsAsk? {
    val t = normalizedLabel(text).replace(Regex("""^helena[,:! ]+"""), "").replace(Regex("""[?.!]+$"""), "").replace(Regex("""\s+"""), " ").trim()
    if (t.length > 120) return null
    fun capture(m: MatchResult) = m.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim()?.removePrefix("projeto ")?.trim()
    WhereCue.matchEntire(t)?.let { return OsAsk(OsQuestion.WHERE, capture(it)) }
    NeedsCue.matchEntire(t)?.let { return OsAsk(OsQuestion.NEEDS, capture(it)) }
    NextCue.matchEntire(t)?.let { return OsAsk(OsQuestion.NEXT, capture(it)) }
    return null
}

internal sealed interface OsTarget {
    data class Project(val project: OsProject) : OsTarget
    data object General : OsTarget
    data class Choose(val options: List<OsProject>, val reason: String) : OsTarget
    data class Missing(val name: String) : OsTarget
}

/** Resolve o espaço citado. "Aurora" não pega "Aurora II": nome exato vence; prefixo só quando é único. */
internal fun resolveOsTarget(mention: String?, projects: List<OsProject>, activeId: String?): OsTarget {
    if (mention.isNullOrBlank()) return projects.firstOrNull { it.id == activeId }?.let { OsTarget.Project(it) } ?: OsTarget.General
    val m = normalizedLabel(mention)
    if (m in setOf("geral", "contexto geral", "tudo", "todos os projetos")) return OsTarget.General
    projects.filter { normalizedLabel(it.title) == m }.let { if (it.size == 1) return OsTarget.Project(it.single()) else if (it.size > 1) return OsTarget.Choose(it, "Há mais de um espaço chamado “$mention”.") }
    val partial = projects.filter { normalizedLabel(it.title).startsWith(m) || normalizedLabel(it.title).contains(" $m") }
    return when (partial.size) {
        0 -> OsTarget.Missing(mention)
        1 -> OsTarget.Project(partial.single())
        else -> OsTarget.Choose(partial, "“$mention” combina com ${partial.size} espaços.")
    }
}

internal data class OsAnswer(val text: String, val sources: List<OsItem>, val choices: List<OsProject> = emptyList())

internal fun osAgo(now: Long, at: Long, zone: TimeZone = TimeZone.getDefault()): String {
    if (at <= 0) return "sem horário registrado"
    val minutes = (now - at) / 60_000
    return when {
        minutes < 1 -> "agora há pouco"
        minutes < 60 -> "há $minutes min"
        minutes < 24 * 60 -> "há ${minutes / 60} h"
        else -> Calendar.getInstance(zone).apply { timeInMillis = at }.let { "em %02d/%02d".format(it.get(Calendar.DAY_OF_MONTH), it.get(Calendar.MONTH) + 1) }
    }
}

private fun line(item: OsItem, now: Long, origin: Boolean) =
    "- ${item.title} · **${item.status}**" + (item.detail?.let { " · $it" } ?: "") + " · ${osAgo(now, item.at)}" + if (origin) " · _${item.origin}_" else ""

/**
 * Resposta local, sem provedor: fatos registrados primeiro, sugestões separadas e marcadas como regra da laCreme.
 * Nunca inventa progresso: sem registro, diz que não há e como começar.
 */
internal fun personalAnswer(ask: OsAsk, input: OsInput, activeId: String?): OsAnswer {
    val target = resolveOsTarget(ask.mention, input.projects, activeId)
    val now = input.now
    when (target) {
        is OsTarget.Missing -> return OsAnswer("Não encontrei um espaço chamado “${ask.mention}”. Nada foi inventado. " +
            "Escolha um dos espaços abaixo ou pergunte à memória (ex.: “o que sabemos de ${ask.mention}”).", emptyList(), input.projects.take(6))
        is OsTarget.Choose -> return OsAnswer("${target.reason} Escolha o espaço para eu responder só com os registros dele.", emptyList(), target.options)
        else -> Unit
    }
    val projectId = (target as? OsTarget.Project)?.project?.id
    val today = personalOsToday(input, projectId)
    val general = projectId == null
    // No geral, "onde parei" e "próximo passo" dependem do espaço: com atividade em mais de um, pedimos seleção.
    if (general && ask.question != OsQuestion.NEEDS) {
        val active = personalOsItems(input).filter { it.ref.projectId != null && it.kind != OsItemKind.CONVERSATION }
            .groupBy { it.ref.projectId }.keys.mapNotNull { id -> input.projects.firstOrNull { it.id == id } }
        if (active.size > 1) return OsAnswer("Você tem atividade em ${active.size} espaços. Em qual deles? Cada resposta usa só os registros do espaço escolhido.",
            emptyList(), active)
        if (active.size == 1) return personalAnswer(ask.copy(mention = active.single().title), input, null)
    }
    val scope = if (general) "no contexto geral" else "em ${today.title}"
    val sources = mutableListOf<OsItem>()
    val text = buildString {
        when (ask.question) {
            OsQuestion.WHERE -> {
                val facts = (today.needs + today.active + today.results).filter { it.kind != OsItemKind.SUGGESTION }.sortedByDescending { it.at }.take(5)
                val lastChat = today.conversations.firstOrNull()
                if (facts.isEmpty() && lastChat == null && today.next == null) {
                    append("Não há registros de trabalho $scope ainda. Nada foi inventado.\n\n")
                    append("Para começar: escreva o primeiro pedido aqui, rode **Resumir projeto** em Workspace → Skills ou use um modelo em Workspace → Fluxos.")
                    return OsAnswer(toString(), emptyList())
                }
                append("**Registrado $scope**\n")
                lastChat?.let { append("- Última conversa: “${it.title.removePrefix("Conversa “").removeSuffix("”")}” · ${osAgo(now, it.at)}\n"); sources += it }
                facts.forEach { append(line(it, now, general) + "\n"); sources += it }
                today.next?.let { append("- Próxima ação registrada no projeto: $it\n") }
                val top = today.needs.firstOrNull()
                if (top != null) append("\n**Sugestão (regra da laCreme, não é registro)**\n- Retomar por “${top.title}”: ${top.kind.title.lowercase()}.\n")
            }
            OsQuestion.NEEDS -> {
                if (today.needs.isEmpty()) {
                    append("Nada está esperando por você $scope agora.")
                    if (today.active.isNotEmpty()) append(" ${today.active.size} item(ns) seguem sozinhos: ${today.active.joinToString { it.title }}.")
                    return OsAnswer(toString(), today.active.take(4))
                }
                append("**Esperando por você $scope** (${today.needs.size})\n")
                today.needs.forEach { append(line(it, now, general) + "\n"); sources += it }
                append("\nToque na fonte para abrir o registro no ponto de retomada. Nada é aprovado ou enviado por esta resposta.")
            }
            OsQuestion.NEXT -> {
                val top = today.needs.firstOrNull()
                append("**Registrado $scope**\n")
                if (top == null && today.next == null && today.active.isEmpty()) append("- Nenhuma pendência e nenhuma próxima ação registrada.\n")
                top?.let { append("- Pendência mais urgente: ${it.title} · **${it.status}** · ${it.kind.title}\n"); sources += it }
                today.next?.let { append("- Próxima ação registrada no projeto: $it\n") }
                today.active.firstOrNull()?.let { append("- Em andamento: ${it.title} · ${it.status}\n"); sources += it }
                append("\n**Sugestão (regra da laCreme, não é registro)**\n")
                append(when {
                    top != null && top.kind == OsItemKind.CHECK -> "- Confira o envio incerto antes de qualquer repetição."
                    top != null -> "- Resolva “${top.title}” primeiro: é o que está parado esperando você."
                    today.next != null -> "- Siga a próxima ação registrada. Se quiser, rode **Revisar pendências** para conferir o que falta."
                    today.active.isNotEmpty() -> "- Aguarde o que está em andamento; nada depende de você agora."
                    else -> "- Comece por **Resumir projeto** (no aparelho) e registre uma próxima ação no resumo do projeto."
                })
            }
        }
    }.trimEnd()
    return OsAnswer(text, sources.distinctBy { it.key }.take(8))
}
