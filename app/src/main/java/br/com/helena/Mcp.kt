package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

// 0.7.9 · Cliente MCP (Model Context Protocol) sem Android, transporte Streamable HTTP.
// Revisão de referência: 2025-11-25 (modelcontextprotocol.io/specification/2025-11-25). Também aceitamos servidores que
// negociam 2025-06-18 e 2025-03-26, que usam o mesmo transporte. Suportado: initialize com negociação de versão e de
// capacidades, notifications/initialized, tools/list paginado, tools/call, respostas JSON e SSE na mesma requisição,
// sessão (MCP-Session-Id), MCP-Protocol-Version, ping vindo do servidor, notifications/cancelled e DELETE da sessão.
// Não suportado (e declarado assim ao servidor, que recebe capabilities vazias): sampling, elicitation, roots, tasks,
// retomada de stream por GET/Last-Event-ID, stream GET de notificações, transporte stdio e o antigo HTTP+SSE 2024-11-05.
// Segurança: só HTTPS (validação TLS padrão do sistema, sem exceções); HTTP só para 127.0.0.1/localhost, usado pelo
// servidor de demonstração no próprio aparelho. Redirecionamentos são recusados: o token nunca segue para outro destino.

internal const val McpProtocolVersion = "2025-11-25"
internal val McpSupportedVersions = listOf("2025-11-25", "2025-06-18", "2025-03-26")
internal const val McpMaxBody = 512 * 1024
internal const val McpMaxTools = 200
internal const val McpMaxPages = 10
internal const val McpMaxSseEvents = 400
internal const val McpConnectTimeout = 10_000
internal const val McpReadTimeout = 30_000
internal const val McpMaxArgument = MaxSkillDataLength

// ---- Endereço ------------------------------------------------------------------------------------------------------

internal fun isLoopbackHost(host: String): Boolean = host.lowercase().trim('[', ']') in setOf("127.0.0.1", "localhost", "::1")

/** Motivo para recusar o endereço do servidor, ou null se ele é aceitável. */
internal fun mcpEndpointIssue(url: String): String? {
    val text = url.trim()
    if (text.isEmpty()) return "Informe o endereço do servidor MCP."
    if (text.length > 300 || text.any(Char::isISOControl) || text.contains(' ')) return "Endereço inválido."
    val uri = runCatching { URI(text) }.getOrNull() ?: return "Endereço inválido."
    if (uri.rawUserInfo != null) return "Não coloque usuário ou senha no endereço. Use o campo de token, guardado de forma protegida."
    if (containsCredential(text) || Regex("""(?i)[?&](token|key|apikey|api_key|access_token|senha)=""").containsMatchIn(text))
        return "O endereço parece conter uma credencial. Use o campo de token, que fica fora do endereço e dos registros."
    if (uri.rawFragment != null) return "Remova o fragmento (#) do endereço."
    val host = uri.host?.lowercase() ?: return "Endereço sem servidor."
    return when (uri.scheme?.lowercase()) {
        "https" -> null
        "http" -> if (isLoopbackHost(host)) null
            else "Use HTTPS. HTTP sem criptografia só é aceito para 127.0.0.1 (servidor de demonstração no próprio aparelho)."
        else -> "Use um endereço https://."
    }
}

/** Destino exibido nas prévias: esquema, servidor, porta e caminho. Nunca inclui consulta (que poderia ter dados). */
internal fun mcpDestination(url: String): String = runCatching {
    val u = URI(url.trim())
    "${u.scheme}://${u.host}${if (u.port > 0) ":${u.port}" else ""}${u.rawPath.orEmpty()}"
}.getOrDefault(url.take(80))

// ---- JSON canônico e esquema ---------------------------------------------------------------------------------------

/** JSON com chaves ordenadas: o hash do esquema e da aprovação não depende da ordem enviada pelo servidor. */
internal fun canonicalJson(value: Any?): String = when (value) {
    null, JSONObject.NULL -> "null"
    is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonicalJson(value.opt(it)) }
    is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonicalJson(value.opt(it)) }
    is String -> JSONObject.quote(value)
    is Boolean -> value.toString()
    is Number -> JSONObject.numberToString(value)
    else -> JSONObject.quote(value.toString())
}

internal enum class McpParamType(val key: String, val title: String) {
    STRING("string", "texto"), NUMBER("number", "número"), INTEGER("integer", "inteiro"), BOOLEAN("boolean", "sim/não")
}

internal data class McpParam(
    val name: String,
    val type: McpParamType,
    val description: String = "",
    val required: Boolean = false,
    val options: List<String> = emptyList(),
    val maxLength: Int? = null,
    val minLength: Int? = null,
    val minimum: Double? = null,
    val maximum: Double? = null
) {
    /** Limite efetivo de texto: o menor entre o esquema e o limite da laCreme. */
    val limit get() = minOf(maxLength ?: McpMaxArgument, McpMaxArgument)
}

/** Resultado da leitura do esquema: parâmetros suportados ou o motivo do bloqueio. */
internal data class McpSchemaSupport(val params: List<McpParam>, val issue: String?) {
    val supported get() = issue == null
}

private val McpPropertyKeys = setOf("type", "description", "title", "enum", "default", "minimum", "maximum", "maxLength", "minLength", "examples", "format")
private val McpRootKeys = setOf("type", "properties", "required", "additionalProperties", "description", "title", "\$schema")
private val McpParamName = Regex("""[A-Za-z_][A-Za-z0-9_.-]{0,63}""")

/**
 * Subconjunto de JSON Schema que a laCreme valida no aparelho: objeto com propriedades string, number, integer ou
 * boolean, com enum de textos, limites e required. Qualquer outra construção bloqueia a ferramenta com explicação.
 */
internal fun mcpInputParams(schema: JSONObject?): McpSchemaSupport {
    if (schema == null) return McpSchemaSupport(emptyList(), "A ferramenta não declarou inputSchema.")
    if (schema.optString("type") != "object") return McpSchemaSupport(emptyList(), "O esquema de entrada precisa ser um objeto (type: object).")
    schema.keys().asSequence().firstOrNull { it !in McpRootKeys }?.let {
        return McpSchemaSupport(emptyList(), "O esquema usa “$it”, que a laCreme ainda não valida no aparelho. A ferramenta fica bloqueada.")
    }
    val props = schema.optJSONObject("properties") ?: JSONObject()
    if (props.length() > 20) return McpSchemaSupport(emptyList(), "A ferramenta pede mais de 20 parâmetros.")
    val required = schema.optJSONArray("required")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty().toSet()
    val params = mutableListOf<McpParam>()
    for (name in props.keys().asSequence().toList().sorted()) {
        if (!McpParamName.matches(name)) return McpSchemaSupport(emptyList(), "Nome de parâmetro inválido: “${name.take(40)}”.")
        val p = props.optJSONObject(name) ?: return McpSchemaSupport(emptyList(), "O parâmetro “$name” não tem esquema legível.")
        p.keys().asSequence().firstOrNull { it !in McpPropertyKeys }?.let {
            return McpSchemaSupport(emptyList(), "O parâmetro “$name” usa “$it”, que a laCreme ainda não valida. A ferramenta fica bloqueada.")
        }
        val rawType = p.opt("type")
        val type = McpParamType.entries.firstOrNull { it.key == rawType }
            ?: return McpSchemaSupport(emptyList(), "O parâmetro “$name” é do tipo ${if (rawType is String) rawType else "composto"}. " +
                "Só texto, número, inteiro e sim/não são suportados nesta versão.")
        val options = p.optJSONArray("enum")?.let { a ->
            if (type != McpParamType.STRING || (0 until a.length()).any { a.opt(it) !is String })
                return McpSchemaSupport(emptyList(), "O parâmetro “$name” tem uma lista de opções que não é de textos.")
            List(a.length(), a::getString)
        }.orEmpty()
        fun num(k: String) = if (p.has(k)) p.optDouble(k).takeIf { !it.isNaN() } else null
        params += McpParam(name, type, p.optString("description").take(200), name in required, options,
            if (p.has("maxLength")) p.optInt("maxLength") else null, if (p.has("minLength")) p.optInt("minLength") else null, num("minimum"), num("maximum"))
    }
    required.firstOrNull { r -> params.none { it.name == r } }?.let {
        return McpSchemaSupport(emptyList(), "O esquema exige “$it”, mas não o descreve.")
    }
    return McpSchemaSupport(params, null)
}

/** Monta os argumentos a partir dos textos da prévia. Nunca corta valores: acima do limite, a chamada é bloqueada. */
internal fun mcpArguments(params: List<McpParam>, values: Map<String, String>): Pair<JSONObject?, List<String>> {
    val issues = mutableListOf<String>()
    val args = JSONObject()
    values.keys.filter { k -> params.none { it.name == k } }.forEach { issues += "“$it” não é um parâmetro desta ferramenta." }
    for (p in params) {
        val raw = values[p.name]
        if (raw == null || (raw.isBlank() && p.type != McpParamType.STRING)) {
            if (p.required) issues += "Preencha “${p.name}” (${p.type.title})."
            continue
        }
        when (p.type) {
            McpParamType.STRING -> {
                if (p.required && raw.isBlank()) { issues += "Preencha “${p.name}”."; continue }
                if (raw.length > p.limit) { issues += "“${p.name}” tem ${raw.length} caracteres; o limite é ${p.limit}. Escolha um trecho menor (nada é cortado em silêncio)."; continue }
                if (p.minLength != null && raw.length < p.minLength) { issues += "“${p.name}” precisa de pelo menos ${p.minLength} caracteres."; continue }
                if (p.options.isNotEmpty() && raw !in p.options) { issues += "“${p.name}” aceita: ${p.options.joinToString()}."; continue }
                if (containsCredential(raw)) { issues += "Remova senhas, códigos ou chaves de “${p.name}”."; continue }
                args.put(p.name, raw)
            }
            McpParamType.BOOLEAN -> when (raw.trim().lowercase()) {
                "true", "sim" -> args.put(p.name, true)
                "false", "nao", "não" -> args.put(p.name, false)
                else -> issues += "“${p.name}” aceita sim ou não."
            }
            McpParamType.INTEGER, McpParamType.NUMBER -> {
                val n = raw.trim().replace(',', '.').toDoubleOrNull()
                when {
                    n == null || n.isInfinite() -> issues += "“${p.name}” precisa ser um número."
                    p.type == McpParamType.INTEGER && n != Math.floor(n) -> issues += "“${p.name}” precisa ser um número inteiro."
                    p.minimum != null && n < p.minimum -> issues += "“${p.name}” precisa ser pelo menos ${p.minimum}."
                    p.maximum != null && n > p.maximum -> issues += "“${p.name}” precisa ser no máximo ${p.maximum}."
                    p.type == McpParamType.INTEGER -> args.put(p.name, n.toLong())
                    else -> args.put(p.name, n)
                }
            }
        }
    }
    return (if (issues.isEmpty()) args else null) to issues
}

// ---- Ferramentas e resultados ------------------------------------------------------------------------------------------

internal data class McpTool(
    val name: String,
    val title: String,
    val description: String,
    val inputSchema: String,
    val outputSchema: String?,
    val readOnly: Boolean?,
    val destructive: Boolean?,
    val openWorld: Boolean?
) {
    /** Hash do contrato da ferramenta. Mudou o nome, a entrada ou a saída: aprovações e etapas antigas deixam de valer. */
    val schemaHash: String get() = sha256Hex(canonicalJson(JSONObject().put("name", name).put("input", JSONObject(inputSchema))
        .put("output", outputSchema?.let(::JSONObject) ?: JSONObject.NULL))).take(16)
    val support: McpSchemaSupport get() = mcpInputParams(runCatching { JSONObject(inputSchema) }.getOrNull())
    /** Campos primitivos declarados na saída estruturada: viram saídas tipadas da etapa (ex.: palavras). */
    val outputFields: List<String> get() = outputSchema?.let { runCatching { JSONObject(it) }.getOrNull() }?.optJSONObject("properties")
        ?.let { p -> p.keys().asSequence().filter { k -> WorkflowFieldPattern.matches(k) && p.optJSONObject(k)?.optString("type") in setOf("string", "number", "integer", "boolean") }.toList().sorted() }
        .orEmpty()

    fun encode(): JSONObject = JSONObject().put("name", name).put("title", title).put("description", description)
        .put("inputSchema", JSONObject(inputSchema)).put("outputSchema", outputSchema?.let(::JSONObject) ?: JSONObject.NULL)
        .put("readOnly", readOnly ?: JSONObject.NULL).put("destructive", destructive ?: JSONObject.NULL).put("openWorld", openWorld ?: JSONObject.NULL)

    companion object {
        /** Lê uma ferramenta de tools/list. Textos vindos do servidor são dados: limpos, cortados e nunca executados. */
        fun parse(j: JSONObject): McpTool? {
            val name = j.optString("name").takeIf { McpParamName.matches(it) && it.length <= 64 } ?: return null
            val input = j.optJSONObject("inputSchema") ?: return null
            val ann = j.optJSONObject("annotations")
            fun hint(k: String) = ann?.takeIf { it.has(k) && it.opt(k) is Boolean }?.optBoolean(k)
            return McpTool(name, mcpCleanText(j.optString("title").ifBlank { ann?.optString("title").orEmpty() }, 80),
                mcpCleanText(j.optString("description"), 400), canonicalJson(input), j.optJSONObject("outputSchema")?.let(::canonicalJson),
                hint("readOnlyHint"), hint("destructiveHint"), hint("openWorldHint"))
        }
        fun decode(j: JSONObject) = McpTool(j.getString("name"), j.optString("title"), j.optString("description"),
            canonicalJson(j.getJSONObject("inputSchema")), j.optJSONObject("outputSchema")?.let(::canonicalJson),
            if (j.isNull("readOnly")) null else j.optBoolean("readOnly"), if (j.isNull("destructive")) null else j.optBoolean("destructive"),
            if (j.isNull("openWorld")) null else j.optBoolean("openWorld"))
    }
}

internal val WorkflowFieldPattern = Regex("""[A-Za-z][A-Za-z0-9_]{0,31}""")

/** Texto vindo de fora: sem controles, sem marcação de bloco de código e cortado. Nunca vira comando. */
internal fun mcpCleanText(text: String, limit: Int): String =
    text.filter { it == '\n' || !it.isISOControl() }.replace("```", "'''").trim().take(limit)

internal data class McpToolResult(val isError: Boolean, val text: String, val structured: JSONObject?, val omitted: Int) {
    /** Saídas da etapa: resultado em texto e campos primitivos da saída estruturada (tipados como texto). */
    fun outputs(): Map<String, String> = buildMap {
        put("resultado", clipWorkflowText(text.ifBlank { structured?.let(::canonicalJson).orEmpty() }, MaxWorkflowOutput))
        structured?.keys()?.asSequence()?.filter { WorkflowFieldPattern.matches(it) && it !in setOf("resultado", "estado") }?.take(20)?.forEach { k ->
            when (val v = structured.opt(k)) {
                is String -> put(k, mcpCleanText(v, 300))
                is Number, is Boolean -> put(k, v.toString())
                else -> Unit
            }
        }
    }.mapValues { (_, v) -> if (containsCredential(v)) "[omitido: possível credencial]" else v }
}

/** Interpreta o result de tools/call. Sem content legível nem saída estruturada: resposta fora do protocolo. */
internal fun parseMcpToolResult(result: JSONObject): McpToolResult {
    val content = result.opt("content")
    val structured = result.optJSONObject("structuredContent")
    if (content !is JSONArray && structured == null) throw McpException(McpFailureKind.PROTOCOL, "A resposta da ferramenta não tem content nem structuredContent.", sent = true)
    val parts = mutableListOf<String>()
    var omitted = 0
    if (content is JSONArray) for (i in 0 until minOf(content.length(), 50)) {
        val item = content.optJSONObject(i) ?: throw McpException(McpFailureKind.PROTOCOL, "Item de content malformado.", sent = true)
        when (item.optString("type")) {
            "text" -> parts += mcpCleanText(item.optString("text"), MaxWorkflowOutput)
            "image", "audio", "resource_link", "resource" -> omitted++
            else -> omitted++
        }
    }
    val isError = result.opt("isError").let { it == true }
    return McpToolResult(isError, parts.joinToString("\n\n").let { if (omitted > 0) "$it\n\n[$omitted conteúdo(s) não textual(is) omitido(s)]".trim() else it },
        structured, omitted)
}

// ---- Falhas ---------------------------------------------------------------------------------------------------------

internal enum class McpFailureKind(val title: String, val workflowFailure: String?) {
    REFUSED("Recusado pelo servidor (401/403)", null),
    EXPIRED("Sessão expirada no servidor (404)", null),
    LIMIT("Limite de uso (429)", "limite"),
    UNAVAILABLE("Servidor indisponível (503)", "servidor"),
    NETWORK("Sem conexão com o servidor", "rede"),
    TIMEOUT("Tempo esgotado", null),
    PROTOCOL("Resposta fora do protocolo MCP", null),
    TOOL("A ferramenta respondeu com erro", null),
    REDIRECT("Redirecionamento recusado", null),
    TOO_LARGE("Resposta grande demais", null),
    UNSUPPORTED("Recurso não suportado", null),
    CANCELLED("Cancelado por você", null),
    BUSY("Outra chamada em andamento", null),
    HTTP("Erro HTTP", null)
}

/** [sent]: o pedido pode ter chegado ao servidor (resultado incerto: conferir antes de repetir). */
internal class McpException(val kind: McpFailureKind, message: String, val sent: Boolean = false, val retryAfter: Long? = null) : Exception(message)

// ---- SSE -------------------------------------------------------------------------------------------------------------

internal data class SseEvent(val id: String?, val event: String?, val data: String, val retry: Long?)

/** Leitor de Server-Sent Events (WHATWG), com limite de tamanho por evento e de eventos. */
internal class SseReader(input: InputStream, private val maxBytes: Int = McpMaxBody) {
    private val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
    private var total = 0
    var count = 0
        private set

    fun next(): SseEvent? {
        var id: String? = null; var event: String? = null; var retry: Long? = null
        val data = StringBuilder()
        var hasField = false
        while (true) {
            val line = reader.readLine() ?: return if (hasField) dispatch(id, event, data, retry) else null
            total += line.length + 1
            if (total > maxBytes) throw McpException(McpFailureKind.TOO_LARGE, "O stream SSE passou de ${maxBytes / 1024} KB.", sent = true)
            if (line.isEmpty()) {
                if (!hasField) continue
                return dispatch(id, event, data, retry)
            }
            if (line.startsWith(":")) continue
            hasField = true
            val field = line.substringBefore(':')
            val value = if (':' in line) line.substringAfter(':').removePrefix(" ") else ""
            when (field) {
                "data" -> { if (data.isNotEmpty()) data.append('\n'); data.append(value) }
                "id" -> id = value
                "event" -> event = value
                "retry" -> retry = value.toLongOrNull()
            }
        }
    }

    private fun dispatch(id: String?, event: String?, data: StringBuilder, retry: Long?): SseEvent {
        count++
        if (count > McpMaxSseEvents) throw McpException(McpFailureKind.TOO_LARGE, "O servidor enviou eventos demais.", sent = true)
        return SseEvent(id, event, data.toString(), retry)
    }
}

/** Lê até [max] bytes (readNBytes só existe a partir da API 33). */
internal fun readLimited(input: InputStream, max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < max) {
        val n = input.read(buffer, 0, minOf(buffer.size, max - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

// ---- Transporte HTTP --------------------------------------------------------------------------------------------------

internal class McpHttpReply(val status: Int, val headers: Map<String, String>, val body: InputStream?, private val onClose: () -> Unit) {
    val contentType get() = headers["content-type"]?.substringBefore(';')?.trim()?.lowercase()
    fun close() = onClose()
}

/** Transporte trocável: no app e nos testes é o HttpURLConnection do sistema (TLS padrão, sem confiar em tudo). */
internal interface McpHttp {
    /** [written] é chamado assim que o corpo foi entregue à conexão: a partir daí, falha = resultado incerto. */
    fun exchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, written: () -> Unit,
        connection: (abort: () -> Unit) -> Unit): McpHttpReply
}

internal class UrlMcpHttp(private val connectTimeout: Int = McpConnectTimeout, private val readTimeout: Int = McpReadTimeout) : McpHttp {
    override fun exchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, written: () -> Unit,
        connection: (abort: () -> Unit) -> Unit): McpHttpReply {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.connectTimeout = connectTimeout
        c.readTimeout = readTimeout
        c.requestMethod = method
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        connection { runCatching { c.disconnect() } }
        if (body != null) {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            try {
                c.outputStream.use { it.write(body); it.flush() }
            } catch (e: IOException) {
                // Sem conexão estabelecida o servidor não recebeu nada.
                throw McpException(McpFailureKind.NETWORK, "Não foi possível conectar ao servidor: ${e.javaClass.simpleName}.", sent = false)
            }
            written()
        }
        val status = c.responseCode
        val h = c.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.lastOrNull().orEmpty() }
        val stream = if (status >= 400) c.errorStream else runCatching { c.inputStream }.getOrNull()
        return McpHttpReply(status, h, stream) { runCatching { stream?.close() }; c.disconnect() }
    }
}

// ---- Cliente ----------------------------------------------------------------------------------------------------------

internal data class McpSession(val id: String?, val protocol: String, val serverName: String, val serverVersion: String,
    val hasTools: Boolean, val instructions: String?)

/**
 * Cliente de um servidor MCP. Uma chamada por vez ([gate]); [abort] interrompe a chamada em andamento de outra thread e
 * avisa o servidor com notifications/cancelled. Respostas e textos do servidor são dados, nunca comandos.
 */
internal class McpClient(
    val url: String,
    private val token: () -> String? = { null },
    private val http: McpHttp = UrlMcpHttp(),
    private val clientVersion: String = "0.7.9"
) {
    @Volatile var session: McpSession? = null
        private set
    private var nextId = 1L
    private val gate = ReentrantLock()
    @Volatile private var abortCurrent: (() -> Unit)? = null
    @Volatile private var currentRequest: Any? = null
    @Volatile private var aborted = false

    init { mcpEndpointIssue(url)?.let { throw IllegalArgumentException(it) } }

    private fun headers(includeSession: Boolean = true): Map<String, String> = buildMap {
        put("Content-Type", "application/json")
        put("Accept", "application/json, text/event-stream")
        put("User-Agent", "laCreme-MCP/$clientVersion")
        session?.let { s ->
            put("MCP-Protocol-Version", s.protocol)
            if (includeSession && s.id != null) put("MCP-Session-Id", s.id)
        }
        token()?.takeIf(String::isNotBlank)?.let { put("Authorization", "Bearer $it") }
    }

    private fun <T> exclusive(block: () -> T): T {
        if (!gate.tryLock(McpReadTimeout.toLong() * 2, TimeUnit.MILLISECONDS)) throw McpException(McpFailureKind.BUSY, "Há outra chamada a este servidor em andamento.")
        try { aborted = false; return block() } finally { abortCurrent = null; currentRequest = null; gate.unlock() }
    }

    private fun retryAfter(h: Map<String, String>): Long? = h["retry-after"]?.trim()?.toLongOrNull()?.coerceIn(1, 3600)?.times(1000)

    /** Envia um pedido JSON-RPC e devolve o result. [id] null = notificação (espera 202). */
    private fun rpc(method: String, params: JSONObject?, id: Any?, includeSession: Boolean = true): JSONObject? {
        val message = JSONObject().put("jsonrpc", "2.0").put("method", method)
        if (id != null) message.put("id", id)
        if (params != null) message.put("params", params)
        var sent = false
        currentRequest = id
        val reply = try {
            http.exchange("POST", url, headers(includeSession), message.toString().toByteArray(), { sent = true }) { abortCurrent = it }
        } catch (e: McpException) { throw e } catch (e: SocketTimeoutException) {
            throw if (aborted) McpException(McpFailureKind.CANCELLED, "Chamada interrompida por você.", sent)
                else McpException(McpFailureKind.TIMEOUT, "O servidor não respondeu em ${McpReadTimeout / 1000} s.", sent)
        } catch (e: IOException) {
            throw if (aborted) McpException(McpFailureKind.CANCELLED, "Chamada interrompida por você.", sent)
                else McpException(McpFailureKind.NETWORK, "Conexão perdida: ${e.javaClass.simpleName}.", sent)
        }
        try {
            when (reply.status) {
                in 300..399 -> throw McpException(McpFailureKind.REDIRECT, "O servidor pediu redirecionamento (HTTP ${reply.status}). " +
                    "A laCreme não segue redirecionamentos para não levar o token a outro destino. Atualize o endereço.", sent)
                401, 403 -> throw McpException(McpFailureKind.REFUSED, "O servidor recusou o acesso (HTTP ${reply.status}). Confira o token.", false)
                404 -> throw McpException(if (session?.id != null && includeSession) McpFailureKind.EXPIRED else McpFailureKind.HTTP,
                    if (session?.id != null) "A sessão MCP expirou no servidor (HTTP 404). O pedido não foi processado." else "Endereço MCP não encontrado (HTTP 404).", false)
                429 -> throw McpException(McpFailureKind.LIMIT, "O servidor limitou os pedidos (HTTP 429).", false, retryAfter(reply.headers))
                503 -> throw McpException(McpFailureKind.UNAVAILABLE, "O servidor está indisponível (HTTP 503).", false, retryAfter(reply.headers))
                202 -> if (id == null) return null else throw McpException(McpFailureKind.PROTOCOL, "O servidor aceitou o pedido sem responder (202).", sent)
                200 -> Unit
                else -> throw McpException(if (reply.status in 400..499) McpFailureKind.PROTOCOL else McpFailureKind.HTTP,
                    "HTTP ${reply.status}${errorSnippet(reply)}", sent && reply.status >= 500)
            }
            if (id == null) return null
            val type = reply.contentType
            val response = when (type) {
                "application/json" -> readJson(reply.body, sent)
                "text/event-stream" -> readSse(reply.body ?: throw McpException(McpFailureKind.PROTOCOL, "Stream vazio.", sent), id, sent)
                else -> throw McpException(McpFailureKind.PROTOCOL, "Tipo de resposta não suportado: ${type ?: "ausente"}.", sent)
            }
            return result(response, id, sent)
        } catch (e: McpException) { throw e } catch (e: SocketTimeoutException) {
            throw if (aborted) McpException(McpFailureKind.CANCELLED, "Chamada interrompida por você.", sent)
                else McpException(McpFailureKind.TIMEOUT, "O servidor não concluiu a resposta em ${McpReadTimeout / 1000} s.", sent)
        } catch (e: IOException) {
            throw if (aborted) McpException(McpFailureKind.CANCELLED, "Chamada interrompida por você.", sent)
                else McpException(McpFailureKind.NETWORK, "Conexão perdida durante a resposta.", sent)
        } finally { reply.close() }
    }

    private fun errorSnippet(reply: McpHttpReply): String = runCatching {
        val text = reply.body?.let { readLimited(it, 400) }?.toString(Charsets.UTF_8).orEmpty()
        val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull() ?: text
        if (msg.isBlank()) "" else ": " + mcpCleanText(msg, 160)
    }.getOrDefault("")

    private fun readJson(body: InputStream?, sent: Boolean): JSONObject {
        val bytes = body?.let { readLimited(it, McpMaxBody + 1) } ?: throw McpException(McpFailureKind.PROTOCOL, "Resposta vazia.", sent)
        if (bytes.size > McpMaxBody) throw McpException(McpFailureKind.TOO_LARGE, "A resposta passou de ${McpMaxBody / 1024} KB.", sent)
        return runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrElse {
            throw McpException(McpFailureKind.PROTOCOL, "A resposta não é um objeto JSON-RPC válido.", sent)
        }
    }

    /** Lê o stream até a resposta do pedido [id]. Responde ping; recusa outros pedidos do servidor; ignora notificações. */
    private fun readSse(body: InputStream, id: Any, sent: Boolean): JSONObject {
        val reader = SseReader(body)
        while (true) {
            val event = reader.next() ?: throw McpException(McpFailureKind.PROTOCOL,
                "O servidor encerrou o stream sem responder. A retomada por Last-Event-ID não é suportada nesta versão.", sent)
            if (event.data.isBlank()) continue
            val msg = runCatching { JSONObject(event.data) }.getOrElse { throw McpException(McpFailureKind.PROTOCOL, "Evento SSE com JSON inválido.", sent) }
            when {
                msg.has("method") && msg.has("id") -> answerServerRequest(msg)
                msg.has("method") -> Unit // notificações (progresso, log): não alteram o resultado
                msg.has("id") && sameId(msg.opt("id"), id) -> return msg
                else -> Unit
            }
        }
    }

    private fun answerServerRequest(msg: JSONObject) {
        val reply = JSONObject().put("jsonrpc", "2.0").put("id", msg.opt("id"))
        if (msg.optString("method") == "ping") reply.put("result", JSONObject())
        else reply.put("error", JSONObject().put("code", -32601).put("message", "A laCreme não oferece ${mcpCleanText(msg.optString("method"), 40)}."))
        runCatching { http.exchange("POST", url, headers(), reply.toString().toByteArray(), {}) {}.close() }
    }

    private fun sameId(a: Any?, b: Any): Boolean = a?.toString() == b.toString()

    private fun result(response: JSONObject, id: Any, sent: Boolean): JSONObject {
        if (response.optString("jsonrpc") != "2.0" || !sameId(response.opt("id"), id))
            throw McpException(McpFailureKind.PROTOCOL, "A resposta não corresponde ao pedido enviado.", sent)
        response.optJSONObject("error")?.let { e ->
            throw McpException(McpFailureKind.PROTOCOL, "Erro do protocolo ${e.optInt("code")}: ${mcpCleanText(e.optString("message"), 200)}", sent)
        }
        return response.optJSONObject("result") ?: throw McpException(McpFailureKind.PROTOCOL, "Resposta sem result.", sent)
    }

    private fun initialize(): McpSession {
        session = null
        val params = JSONObject().put("protocolVersion", McpProtocolVersion).put("capabilities", JSONObject())
            .put("clientInfo", JSONObject().put("name", "laCreme").put("title", "laCreme · Helena").put("version", clientVersion))
        var sessionId: String? = null
        // A sessão vem no cabeçalho da resposta do initialize: capturamos pelo transporte.
        val message = JSONObject().put("jsonrpc", "2.0").put("id", nextId++).put("method", "initialize").put("params", params)
        val id = message.get("id")
        val reply = try {
            http.exchange("POST", url, headers(false), message.toString().toByteArray(), {}) { abortCurrent = it }
        } catch (e: McpException) { throw e } catch (e: IOException) {
            throw McpException(McpFailureKind.NETWORK, "Não foi possível conectar: ${e.javaClass.simpleName}.")
        }
        val result = try {
            when (reply.status) {
                200 -> Unit
                in 300..399 -> throw McpException(McpFailureKind.REDIRECT, "O servidor pediu redirecionamento (HTTP ${reply.status}). Atualize o endereço.")
                401, 403 -> throw McpException(McpFailureKind.REFUSED, "O servidor recusou o acesso (HTTP ${reply.status}). Confira o token.")
                429 -> throw McpException(McpFailureKind.LIMIT, "O servidor limitou os pedidos (HTTP 429).", retryAfter = retryAfter(reply.headers))
                503 -> throw McpException(McpFailureKind.UNAVAILABLE, "O servidor está indisponível (HTTP 503).", retryAfter = retryAfter(reply.headers))
                else -> throw McpException(McpFailureKind.HTTP, "HTTP ${reply.status} no initialize${errorSnippet(reply)}")
            }
            sessionId = reply.headers["mcp-session-id"]?.takeIf { s -> s.isNotEmpty() && s.length <= 200 && s.all { it.code in 0x21..0x7E } }
            if (reply.headers["mcp-session-id"] != null && sessionId == null) throw McpException(McpFailureKind.PROTOCOL, "ID de sessão inválido.")
            val response = when (reply.contentType) {
                "application/json" -> readJson(reply.body, false)
                "text/event-stream" -> readSse(reply.body ?: throw McpException(McpFailureKind.PROTOCOL, "Stream vazio."), id, false)
                else -> throw McpException(McpFailureKind.PROTOCOL, "Tipo de resposta não suportado no initialize.")
            }
            result(response, id, false)
        } catch (e: McpException) { throw e } catch (e: IOException) {
            throw McpException(McpFailureKind.NETWORK, "Conexão perdida no initialize.")
        } finally { reply.close() }
        val version = result.optString("protocolVersion")
        if (version !in McpSupportedVersions) throw McpException(McpFailureKind.UNSUPPORTED,
            "O servidor usa a versão “${mcpCleanText(version, 20)}” do MCP. A laCreme suporta ${McpSupportedVersions.joinToString()}.")
        val info = result.optJSONObject("serverInfo") ?: JSONObject()
        val s = McpSession(sessionId, version, mcpCleanText(info.optString("name").ifBlank { "servidor" }, 60),
            mcpCleanText(info.optString("version"), 30), result.optJSONObject("capabilities")?.has("tools") == true,
            result.optString("instructions").takeIf(String::isNotBlank)?.let { mcpCleanText(it, 400) })
        session = s
        rpc("notifications/initialized", null, null)
        return s
    }

    /** initialize + notifications/initialized. */
    fun connect(): McpSession = exclusive { ensure() }

    private fun ensure(): McpSession = session ?: initialize()

    /** tools/list com paginação (nextCursor). Sessão expirada: inicializa de novo uma vez (listar não tem efeito). */
    fun listTools(renewExpired: Boolean = true): List<McpTool> = exclusive {
        fun page(cursor: String?): JSONObject {
            ensure()
            val params = cursor?.let { JSONObject().put("cursor", it) }
            return try { rpc("tools/list", params, nextId++)!! } catch (e: McpException) {
                if (!renewExpired || e.kind != McpFailureKind.EXPIRED) throw e
                initialize(); rpc("tools/list", params, nextId++)!!
            }
        }
        val tools = mutableListOf<McpTool>()
        var cursor: String? = null
        var pages = 0
        do {
            val r = page(cursor)
            val list = r.optJSONArray("tools") ?: throw McpException(McpFailureKind.PROTOCOL, "tools/list sem a lista tools.")
            for (i in 0 until list.length()) list.optJSONObject(i)?.let(McpTool::parse)?.let { t -> if (tools.none { it.name == t.name }) tools += t }
            cursor = r.optString("nextCursor").takeIf { r.has("nextCursor") && !r.isNull("nextCursor") && it.isNotEmpty() }
            pages++
        } while (cursor != null && pages < McpMaxPages && tools.size < McpMaxTools)
        if (cursor != null) throw McpException(McpFailureKind.TOO_LARGE, "O servidor tem mais de $McpMaxPages páginas de ferramentas. Nenhuma foi registrada.")
        tools.take(McpMaxTools)
    }

    /**
     * tools/call. Não reenvia nada sozinho: sessão expirada (404) devolve falha sem execução; tempo esgotado, stream
     * interrompido ou cancelamento depois do envio devolvem falha com [McpException.sent] = true (conferir).
     * [requestId] identifica a chamada no servidor (o ID reservado e gravado antes do envio).
     */
    fun call(name: String, arguments: JSONObject, requestId: String, expectedSession: String? = null, onSent: () -> Unit = {}): McpToolResult = exclusive {
        if (expectedSession != null && session?.id != expectedSession) throw McpException(McpFailureKind.EXPIRED, "Sessão alterada.")
        ensure()
        val params = JSONObject().put("name", name).put("arguments", arguments)
        val result = try {
            rpc("tools/call", params, requestId)!!.also { onSent() }
        } catch (e: McpException) {
            if (e.sent && e.kind in setOf(McpFailureKind.CANCELLED, McpFailureKind.TIMEOUT)) cancelNotice(requestId, e.message ?: "")
            throw e
        }
        parseMcpToolResult(result)
    }

    private fun cancelNotice(requestId: String, reason: String) = runCatching {
        rpc("notifications/cancelled", JSONObject().put("requestId", requestId).put("reason", reason.take(120)), null)
    }

    /** Interrompe a chamada em andamento (outra thread). O servidor é avisado por notifications/cancelled. */
    fun abort() {
        aborted = true
        abortCurrent?.invoke()
    }

    /** Encerra a sessão no servidor (DELETE). 405 é aceito: o servidor não permite encerrar. */
    fun close() {
        val s = session ?: return
        session = null
        if (s.id == null) return
        runCatching {
            val h = mapOf("MCP-Session-Id" to s.id, "MCP-Protocol-Version" to s.protocol) +
                (token()?.takeIf(String::isNotBlank)?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap())
            http.exchange("DELETE", url, h, null, {}) {}.close()
        }
    }
}
