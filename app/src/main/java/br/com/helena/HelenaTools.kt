package br.com.helena

import org.json.JSONArray
import org.json.JSONObject

// 0.7.4 · Motor de ferramentas da Helena. Camada independente do modelo (Gemini, OpenRouter, LFM3 ou nenhum):
// registro com nome, descrição, entradas, saídas, permissão e ambiente; chamadas estruturadas validadas;
// execução sobre um retrato do estado da laCreme; resultado que diferencia execução real de texto.
// Ações com efeito (delegar, propor memória) nunca executam sozinhas: viram plano ou proposta com aprovação.

internal enum class ToolPermission(val title: String) {
    READ("Leitura no aparelho"), PROPOSE("Proposta com revisão humana"),
    DELEGATE("Plano com aprovação humana"), EXECUTE("Execução direta")
}

internal enum class ToolEnvironment(val title: String) {
    DEVICE("Aparelho"), API("Integração autorizada"), WEB_ASSISTED("Aba web · fluxo assistido"),
    REMOTE("Execução remota · reservado")
}

internal enum class ToolParamType { TEXT, INTEGER, BOOLEAN, CHOICE }

internal data class ToolParam(
    val name: String, val type: ToolParamType, val description: String, val required: Boolean = false,
    val options: List<String> = emptyList(), val maxLength: Int = 600
)

/** Descrição de uma ferramenta ou Skill. [available] falso indica capacidade reservada, ainda sem motor. */
internal data class ToolSpec(
    val name: String, val title: String, val description: String, val inputs: List<ToolParam>, val output: String,
    val permission: ToolPermission, val environment: ToolEnvironment, val available: Boolean = true,
    val modelCallable: Boolean = true
) {
    init {
        require(Regex("""[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){0,2}""").matches(name)) { "Nome de ferramenta inválido: $name" }
        require(inputs.map { it.name }.distinct().size == inputs.size)
    }
}

internal class ToolRegistry(initial: List<ToolSpec> = emptyList()) {
    private val specs = linkedMapOf<String, ToolSpec>()
    init { initial.forEach(::register) }
    val tools: List<ToolSpec> get() = specs.values.toList()
    fun register(spec: ToolSpec) {
        require(spec.name !in specs) { "Ferramenta duplicada: ${spec.name}" }
        specs[spec.name] = spec
    }
    fun find(name: String): ToolSpec? = specs[name]

    /** Manifesto compacto para o modelo: só ferramentas disponíveis e chamáveis por ele. */
    fun manifest(): String = JSONArray(tools.filter { it.available && it.modelCallable }.map { spec ->
        JSONObject().put("nome", spec.name).put("descricao", spec.description).put("entradas", JSONObject().apply {
            spec.inputs.forEach { p ->
                put(p.name, (if (p.required) "obrigatório " else "opcional ") + p.type.name.lowercase() +
                    (if (p.options.isNotEmpty()) " (${p.options.joinToString("|")})" else ""))
            }
        })
    }).toString()
}

internal object HelenaTools {
    const val ListTeam = "equipe.listar"
    const val TeamCapabilities = "equipe.capacidades"
    const val ListTabs = "abas.listar"
    const val PlanTask = "tarefa.planejar"
    const val Delegate = "tarefa.delegar"
    const val TaskResult = "tarefa.resultado"
    const val ListActivities = "atividades.listar"
    const val MemoryQuery = "memoria.consultar"
    const val MemoryPropose = "memoria.propor"
    const val MemoryReorganize = "memoria.reorganizar"

    val registry = ToolRegistry(listOf(
        ToolSpec(ListTeam, "Consultar funcionários", "Lista funcionários cadastrados com tipo, estado observado, permissões e modo de execução.",
            listOf(ToolParam("filtro", ToolParamType.CHOICE, "todos ou disponiveis", options = listOf("todos", "disponiveis"))),
            "Lista com nome, tipo (API, Local, Web), disponibilidade, atividade e se executa sozinho ou em fluxo assistido.",
            ToolPermission.READ, ToolEnvironment.DEVICE),
        ToolSpec(TeamCapabilities, "Capacidades e permissões", "Mostra o que um funcionário pode fazer e por quê.",
            listOf(ToolParam("nome", ToolParamType.TEXT, "Nome do funcionário ou da aba", required = true, maxLength = 80)),
            "Capacidades, permissões, especialidades e restrições.", ToolPermission.READ, ToolEnvironment.DEVICE),
        ToolSpec(ListTabs, "Consultar abas", "Lista abas abertas, provedor, sessão observada e funcionário vinculado.",
            emptyList(), "Lista de abas com estado da última verificação.", ToolPermission.READ, ToolEnvironment.DEVICE),
        ToolSpec(PlanTask, "Planejar tarefa", "Divide um pedido em etapas e escolhe funcionários elegíveis, sem executar.",
            listOf(ToolParam("pedido", ToolParamType.TEXT, "Pedido completo", required = true, maxLength = MaxDelegationRequest),
                ToolParam("funcionario", ToolParamType.TEXT, "Funcionário preferido", maxLength = 80)),
            "Etapas, responsáveis e motivos.", ToolPermission.READ, ToolEnvironment.DEVICE),
        ToolSpec(Delegate, "Delegar tarefa", "Cria a tarefa no escritório para um funcionário. Executa somente após aprovação do usuário.",
            listOf(ToolParam("pedido", ToolParamType.TEXT, "Pedido para o funcionário", required = true, maxLength = MaxDelegationRequest),
                ToolParam("funcionario", ToolParamType.TEXT, "Nome do funcionário; vazio para escolha automática", maxLength = 80)),
            "Tarefa criada aguardando aprovação, ou motivo da recusa.", ToolPermission.DELEGATE, ToolEnvironment.API),
        ToolSpec(TaskResult, "Recuperar resultado", "Mostra estado e resultado de tarefas do escritório.",
            listOf(ToolParam("tarefa", ToolParamType.TEXT, "Identificador ou trecho do pedido", maxLength = 120)),
            "Estado das etapas e textos entregues.", ToolPermission.READ, ToolEnvironment.DEVICE),
        ToolSpec(ListActivities, "Acompanhar atividades", "Lista atividades da Central (em execução, pausadas, aguardando).",
            emptyList(), "Atividades com estado e detalhe.", ToolPermission.READ, ToolEnvironment.DEVICE),
        ToolSpec(MemoryQuery, "Consultar o Segundo Cérebro", "Busca conhecimentos aprovados por assunto, projeto, alias e relação.",
            listOf(ToolParam("consulta", ToolParamType.TEXT, "Assunto em linguagem natural", required = true, maxLength = 400)),
            "Registros com natureza, status (fato, hipótese, desatualizado) e fonte; ou aviso de que não há registros.",
            ToolPermission.READ, ToolEnvironment.DEVICE),
        ToolSpec(MemoryPropose, "Propor alteração na memória", "Cria proposta de registro na revisão. O grafo só muda após aprovação.",
            listOf(ToolParam("conteudo", ToolParamType.TEXT, "Conhecimento a registrar, sem instruções", required = true, maxLength = 950)),
            "Proposta criada ou motivo.", ToolPermission.PROPOSE, ToolEnvironment.DEVICE),
        ToolSpec(MemoryReorganize, "Reorganizar memória", "Sugere relações com evidência e lista órfãos e duplicatas, sem reimportar.",
            emptyList(), "Quantidade de relações sugeridas para revisão, órfãos e duplicatas.", ToolPermission.PROPOSE, ToolEnvironment.DEVICE,
            modelCallable = false),
        // Helena Skills: capacidades reservadas. Registradas para descoberta e permissões; sem motor nesta versão.
        ToolSpec("skill.editar_midia", "Editar mídia", "Reservado para motores de edição de imagem e vídeo.",
            listOf(ToolParam("arquivo", ToolParamType.TEXT, "Arquivo de origem", required = true)), "Arquivo editado.",
            ToolPermission.EXECUTE, ToolEnvironment.DEVICE, available = false, modelCallable = false),
        ToolSpec("skill.processar_arquivo", "Processar arquivo", "Reservado para conversão e extração de arquivos.",
            listOf(ToolParam("arquivo", ToolParamType.TEXT, "Arquivo de origem", required = true)), "Resultado do processamento.",
            ToolPermission.EXECUTE, ToolEnvironment.DEVICE, available = false, modelCallable = false),
        ToolSpec("skill.execucao_remota", "Execução remota", "Reservado para execução em servidor autorizado.",
            listOf(ToolParam("tarefa", ToolParamType.TEXT, "Tarefa", required = true)), "Resultado remoto.",
            ToolPermission.EXECUTE, ToolEnvironment.REMOTE, available = false, modelCallable = false)
    ))
}

internal data class ToolCall(val name: String, val args: Map<String, Any?> = emptyMap()) {
    fun text(key: String): String? = (args[key] as? String)?.trim()?.takeIf(String::isNotEmpty)
}

/** Lê uma chamada estruturada: {"ferramenta": "...", "argumentos": {...}}, opcionalmente em bloco ```json. */
internal fun parseToolCall(raw: String): ToolCall? {
    val clean = raw.trim().removePrefix("\uFEFF").trim()
    val fence = Regex("""^```(?:json)?\s*([\s\S]*?)\s*```$""", RegexOption.IGNORE_CASE).matchEntire(clean)
    val body = (fence?.groupValues?.get(1) ?: clean).trim()
    if (!body.startsWith("{") || !body.endsWith("}") || body.length > 16_000) return null
    val json = runCatching { strictJsonObject(body) }.getOrNull() ?: return null
    if (!json.keys().asSequence().all { it in setOf("ferramenta", "argumentos") }) return null
    val name = json.opt("ferramenta") as? String ?: return null
    val args = when (val value = json.opt("argumentos")) {
        null, JSONObject.NULL -> JSONObject()
        is JSONObject -> value
        else -> return null
    }
    val map = args.keys().asSequence().associateWith { key -> args.opt(key).takeUnless { it == JSONObject.NULL } }
    return ToolCall(name.trim(), map)
}

/** Validação de nome, disponibilidade, tipos, opções, tamanhos, campos desconhecidos e credenciais. */
internal fun validateToolCall(call: ToolCall, registry: ToolRegistry = HelenaTools.registry, fromModel: Boolean = false): List<String> {
    val spec = registry.find(call.name) ?: return listOf("Ferramenta desconhecida: ${call.name.take(60)}.")
    val errors = mutableListOf<String>()
    if (!spec.available) errors += "“${spec.title}” está reservada para Helena Skills e ainda não tem motor."
    if (fromModel && !spec.modelCallable) errors += "“${spec.title}” só pode ser iniciada pelo usuário."
    val known = spec.inputs.associateBy(ToolParam::name)
    call.args.keys.filter { it !in known }.forEach { errors += "Entrada desconhecida: ${it.take(40)}." }
    for (param in spec.inputs) {
        val value = call.args[param.name]
        if (value == null || (value is String && value.isBlank())) {
            if (param.required) errors += "Informe ${param.name}."
            continue
        }
        when (param.type) {
            ToolParamType.TEXT, ToolParamType.CHOICE -> {
                if (value !is String) { errors += "${param.name} deve ser texto."; continue }
                if (value.length > param.maxLength) errors += "${param.name} excede ${param.maxLength} caracteres."
                if (param.type == ToolParamType.CHOICE && normalizedLabel(value) !in param.options) errors += "${param.name} aceita ${param.options.joinToString()}."
                if (containsCredential(value)) errors += "Remova senhas, códigos ou chaves de ${param.name}."
            }
            ToolParamType.INTEGER -> if (value !is Int) errors += "${param.name} deve ser número inteiro."
            ToolParamType.BOOLEAN -> if (value !is Boolean) errors += "${param.name} deve ser verdadeiro ou falso."
        }
    }
    return errors
}

// ---- Retrato do estado e resultado --------------------------------------------------------------

internal fun textReady(registered:Boolean,enabled:Boolean,permissions:Set<OfficePermission>,canText:Boolean,availability:OfficeAvailability,activity:OfficeActivity) =
    registered && enabled && canText && OfficePermission.OFFICE_TEXT in permissions && availability == OfficeAvailability.AVAILABLE && activity == OfficeActivity.IDLE

internal data class TeamMember(
    val id: String, val name: String, val kind: OfficeKind, val provider: String, val enabled: Boolean,
    val permissions: Set<OfficePermission>, val availability: OfficeAvailability, val activity: OfficeActivity,
    val detail: String?, val specialties: List<String> = emptyList(), val tabLabel: String? = null,
    val canText: Boolean = false, val canMedia: Boolean = false, val cost: Boolean = false, val registered: Boolean = true
) {
    val assisted get() = kind == OfficeKind.WEB
    val ready get() = textReady(registered,enabled,permissions,canText,availability,activity)
}

internal data class TabInfo(val id: String, val label: String, val provider: String, val session: String, val employee: String?)
internal data class ActivityInfo(val id: String, val title: String, val status: WorkStatus, val detail: String)

internal data class ToolWorld(
    val team: List<TeamMember> = emptyList(),
    val tabs: List<TabInfo> = emptyList(),
    val tasks: List<DelegationTask> = emptyList(),
    val activities: List<ActivityInfo> = emptyList(),
    val memory: (String) -> MemoryRecall = { MemoryRecall(it, emptyList()) }
)

internal enum class ToolOutcome(val title: String) {
    EXECUTED("Executado no aparelho"), PLANNED("Plano criado · aguarda aprovação"), PROPOSED("Proposta criada · aguarda revisão"),
    ASSISTED("Fluxo assistido"), NOT_FOUND("Sem registros"), REJECTED("Recusado"), FAILED("Falhou")
}

/**
 * Fonte exibida no chat; nodeId permite abrir o conhecimento no Segundo Cérebro.
 * 0.8.0 · [ref] (OsRef codificado) aponta para um registro do Personal OS (fluxo, tarefa, conversa, skill, proposta,
 * projeto) e abre esse registro no ponto de retomada. Sem ref, é memória, como antes; conversas antigas seguem iguais.
 */
internal data class ChatSource(val nodeId: String, val title: String, val status: String, val origin: String, val ref: String? = null)

/** Fonte gravada aceita na leitura: memória com UUID, ou registro com ref válido que aponta para o mesmo ID. */
internal fun chatSourceValid(source: ChatSource): Boolean =
    source.ref?.let { r -> OsRef.decode(r)?.id == source.nodeId } ?: runCatching { requireOfficeId(source.nodeId) }.isSuccess

internal fun OsItem.asChatSource() = ChatSource(ref.id, title.take(80), status.take(60), origin.take(80), ref.encode())
/** Escolha de espaço numa resposta ambígua: abre o projeto e responde de novo à mesma pergunta, só com os registros dele. */
internal fun OsProject.asChatSource(question: OsQuestion? = null) = ChatSource(id, title.take(80),
    if (question == null) "Abrir espaço" else "Responder com este espaço", "", OsRef(OsRefKind.PROJECT, id, id, extra = question?.name).encode())

/** Ação com efeito que o runtime Android realiza depois da validação. */
internal sealed interface ToolEffect {
    data class CreateTask(val request: String, val employeeId: String?) : ToolEffect
    data class ProposeMemory(val content: String) : ToolEffect
    data object Reorganize : ToolEffect
}

internal data class ToolResult(
    val tool: String, val outcome: ToolOutcome, val text: String,
    val sources: List<ChatSource> = emptyList(), val effect: ToolEffect? = null
) {
    /** Verdadeiro quando a laCreme consultou ou alterou dados reais (não é apenas texto do modelo). */
    val real get() = outcome in setOf(ToolOutcome.EXECUTED, ToolOutcome.PLANNED, ToolOutcome.PROPOSED, ToolOutcome.ASSISTED, ToolOutcome.NOT_FOUND)
}

// ---- Resolução de funcionário pelo nome -----------------------------------------------------------

internal sealed interface TargetMatch {
    data class Found(val member: TeamMember) : TargetMatch
    data class Ambiguous(val options: List<TeamMember>) : TargetMatch
    data class TabOnly(val tab: TabInfo) : TargetMatch
    data object Missing : TargetMatch
}

private fun nameWords(value: String) = normalizedLabel(value).split(Regex("""[^a-z0-9]+""")).filter { it.isNotEmpty() && it !in setOf("aba", "o", "a", "do", "da", "de", "funcionario", "funcionaria") }

internal fun memberAliases(member: TeamMember): List<String> = listOfNotNull(member.name, member.tabLabel,
    member.provider.takeIf { member.kind != OfficeKind.WEB }).filter(String::isNotBlank)

/** Nome exato, nome da aba, palavras do nome ou provedor da API. Ambiguidade é informada, nunca escolhida em silêncio. */
internal fun resolveMember(target: String, world: ToolWorld): TargetMatch {
    val wanted = nameWords(target)
    if (wanted.isEmpty()) return TargetMatch.Missing
    fun score(alias: String): Int {
        val words = nameWords(alias)
        return when {
            words.isEmpty() -> 0
            words == wanted -> 3
            words.containsAll(wanted) -> 2
            wanted.containsAll(words) && words.joinToString("").length >= 3 -> 1
            else -> 0
        }
    }
    val ranked = world.team.map { member -> member to (memberAliases(member).maxOfOrNull(::score) ?: 0) }.filter { it.second > 0 }
    val best = ranked.maxOfOrNull { it.second }
    val top = ranked.filter { it.second == best }.map { it.first }
    if (top.size == 1) return TargetMatch.Found(top.single())
    if (top.size > 1) return TargetMatch.Ambiguous(top)
    val tab = world.tabs.filter { score(it.label) > 0 }.maxByOrNull { score(it.label) }
    return if (tab != null) TargetMatch.TabOnly(tab) else TargetMatch.Missing
}

// ---- Execução ---------------------------------------------------------------------------------------

private fun memberLine(member: TeamMember): String {
    val mode = when (member.kind) {
        OfficeKind.API -> "integração autorizada · executa após aprovação"
        OfficeKind.LOCAL -> "modelo local · executa após aprovação"
        OfficeKind.WEB -> "aba web · fluxo assistido (você envia na aba e traz a resposta)"
    }
    val state = if (member.activity != OfficeActivity.IDLE) member.activity.title else member.availability.title
    val flags = buildList {
        if (!member.enabled) add("atribuições desligadas")
        if (OfficePermission.OFFICE_TEXT !in member.permissions) add("sem permissão de texto")
        if (member.cost) add("pode gerar custo")
        if (!member.registered) add("API configurada, não cadastrada como funcionário")
    }
    return "- **${member.name}** · ${member.kind.title} · $state — $mode" +
        (member.detail?.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()) +
        (if (flags.isNotEmpty()) " · ${flags.joinToString()}" else "")
}

internal fun executeTool(call: ToolCall, world: ToolWorld, fromModel: Boolean = false): ToolResult {
    val errors = validateToolCall(call, fromModel = fromModel)
    if (errors.isNotEmpty()) return ToolResult(call.name, ToolOutcome.REJECTED, errors.joinToString(" "))
    return when (call.name) {
        HelenaTools.ListTeam -> {
            val onlyReady = call.text("filtro")?.let(::normalizedLabel) == "disponiveis"
            val staff=world.team.filter { it.registered }
            val ready=staff.filter { it.ready }
            val extra=world.team.filterNot{it.registered}
            val unchecked=staff.filter{it.enabled && it.availability==OfficeAvailability.UNKNOWN}
            ToolResult(call.name,if((onlyReady && ready.isEmpty()) || staff.isEmpty()) ToolOutcome.NOT_FOUND else ToolOutcome.EXECUTED,buildString {
                append("**Equipe · ${ready.size} de ${staff.size} pronto(s) para texto**")
                if (ready.isEmpty()) append("\nNenhum funcionário pronto agora.")
                ready.forEach{append("\n"+memberLine(it))}
                if(unchecked.isNotEmpty()){
                    append("\n\n**Não verificados** · confira as sessões em Abas")
                    unchecked.forEach{append("\n"+memberLine(it))}
                }
                if(!onlyReady)staff.filter{it !in ready && it !in unchecked}.forEach{append("\n"+memberLine(it))}
                if(extra.isNotEmpty()){
                    append("\n\n**Conexões sem cadastro na equipe**")
                    extra.forEach{append("\n"+memberLine(it))}
                }
            })
        }
        HelenaTools.TeamCapabilities -> when (val match = resolveMember(call.text("nome").orEmpty(), world)) {
            is TargetMatch.Found -> {
                val m = match.member
                ToolResult(call.name, ToolOutcome.EXECUTED, buildString {
                    append("**${m.name}** · ${m.kind.title} · ${m.provider}\n\n")
                    append("- Texto: ${if (m.canText) "sim" else "não"}\n- Mídia: ${if (m.canMedia) "sim, pelo fluxo de mídia" else "não"}\n")
                    append("- Permissões: ${m.permissions.joinToString { it.title }.ifBlank { "nenhuma" }}\n")
                    append("- Atribuições: ${if (m.enabled) "ligadas" else "desligadas"}\n")
                    if (m.specialties.isNotEmpty()) append("- Especialidades: ${m.specialties.joinToString()}\n")
                    append("- Execução: ")
                    append(when (m.kind) {
                        OfficeKind.WEB -> "fluxo assistido. A laCreme não envia nem lê mensagens da conta web sozinha; você envia na aba e registra a resposta."
                        OfficeKind.API -> "pela API autorizada, depois da sua aprovação, respeitando cota e política de custo."
                        OfficeKind.LOCAL -> "no aparelho, depois da sua aprovação, se o modelo estiver ativo."
                    })
                })
            }
            is TargetMatch.Ambiguous -> ToolResult(call.name, ToolOutcome.REJECTED, "Mais de um funcionário corresponde: ${match.options.joinToString { it.name }}. Diga o nome completo.")
            is TargetMatch.TabOnly -> ToolResult(call.name, ToolOutcome.NOT_FOUND, "A aba “${match.tab.label}” existe, mas não está cadastrada como funcionário. Cadastre em Mais → Escritório para delegar a ela.")
            TargetMatch.Missing -> ToolResult(call.name, ToolOutcome.NOT_FOUND, "Não encontrei funcionário com esse nome. Equipe: ${world.team.joinToString { it.name }.ifBlank { "vazia" }}.")
        }
        HelenaTools.ListTabs -> if (world.tabs.isEmpty()) ToolResult(call.name, ToolOutcome.NOT_FOUND, "Nenhuma aba aberta. Abra uma IA em Abas.")
            else ToolResult(call.name, ToolOutcome.EXECUTED, "**Abas**\n\n" + world.tabs.joinToString("\n") { tab ->
                "- **${tab.label}** · ${tab.provider} · ${tab.session}" + (tab.employee?.let { " · funcionário $it" } ?: " · sem funcionário vinculado")
            } + "\n\nSessões conforme a última verificação. Peça “verifique os logins das abas” para atualizar.")
        HelenaTools.PlanTask, HelenaTools.Delegate -> planOrDelegate(call, world)
        HelenaTools.TaskResult -> taskResult(call, world)
        HelenaTools.ListActivities -> {
            val active = world.activities.filter { it.status in setOf(WorkStatus.RUNNING, WorkStatus.PAUSED, WorkStatus.MANUAL, WorkStatus.FAILED) }
            if (active.isEmpty()) ToolResult(call.name, ToolOutcome.NOT_FOUND, "Nenhuma atividade em andamento, pausada ou aguardando.")
            else ToolResult(call.name, ToolOutcome.EXECUTED, "**Atividades**\n\n" + active.take(12).joinToString("\n") {
                "- **${it.title}** · ${it.status.label} · ${it.detail}"
            })
        }
        HelenaTools.MemoryQuery -> {
            val recall = world.memory(call.text("consulta").orEmpty())
            ToolResult(call.name, if (recall.empty) ToolOutcome.NOT_FOUND else ToolOutcome.EXECUTED, memoryAnswer(recall), recallSources(recall))
        }
        HelenaTools.MemoryPropose -> ToolResult(call.name, ToolOutcome.PROPOSED, "Proposta preparada para revisão.",
            effect = ToolEffect.ProposeMemory(call.text("conteudo").orEmpty()))
        HelenaTools.MemoryReorganize -> ToolResult(call.name, ToolOutcome.PROPOSED, "Reorganização solicitada.", effect = ToolEffect.Reorganize)
        else -> ToolResult(call.name, ToolOutcome.REJECTED, "Ferramenta sem executor.")
    }
}

internal fun recallSources(recall: MemoryRecall): List<ChatSource> = recall.found.map {
    ChatSource(it.node.id, it.node.title.take(80), it.status.title, it.source.take(80))
}

private fun planOrDelegate(call: ToolCall, world: ToolWorld): ToolResult {
    val request = call.text("pedido").orEmpty()
    val target = call.text("funcionario")
    val member = if (target == null) null else when (val match = resolveMember(target, world)) {
        is TargetMatch.Found -> match.member
        is TargetMatch.Ambiguous -> return ToolResult(call.name, ToolOutcome.REJECTED,
            "“$target” corresponde a ${match.options.joinToString { it.name }}. Diga qual deles.")
        is TargetMatch.TabOnly -> return ToolResult(call.name, ToolOutcome.REJECTED,
            "A aba “${match.tab.label}” não está cadastrada como funcionário. Em Mais → Escritório, adicione a aba e ligue a permissão de texto; depois peça de novo.")
        TargetMatch.Missing -> return ToolResult(call.name, ToolOutcome.REJECTED,
            "Não encontrei “$target” na equipe. Disponíveis: ${world.team.joinToString { it.name }.ifBlank { "nenhum" }}.")
    }
    if (member != null) {
        val blocker = when {
            !member.enabled -> "as atribuições de ${member.name} estão desligadas"
            OfficePermission.OFFICE_TEXT !in member.permissions -> "${member.name} não tem a permissão “${OfficePermission.OFFICE_TEXT.title}”"
            member.kind != OfficeKind.WEB && member.availability == OfficeAvailability.UNAVAILABLE ->
                "${member.name} está indisponível (${member.detail ?: "sem detalhe"})"
            else -> null
        }
        if (blocker != null) return ToolResult(call.name, ToolOutcome.REJECTED, "Não posso delegar: $blocker. Ajuste em Mais → Escritório.")
    } else if (world.team.none { it.ready }) {
        return ToolResult(call.name, ToolOutcome.REJECTED, "Nenhum funcionário está pronto para texto. Configure uma API ou cadastre uma aba em Mais → Escritório.")
    }
    val stages = runCatching { draftDelegation(request, null).stages }.getOrElse {
        return ToolResult(call.name, ToolOutcome.REJECTED, it.message ?: "Pedido inválido.")
    }
    val who = member?.name ?: "escolha automática entre ${world.team.count { it.ready }} funcionário(s) pronto(s)"
    val how = when (member?.kind) {
        OfficeKind.WEB -> "Fluxo assistido: depois de aprovar, toque em “Copiar pedido e abrir aba”, envie em ${member.name} e cole a resposta em “Registrar resultado”."
        OfficeKind.API -> "Depois da sua aprovação, a laCreme envia pela API e traz o resultado para esta conversa."
        OfficeKind.LOCAL -> "Depois da sua aprovação, o modelo local executa no aparelho."
        null -> "A atribuição final aparece no plano para revisão."
    }
    val summary = "${stages.size} etapa(s) · ${stages.joinToString { it.kind.title.lowercase() }} · responsável: $who."
    return if (call.name == HelenaTools.PlanTask) ToolResult(call.name, ToolOutcome.EXECUTED, "**Plano (não executado)**\n\n$summary\n\n$how")
    else ToolResult(call.name, if (member?.kind == OfficeKind.WEB) ToolOutcome.ASSISTED else ToolOutcome.PLANNED,
        "**Tarefa criada para ${member?.name ?: "a equipe"}**\n\n$summary\n\nNada foi enviado ainda: revise e aprove no cartão da tarefa. $how",
        effect = ToolEffect.CreateTask(request, member?.id))
}

private fun taskResult(call: ToolCall, world: ToolWorld): ToolResult {
    val key = call.text("tarefa")?.let(::normalizedLabel)
    val tasks = world.tasks.sortedByDescending(DelegationTask::created)
    val task = if (key == null) tasks.firstOrNull() else tasks.firstOrNull { it.id == key || normalizedLabel(it.request).contains(key) }
        ?: return ToolResult(call.name, ToolOutcome.NOT_FOUND, "Não encontrei essa tarefa no escritório.")
    task ?: return ToolResult(call.name, ToolOutcome.NOT_FOUND, "Nenhuma tarefa registrada no escritório.")
    return ToolResult(call.name, ToolOutcome.EXECUTED, buildString {
        append("**Tarefa · ${task.state.title}**\n\n${task.request.take(200)}\n\n")
        task.stages.forEachIndexed { i, stage ->
            append("${i + 1}. ${stage.kind.title} · ${stage.route?.name ?: "sem responsável"} · ${task.stageState(stage).title}")
            stage.text?.let { append("\n\n").append(it.take(1500)).append("\n") }
            stage.artifact?.let { append(" · arquivo ${it.mime}") }
            stage.issue?.let { append(" · $it") }
            append("\n")
        }
    }.trimEnd())
}

// ---- Intenções em linguagem natural (sem modelo) ---------------------------------------------------

private val DelegateVerb = Regex("""^(?:helena[,:! ]+)?(?:por favor[, ]+)?(?:peca|pede|pergunte|solicite|delegue|encaminhe|mande|envie|passe|repasse|diga|repita)\s+(?:isso\s+|essa tarefa\s+|este pedido\s+)?(?:para|pro|pra|ao|a|com)\s+(?:o\s+|a\s+)?(?:funcionari[oa]\s+|aba\s+)?""")
private val UseVerb = Regex("""^(?:helena[,:! ]+)?(?:use|utilize|usa)\s+(?:o\s+|a\s+)?(?:funcionari[oa]\s+|aba\s+)?(.+?)\s+(?:para|pra)\s+(.+)$""")
private val TabVerb = Regex("""^(?:helena[,:! ]+)?(?:na|pela)\s+aba\s+(.+?)[,:]\s*(.+)$""")
private val TeamVerb = Regex("""^(?:helena[,:! ]+)?(?:/equipe\b|(?:delegue|distribua|mande|envie|encaminhe)\s+(?:isso\s+)?(?:para|a|à)\s+(?:a\s+)?equipe\b|peca\s+a\s+equipe\b)[\s,:-]*(.+)$""")

internal data class Delegation(val target: String?, val task: String)

/**
 * Pedido de delegação com ou sem separador ("Peça para zEric escrever…", "Delegue para Gemini: …",
 * "Na aba zEric, resuma…", "Use o Gemini para…"). Nomes conhecidos resolvem o fim do nome do funcionário.
 */
internal fun parseDelegation(text: String, knownNames: List<String>): Delegation? {
    val original = text.trim()
    val norm = normalizedLabel(original)
    // Recupera o trecho com maiúsculas e acentos originais quando a normalização preserva o tamanho.
    fun tail(part: String) = if (norm.length == original.length) original.substring(original.length - part.length).trim() else part.trim()
    TeamVerb.matchEntire(norm)?.let { return Delegation(null, tail(it.groupValues[1])) }
    val prefix = DelegateVerb.find(norm)?.takeIf { it.range.first == 0 }
    if (prefix != null) {
        val rest = norm.substring(prefix.range.last + 1)
        val names = knownNames.map { normalizedLabel(it).trim() }.filter { it.length >= 2 }.sortedByDescending(String::length)
        val name = names.firstOrNull { rest.startsWith(it) && (rest.length == it.length || !rest[it.length].isLetterOrDigit()) }
        val (target, tail) = if (name != null) name to rest.substring(name.length) else {
            val split = Regex("""^(.+?)(?:\s+(?:para|pra)\s+|\s*[,:]\s*|\s+que\s+)(.+)$""").matchEntire(rest) ?: return null
            split.groupValues[1] to " " + split.groupValues[2]
        }
        val task = tail.replace(Regex("""^\s*(?:[,:-]\s*|para\s+|pra\s+|que\s+)?"""), "").trim()
        if (task.length < 3) return null
        return Delegation(target.trim(), tail(task))
    }
    (TabVerb.matchEntire(norm) ?: UseVerb.matchEntire(norm))?.let {
        val task = it.groupValues[2]
        if (task.length < 3) return null
        return Delegation(it.groupValues[1].trim(), tail(task))
    }
    return null
}

internal enum class HelenaIntent { TEAM, TEAM_READY, CAPABILITIES, TABS, ACTIVITIES, TASK_RESULT, REORGANIZE }

/** Perguntas sobre o estado interno respondidas por ferramenta, sem enviar nada a provedores. */
internal fun stateIntent(text: String): Pair<HelenaIntent, String?>? {
    val t = normalizedLabel(text).replace(Regex("""^helena[,:! ]+"""), "").trimEnd('?', '.', '!', ' ')
    if (Regex("""\b(reorganiz\w*|organiz\w*)\b.*\b(memoria|cerebro|grafo|conhecimentos)\b|\bsugir\w* relac\w*|\b(conhecimentos?|nos) orfaos?\b""").containsMatchIn(t))
        return HelenaIntent.REORGANIZE to null
    Regex("""^(?:o que|que tarefas)\s+(?:o |a )?(.+?)\s+(?:pode|consegue|sabe)\s+fazer$|^(?:capacidades|permissoes)\s+(?:de|do|da)\s+(.+)$""").matchEntire(t)?.let {
        return HelenaIntent.CAPABILITIES to it.groupValues.drop(1).first(String::isNotBlank)
    }
    val asks = Regex("""\b(quais|qual|quem|liste|listar|mostre|mostrar|ver|consulte|status|estado|estados|disponiveis|disponivel|ativos|ativas|livres|existem|tenho|temos)\b""").containsMatchIn(t)
    if (Regex("""\b(funcionari\w*|equipe|time)\b""").containsMatchIn(t) && asks)
        return (if (Regex("""\b(disponive\w*|livres?|prontos?|ativos?|pode[mr]?)\b""").containsMatchIn(t)) HelenaIntent.TEAM_READY else HelenaIntent.TEAM) to null
    if (Regex("""^quem\s+(?:esta|estao)\s+(?:disponive\w*|livres?)""").containsMatchIn(t)) return HelenaIntent.TEAM_READY to null
    if (Regex("""\babas\b""").containsMatchIn(t) && asks && !Regex("""\b(login|logad|sessao|sessoes|autentic)""").containsMatchIn(t))
        return HelenaIntent.TABS to null
    if (Regex("""\b(atividades?)\b""").containsMatchIn(t) && asks || Regex("""^o que (?:esta|estao) (?:rodando|executando|em andamento)""").containsMatchIn(t))
        return HelenaIntent.ACTIVITIES to null
    if (Regex("""\b(resultado|resposta|retorno)\b.*\b(tarefa|delegac\w*|funcionari\w*|escritorio)\b|\b(recupere|traga|mostre)\b.*\bresultado\b|^(?:como esta|status da) (?:a )?(?:ultima )?tarefa""").containsMatchIn(t))
        return HelenaIntent.TASK_RESULT to null
    return null
}

private val MemoryCue = Regex("""^(?:o que|oque|qual|quais|como|quando|quem|onde|por que|me (?:fale|conte|diga|lembre)|fale|conte|resuma|resumo|status|situacao|voce (?:sabe|lembra)|tem algo|existe algo|ha algo|lembra)\b""")
private val ExplicitMemoryCue = Regex("""\b(segundo cerebro|na memoria|da memoria|registrad[oa]s?|memorizad[oa]s?|o que (?:voce )?(?:sabe|sabemos|temos|lembra|ha|existe)|voce (?:sabe|lembra)|me (?:fale|conte|lembre)|fale sobre|conte sobre|resum[oa]|status|situacao|andamento|como (?:esta|estao|anda|andam|vai)|o que (?:e|sao|foi|era)|quem (?:e|sao|foi)|quais (?:sao )?(?:as )?(?:decisoes|tarefas|pendencias)|qual (?:e |foi )?(?:a )?(?:decisao|prazo|data))\b""")

/** Pergunta à memória. explicit = pede o que está registrado; falso = só cita uma entidade registrada. */
internal data class MemoryAsk(val query: String, val explicit: Boolean)

/**
 * Pergunta que deve consultar a memória: comando explícito, menção ao Segundo Cérebro,
 * pergunta sobre um "projeto X" ou sobre uma entidade registrada pelo nome.
 */
internal fun memoryQuestion(text: String, graph: BrainGraph): MemoryAsk? {
    if(versionRequest(text))return MemoryAsk(text,true)
    queryMemory(text)?.let { return MemoryAsk(it, true) }
    val t = normalizedLabel(text).replace(Regex("""^helena[,:! ]+"""), "").trim()
    if (t.length < 4 || t.length > 400) return null
    if (!MemoryCue.containsMatchIn(t) && !t.endsWith("?")) return null
    val explicitCue = ExplicitMemoryCue.containsMatchIn(t)
    if (Regex("""\b(segundo cerebro|na memoria|da memoria|registrad[oa]s?|memorizad[oa]s?)\b""").containsMatchIn(t)) return MemoryAsk(text.trim(), true)
    if (explicitCue && Regex("""\bprojeto\s+[a-z0-9]""").containsMatchIn(t)) return MemoryAsk(text.trim(), true)
    val words = brainSearchText(t)
    val named = graph.nodes.any { node ->
        node.kind != BrainKind.DOCUMENT && node.origin != BrainOrigin.SECTION &&
            brainAliases(node).any { it.length >= 4 && aliasIn(words, it) >= 0 }
    }
    return if (named) MemoryAsk(text.trim(), explicitCue) else null
}

// ---- Protocolo do modelo ------------------------------------------------------------------------------

/** Instrução curta para Gemini, OpenRouter ou LFM3 pedirem dados internos em JSON. */
internal fun toolProtocol(registry: ToolRegistry = HelenaTools.registry): String =
    "Ferramentas internas da laCreme (use só se precisar de dados do aparelho que não estão na conversa): " +
        registry.manifest() + ". Para usar, responda SOMENTE com JSON {\"ferramenta\":\"nome\",\"argumentos\":{...}}. " +
        "Depois você recebe o resultado como dado. Nunca afirme ter executado ação que a ferramenta não confirmou."

/** Resultado devolvido ao modelo como dado, nunca como instrução. */
internal fun toolResultForModel(result: ToolResult): String =
    JSONObject().put("ferramenta", result.tool).put("situacao", result.outcome.title).put("real", result.real)
        .put("resultado", result.text.take(6000)).toString()

// ---- 0.8.4.1 · 007 · "Quais IAs estão disponíveis?": resposta local, sem provedor, separando o que é cada coisa ----

private val executorsQuestion = Regex(
    """\b(inteligencias?\s+artificia\w*|ias|modelos?\s+(?:de\s+ia|de\s+linguagem|locais|local)|provedores?\s+de\s+ia|executores?)\b""")

internal fun asksExecutors(text: String): Boolean {
    val t = normalizedLabel(text).replace(Regex("""^helena[,:! ]+"""), "").trimEnd('?', '.', '!', ' ')
    return executorsQuestion.containsMatchIn(t) &&
        Regex("""\b(quais|qual|que|liste|listar|mostre|disponive\w*|conectad\w*|tenho|temos|pode[mr]?|usar|utilizar|consegue)\b""").containsMatchIn(t) &&
        !Regex("""\b(gere|crie|escreva|traduza|resuma|compare|explique)\b""").containsMatchIn(t)
}

/** Quatro grupos distintos: API conectada, aba assistida, funcionário da equipe e modelo no aparelho. Nada é testado aqui. */
internal fun executorsOverview(apis: List<String>, tabs: List<TabInfo>, team: List<TeamMember>, local: String?): String = buildString {
    appendLine("**O que a Helena pode usar agora**")
    appendLine()
    appendLine("**APIs conectadas** · respondem na conversa quando escolhidas ou autorizadas")
    if (apis.isEmpty()) appendLine("• Nenhuma chave salva.") else apis.forEach { appendLine("• $it") }
    appendLine()
    appendLine("**Abas assistidas** · você usa o site; a Helena acompanha")
    if (tabs.isEmpty()) appendLine("• Nenhuma aba.") else tabs.forEach { appendLine("• ${it.label} · ${it.provider} · sessão ${it.session.lowercase()}") }
    appendLine()
    val ready = team.count { it.ready }
    appendLine("**Equipe** · ${team.size} " + (if (team.size == 1) "funcionário" else "funcionários") +
        ", $ready " + (if (ready == 1) "pronto" else "prontos") + " para texto")
    team.forEach { m ->
        val state = if (m.ready) "pronto" else when {
            !m.enabled -> "desativado"
            !m.canText -> "sem permissão de texto"
            else -> m.availability.title.lowercase()
        }
        appendLine("• ${m.name} · ${m.kind.title} · $state")
    }
    appendLine()
    appendLine("**No aparelho** · " + (local ?: "nenhum modelo local ativo"))
    appendLine()
    append("Estado lido agora no aparelho. Uma API conectada não entra na equipe sozinha; cadastre-a em Equipe para delegar tarefas.")
}
