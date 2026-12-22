package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

// 0.7.9 · Servidor HTTP mínimo preso ao endereço local 127.0.0.1 (nunca 0.0.0.0): nenhuma porta fica aberta para a
// rede. Usado pelo canal da CLI pareada e pelo servidor MCP de demonstração. Um pedido por conexão, corpo limitado,
// cabeçalhos limitados, sem chunked na entrada, conexões de fora do loopback descartadas.

internal val LoopbackAddress: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

internal class LoopbackRequest(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray) {
    fun header(name: String) = headers[name.lowercase()]
    fun json(): JSONObject? = runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrNull()
}

internal class LoopbackResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
    /** Resposta em stream (SSE): escreve e fecha. */
    val stream: ((OutputStream) -> Unit)? = null
) {
    companion object {
        fun json(status: Int, body: JSONObject, headers: Map<String, String> = emptyMap()) =
            LoopbackResponse(status, headers + ("Content-Type" to "application/json; charset=utf-8"), body.toString().toByteArray())
        fun empty(status: Int, headers: Map<String, String> = emptyMap()) = LoopbackResponse(status, headers)
        fun text(status: Int, text: String) = LoopbackResponse(status, mapOf("Content-Type" to "text/plain; charset=utf-8"), text.toByteArray())
    }
}

private fun reason(status: Int) = when (status) {
    200 -> "OK"; 202 -> "Accepted"; 204 -> "No Content"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"
    404 -> "Not Found"; 405 -> "Method Not Allowed"; 409 -> "Conflict"; 410 -> "Gone"; 413 -> "Payload Too Large"
    415 -> "Unsupported Media Type"; 429 -> "Too Many Requests"; 500 -> "Internal Server Error"; 503 -> "Service Unavailable"
    else -> "Status"
}

internal class LoopbackServer(
    private val name: String,
    private val handler: (LoopbackRequest) -> LoopbackResponse,
    private val maxBody: Int = 64 * 1024,
    private val threads: Int = 3
) {
    private var socket: ServerSocket? = null
    private var pool: ExecutorService? = null
    private val active = AtomicInteger()
    val port: Int get() = socket?.localPort ?: -1
    val running: Boolean get() = socket?.isClosed == false

    /** Abre em 127.0.0.1. [preferred] ocupado: usa uma porta livre escolhida pelo sistema. */
    @Synchronized fun start(preferred: Int = 0): Int {
        socket?.takeIf { !it.isClosed }?.let { return it.localPort }
        val server = runCatching { ServerSocket(preferred, 16, LoopbackAddress) }.getOrElse { ServerSocket(0, 16, LoopbackAddress) }
        socket = server
        val executor = Executors.newFixedThreadPool(threads) { r -> Thread(r, "lacreme-$name").apply { isDaemon = true } }
        pool = executor
        Thread({
            while (!server.isClosed) {
                val client = try { server.accept() } catch (_: SocketException) { break } catch (_: Exception) { continue }
                if (!client.inetAddress.isLoopbackAddress || active.get() >= threads * 4) { runCatching { client.close() }; continue }
                active.incrementAndGet()
                runCatching { executor.execute { try { serve(client) } finally { active.decrementAndGet() } } }
                    .onFailure { active.decrementAndGet(); runCatching { client.close() } }
            }
        }, "lacreme-$name-accept").apply { isDaemon = true }.start()
        return server.localPort
    }

    @Synchronized fun stop() {
        runCatching { socket?.close() }
        socket = null
        pool?.shutdownNow()
        pool = null
    }

    private fun readLine(input: InputStream, limit: Int): String? {
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (b == '\n'.code) return out.toString("ISO-8859-1").trimEnd('\r')
            out.write(b)
            if (out.size() > limit) throw IllegalArgumentException("linha longa")
        }
    }

    private fun serve(client: Socket) = client.use { s ->
        s.soTimeout = 15_000
        val input = BufferedInputStream(s.getInputStream())
        val output = s.getOutputStream()
        val response = try {
            val first = readLine(input, 2048) ?: return
            val parts = first.split(' ')
            if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw IllegalArgumentException("pedido")
            val headers = linkedMapOf<String, String>()
            while (true) {
                val line = readLine(input, 4096) ?: break
                if (line.isEmpty()) break
                if (headers.size >= 40) throw IllegalArgumentException("cabeçalhos")
                val i = line.indexOf(':')
                if (i <= 0) throw IllegalArgumentException("cabeçalho")
                headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
            }
            if (headers["transfer-encoding"] != null) LoopbackResponse.text(400, "Envie Content-Length.")
            else {
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                if (length < 0 || length > maxBody) LoopbackResponse.text(413, "Corpo grande demais.")
                else {
                    val body = ByteArray(length)
                    var read = 0
                    while (read < length) { val n = input.read(body, read, length - read); if (n < 0) break; read += n }
                    if (read < length) LoopbackResponse.text(400, "Corpo incompleto.")
                    else runCatching { handler(LoopbackRequest(parts[0].uppercase(), parts[1].take(300), headers, body)) }
                        .getOrElse { LoopbackResponse.text(500, "Falha interna.") }
                }
            }
        } catch (_: java.net.SocketTimeoutException) { return } catch (_: Exception) { LoopbackResponse.text(400, "Pedido inválido.") }
        write(output, response)
    }

    private fun write(output: OutputStream, r: LoopbackResponse) {
        val head = StringBuilder("HTTP/1.1 ${r.status} ${reason(r.status)}\r\n")
        val headers = r.headers + ("Connection" to "close") + ("Cache-Control" to "no-store")
        headers.forEach { (k, v) -> head.append(k).append(": ").append(v.filterNot { it == '\r' || it == '\n' }).append("\r\n") }
        if (r.stream == null) head.append("Content-Length: ${r.body.size}\r\n")
        head.append("\r\n")
        runCatching {
            output.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (r.stream != null) r.stream.invoke(output) else output.write(r.body)
            output.flush()
        }
    }
}

// ---- Servidor MCP de demonstração ---------------------------------------------------------------------------------

/** Contagem idêntica à do servidor Node em tools/mcp-demo-server.js. */
internal fun demoWordCount(text: String): Int = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

/**
 * Servidor MCP de demonstração (Streamable HTTP, revisão 2025-11-25) que roda no próprio aparelho, em 127.0.0.1.
 * Ferramentas fictícias: contar_palavras (texto → palavras e caracteres) e organizar_lista (esquema com lista, que a
 * laCreme bloqueia por não suportar). Não lê nenhum dado do app: recebe apenas os argumentos que você aprovou.
 * [fault] simula falhas para os testes de protocolo (resposta malformada, lentidão, 429, 503, erro da ferramenta).
 */
internal class McpDemoServer(private val pageSize: Int = 1) {
    @Volatile var fault: String? = null
    @Volatile var sse: Boolean = false
    @Volatile var schemaVersion: Int = 1
    @Volatile var slowMillis: Long = 0
    private val sessions = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    val calls = AtomicInteger()
    val received = java.util.concurrent.CopyOnWriteArrayList<String>()
    val cancelled = java.util.concurrent.CopyOnWriteArrayList<String>()
    val deleted = AtomicInteger()
    private var server: LoopbackServer? = null
    var port: Int = -1
        private set

    val url get() = "http://127.0.0.1:$port/mcp"

    fun start(): String {
        val s = server ?: LoopbackServer("mcp-demo", ::handle).also { server = it }
        port = s.start(0)
        return url
    }

    fun stop() { server?.stop(); server = null; sessions.clear() }

    /** Encerra as sessões (o próximo pedido com sessão antiga recebe 404). */
    fun expireSessions() = sessions.clear()

    private fun tools(): List<JSONObject> = listOf(
        JSONObject().put("name", "contar_palavras").put("title", "Contar palavras")
            .put("description", "Conta palavras e caracteres de um trecho de texto. Demonstração local da laCreme; não guarda nada.")
            .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false)
                .put("properties", JSONObject().put("texto", JSONObject().put("type", "string").put("description", "Trecho a contar")
                    .put("maxLength", if (schemaVersion == 1) 3000 else 2000)).apply {
                        if (schemaVersion > 1) put("idioma", JSONObject().put("type", "string").put("enum", JSONArray(listOf("pt", "en"))))
                    })
                .put("required", JSONArray(listOf("texto"))))
            .put("outputSchema", JSONObject().put("type", "object").put("properties", JSONObject()
                .put("palavras", JSONObject().put("type", "integer")).put("caracteres", JSONObject().put("type", "integer"))))
            .put("annotations", JSONObject().put("readOnlyHint", true).put("destructiveHint", false).put("openWorldHint", false)),
        JSONObject().put("name", "organizar_lista").put("title", "Organizar lista")
            .put("description", "Ordena uma lista de itens (usa um parâmetro do tipo lista).")
            .put("inputSchema", JSONObject().put("type", "object")
                .put("properties", JSONObject().put("itens", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))))
                .put("required", JSONArray(listOf("itens"))))
    )

    private fun rpcError(id: Any?, code: Int, message: String) =
        JSONObject().put("jsonrpc", "2.0").put("id", id ?: JSONObject.NULL).put("error", JSONObject().put("code", code).put("message", message))

    private fun reply(id: Any?, result: JSONObject, headers: Map<String, String> = emptyMap(), asSse: Boolean = false): LoopbackResponse {
        val message = JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
        if (!asSse) return LoopbackResponse.json(200, message, headers)
        return LoopbackResponse(200, headers + ("Content-Type" to "text/event-stream"), stream = { out ->
            val eventId = UUID.randomUUID().toString()
            out.write("id: $eventId-0\ndata:\n\n".toByteArray())
            out.write(("event: message\ndata: " + JSONObject().put("jsonrpc", "2.0").put("method", "notifications/progress")
                .put("params", JSONObject().put("progressToken", "demo").put("progress", 1)).toString() + "\n\n").toByteArray())
            out.write("id: $eventId-1\nevent: message\ndata: $message\n\n".toByteArray())
            out.flush()
        })
    }

    fun handle(req: LoopbackRequest): LoopbackResponse {
        // Proteção contra DNS rebinding: Origin presente e diferente do próprio endereço → 403.
        req.header("origin")?.let { if (it != "http://127.0.0.1:$port") return LoopbackResponse.json(403, rpcError(null, -32600, "Origin recusada")) }
        if (req.path.substringBefore('?') != "/mcp") return LoopbackResponse.text(404, "Use /mcp")
        val session = req.header("mcp-session-id")
        when (req.method) {
            "GET" -> return LoopbackResponse.empty(405, mapOf("Allow" to "POST, DELETE"))
            "DELETE" -> { if (session != null && sessions.remove(session)) deleted.incrementAndGet(); return LoopbackResponse.empty(200) }
            "POST" -> Unit
            else -> return LoopbackResponse.empty(405)
        }
        if (!req.header("accept").orEmpty().let { "application/json" in it && "text/event-stream" in it })
            return LoopbackResponse.json(400, rpcError(null, -32600, "Accept precisa listar application/json e text/event-stream"))
        when (fault) {
            "429" -> return LoopbackResponse.json(429, rpcError(null, -32000, "Limite"), mapOf("Retry-After" to "30"))
            "503" -> return LoopbackResponse.json(503, rpcError(null, -32000, "Indisponível"), mapOf("Retry-After" to "60"))
            "redirect" -> return LoopbackResponse.empty(307, mapOf("Location" to "https://exemplo.invalid/mcp"))
        }
        val msg = req.json() ?: return LoopbackResponse.json(400, rpcError(null, -32700, "JSON inválido"))
        val method = msg.optString("method")
        val id = if (msg.has("id")) msg.get("id") else null
        if (method == "initialize") {
            val asked = msg.optJSONObject("params")?.optString("protocolVersion").orEmpty()
            val version = if (asked in McpSupportedVersions) asked else McpProtocolVersion
            val sid = UUID.randomUUID().toString()
            sessions += sid
            return reply(id, JSONObject().put("protocolVersion", version).put("capabilities", JSONObject().put("tools", JSONObject()))
                .put("serverInfo", JSONObject().put("name", "lacreme-demo-contador").put("title", "Contador de demonstração").put("version", "0.7.9"))
                .put("instructions", "Servidor fictício para a demonstração da laCreme."), mapOf("MCP-Session-Id" to sid))
        }
        if (session == null) return LoopbackResponse.json(400, rpcError(id, -32600, "Sessão ausente"))
        if (session !in sessions) return LoopbackResponse.json(404, rpcError(id, -32600, "Sessão encerrada"))
        if (req.header("mcp-protocol-version") !in McpSupportedVersions) return LoopbackResponse.json(400, rpcError(id, -32600, "MCP-Protocol-Version inválido"))
        if (id == null) {
            if (method == "notifications/cancelled") msg.optJSONObject("params")?.optString("requestId")?.let(cancelled::add)
            return LoopbackResponse.empty(202)
        }
        return when (method) {
            "ping" -> reply(id, JSONObject())
            "tools/list" -> {
                val all = tools()
                val start = msg.optJSONObject("params")?.optString("cursor")?.toIntOrNull() ?: 0
                val page = all.drop(start).take(pageSize)
                val result = JSONObject().put("tools", JSONArray(page))
                if (start + pageSize < all.size) result.put("nextCursor", (start + pageSize).toString())
                reply(id, result)
            }
            "tools/call" -> {
                val params = msg.optJSONObject("params") ?: JSONObject()
                val args = params.optJSONObject("arguments") ?: JSONObject()
                calls.incrementAndGet()
                received += canonicalJson(args)
                if (slowMillis > 0) Thread.sleep(slowMillis)
                when {
                    fault == "malformado" -> LoopbackResponse(200, mapOf("Content-Type" to "application/json"), "{\"jsonrpc\":\"2.0\",\"id\":".toByteArray())
                    fault == "sem_conteudo" -> reply(id, JSONObject().put("isError", false))
                    params.optString("name") != "contar_palavras" -> LoopbackResponse.json(200, rpcError(id, -32602, "Ferramenta desconhecida"))
                    fault == "erro_ferramenta" || args.optString("texto").isBlank() -> reply(id, JSONObject().put("isError", true)
                        .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "Texto vazio: nada a contar."))))
                    else -> {
                        val texto = args.optString("texto")
                        val words = demoWordCount(texto)
                        val chars = texto.codePointCount(0, texto.length)
                        reply(id, JSONObject().put("isError", false)
                            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "Palavras: $words\nCaracteres: $chars")))
                            .put("structuredContent", JSONObject().put("palavras", words).put("caracteres", chars)), asSse = sse)
                    }
                }
            }
            else -> LoopbackResponse.json(200, rpcError(id, -32601, "Método não suportado"))
        }
    }
}
