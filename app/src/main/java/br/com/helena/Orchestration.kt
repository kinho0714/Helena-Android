package br.com.helena

import org.json.JSONObject
import java.util.UUID

// 0.8.2 · Motor Central de Orquestração. Regras puras (sem Android), testáveis na JVM.
//
// Um pedido escrito no chat vira um plano temporário executado pelo motor de fluxos (WorkflowEngine), que é a fonte de
// verdade: cada etapa é uma execução do Skills Engine e etapas de funcionário são tarefas da fila do escritório.
// Aqui ficam: intenção (conversa, consulta, execução, acompanhamento), resolução de funcionários por nome ou papel,
// capacidades reais de cada canal, planejador determinístico, validação, prévia compacta, comandos de acompanhamento e
// o texto consolidado entregue na conversa de origem.
//
// Princípios: frase citada e saída de ferramenta nunca são ordens; o plano não ganha permissões; um executor pedido
// explicitamente não é trocado em silêncio; nada pago é chamado sozinho; dados de outro projeto não entram.

internal const val MaxOrchestrationRequest = 1200
internal const val MaxOrchestrationAttempts = 3
internal const val OrchestrationIdPrefix = "plano.p"
/** Tempo sem progresso a partir do qual o acompanhamento destaca a etapa parada (não cancela nada sozinho). */
internal const val OrchestrationStaleMs = 24 * 60 * 60 * 1000L

// ---- Intenção ---------------------------------------------------------------------------------------------------

internal enum class OrqIntent { CONVERSATION, QUERY, EXECUTE, FOLLOW_UP }

internal sealed interface OrqFollow {
    data object Running : OrqFollow
    data object NeedsMe : OrqFollow
    data class Resume(val target: String?) : OrqFollow
    data class Cancel(val target: String?) : OrqFollow
}

/** Remove trechos citados ("…", “…”, «…», `…`): o que está entre aspas é assunto, nunca ordem. */
internal fun withoutQuotes(text: String): String =
    text.replace(Regex("""“[^”]*”|"[^"]*"|«[^»]*»|`[^`]*`|‘[^’]*’"""), " … ")

private fun cleanCommand(text: String): String = normalizedLabel(withoutQuotes(text))
    .replace(Regex("""^(?:ei |oi |ola )?helena[,:! ]+"""), "")
    .replace(Regex("""^(?:por favor|pf|pfv)[,:! ]+"""), "")
    .replace(Regex("""[?!.]+$"""), "").replace(Regex("""\s+"""), " ").trim()

private val RunningCue = Regex("""^(?:o que|oque|que) (?:esta|ta|tá) (?:rodando|em andamento|acontecendo|em execucao)(?: agora)?""" +
    """|^(?:quais|que) (?:tarefas|pedidos|planos|trabalhos) (?:estao |tao )?(?:rodando|em andamento|abertos?|em execucao)""" +
    """|^status (?:dos pedidos|das tarefas|dos planos|da orquestracao)$|^como (?:esta|anda|ta|vai) (?:o|a) (?:pedido|tarefa|plano|revisao|apresentacao|trabalho)\b""")
private val NeedsMeCue = Regex("""^o que (?:falta|resta|depende) (?:de|da) (?:mim|minha parte)|^o que (?:esta )?(?:esperando|aguardando) (?:por )?mim""" +
    """|^o que (?:eu )?(?:preciso|tenho que|tenho de) (?:fazer|aprovar|responder)(?: agora)?$|^(?:tem|ha) algo (?:esperando|aguardando) (?:por )?mim""")
private val ResumeCue = Regex("""^(?:retome|retomar|retoma|continue|continuar|continua|prossiga|prosseguir|siga com|destrave)\b(.*)$""")
private val CancelCue = Regex("""^(?:cancele|cancelar|cancela|interrompa|interromper|aborte|pare)\b(.*)$""")

/** Acompanhamento de pedidos. Só responde quando a frase inteira é um comando curto (nunca uma frase citada). */
internal fun orchestrationFollowUp(text: String): OrqFollow? {
    val t = cleanCommand(text)
    if (t.isEmpty() || t.length > 90) return null
    if (RunningCue.containsMatchIn(t)) return OrqFollow.Running
    if (NeedsMeCue.containsMatchIn(t)) return OrqFollow.NeedsMe
    fun target(rest: String) = rest.replace(Regex("""^(?:o|a|os|as|essa|esse|esta|este|aquela|aquele|com|de novo)\s+"""), "")
        .replace(Regex("""^(?:o|a)\s+"""), "").trim().takeIf { it.isNotEmpty() && it !in setOf("tudo", "isso", "agora") }
    ResumeCue.matchEntire(t)?.let { m ->
        val rest = target(m.groupValues[1].trim())
        // "Continue o texto…" pode ser conversa; só vale com alvo de trabalho ou sem alvo.
        if (rest == null || Regex("""\b(tarefa|pedido|plano|revisao|apresentacao|etapa|trabalho|fluxo|orquestracao|redator|revisor|resumo)\b""").containsMatchIn(rest))
            return OrqFollow.Resume(rest)
    }
    CancelCue.matchEntire(t)?.let { m ->
        val rest = target(m.groupValues[1].trim())
        if (rest == null || Regex("""\b(tarefa|pedido|plano|revisao|apresentacao|etapa|trabalho|fluxo|orquestracao|redator|revisor|resumo)\b""").containsMatchIn(rest))
            return OrqFollow.Cancel(rest)
    }
    return null
}

private val QuestionStart = Regex("""^(?:o que|oque|que|qual|quais|como|por que|porque|quando|onde|quem|sera que|voce acha|vc acha|me explica|explique|o que significa)\b""")
private val ActionVerb = Regex("""\b(?:resum\w*|revis\w*|confir\w*|verifi\w*|entreg\w*|escrev\w*|redij\w*|redig\w*|produz\w*|prepar\w*|mont\w*|faca|faz|fazer|peca|pede|pedir|mande|manda|mandar|encaminh\w*|deleg\w*|solicit\w*|cham\w*|pass\w*|traga|traz|gere|gera|crie|cria|organiz\w*|planej\w*|analis\w*|levant\w*|list\w*)\b""")

/** Pedidos conhecidos, planejados no aparelho sem modelo. */
internal enum class OrqKnownCase { PROJECT_PLAN, TEAM_CHAIN }

private val SummaryCue = Regex("""\b(?:resum\w*|panorama|visao geral|situacao do projeto|como esta o projeto)\b""")
private val PendingCue = Regex("""\b(?:pendent\w*|pendencias?|o que falta|o que ficou|bloquei\w*|em aberto|ficou para tras|tarefas abertas)\b""")
private val PlanCue = Regex("""\b(?:plano curto|plano|proxima acao|proximo passo|proximos passos|o que fazer agora)\b""")

/** Classifica a frase. Perguntas e frases citadas não viram execução; execução exige verbo de ação fora de aspas. */
internal fun classifyOrchestration(text: String, memberMentioned: Boolean): OrqIntent {
    if (orchestrationFollowUp(text) != null) return OrqIntent.FOLLOW_UP
    val t = cleanCommand(text)
    if (t.isBlank()) return OrqIntent.CONVERSATION
    val question = text.trim().endsWith("?") || QuestionStart.containsMatchIn(t)
    val action = ActionVerb.containsMatchIn(t)
    return when {
        question && !Regex("""^(?:voce pode|vc pode|pode|consegue|poderia)\b""").containsMatchIn(t) -> if (action) OrqIntent.QUERY else OrqIntent.CONVERSATION
        action && (memberMentioned || knownCase(text) != null) -> OrqIntent.EXECUTE
        action -> OrqIntent.QUERY
        else -> OrqIntent.CONVERSATION
    }
}

/** Caso conhecido no texto fora de aspas. */
internal fun knownCase(text: String): OrqKnownCase? {
    val t = cleanCommand(text)
    val summary = SummaryCue.containsMatchIn(t)
    val pending = PendingCue.containsMatchIn(t)
    val plan = PlanCue.containsMatchIn(t)
    return when {
        summary && (pending || plan) -> OrqKnownCase.PROJECT_PLAN
        pending && plan -> OrqKnownCase.PROJECT_PLAN
        else -> null
    }
}

// ---- Equipe e canais ---------------------------------------------------------------------------------------------

/** Capacidades reais de cada canal. Um provedor de texto não edita repositórios nem acessa contas. */
internal enum class OrqChannel(val title: String, val automatic: Boolean, val receivesText: Boolean, val readsData: String,
    val producesFile: Boolean, val executesActions: Boolean, val leavesDevice: Boolean) {
    DEVICE("Aparelho (sem modelo)", true, false, "Lê o espaço ativo diretamente", false, false, false),
    LOCAL("Modelo no aparelho", true, true, "Só o texto que a Helena inclui no pedido", false, false, false),
    API("API autorizada", true, true, "Só o texto que a Helena inclui no pedido", false, false, true),
    WEB("Aba assistida", false, true, "Só o texto que você envia na aba", false, false, true);

    companion object {
        fun of(kind: OfficeKind) = when (kind) { OfficeKind.API -> API; OfficeKind.LOCAL -> LOCAL; OfficeKind.WEB -> WEB }
    }
}

/** Situação do funcionário para receber uma etapa de texto. [issue] null = pode receber agora. */
internal fun memberTextIssue(member: TeamMember): String? = when {
    !member.registered -> "${member.name} não está cadastrado na Equipe."
    !member.enabled -> "${member.name} está desativado na Equipe."
    OfficePermission.OFFICE_TEXT !in member.permissions -> "${member.name} não tem a permissão “${OfficePermission.OFFICE_TEXT.title}”."
    !member.canText -> "${member.name} não recebe tarefas de texto por este canal."
    member.cost && !member.assisted -> "${member.name} pode gerar custo. A Helena não chama integrações pagas sozinha; escolha outro ou autorize o custo no Escritório."
    member.availability == OfficeAvailability.UNAVAILABLE && !member.assisted -> "${member.name} está indisponível agora${member.detail?.let { " ($it)" }.orEmpty()}."
    else -> null
}

internal fun memberChannelLabel(member: TeamMember): String = when (member.kind) {
    OfficeKind.API -> "${member.provider} · API, automático"
    OfficeKind.LOCAL -> "${member.provider} · no aparelho, automático"
    OfficeKind.WEB -> "aba ${member.tabLabel ?: member.provider} · você envia e cola a resposta"
}

/** Papéis citados por função. O papel casa com nome ou especialidade do funcionário cadastrado, nunca com um provedor qualquer. */
private val RoleStems = mapOf(
    "redator" to listOf("redat", "redac", "escrit", "escrev", "texto", "copy", "conteud", "autor"),
    "redatora" to listOf("redat", "redac", "escrit", "escrev", "texto", "copy", "conteud", "autor"),
    "revisor" to listOf("revis", "editor", "edicao", "corret", "qualidade"),
    "revisora" to listOf("revis", "editor", "edicao", "corret", "qualidade"),
    "tradutor" to listOf("tradu"), "tradutora" to listOf("tradu"),
    "pesquisador" to listOf("pesquis"), "pesquisadora" to listOf("pesquis"),
    "roteirista" to listOf("roteir"), "analista" to listOf("analis"), "editor" to listOf("editor", "edicao", "revis"),
    "editora" to listOf("editor", "edicao", "revis")
)
internal val OrqRoleWords: Set<String> get() = RoleStems.keys

internal sealed interface OrqMemberMatch {
    data class Found(val member: TeamMember, val byRole: Boolean) : OrqMemberMatch
    data class Ambiguous(val mention: String, val options: List<TeamMember>) : OrqMemberMatch
    data class Missing(val mention: String) : OrqMemberMatch
}

private fun words(value: String) = normalizedLabel(value).split(Regex("""[^a-z0-9]+""")).filter { it.length >= 2 }

/** Nome exato > nome contido > papel por especialidade. Ambiguidade vira seleção; nunca escolhe em silêncio. */
internal fun resolveOrqMember(mention: String, team: List<TeamMember>): OrqMemberMatch {
    val wanted = words(mention).filterNot { it in setOf("o", "a", "do", "da", "de", "nosso", "nossa", "meu", "minha", "funcionario", "funcionaria") }
    if (wanted.isEmpty()) return OrqMemberMatch.Missing(mention)
    val registered = team.filter { it.registered }
    val exact = registered.filter { m -> memberAliases(m).any { words(it) == wanted } }
    if (exact.size == 1) return OrqMemberMatch.Found(exact.single(), false)
    if (exact.size > 1) return OrqMemberMatch.Ambiguous(mention, exact)
    val contained = registered.filter { m -> memberAliases(m).any { a -> words(a).containsAll(wanted) } }
    if (contained.size == 1) return OrqMemberMatch.Found(contained.single(), false)
    if (contained.size > 1) return OrqMemberMatch.Ambiguous(mention, contained)
    val role = wanted.firstOrNull { it in RoleStems } ?: return OrqMemberMatch.Missing(mention)
    val stems = RoleStems.getValue(role)
    val byRole = registered.filter { m -> (words(m.name) + m.specialties.flatMap(::words)).any { w -> stems.any { w.startsWith(it) } } }
    return when {
        byRole.size == 1 -> OrqMemberMatch.Found(byRole.single(), true)
        byRole.size > 1 -> {
            val ready = byRole.filter { memberTextIssue(it) == null }
            if (ready.size == 1) OrqMemberMatch.Found(ready.single(), true) else OrqMemberMatch.Ambiguous(mention, byRole)
        }
        else -> OrqMemberMatch.Missing(mention)
    }
}

// ---- Cadeia de funcionários a partir do texto ---------------------------------------------------------------------

internal data class OrqChainStep(val mention: String, val task: String, val clause: String)

private val ChainSplit = Regex("""(?i)(?:[.;]\s+|\n+|,?\s+(?:e\s+)?(?:depois|em seguida|entao|ai|por fim|no fim|na sequencia)\s*,?\s+)""")
private val DelegateVerb = """(?:peca|pede|pedir|peça|mande|manda|mandar|solicite|encaminhe|delegue|chame|chama|passe|passa|entregue|use|usa|deixe|deixa|faca|faz|bota|coloque|ponha)"""
private val ClauseTarget = Regex("""^(?:helena[,: ]+)?(?:(?:e|depois|em seguida|entao|ai|por fim|no fim|na sequencia|agora)[\s,]+)*$DelegateVerb\s+(?:isso\s+|tudo\s+)?(?:ao|a|à|pro|pra|para o|para a|para|o|a)?\s*([\p{L}0-9][\p{L}0-9 ._-]{0,40}?)\s+(?:para\s+|pra\s+|que\s+|:\s*|,\s*)?(.+)$""")

private val ReturnTail = Regex("""(?i)[,;]?\s*e\s+(?:me\s+)?(?:traga|traz|entregue|entrega|devolva|devolve|mostre|mostra|mande|manda)\b.*$""")

/** Dobra um caractere como [normalizedLabel] (sem acento, minúsculo), mantendo o comprimento para mapear posições. */
private fun foldChar(c: Char): Char = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
    .replace(Regex("""\p{Mn}+"""), "").lowercase(java.util.Locale.ROOT).singleOrNull() ?: c.lowercaseChar()

/**
 * Divide o pedido em etapas dirigidas a funcionários. Cada parte precisa de verbo de delegação e de um destinatário;
 * "me traga a versão revisada" é consolidação da Helena, não etapa. Trechos entre aspas não contam como ordem.
 * A análise usa o texto sem acentos; a tarefa devolvida é o trecho original (com acentos e maiúsculas).
 */
internal fun parseTeamChain(request: String, team: List<TeamMember>): List<OrqChainStep> {
    val names = team.flatMap(::memberAliases).map(::normalizedLabel).filter { it.length >= 2 }.sortedByDescending { it.length }
    val source = withoutQuotes(request)
    val norm = String(CharArray(source.length) { foldChar(source[it]) })
    val cuts = mutableListOf<IntRange>()
    var from = Regex("""^\s*(?:helena[,:! ]+)?""").find(norm)?.range?.last?.plus(1) ?: 0
    for (m in ChainSplit.findAll(norm, from)) { cuts += from until m.range.first; from = m.range.last + 1 }
    cuts += from until norm.length
    val steps = mutableListOf<OrqChainStep>()
    for (range in cuts) {
        var a = range.first; var b = range.last + 1
        while (a < b && norm[a] in " ,.") a++
        while (b > a && norm[b - 1] in " ,.") b--
        if (a >= b) continue
        val part = norm.substring(a, b)
        val m = ClauseTarget.matchEntire(part) ?: continue
        val targetAt = m.groups[1]!!.range.first
        val after = part.substring(targetAt)
        val name = names.firstOrNull { after == it || after.startsWith("$it ") }
        val mention = name ?: after.substringBefore(' ')
        if (name == null && mention !in OrqRoleWords) continue
        var t = targetAt + mention.length
        val lead = Regex("""^\s*(?:(?:para|pra|que)\s+|[:,]\s*)?""").find(part.substring(t))!!.value.length
        t += lead
        var end = part.length
        ReturnTail.find(part, t)?.let { end = it.range.first }
        while (end > t && part[end - 1] in " ,.") end--
        if (end <= t) continue
        val task = source.substring(a + t, a + end).trim()
        if (task.isBlank()) continue
        steps += OrqChainStep(mention, task, source.substring(a, b))
    }
    return steps
}


/** Pedido ao funcionário a partir do trecho: infinitivo/imperativo vira frase; substantivo ganha “Produza”. */
internal fun teamInstruction(task: String, hasPrevious: Boolean): String {
    val t = task.trim().replaceFirstChar { it.uppercase() }
    val verb = Regex("""^(?:[a-z]+(?:ar|er|ir|e|a))\b""", RegexOption.IGNORE_CASE)
    val noun = Regex("""^(?:um|uma|o|a|os|as|uns|umas)\s""", RegexOption.IGNORE_CASE)
    val base = if (noun.containsMatchIn(t) || !verb.containsMatchIn(t)) "Produza ${t.replaceFirstChar { it.lowercase() }}" else t
    val end = if (base.endsWith(".")) base else "$base."
    return if (hasPrevious) "$end Use como base o texto da etapa anterior (enviado como dado) e devolva o texto completo, revisado, seguido de uma lista curta do que mudou."
        else "$end Entregue o texto completo."
}

// ---- Plano -------------------------------------------------------------------------------------------------------

internal data class OrqContext(
    val projectId: String,
    val projectTitle: String,
    val otherProjects: List<String>,
    val team: List<TeamMember>,
    val library: SkillLibraryState,
    val consent: Boolean,
    val now: Long
)

internal sealed interface OrqPlanResult {
    /** Plano pronto. [approval]: precisa de Aprovar no chat (sai do aparelho, ativação pendente ou aba assistida). */
    data class Plan(val definition: WorkflowDefinition, val request: String, val approval: Boolean, val notes: List<String>) : OrqPlanResult
    /** Falta uma informação essencial: uma pergunta objetiva, com opções quando houver. */
    data class Ask(val question: String, val options: List<String> = emptyList()) : OrqPlanResult
    /** Não é um pedido de orquestração: segue o chat normal. */
    data object NotMine : OrqPlanResult
}

internal fun orchestrationDefinitionId(): String = OrchestrationIdPrefix + UUID.randomUUID().toString().replace("-", "").take(8)

internal fun builtinSkill(library: SkillLibraryState, id: String) = library.find(id) ?: BuiltinSkills.first { it.id == id }

private fun planName(request: String): String {
    val t = withoutQuotes(request).replace(Regex("""(?i)^\s*helena[,:! ]+"""), "").replace(Regex("""\s+"""), " ").trim()
    val short = t.take(44).let { if (t.length > 44) it.substringBeforeLast(' ').trimEnd(',', '.') + "…" else it.trimEnd('.') }
    return "Pedido · ${short.replaceFirstChar { it.uppercase() }}".take(MaxWorkflowNameLength).filterNot(Char::isISOControl)
}

/** Plano do exemplo 1: resumo e pendências no aparelho + síntese estruturada local. Zero chamadas externas. */
internal fun projectPlanDefinition(ctx: OrqContext, request: String): WorkflowDefinition {
    val summary = workflowStepFor(builtinSkill(ctx.library, SummarySkillId), SkillExecutor.DEVICE).copy(label = "Resumo do projeto · aparelho")
    val pending = workflowStepFor(builtinSkill(ctx.library, PendingSkillId), SkillExecutor.DEVICE).copy(label = "Revisão de pendências · aparelho")
    val plan = workflowStepFor(builtinSkill(ctx.library, ShortPlanSkillId), SkillExecutor.DEVICE).copy(label = "Plano curto com a próxima ação · aparelho",
        inputs = linkedMapOf(
            "resumo" to WorkflowValue.Ref(summary.id, "resumo"),
            "fontes" to WorkflowValue.Ref(summary.id, "fontes"),
            "registrado" to WorkflowValue.Ref(pending.id, "registrado"),
            "sugestoes" to WorkflowValue.Ref(pending.id, "sugestoes")))
    return WorkflowDefinition(orchestrationDefinitionId(), planName(request), ctx.projectId, listOf(summary, pending, plan),
        finish = WorkflowFinish.LAST, description = "Resumo e pendências no aparelho, sintetizados num plano curto. Nada sai do celular.",
        created = ctx.now)
}

/**
 * Planejador determinístico. Pedidos conhecidos viram plano sem modelo; cadeias de funcionários viram etapas com
 * dependência real de texto (a saída de uma etapa é a entrada de dados da seguinte). Faltou algo essencial: pergunta.
 */
internal fun planOrchestration(request: String, ctx: OrqContext): OrqPlanResult {
    val text = request.trim()
    if (text.isEmpty() || text.length > MaxOrchestrationRequest) return OrqPlanResult.NotMine
    if (containsCredential(text)) return OrqPlanResult.Ask("Tire senhas, códigos ou chaves do pedido e envie de novo. Nada foi planejado.")
    val chain = parseTeamChain(text, ctx.team)
    val case = knownCase(text)
    if (chain.isEmpty() && case == null) return OrqPlanResult.NotMine
    val intent = classifyOrchestration(text, chain.isNotEmpty())
    if (intent != OrqIntent.EXECUTE) return OrqPlanResult.NotMine
    // Isolamento: pedido que cita outro projeto não é executado aqui (Aurora não pega Aurora II).
    val foreign = foreignProjects(withoutQuotes(text), ctx.projectTitle, ctx.otherProjects)
    if (foreign.isNotEmpty()) return OrqPlanResult.Ask("Este pedido cita ${foreign.joinToString()}, mas estou no espaço ${ctx.projectTitle}. " +
        "Troque para o espaço citado e peça lá, ou peça de novo sem citar outro projeto. Nada foi iniciado.")
    if (chain.isEmpty()) {
        val def = projectPlanDefinition(ctx, text)
        return OrqPlanResult.Plan(def, text, approval = needsActivation(def, ctx).isNotEmpty(),
            notes = listOf("Tudo roda no aparelho: nenhuma chave, rede ou modelo é usado."))
    }
    if (chain.size > MaxWorkflowSteps) return OrqPlanResult.Ask("O pedido tem ${chain.size} etapas; o limite é $MaxWorkflowSteps. Divida em dois pedidos.")
    val members = mutableListOf<TeamMember>()
    for (step in chain) {
        when (val match = resolveOrqMember(step.mention, ctx.team)) {
            is OrqMemberMatch.Found -> {
                memberTextIssue(match.member)?.let { issue ->
                    val alternatives = ctx.team.filter { it.id != match.member.id && memberTextIssue(it) == null }.map { it.name }
                    return OrqPlanResult.Ask("$issue Não troquei de funcionário sem perguntar." +
                        (if (alternatives.isEmpty()) " Nenhum outro funcionário pode receber texto agora." else " Quer pedir a outro? Repita o pedido citando um destes:"),
                        alternatives)
                }
                members += match.member
            }
            is OrqMemberMatch.Ambiguous -> return OrqPlanResult.Ask("Mais de um funcionário combina com “${step.mention}”. Qual deles?", match.options.map { it.name })
            is OrqMemberMatch.Missing -> {
                val ready = ctx.team.filter { memberTextIssue(it) == null }.map { it.name }
                return OrqPlanResult.Ask("Não encontrei “${step.mention}” na Equipe. Nada foi iniciado." +
                    (if (ready.isEmpty()) " Cadastre o funcionário em Mais → Equipe e ligue a permissão de texto." else " Quem deve fazer essa parte?"), ready)
            }
        }
    }
    val team = builtinSkill(ctx.library, TeamTaskSkillId)
    val steps = mutableListOf<WorkflowStep>()
    chain.forEachIndexed { i, part ->
        val member = members[i]
        val previous = steps.lastOrNull()
        val inputs = linkedMapOf<String, WorkflowValue>("pedido" to WorkflowValue.Text(teamInstruction(part.task, previous != null).take(600)))
        if (previous != null) inputs["texto"] = WorkflowValue.Ref(previous.id, "resultado")
        steps += workflowStepFor(team, SkillExecutor.TEAM).copy(inputs = inputs, employeeId = member.id,
            label = "${member.name} · ${part.task.take(48)}")
    }
    val def = WorkflowDefinition(orchestrationDefinitionId(), planName(text), ctx.projectId, steps, finish = WorkflowFinish.LAST,
        description = "Cadeia de ${steps.size} funcionário(s) com dependência de texto.", created = ctx.now)
    val notes = buildList {
        members.filter { it.assisted }.forEach { add("${it.name} é uma aba assistida: você envia o texto na aba e cola a resposta. Não é automático.") }
        if (!ctx.consent) add("A memória aprovada fica fora dos envios: a autorização “Enviar também às APIs autorizadas” desta conversa está desligada.")
        if (members.distinct().size < members.size) add("O mesmo funcionário faz mais de uma etapa.")
    }
    return OrqPlanResult.Plan(def, text, approval = true, notes = notes)
}

/** Skills do plano que ainda não estão ativas (ou mudaram de alcance) no projeto. */
internal fun needsActivation(def: WorkflowDefinition, ctx: OrqContext): List<SkillDefinition> =
    def.steps.filter { it.kind == WorkflowStepKind.SKILL }.mapNotNull { ctx.library.find(it.skillId) }.distinctBy { it.id }
        .filter { ctx.library.activation(ctx.projectId, it.id)?.covers(it) != true }

/** Validação do plano: estrutura do fluxo (≤ 8 etapas, referências só para trás, sem ciclo) + funcionários reais. */
internal fun validateOrchestration(def: WorkflowDefinition, ctx: OrqContext, tools: ((WorkflowToolRef) -> McpToolCheck)? = null): List<String> {
    val issues = validateWorkflow(def, ctx.library, ctx.projectId, ctx.otherProjects, ctx.projectTitle, tools)
        .filter { it.blocking && it.activate == null }.map { it.text }.toMutableList()
    if (!def.id.startsWith(OrchestrationIdPrefix)) issues += "Plano temporário sem identificação própria."
    def.steps.forEachIndexed { i, step ->
        if (step.executor == SkillExecutor.TEAM) {
            val member = ctx.team.firstOrNull { it.id == step.employeeId }
            if (member == null) issues += "Etapa ${i + 1}: o funcionário não está mais na Equipe."
            else memberTextIssue(member)?.let { issues += "Etapa ${i + 1}: $it" }
        }
    }
    return issues.distinct()
}

// ---- Prévia compacta ----------------------------------------------------------------------------------------------

internal data class OrqPreviewStep(val number: Int, val title: String, val executor: String, val automatic: Boolean,
    val receives: List<String>, val leavesDevice: Boolean)

internal data class OrqPreview(
    val title: String,
    val project: String,
    val steps: List<OrqPreviewStep>,
    val destination: String,
    val warnings: List<String>,
    val activations: List<String>,
    val blocking: List<String>
) {
    val approvable get() = blocking.isEmpty()
    val external get() = steps.any { it.leavesDevice }
    /** Texto do cartão: compacto, legível no A14, sem dados do projeto (só o que sai e para onde). */
    fun text(): String = buildString {
        append("**Plano da Helena** · $project\n")
        steps.forEach { s ->
            append("${s.number}. ${s.title} — ${s.executor}")
            if (s.receives.isNotEmpty()) append("\n   recebe: ${s.receives.joinToString("; ")}")
            append("\n")
        }
        append("Resultado: $destination\n")
        if (activations.isNotEmpty()) append("Ativar neste projeto: ${activations.joinToString()}\n")
        warnings.forEach { append("• $it\n") }
        blocking.forEach { append("⚠ $it\n") }
    }.trim()
}

internal fun orchestrationPreview(run: WorkflowRun, ctx: OrqContext, tools: ((WorkflowToolRef) -> McpToolCheck)? = null): OrqPreview {
    val def = run.snapshot
    val steps = def.steps.mapIndexed { i, step ->
        val member = ctx.team.firstOrNull { it.id == step.employeeId }
        val skill = ctx.library.find(step.skillId)
        val receives = buildList {
            step.inputs.forEach { (name, value) ->
                when (value) {
                    is WorkflowValue.Ref -> {
                        val src = def.steps.indexOfFirst { it.id == value.stepId }
                        add(if (name == "texto") "texto entregue na etapa ${src + 1}" else "$name da etapa ${src + 1}")
                    }
                    is WorkflowValue.Text -> if (name == "pedido") add("seu pedido reescrito como tarefa")
                }
            }
            if (step.external && skill != null) {
                if (SkillCapability.PROJECT_READ in skill.capabilities) add("resumo e próxima ação de ${ctx.projectTitle}")
                if (SkillCapability.MEMORY_READ in skill.capabilities) add(if (ctx.consent) "memória aprovada do espaço" else "sem memória aprovada (autorização desligada)")
            }
        }
        OrqPreviewStep(i + 1, step.label ?: stepTitle(step, ctx.library),
            when {
                step.executor == SkillExecutor.TEAM && member != null -> "${member.name} (${memberChannelLabel(member)})"
                step.executor == SkillExecutor.TEAM -> "funcionário removido"
                step.kind == WorkflowStepKind.TOOL -> "executor delegado (ferramenta externa, não é o modelo da Helena)"
                else -> step.executor.title
            }, member?.assisted != true, receives, step.external)
    }
    val activations = needsActivation(def, ctx).map { it.name }
    val warnings = buildList {
        if (steps.none { it.leavesDevice }) add("Nada sai do aparelho; nenhum modelo ou chave é usado.")
        else {
            add("Só integrações gratuitas autorizadas são chamadas; nada pago roda sozinho.")
            steps.filter { !it.automatic }.forEach { add("Etapa ${it.number} é assistida: a Helena avisa quando for a sua vez de enviar e colar a resposta.") }
            if (steps.count { it.leavesDevice } > 1) add("O texto de uma etapa só segue para a próxima dentro deste plano; nenhum outro destino recebe.")
        }
        if (def.steps.size > 1 && def.finish == WorkflowFinish.LAST) add("Se uma etapa falhar, o que já ficou pronto é guardado e entregue com a explicação do que faltou.")
    }
    return OrqPreview(def.name.removePrefix("Pedido · "), run.projectTitle, steps,
        "esta conversa${run.thread?.let { "" } ?: " (conversa principal do espaço)"}", warnings, activations,
        validateOrchestration(def, ctx, tools))
}

// ---- Acompanhamento ----------------------------------------------------------------------------------------------

/** O que a orquestração espera agora, em uma frase. null = nada esperando você. */
internal fun orchestrationWaiting(run: WorkflowRun, team: List<TeamMember>, now: Long = System.currentTimeMillis(),
    tasks: List<DelegationTask> = emptyList()): String? {
    if (!run.state.open) return null
    if (run.planPending) return "aprovar o plano (Aprovar / Ajustar / Cancelar no chat)"
    val i = run.currentIndex.takeIf { it >= 0 } ?: return null
    val step = run.steps[i]
    val def = run.snapshot.steps[i]
    val who = team.firstOrNull { it.id == def.employeeId }
    val waiting = (now - step.updated).takeIf { step.updated > 0 && it >= OrchestrationStaleMs }?.let { " · parado há ${it / 3_600_000} h" }.orEmpty()
    return when (run.state) {
        WorkflowRunState.APPROVAL -> "aprovar a etapa ${i + 1}${step.issue?.let { ": ${it.take(160)}" }.orEmpty()}$waiting"
        WorkflowRunState.REPLY -> {
            val task = tasks.firstOrNull { it.id == step.taskId }
            when {
                who?.assisted == true -> "enviar a etapa ${i + 1} na aba de ${who.name} e colar a resposta na tarefa$waiting"
                task?.state == DelegationState.MANUAL -> "conferir a etapa ${i + 1}: o envio a ${who?.name ?: "o funcionário"} ficou sem confirmação " +
                    "(app interrompido). Registre o resultado na tarefa ou cancele; nada é reenviado sozinho$waiting"
                task?.state == DelegationState.PLANNING -> "aprovar a tarefa da etapa ${i + 1} no Escritório$waiting"
                task?.state == DelegationState.PAUSED -> "retomar a tarefa da etapa ${i + 1} (pausada)$waiting"
                else -> null
            }
        }
        WorkflowRunState.CHECK -> "conferir se a etapa ${i + 1} foi enviada antes de repetir$waiting"
        WorkflowRunState.FAILED, WorkflowRunState.PAUSED -> "decidir sobre a etapa ${i + 1}: ${(run.pause ?: step.issue ?: "parada").take(180)}$waiting"
        else -> null
    }
}

internal fun orchestrationProgress(run: WorkflowRun, team: List<TeamMember>): String {
    val i = run.currentIndex
    val label = run.snapshot.steps.getOrNull(i)?.let { it.label ?: it.skillId }
    val who = run.snapshot.steps.getOrNull(i)?.employeeId?.let { id -> team.firstOrNull { it.id == id }?.name }
    return when {
        run.planPending -> "plano aguardando sua aprovação"
        run.state == WorkflowRunState.DONE -> "concluído · ${run.progress} etapas"
        run.state == WorkflowRunState.CANCELLED -> "cancelado"
        else -> "etapa ${i + 1}/${run.steps.size} · ${label ?: "—"}${who?.let { " · $it" }.orEmpty()} · ${run.steps.getOrNull(i)?.state?.title?.lowercase() ?: run.state.title.lowercase()}"
    }
}

/** Resposta a "O que está rodando?" e "O que falta de mim?", só com os pedidos do espaço (ou de todos, no geral). */
internal fun orchestrationStatusText(kind: OrqFollow, runs: List<WorkflowRun>, team: List<TeamMember>, scope: String,
    now: Long = System.currentTimeMillis(), tasks: List<DelegationTask> = emptyList()): String = buildString {
    val open = runs.filter { it.orchestrated && it.state.open }.sortedByDescending { it.updated }
    when (kind) {
        OrqFollow.NeedsMe -> {
            val waiting = open.mapNotNull { r -> orchestrationWaiting(r, team, now, tasks)?.let { r to it } }
            if (waiting.isEmpty()) { append("Nenhum pedido seu depende de você agora em $scope."); return@buildString }
            append("Depende de você em $scope:\n")
            waiting.forEachIndexed { n, (r, w) -> append("${n + 1}. ${r.name.removePrefix("Pedido · ")} — $w (id ${r.id.take(8)})\n") }
        }
        else -> {
            if (open.isEmpty()) {
                append("Nenhum pedido em andamento em $scope.")
                runs.filter { it.orchestrated && !it.state.open }.maxByOrNull { it.updated }?.let {
                    append(" O último foi “${it.name.removePrefix("Pedido · ")}”: ${it.state.title.lowercase()}.")
                }
                return@buildString
            }
            append("Em andamento em $scope:\n")
            open.forEachIndexed { n, r -> append("${n + 1}. ${r.name.removePrefix("Pedido · ")} — ${orchestrationProgress(r, team)} (id ${r.id.take(8)})\n") }
            append("Nada continua com o app fechado: ao voltar, a Helena confere os retornos e segue do ponto registrado.")
        }
    }
}.trim()

/** Escolhe o pedido citado em "Retome a revisão" / "Cancele a tarefa". Mais de um candidato: seleção explícita. */
internal fun pickOrchestration(target: String?, runs: List<WorkflowRun>, team: List<TeamMember>): List<WorkflowRun> {
    val open = runs.filter { it.orchestrated && it.state.open }.sortedByDescending { it.updated }
    if (target.isNullOrBlank() || target in setOf("tarefa", "pedido", "plano", "trabalho", "orquestracao", "fluxo")) return open
    Regex("""\b([0-9a-f]{6,8})\b""").find(target)?.let { m -> open.filter { it.id.startsWith(m.groupValues[1]) }.let { if (it.isNotEmpty()) return it } }
    val wanted = words(target).filter { it.length >= 4 }.map { it.take(5) }
    if (wanted.isEmpty()) return open
    val scored = open.map { run ->
        val hay = (listOf(run.name, run.request.orEmpty()) + run.snapshot.steps.mapNotNull { it.label } +
            run.snapshot.steps.mapNotNull { s -> team.firstOrNull { it.id == s.employeeId }?.let { m -> m.name + " " + m.specialties.joinToString(" ") } })
            .flatMap(::words).map { it.take(5) }.toSet()
        run to wanted.count { it in hay }
    }.filter { it.second > 0 }
    val best = scored.maxOfOrNull { it.second } ?: return emptyList()
    return scored.filter { it.second == best }.map { it.first }
}

/** Aviso de intervenção na conversa de origem, com ID estável (um por estado e tentativa, sem repetição). */
internal fun orchestrationNotice(run: WorkflowRun, team: List<TeamMember>, tasks: List<DelegationTask> = emptyList(),
    now: Long = System.currentTimeMillis()): Pair<String, String>? {
    if (!run.orchestrated || run.planPending || !run.state.open) return null
    val wait = orchestrationWaiting(run, team, now, tasks) ?: return null
    val i = run.currentIndex
    val step = run.steps.getOrNull(i) ?: return null
    return "workflow:${run.id}:aviso:${run.state.name}:$i:${step.attempt}" to
        "Pedido “${run.name.removePrefix("Pedido · ")}” precisa de você: $wait. Diga “Retome o pedido” quando estiver pronto ou “Cancele o pedido”."
}

// ---- Consolidação ----------------------------------------------------------------------------------------------------

/**
 * Resultado entregue na conversa de origem: o entregável (saída da última etapa concluída), como foi feito e, se
 * faltou algo, o que faltou. Mensagem de erro ou plano criado nunca contam como resultado.
 */
internal fun composeOrchestrationResult(run: WorkflowRun, library: SkillLibraryState, team: List<TeamMember>): String = buildString {
    val def = run.snapshot
    fun title(i: Int) = def.steps[i].label ?: stepTitle(def.steps[i], library)
    val done = def.steps.indices.filter { run.steps[it].state == WorkflowStepState.DONE }
    val last = done.lastOrNull()
    val main = last?.let { run.steps[it].outputs[def.steps[it].mainOutput]?.trim() }?.takeIf { it.isNotEmpty() && !orchestrationErrorLike(it) }
    val complete = done.size == def.steps.size
    if (main == null) append("Nenhuma etapa entregou resultado utilizável para “${def.name.removePrefix("Pedido · ")}”.\n")
    else {
        if (!complete) append("**Entrega parcial** · etapa ${last + 1} de ${def.steps.size} concluída.\n\n")
        append(main.replace(Regex("(?m)^# "), "## "))
        append("\n")
    }
    append("\n### Como foi feito\n")
    def.steps.indices.forEach { i ->
        val step = def.steps[i]
        val who = team.firstOrNull { it.id == step.employeeId }
        val channel = when {
            step.kind == WorkflowStepKind.TOOL -> "executor delegado (ferramenta externa)"
            step.executor == SkillExecutor.TEAM && who != null -> memberChannelLabel(who)
            step.executor == SkillExecutor.TEAM -> "funcionário da equipe"
            else -> step.executor.title
        }
        val deps = step.inputs.values.filterIsInstance<WorkflowValue.Ref>().map { r -> def.steps.indexOfFirst { it.id == r.stepId } + 1 }.distinct()
        append("${i + 1}. ${title(i)} · $channel · ${run.steps[i].state.title.lowercase()}")
        if (deps.isNotEmpty()) append(" · usou a etapa ${deps.joinToString()}")
        append("\n")
    }
    if (!complete) {
        append("\n### O que faltou\n")
        def.steps.indices.filter { run.steps[it].state != WorkflowStepState.DONE }.forEach { i ->
            append("- Etapa ${i + 1} (${title(i)}): ${run.steps[i].issue?.take(200) ?: run.steps[i].state.title.lowercase()}.\n")
        }
    }
    val delegated = def.steps.any { it.kind == WorkflowStepKind.TOOL }
    append("\n_Pedido no chat · plano ${def.id.removePrefix(OrchestrationIdPrefix)} · ${run.progress} etapas · " +
        (if (delegated) "resposta do executor delegado, não do modelo da Helena; pode ter usado a cota da assinatura desse executor._" else "nada pago foi chamado._"))
}.let { clipWorkflowText(it, MaxWorkflowFinal) }

/** Texto que parece erro do provedor ou do app: não conta como entregável. */
internal fun orchestrationErrorLike(text: String): Boolean {
    val t = normalizedLabel(text.take(200))
    return t.isBlank() || Regex("""^(?:erro|error|falha|failed|exception|nao foi possivel|desculpe, (?:nao|ocorreu)|i'm sorry|as an ai)\b""").containsMatchIn(t)
}

// ---- Planejador por modelo (saída estruturada validada) ----------------------------------------------------------------

/**
 * 0.8.2 · Valida a saída de um planejador por modelo: JSON {"etapas":[{"funcionario":"…","pedido":"…","usa_anterior":true}]}.
 * Só nomes da Equipe, só tarefas de texto, até 8 etapas, dependência apenas da etapa anterior. Qualquer desvio: null.
 */
internal fun parseModelPlan(raw: String, team: List<TeamMember>): List<Pair<TeamMember, Pair<String, Boolean>>>? {
    val json = runCatching { JSONObject(raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()) }.getOrNull() ?: return null
    if (json.keys().asSequence().toSet() != setOf("etapas")) return null
    val array = json.optJSONArray("etapas") ?: return null
    if (array.length() !in 1..MaxWorkflowSteps) return null
    return List(array.length()) { i ->
        val item = array.optJSONObject(i) ?: return null
        if (!item.keys().asSequence().toSet().all { it in setOf("funcionario", "pedido", "usa_anterior") }) return null
        val name = item.optString("funcionario").takeIf { it.isNotBlank() && it.length <= 60 } ?: return null
        val task = item.optString("pedido").takeIf { it.isNotBlank() && it.length <= 600 && !containsCredential(it) } ?: return null
        val uses = item.optBoolean("usa_anterior", false)
        if (uses && i == 0) return null
        val member = (resolveOrqMember(name, team) as? OrqMemberMatch.Found)?.member ?: return null
        member to (task to uses)
    }
}
