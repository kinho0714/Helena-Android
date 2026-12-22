package br.com.helena

internal fun delegationCandidates(
    team: List<Employee>, tabs: List<AccountTab>, browser: AccountBrowser, chat: HelenaChat,
    media: ImageVideoWorkflow, tasks: List<DelegationTask>
): List<WorkerCandidate> {
    val tabIds = tabs.associateBy(AccountTab::id)
    val mediaIds = media.tabs().map(AccountTab::id).toSet()
    val history = tasks.flatMap { it.stages }.filter { it.attempt == Attempt.DONE && it.executed }
        .groupBy { it.route?.employeeId }
    val now = System.currentTimeMillis()
    val configured = listOf(Engine.GEMINI, Engine.OPENROUTER).mapNotNull { engine ->
        val link = OfficeLink(OfficeKind.API, engine.name)
        if (engine !in chat.connected || team.any { it.link == link }) null
        else Employee(java.util.UUID.nameUUIDFromBytes("api:${engine.name}".toByteArray()).toString(), link,
            engine.title, enabled = true, permissions = setOf(OfficePermission.OFFICE_TEXT))
    }
    return (team + configured).mapNotNull { member ->
        val link = member.link
        val status = currentOfficeStatus(member, tabIds, browser, chat, media)
        val observed = history[member.id].orEmpty()
        val samples = observed.mapNotNull { it.elapsedMs }.sorted()
        val base = when (link.kind) {
            OfficeKind.WEB -> {
                val tab = tabIds[link.target] ?: return@mapNotNull null
                WorkerCandidate(member, officeWebSource(tab, tab.id in mediaIds), status)
            }
            OfficeKind.API -> {
                val engine = Engine.valueOf(link.target)
                val model = chat.model(engine)
                val allow = engine in chat.connected && chat.intelligence.allowing(engine, model)
                val cost = !chat.intelligence.copy(allowPaid = false).allowing(engine, model)
                val until = chat.delegationAvailableAt(engine, now)
                val observation = if (allow && until in 1..now && status.availability == OfficeAvailability.UNAVAILABLE)
                    OfficeStatus(OfficeAvailability.CONFIGURED, detail = "Período de espera encerrado.") else status
                WorkerCandidate(member, officeApiSource(engine), observation, model, allow, cost, until)
            }
            OfficeKind.LOCAL -> {
                val model = LocalModel.valueOf(link.target)
                val allow = chat.localModels.supported && chat.localModels.enabled &&
                    model == chat.localModels.selected && model in chat.localModels.installed
                WorkerCandidate(member, officeLocalSource(model), status, model.name, allowsApi = allow)
            }
        }
        base.copy(recentSuccesses = observed.size, typicalMs = samples.getOrNull(samples.size / 2))
    }
}
