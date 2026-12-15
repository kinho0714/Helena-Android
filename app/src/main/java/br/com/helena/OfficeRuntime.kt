package br.com.helena

internal fun officeWork(link: OfficeLink, chat: HelenaChat, media: ImageVideoWorkflow): OfficeActivity =
    when (link.kind) {
        OfficeKind.API -> {
            val engine = Engine.valueOf(link.target)
            when {
                engine == chat.generatingEngine || engine == chat.testingEngine -> OfficeActivity.WORKING
                chat.activeEngine == null && chat.progress?.let { it.steps.getOrNull(it.completed)?.engine } == engine ->
                    OfficeActivity.WAITING
                else -> OfficeActivity.IDLE
            }
        }
        OfficeKind.LOCAL -> if (chat.localModels.selected.name == link.target && chat.localModels.running)
            OfficeActivity.WORKING else OfficeActivity.IDLE
        OfficeKind.WEB -> when {
            media.activeWebTab == link.target -> OfficeActivity.WORKING
            !media.working && media.job?.webTabForCurrentStep() == link.target -> OfficeActivity.WAITING
            else -> OfficeActivity.IDLE
        }
    }

private fun ImageVideoJob.webTabForCurrentStep(): String? = when (step) {
    ImageVideoStep.IMAGE_REQUEST, ImageVideoStep.IMAGE_SUBMIT, ImageVideoStep.IMAGE_WAIT -> plan.source
    ImageVideoStep.VIDEO_REQUEST, ImageVideoStep.VIDEO_SUBMIT, ImageVideoStep.VIDEO_WAIT -> plan.destination.takeUnless { plan.wan }
    ImageVideoStep.DONE -> null
}

internal fun currentOfficeStatus(
    employee: Employee, tabs: Map<String, AccountTab>, browser: AccountBrowser, chat: HelenaChat, media: ImageVideoWorkflow
): OfficeStatus {
    val link = employee.link
    val activity = officeWork(link, chat, media)
    return when (link.kind) {
        OfficeKind.WEB -> {
            val tab = tabs[link.target]
            val page = browser.state(link.target)
            val session = if (tab != null && tab.provider.embeddedHosts.isNotEmpty() && !browser.supportsProfiles)
                TabSession.WEBVIEW_REQUIRED else browser.checkedSession(link.target)
            val assignment = media.job?.takeIf { activity != OfficeActivity.IDLE }?.let {
                OfficeAssignment(employee.id, it.id)
            }
            officeWebStatus(tab != null, tab?.usesInternalBrowser(browser.supportsProfiles) == true,
                page.profileFailed, page.signInRecovery != null, page.loading, session, activity).copy(assignment = assignment)
        }
        OfficeKind.API -> {
            val engine = Engine.valueOf(link.target)
            officeApiStatus(engine in chat.connected, chat.intelligence.allowing(engine, chat.model(engine)),
                activity == OfficeActivity.WORKING, activity == OfficeActivity.WAITING, chat.availability[engine])
        }
        OfficeKind.LOCAL -> {
            val model = LocalModel.valueOf(link.target)
            when {
                !chat.localModels.supported || model !in chat.localModels.installed ->
                    OfficeStatus(OfficeAvailability.UNAVAILABLE, detail = "Modelo indisponível neste aparelho.")
                activity == OfficeActivity.WORKING -> OfficeStatus(OfficeAvailability.CONFIGURED, activity)
                chat.localModels.enabled && chat.localModels.selected == model ->
                    OfficeStatus(OfficeAvailability.AVAILABLE, detail = "Modelo local selecionado.")
                else -> OfficeStatus(OfficeAvailability.CONFIGURED, detail = "Modelo baixado.")
            }
        }
    }
}
