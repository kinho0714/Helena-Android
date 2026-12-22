package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class OfficeKind(val title: String) { WEB("Web"), API("API"), LOCAL("Local") }

internal data class OfficeLink(val kind: OfficeKind, val target: String) {
    init {
        when (kind) {
            OfficeKind.WEB -> requireOfficeId(target)
            OfficeKind.API -> Engine.valueOf(target)
            OfficeKind.LOCAL -> LocalModel.valueOf(target)
        }
    }
}

internal enum class OfficeCapability(val title: String) {
    WEB_CONVERSATION("Conversa no site"),
    TEXT("Conversa por texto"),
    MEDIA_WORKFLOW("Aba aceita pelo fluxo de mídia")
}

internal data class OfficeSource(
    val link: OfficeLink,
    val title: String,
    val provider: String,
    val profile: String? = null,
    val capabilities: Set<OfficeCapability>
)

internal enum class OfficeAvailability(val title: String) {
    CONFIGURED("Configurado"), AVAILABLE("Disponível"), UNAVAILABLE("Indisponível"), UNKNOWN("Desconhecido")
}

internal enum class OfficeActivity(val title: String) {
    IDLE(""), WORKING("Trabalhando"), WAITING("Aguardando")
}

internal data class OfficeStatus(
    val availability: OfficeAvailability,
    val activity: OfficeActivity = OfficeActivity.IDLE,
    val detail: String? = null,
    val assignment: OfficeAssignment? = null
) {
    val title get() = if (activity == OfficeActivity.IDLE) availability.title else activity.title
}

internal enum class OfficePreference(val title: String) {
    NORMAL("Normal"), PREFERRED("Preferencial"), RESERVE("Reserva")
}

internal enum class OfficePermission(val title: String) {
    OFFICE_TEXT("Permitir tarefas de texto"),
    OFFICE_FILES("Permitir uso de arquivos selecionados")
}

internal enum class OfficeEvent(val title: String) {
    ADDED("Funcionário adicionado"), UPDATED("Configurações atualizadas"), OPENED("Conversa aberta pela equipe"),
    WORK_STARTED("Atividade observada"), WAITING("Aguardando intervenção"), WORK_ENDED("Atividade encerrada"),
    RESTORED("Restaurado do backup")
}

internal data class OfficeHistory(val event: OfficeEvent, val at: Long)

// taskId is available when the existing workflow exposes its persistent ID.
internal data class OfficeAssignment(val employeeId: String, val taskId: String)

internal data class Employee(
    val id: String,
    val link: OfficeLink,
    val name: String,
    val specialties: List<String> = emptyList(),
    val enabled: Boolean = false,
    val preference: OfficePreference = OfficePreference.NORMAL,
    val permissions: Set<OfficePermission> = emptySet(),
    val history: List<OfficeHistory> = emptyList()
) {
    init {
        requireOfficeId(id)
        require(validOfficeText(name, 60) && specialties.size <= 8 && specialties.all { validOfficeText(it, 36) })
        require(history.size <= MaxOfficeHistory)
    }

    fun record(event: OfficeEvent, at: Long = System.currentTimeMillis()) =
        copy(history = (history + OfficeHistory(event, at)).takeLast(MaxOfficeHistory))
}

internal const val MaxOfficeStaff = 100
private const val MaxOfficeHistory = 30

internal fun requireOfficeId(value: String) {
    require(UUID.fromString(value).toString() == value) { "Identificador inválido no escritório." }
}

private fun validOfficeText(value: String, max: Int) =
    value.isNotBlank() && value.length <= max && value.none(Char::isISOControl)

internal fun officeSpecialties(input: String): List<String> =
    input.split(',').map { it.trim().filterNot(Char::isISOControl).take(36) }
        .filter(String::isNotBlank).distinctBy(::normalizedLabel).take(8)

internal fun officeCandidates(sources: List<OfficeSource>, employees: List<Employee>): List<OfficeSource> {
    val taken = employees.map(Employee::link).toSet()
    return sources.filterNot { it.link in taken }
}

internal fun officeWebSource(tab: AccountTab, canUseMedia: Boolean) = OfficeSource(
    OfficeLink(OfficeKind.WEB, tab.id), tab.label,
    if (tab.provider == Provider.CUSTOM) portableOrigin(tab.home)?.removePrefix("https://") ?: tab.provider.title
    else tab.provider.title, tab.profile,
    if (canUseMedia) setOf(OfficeCapability.WEB_CONVERSATION, OfficeCapability.MEDIA_WORKFLOW)
    else setOf(OfficeCapability.WEB_CONVERSATION)
)

internal fun officeApiSource(engine: Engine) = OfficeSource(
    OfficeLink(OfficeKind.API, engine.name), engine.title, engine.title, capabilities = setOf(OfficeCapability.TEXT)
)

internal fun officeLocalSource(model: LocalModel) = OfficeSource(
    OfficeLink(OfficeKind.LOCAL, model.name), model.title, model.title, capabilities = setOf(OfficeCapability.TEXT)
)

internal fun Employee.portable() = copy(enabled = false, permissions = emptySet(), history = emptyList())

internal fun mergeOffice(
    existing: List<Employee>, incoming: List<Employee>, tabIds: Map<String, String>
): List<Employee> {
    val result = existing.toMutableList()
    val ids = existing.map(Employee::id).toMutableSet()
    val links = existing.map(Employee::link).toMutableSet()
    for (entry in incoming) {
        if (result.size == MaxOfficeStaff || entry.id in ids) continue
        val link = if (entry.link.kind == OfficeKind.WEB) {
            OfficeLink(OfficeKind.WEB, tabIds[entry.link.target] ?: continue)
        } else entry.link
        if (!links.add(link)) continue
        ids.add(entry.id)
        result += entry.portable().copy(link = link).record(OfficeEvent.RESTORED)
    }
    return result
}

internal fun encodeOffice(employees: List<Employee>, portable: Boolean = false): JSONArray =
    JSONArray(employees.map { entry ->
        JSONObject().put("id", entry.id).put("kind", entry.link.kind.name).put("target", entry.link.target)
            .put("name", entry.name).put("specialties", JSONArray(entry.specialties))
            .put("preference", entry.preference.name).apply {
                if (!portable) {
                    put("enabled", entry.enabled)
                    put("permissions", JSONArray(entry.permissions.map { it.name }))
                    put("history", JSONArray(entry.history.map {
                        JSONObject().put("event", it.event.name).put("at", it.at)
                    }))
                }
            }
    })

internal fun decodeOffice(array: JSONArray, portable: Boolean = false): List<Employee> {
    require(array.length() <= MaxOfficeStaff) { "O backup excede o limite de funcionários." }
    val result = List(array.length()) { index ->
        val item = array.getJSONObject(index)
        val specialties = item.getJSONArray("specialties")
        require(specialties.length() <= 8)
        val permissions = if (portable) JSONArray() else item.getJSONArray("permissions")
        val history = if (portable) JSONArray() else item.getJSONArray("history")
        require(permissions.length() <= OfficePermission.entries.size && history.length() <= MaxOfficeHistory)
        Employee(
            item.getString("id"), OfficeLink(OfficeKind.valueOf(item.getString("kind")), item.getString("target")),
            item.getString("name"), List(specialties.length(), specialties::getString),
            !portable && item.getBoolean("enabled"), OfficePreference.valueOf(item.getString("preference")),
            List(permissions.length()) { OfficePermission.valueOf(permissions.getString(it)) }.toSet(),
            List(history.length()) {
                val event = history.getJSONObject(it)
                OfficeHistory(OfficeEvent.valueOf(event.getString("event")), event.getLong("at"))
            }
        )
    }
    require(result.distinctBy(Employee::id).size == result.size && result.distinctBy(Employee::link).size == result.size) {
        "O escritório contém funcionários ou vínculos duplicados."
    }
    return result
}

internal data class OfficeTabRestore(val tabs: List<AccountTab>, val bindings: Map<String, String>)
internal data class WorkspaceRestore(val tabsAdded: Int, val employeesAdded: Int)

internal fun planOfficeTabRestore(
    current: List<AccountTab>, incoming: List<PortableTab>, previousImport: (String) -> String?
): OfficeTabRestore {
    val tabs = current.toMutableList()
    val bindings = mutableMapOf<String, String>()
    for (entry in incoming) {
        val sourceId = entry.sourceId
        val priorId = sourceId?.let(previousImport)
        val sameTab = tabs.firstOrNull {
            (it.id == sourceId || it.id == priorId) && it.provider == entry.provider &&
                it.toPortableTab()?.origin == entry.origin
        }
        if (sameTab != null && sourceId != null) {
            bindings[sourceId] = sameTab.id
            continue
        }
        // A label match is not enough to associate a different account.
        val added = mergePortableTabs(tabs, listOf(entry)).lastOrNull()?.takeIf { it !in tabs } ?: continue
        tabs += added
        if (sourceId != null) bindings[sourceId] = added.id
    }
    return OfficeTabRestore(tabs, bindings)
}

internal fun officeWebStatus(
    hasTab: Boolean, usesInternal: Boolean, profileFailed: Boolean, awaitingLogin: Boolean,
    readingPage: Boolean, session: TabSession?, workflowActivity: OfficeActivity
): OfficeStatus = when {
    !hasTab -> OfficeStatus(OfficeAvailability.UNAVAILABLE, detail = "A aba vinculada foi removida.")
    profileFailed -> OfficeStatus(OfficeAvailability.UNAVAILABLE, detail = "O perfil isolado não pôde ser aberto.")
    awaitingLogin -> OfficeStatus(OfficeAvailability.CONFIGURED, OfficeActivity.WAITING, "Continue o login manualmente.")
    !usesInternal && session == TabSession.WEBVIEW_REQUIRED ->
        OfficeStatus(OfficeAvailability.UNAVAILABLE, detail = session.label)
    !usesInternal -> OfficeStatus(OfficeAvailability.UNKNOWN, detail = "Confirme a sessão no navegador externo.")
    workflowActivity != OfficeActivity.IDLE -> OfficeStatus(OfficeAvailability.CONFIGURED, workflowActivity)
    readingPage -> OfficeStatus(OfficeAvailability.CONFIGURED, OfficeActivity.WAITING, "Carregando a página.")
    session == TabSession.ACTIVE -> OfficeStatus(OfficeAvailability.AVAILABLE, detail = "Sessão ativa na última verificação.")
    session == TabSession.SIGN_IN -> OfficeStatus(OfficeAvailability.CONFIGURED, OfficeActivity.WAITING, session.label)
    session == TabSession.EXTERNAL_SIGN_IN -> OfficeStatus(OfficeAvailability.CONFIGURED, OfficeActivity.WAITING, session.label)
    session == TabSession.UNKNOWN -> OfficeStatus(OfficeAvailability.UNKNOWN, detail = "Verificação inconclusiva. Abra o perfil na aba e verifique novamente.")
    else -> OfficeStatus(OfficeAvailability.UNKNOWN, detail = "Sessão ainda não verificada.")
}

internal fun officeApiStatus(
    configured: Boolean, authorized: Boolean, working: Boolean, pending: Boolean, observation: String?
): OfficeStatus = when {
    !configured -> OfficeStatus(OfficeAvailability.UNAVAILABLE, detail = "Conexão sem chave configurada.")
    working -> OfficeStatus(OfficeAvailability.CONFIGURED, OfficeActivity.WORKING, observation)
    pending -> OfficeStatus(OfficeAvailability.CONFIGURED, OfficeActivity.WAITING, observation)
    !authorized -> OfficeStatus(OfficeAvailability.CONFIGURED, detail = "Confira a política de uso na conexão.")
    observation == null -> OfficeStatus(OfficeAvailability.CONFIGURED, detail = "Conexão ainda não verificada.")
    observation == "API acessível no último teste" || observation == "Última geração respondeu" ->
        OfficeStatus(OfficeAvailability.AVAILABLE, detail = observation)
    else -> OfficeStatus(OfficeAvailability.UNAVAILABLE, detail = observation)
}

internal fun officeActivityEvent(previous: OfficeActivity, next: OfficeActivity): OfficeEvent? = when {
    previous == next -> null
    next == OfficeActivity.WORKING -> OfficeEvent.WORK_STARTED
    next == OfficeActivity.WAITING -> OfficeEvent.WAITING
    previous != OfficeActivity.IDLE -> OfficeEvent.WORK_ENDED
    else -> null
}
