package br.com.helena

// 0.8.3 · Frente A · Plano de um pedido ao Codex feito no chat. Puro: monta o WorkflowRun temporário da Helena com
// uma etapa MCP “iniciar” no canal do projeto e perfil escolhidos e, se o pedido pedir, etapas de revisão da Equipe
// que recebem a resposta do Codex como texto (sem copiar e colar). Nada é enviado aqui.

/** Canal escolhido para o pedido: perfil, estado verificado e a ferramenta iniciar vista na última verificação. */
internal data class CodexTarget(val profile: CodexProfile, val channel: CodexChannel?, val iniciar: McpTool?)

internal fun codexChannelIssue(target: CodexTarget): String? {
    val ch = target.channel ?: return "o canal Codex · ${target.profile.nickname} ainda não foi conectado neste projeto"
    if (!ch.paired) return "falta o pareamento manual do canal Codex · ${target.profile.nickname}"
    if (ch.state != CodexChannelState.VERIFIED) return "o canal Codex · ${target.profile.nickname} está “${ch.state.title.lowercase()}”${ch.note?.let { " (${it.take(160)})" }.orEmpty()}"
    if (ch.serverId == null || ch.destino == null || target.iniciar == null) return "o canal Codex · ${target.profile.nickname} não tem a ferramenta iniciar verificada"
    ch.status?.let { st ->
        if (st.auth == CodexAuth.NO) return "o perfil ${target.profile.nickname} precisa de login do Codex no Termux"
        if (st.quota == CodexQuota.LIMIT) return "o perfil ${target.profile.nickname} está no limite de uso${st.resetAt?.let { " até ${it.take(16).replace('T', ' ')} UTC" }.orEmpty()}. " +
            "Espere: não troco de conta nem uso outro executor pago"
    }
    return null
}

/**
 * Pedido ao Codex → plano. A resposta do Codex só vale com concluido + pronto=true + texto final (bridgeCheck). Etapas de
 * revisão citadas depois (“depois mande o revisor verificar”) recebem essa resposta como entrada autorizada.
 */
/** 0.8.5 · Titulo final limitado a MaxWorkflowNameLength (prefixo de 18 + ate 42 da 1a linha).
 * Nao altera pedido, inputs, hash nem deduplicacao. Remove controles ISO e surrogate orfao no corte. */
internal fun codexPlanTitle(codexText: String): String {
    val prefix = "Pedido ao Codex · "
    val budget = (MaxWorkflowNameLength - prefix.length).coerceAtLeast(0)
    var first = codexText.lines().firstOrNull().orEmpty().filterNot(Char::isISOControl).trim()
    if (first.length > budget) first = first.take(budget)
    if (first.isNotEmpty() && first.last().isHighSurrogate()) first = first.dropLast(1)
    return (prefix + first.trimEnd()).take(MaxWorkflowNameLength)
}

internal fun planCodex(ask: CodexAsk, ctx: OrqContext, target: CodexTarget?, taskId: String): OrqPlanResult {
    if (target == null) return OrqPlanResult.Ask("Não encontrei o perfil “${ask.profile.orEmpty()}” do Codex. Cadastre o perfil em Integrações → Codex. Nada foi enviado.")
    val foreign = foreignProjects(withoutQuotes(ask.text), ctx.projectTitle, ctx.otherProjects)
    if (foreign.isNotEmpty()) return OrqPlanResult.Ask("Este pedido cita ${foreign.joinToString()}, mas estou no espaço ${ctx.projectTitle}. " +
        "Peça no espaço citado: tarefas e resultados do Codex não passam de um projeto para outro. Nada foi enviado.")
    codexChannelIssue(target)?.let { return OrqPlanResult.Ask("Não posso enviar ao Codex agora: $it. Nada foi enviado. Abra Workspace → Integrações → Codex.") }
    val chain = parseTeamChain(ask.text, ctx.team)
    val cut = chain.firstOrNull()?.let { ask.text.indexOf(it.clause).takeIf { i -> i > 0 } }
    val codexText = (cut?.let { ask.text.substring(0, it) } ?: ask.text).trim().trimEnd(',', ';').trim()
        .replace(Regex("""(?i)[\s,;.]*(?:e\s+)?(?:depois|em seguida|ent[aã]o)\s*$"""), "").trim()
    codexTextIssue(codexText)?.let { return OrqPlanResult.Ask("$it Nada foi enviado.") }
    val review = if (cut == null) emptyList() else chain
    if (1 + review.size > MaxWorkflowSteps) return OrqPlanResult.Ask("O pedido tem ${1 + review.size} etapas; o limite é $MaxWorkflowSteps.")
    val members = mutableListOf<TeamMember>()
    for (step in review) {
        when (val match = resolveOrqMember(step.mention, ctx.team)) {
            is OrqMemberMatch.Found -> {
                memberTextIssue(match.member)?.let { return OrqPlanResult.Ask("$it Não troquei de funcionário sem perguntar. Nada foi enviado.") }
                members += match.member
            }
            is OrqMemberMatch.Ambiguous -> return OrqPlanResult.Ask("Mais de um funcionário combina com “${step.mention}”. Qual deles revisa a resposta do Codex?", match.options.map { it.name })
            is OrqMemberMatch.Missing -> return OrqPlanResult.Ask("Não encontrei “${step.mention}” na Equipe para revisar a resposta do Codex. Nada foi enviado.",
                ctx.team.filter { memberTextIssue(it) == null }.map { it.name })
        }
    }
    val ch = target.channel!!
    val codex = workflowToolStep(ch.serverId!!, target.iniciar!!).copy(
        inputs = linkedMapOf("destino" to WorkflowValue.Text(ch.destino!!), "tarefa" to WorkflowValue.Text(taskId), "texto" to WorkflowValue.Text(codexText)),
        label = codexStepLabel(target.profile))
    val steps = mutableListOf(codex)
    if (review.isNotEmpty()) {
        val team = builtinSkill(ctx.library, TeamTaskSkillId)
        review.forEachIndexed { i, part ->
            val inputs = linkedMapOf<String, WorkflowValue>("pedido" to WorkflowValue.Text(teamInstruction(part.task, true).take(600)),
                "texto" to WorkflowValue.Ref(steps.last().id, "resultado"))
            steps += workflowStepFor(team, SkillExecutor.TEAM).copy(inputs = inputs, employeeId = members[i].id, label = "${members[i].name} · ${part.task.take(48)}")
        }
    }
    val def = WorkflowDefinition(orchestrationDefinitionId(), codexPlanTitle(codexText), ctx.projectId, steps,
        finish = WorkflowFinish.LAST, description = "Executor delegado: Codex via Termux (perfil ${target.profile.id}).", created = ctx.now)
    val notes = buildList {
        add("Executor delegado: Codex · ${target.profile.nickname} (perfil ${target.profile.id}) via Termux. Não é o modelo da Helena.")
        add("Pode consumir a cota da assinatura desse perfil. Nenhuma alternativa paga é usada automaticamente.")
        ch.status?.let { add("Conta: ${it.line()}.") } ?: add("Conta: estado não informado pela ponte.")
        members.filter { it.assisted }.forEach { add("${it.name} é uma aba assistida: você envia a resposta do Codex na aba e cola a revisão. Não é automático.") }
    }
    return OrqPlanResult.Plan(def, ask.text, approval = true, notes = notes)
}
