package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

// 0.7.9 · Central de integrações por Workspace. Regras puras: registro dos servidores MCP (sem tokens: eles ficam no
// cofre do Android Keystore), ativação explícita por projeto, verificação real antes de contar como pronto, entradas
// unificadas (local, API autorizada, aba assistida e ferramenta externa) e a sugestão de executor da Helena, que é
// uma regra por palavras-chave, explicada e sempre trocável por você.

internal enum class IntegrationKind(val title: String, val short: String) {
    LOCAL("Local · no aparelho", "Local"),
    API("API autorizada", "API"),
    TAB("Aba assistida · envio manual", "Aba"),
    MCP("Ferramenta externa · MCP", "MCP")
}

internal enum class McpServerStatus(val title: String) {
    UNVERIFIED("Configurado, ainda não verificado"), READY("Verificado"), FAILED("Falhou na última verificação")
}

/** Ferramenta guardada no registro com o contrato visto na última verificação. */
internal data class McpServerRecord(
    val id: String,
    val name: String,
    val url: String,
    val hasToken: Boolean = false,
    val activeProjects: Set<String> = emptySet(),
    val tools: List<McpTool> = emptyList(),
    val status: McpServerStatus = McpServerStatus.UNVERIFIED,
    val lastCheck: Long? = null,
    val lastResult: String? = null,
    val protocol: String? = null,
    val serverName: String? = null,
    val demo: Boolean = false,
    val created: Long = 0
) {
    val destination get() = mcpDestination(url)
    fun activeIn(projectId: String?) = projectId != null && projectId in activeProjects
    fun tool(name: String) = tools.firstOrNull { it.name == name }

    fun encode(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url).put("hasToken", hasToken)
        .put("active", JSONArray(activeProjects.sorted())).put("tools", JSONArray(tools.map(McpTool::encode))).put("status", status.name)
        .put("lastCheck", lastCheck ?: JSONObject.NULL).put("lastResult", lastResult ?: JSONObject.NULL).put("protocol", protocol ?: JSONObject.NULL)
        .put("serverName", serverName ?: JSONObject.NULL).put("demo", demo).put("created", created)

    companion object {
        fun decode(j: JSONObject): McpServerRecord {
            fun opt(k: String) = if (j.isNull(k)) null else j.optString(k).takeIf(String::isNotEmpty)
            val active = j.optJSONArray("active") ?: JSONArray()
            val tools = j.optJSONArray("tools") ?: JSONArray()
            val url = j.getString("url")
            mcpEndpointIssue(url)?.let { throw IllegalArgumentException(it) }
            return McpServerRecord(j.getString("id").also(::requireOfficeId), j.getString("name").take(60), url, j.optBoolean("hasToken"),
                List(active.length(), active::getString).onEach(::requireOfficeId).toSet(),
                List(minOf(tools.length(), McpMaxTools)) { McpTool.decode(tools.getJSONObject(it)) },
                runCatching { McpServerStatus.valueOf(j.optString("status")) }.getOrDefault(McpServerStatus.UNVERIFIED),
                if (j.isNull("lastCheck") || !j.has("lastCheck")) null else j.getLong("lastCheck"), opt("lastResult"), opt("protocol"),
                opt("serverName"), j.optBoolean("demo"), j.optLong("created"))
        }
    }
}

internal const val MaxMcpServers = 12

internal data class IntegrationsState(val servers: List<McpServerRecord> = emptyList()) {
    fun server(id: String) = servers.firstOrNull { it.id == id }
    fun encode(): JSONObject = JSONObject().put("format", "lacreme-integrations").put("version", 1)
        .put("servers", JSONArray(servers.map(McpServerRecord::encode)))

    companion object {
        fun decode(j: JSONObject): IntegrationsState {
            require(j.optString("format") == "lacreme-integrations" && j.optInt("version") == 1) { "Registro de integrações incompatível." }
            val a = j.getJSONArray("servers")
            return IntegrationsState(List(minOf(a.length(), MaxMcpServers)) { a.getJSONObject(it) }.mapNotNull { runCatching { McpServerRecord.decode(it) }.getOrNull() })
        }
    }
}

/** Arquivo privado do app. Sem tokens, sem cookies: só endereço, nome, ativações e o contrato visto das ferramentas. */
internal class IntegrationsStore(private val directory: File) {
    private val file = File(directory, "integrations-v1.json")
    @Synchronized fun load(): IntegrationsState = if (!file.isFile) IntegrationsState()
        else runCatching { IntegrationsState.decode(JSONObject(readBrainBytes(file, 2 * 1024 * 1024).toString(Charsets.UTF_8))) }.getOrDefault(IntegrationsState())
    @Synchronized fun save(state: IntegrationsState) {
        directory.mkdirs()
        writeBrainFile(file, state.encode().toString().toByteArray())
    }
}

/** Novo servidor: inativo em todos os projetos e não verificado. Nada é ativado por padrão. */
internal fun newMcpServer(state: IntegrationsState, name: String, url: String, hasToken: Boolean, now: Long, demo: Boolean = false): Pair<McpServerRecord?, String?> {
    val clean = name.trim().filterNot(Char::isISOControl).take(60)
    if (clean.isBlank()) return null to "Dê um nome ao servidor."
    if (containsCredential(clean)) return null to "Remova credenciais do nome."
    mcpEndpointIssue(url)?.let { return null to it }
    if (state.servers.size >= MaxMcpServers) return null to "Use até $MaxMcpServers servidores. Remova um que não usa mais."
    if (state.servers.any { mcpDestination(it.url) == mcpDestination(url) && !demo }) return null to "Este endereço já está registrado."
    return McpServerRecord(UUID.randomUUID().toString(), clean, url.trim(), hasToken, created = now, demo = demo) to null
}

/** Resultado de uma verificação real (initialize + tools/list). Só assim o servidor passa a contar como verificado. */
internal fun McpServerRecord.verified(session: McpSession, tools: List<McpTool>, now: Long): McpServerRecord {
    val changed = this.tools.filter { old -> tools.firstOrNull { it.name == old.name }?.schemaHash != old.schemaHash }.map { it.name }
    val note = buildString {
        append("${tools.size} ferramenta(s) · protocolo ${session.protocol}")
        if (changed.isNotEmpty()) append(" · contrato alterado: ${changed.joinToString()} (aprovações e etapas antigas deixam de valer)")
    }
    return copy(tools = tools, status = McpServerStatus.READY, lastCheck = now, lastResult = note, protocol = session.protocol, serverName = session.serverName)
}

internal fun McpServerRecord.failed(e: Exception, now: Long): McpServerRecord =
    copy(status = McpServerStatus.FAILED, lastCheck = now, lastResult = ((e as? McpException)?.kind?.title?.let { "$it: " } ?: "") + (e.message ?: "falha").take(200))

// ---- Etapa de ferramenta em fluxos ----------------------------------------------------------------------------------

/** Referência estável de uma ferramenta MCP numa etapa: servidor, nome e o hash do contrato visto ao montar a etapa. */
internal data class WorkflowToolRef(val serverId: String, val tool: String, val schemaHash: String, val outputs: List<String> = emptyList()) {
    fun encode(): JSONObject = JSONObject().put("server", serverId).put("tool", tool).put("schema", schemaHash).put("outputs", JSONArray(outputs))
    companion object {
        fun decode(j: JSONObject): WorkflowToolRef {
            val o = j.optJSONArray("outputs") ?: JSONArray()
            return WorkflowToolRef(j.getString("server").also(::requireOfficeId), j.getString("tool").take(64), j.getString("schema").take(64),
                List(minOf(o.length(), 20), o::getString).filter { WorkflowFieldPattern.matches(it) })
        }
    }
}

/** Situação da ferramenta para um projeto: pronta ou o motivo exato do bloqueio. */
internal data class McpToolCheck(val reason: String?, val serverName: String, val destination: String, val tool: McpTool?, val url: String? = null, val helenaBridge: Boolean = false) {
    val ok get() = reason == null
}

internal fun checkTool(state: IntegrationsState, projectId: String, ref: WorkflowToolRef): McpToolCheck {
    val server = state.server(ref.serverId) ?: return McpToolCheck("O servidor MCP desta etapa foi removido. Escolha outra ferramenta.", "servidor removido", "—", null)
    val dest = server.destination
    fun no(text: String) = McpToolCheck(text, server.name, dest, server.tool(ref.tool), server.url)
    if (server.serverName == "helena-bridge" && server.activeProjects.size > 1)
        return no("A ponte exige um único projeto. Desative os vínculos extras em Integrações.")
    if (!server.activeIn(projectId)) return no("“${server.name}” não está ativo neste projeto. Ative em Integrações por escolha explícita.")
    if (server.status != McpServerStatus.READY) return no("“${server.name}” ainda não foi verificado com sucesso. Toque em Testar em Integrações.")
    val tool = server.tool(ref.tool) ?: return no("A ferramenta “${ref.tool}” não existe mais em “${server.name}”.")
    if (tool.schemaHash != ref.schemaHash) return no("O contrato de “${tool.name}” mudou desde que a etapa foi montada. Revise a etapa no editor; aprovações antigas não valem.")
    tool.support.issue?.let { return no("“${tool.name}”: $it") }
    return McpToolCheck(null, server.name, dest, tool, server.url, server.serverName == "helena-bridge")
}

/** Hash da aprovação: projeto, servidor, destino, ferramenta, contrato e argumentos exatos. Qualquer mudança invalida. */
internal fun toolApprovalHash(projectId: String, serverId: String, url: String, tool: String, schemaHash: String, arguments: JSONObject): String =
    sha256Hex(listOf(projectId, serverId, mcpDestination(url), tool, schemaHash, canonicalJson(arguments)).joinToString("\n"))

// ---- Entradas da central -----------------------------------------------------------------------------------------

internal data class IntegrationEntry(
    val id: String,
    val kind: IntegrationKind,
    val name: String,
    val origin: String,
    val capabilities: List<String>,
    val availability: String,
    val ready: Boolean,
    val lastCheck: Long?,
    val data: String,
    val destination: String,
    val activeHere: Boolean,
    val detail: String? = null,
    val serverId: String? = null,
    val employeeId: String? = null
)

/**
 * Lista única do Workspace: funcionários do escritório (local, API, aba) e servidores MCP. Pronto só com verificação:
 * “Configurado” nunca conta como disponível.
 */
internal fun integrationEntries(candidates: List<WorkerCandidate>, state: IntegrationsState, projectId: String?): List<IntegrationEntry> {
    val office = candidates.map { c ->
        val kind = when (c.employee.link.kind) { OfficeKind.LOCAL -> IntegrationKind.LOCAL; OfficeKind.API -> IntegrationKind.API; OfficeKind.WEB -> IntegrationKind.TAB }
        IntegrationEntry("office:${c.employee.id}", kind, c.employee.name, c.source.provider + (c.source.profile?.takeUnless { it.startsWith("helena-") }?.let { " · perfil $it" } ?: ""),
            c.source.capabilities.map { it.title }, c.status.title + (c.status.detail?.let { " · $it" } ?: ""),
            c.employee.enabled && c.status.availability == OfficeAvailability.AVAILABLE, null,
            when (kind) {
                IntegrationKind.LOCAL -> "Nada sai do aparelho"
                IntegrationKind.API -> "Texto aprovado por você em cada envio" + if (OfficePermission.OFFICE_FILES in c.employee.permissions) " · arquivos selecionados" else ""
                else -> "Briefing aprovado, colado manualmente por você na aba"
            },
            when (kind) { IntegrationKind.LOCAL -> "Este aparelho"; IntegrationKind.API -> c.source.provider; else -> "Aba ${c.source.title} (${c.source.provider})" },
            c.employee.enabled, if (c.employee.enabled) null else "Desativado no escritório", employeeId = c.employee.id)
    }
    val mcp = state.servers.map { s ->
        val supported = s.tools.count { it.support.supported }
        IntegrationEntry("mcp:${s.id}", IntegrationKind.MCP, s.name, if (s.demo) "Servidor de demonstração no próprio aparelho" else "Servidor MCP informado por você",
            s.tools.map { t -> (t.title.ifBlank { t.name }) + if (t.support.supported) "" else " (bloqueada)" }.ifEmpty { listOf("Ferramentas aparecem após o teste") },
            s.status.title + (s.lastResult?.let { " · $it" } ?: ""), s.status == McpServerStatus.READY && supported > 0, s.lastCheck,
            "Só os argumentos exatos que você aprovar em cada chamada", s.destination, s.activeIn(projectId),
            if (s.hasToken) "Token guardado no cofre do aparelho" else "Sem token", serverId = s.id)
    }
    return office + mcp
}

// ---- Sugestão de executor (Helena) ----------------------------------------------------------------------------------

internal data class ExecutorSuggestion(val entry: IntegrationEntry?, val tool: String?, val reason: String) {
    /** A decisão é sempre de regra: nunca atribuída ao modelo. */
    val basis get() = "Regra por palavras-chave da laCreme (não é decisão do modelo). Você pode trocar antes de confirmar."
}

private val PrivateWords = Regex("""\b(privad\w*|confidencial\w*|offline|sem internet|no aparelho|sigilos\w*|pessoal|pessoais)\b""")
private val WritingWords = Regex("""\b(escrev\w*|redij\w*|redacao|analis\w*|compar\w*|briefing|traduz\w*|revis\w*)\b""")

/**
 * Helena sugere quem executa: ferramenta MCP ativa cujo nome combina com o pedido; pedido privado ou offline fica no
 * aparelho; escrita longa vai para API autorizada pronta ou, sem ela, para a aba assistida pronta; senão, o aparelho.
 */
internal fun suggestExecutor(text: String, entries: List<IntegrationEntry>, state: IntegrationsState, projectId: String?): ExecutorSuggestion {
    val t = normalizedLabel(text)
    val usable = entries.filter { it.activeHere }
    val local = entries.firstOrNull { it.kind == IntegrationKind.LOCAL && it.ready }
    if (PrivateWords.containsMatchIn(t)) return ExecutorSuggestion(local, null,
        "O pedido fala em conteúdo privado ou offline: fica no aparelho (${local?.name ?: "skills locais"}). Nada sai do celular.")
    for (server in state.servers.filter { it.activeIn(projectId) && it.status == McpServerStatus.READY }) {
        for (tool in server.tools.filter { it.support.supported }) {
            val words = normalizedLabel((tool.title.ifBlank { tool.name }).replace('_', ' ')).split(' ').filter { it.length >= 4 }
            val stems = words.map { it.take(5) }
            if (stems.isNotEmpty() && stems.all { s -> t.split(' ').any { it.startsWith(s) } }) {
                val entry = usable.firstOrNull { it.serverId == server.id }
                return ExecutorSuggestion(entry, tool.name, "O pedido cita “${tool.title.ifBlank { tool.name }}”, ferramenta de “${server.name}” ativa neste projeto. " +
                    "Só o trecho que você aprovar sai para ${server.destination}.")
            }
        }
    }
    if (WritingWords.containsMatchIn(t)) {
        usable.firstOrNull { it.kind == IntegrationKind.API && it.ready }?.let {
            return ExecutorSuggestion(it, null, "Pedido de escrita ou análise: a API autorizada “${it.name}” está pronta. O texto só sai depois da sua aprovação.")
        }
        usable.firstOrNull { it.kind == IntegrationKind.TAB && it.ready }?.let {
            return ExecutorSuggestion(it, null, "Pedido de escrita ou análise: nenhuma API pronta; a aba assistida “${it.name}” recebe o briefing que você colar.")
        }
    }
    return ExecutorSuggestion(local, null, "Nenhuma regra especial combinou: o padrão é o aparelho (${local?.name ?: "skills locais"}), sem envio.")
}


internal fun bridgeCheck(id: String?, fields: Map<String, String>): String? {
    if (id.isNullOrBlank() || fields["tarefa"] != id) return "A ponte não confirmou a tarefa aprovada. Confira o servidor."
    if (fields["situacao"] == "concluido" && fields["pronto"] == "true" && !fields["resultado"].isNullOrBlank()) return null
    if (fields["situacao"] == "cancelado") return "Cancelamento informado pela ponte. Nenhuma resposta de IA foi entregue."
    return "Sem resultado confirmado. Use a ferramenta consultar em uma nova etapa aprovada com o mesmo destino e tarefa. Não repita iniciar."
}
