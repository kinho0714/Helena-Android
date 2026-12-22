package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * 0.8.3 · Frente A · Cliente MCP real (McpClient, transporte HTTP) contra um servidor falso local baseado nos exemplos
 * do contrato v1 (Bearer, MCP-Session-Id, iniciar/consultar/cancelar/estado_codex, tarefas presas à sessão). Só loopback.
 */
class CodexHttp083Test {
    private lateinit var server: LoopbackServer
    private val token = "s".repeat(64)
    private val project = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val destino = "$project-abc"
    private val sessions = mutableSetOf<String>()
    private val jobs = mutableMapOf<String, Pair<String, Int>>() // tarefa → (sessão, consultas)
    var iniciar = 0
    private val url get() = "http://127.0.0.1:${server.port}/mcp"

    private fun schema(vararg names: String) = JSONObject().put("type", "object").put("additionalProperties", false)
        .put("required", JSONArray(names.toList())).put("properties", JSONObject().apply {
            names.forEach { n -> put(n, JSONObject().put("type", "string").put("minLength", 1).put("maxLength", if (n == "texto") 3000 else 100)
                .apply { if (n == "destino") put("enum", JSONArray(listOf(destino))) }) }
        })

    private fun result(text: String, structured: JSONObject?) = JSONObject().put("isError", structured == null)
        .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text))).apply { structured?.let { put("structuredContent", it) } }

    private fun call(session: String, name: String, a: JSONObject): JSONObject {
        if (a.optString("destino") != destino) return result("HELENA:INVALID Argumentos ou destino inválidos.", null)
        val tarefa = a.optString("tarefa")
        fun task(situacao: String, text: String = situacao) = result(text, JSONObject().put("tarefa", tarefa).put("situacao", situacao).put("pronto", situacao == "concluido"))
        return when (name) {
            "estado_codex" -> result("ok", JSONObject().put("perfil", "default").put("autenticado", "sim").put("cota", "disponivel")
                .put("observadoEm", "2026-12-19T10:00:00Z").put("origem", "app-server"))
            "iniciar" -> { iniciar++; jobs.getOrPut(tarefa) { session to 0 }.let { if (it.first != session) result("HELENA:BUSY ID indisponível.", null) else task("fila") } }
            "consultar" -> {
                val j = jobs[tarefa] ?: return result("HELENA:INVALID ID desconhecido.", null)
                if (j.first != session) return result("HELENA:INVALID ID indisponível. Confira antes de qualquer novo envio.", null)
                jobs[tarefa] = j.first to j.second + 1
                if (j.second + 1 >= 2) task("concluido", "HELENA_CODEX_OK") else task("executando")
            }
            "cancelar" -> task("cancelado")
            else -> result("HELENA:UNSUPPORTED", null)
        }
    }

    private fun handle(req: LoopbackRequest): LoopbackResponse {
        if (req.header("authorization") != "Bearer $token") return LoopbackResponse.empty(401)
        val sid = req.header("mcp-session-id")
        if (req.method == "DELETE") { sessions.remove(sid); return LoopbackResponse.empty(200) }
        val msg = JSONObject(req.body.toString(Charsets.UTF_8))
        val id = msg.opt("id")
        fun reply(r: JSONObject, h: Map<String, String> = emptyMap()) = LoopbackResponse.json(200, JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", r), h)
        if (msg.getString("method") == "initialize") {
            val s = UUID.randomUUID().toString(); synchronized(sessions) { sessions += s }
            return reply(JSONObject().put("protocolVersion", msg.getJSONObject("params").getString("protocolVersion")).put("capabilities", JSONObject().put("tools", JSONObject()))
                .put("serverInfo", JSONObject().put("name", CodexServerName).put("version", "1.0.0")), mapOf("MCP-Session-Id" to s))
        }
        if (sid !in sessions) return LoopbackResponse.empty(404)
        return when (msg.getString("method")) {
            "notifications/initialized", "notifications/cancelled" -> LoopbackResponse.empty(202)
            "tools/list" -> reply(JSONObject().put("tools", JSONArray(listOf(
                JSONObject().put("name", "iniciar").put("inputSchema", schema("destino", "tarefa", "texto")),
                JSONObject().put("name", "consultar").put("inputSchema", schema("destino", "tarefa")),
                JSONObject().put("name", "cancelar").put("inputSchema", schema("destino", "tarefa")),
                JSONObject().put("name", "estado_codex").put("inputSchema", schema("destino"))))))
            "tools/call" -> { val p = msg.getJSONObject("params"); reply(synchronized(jobs) { call(sid!!, p.getString("name"), p.getJSONObject("arguments")) }) }
            else -> LoopbackResponse.empty(400)
        }
    }

    @Before fun up() { server = LoopbackServer("codex-fake", ::handle); server.start(0) }

    @After fun down() = server.stop()

    @Test fun sameSessionFollowsTheTaskAndANewSessionCannotReadIt() {
        val client = McpClient(url, { token })
        val session = client.connect()
        assertEquals(CodexServerName, session.serverName)
        val tools = client.listTools()
        val status = parseCodexStatus(client.call("estado_codex", JSONObject().put("destino", destino), "r1").structured)!!
        val channel = CodexChannel(project, "default", destino = destino, url = url)
        assertNull(codexVerifyIssue(channel, session.serverName, tools, status))
        val start = client.call("iniciar", JSONObject().put("destino", destino).put("tarefa", "hx-1").put("texto", "Responda somente HELENA_CODEX_OK"), "r2")
        assertEquals("fila", start.outputs()["situacao"])
        // Consultas na mesma sessão (sem re-inicializar) até a resposta final em texto.
        val first = client.call("consultar", JSONObject().put("destino", destino).put("tarefa", "hx-1"), "r3")
        assertNotNull(bridgeCheck("hx-1", first.outputs()))
        val second = client.call("consultar", JSONObject().put("destino", destino).put("tarefa", "hx-1"), "r4")
        assertNull(bridgeCheck("hx-1", second.outputs()))
        assertEquals("HELENA_CODEX_OK", bridgeFinalText(second))
        assertEquals(session.id, client.session!!.id)
        assertEquals(1, iniciar)
        // Outra sessão (app reaberto): a ponte não entrega o resultado; vira erro, nunca sucesso.
        val other = McpClient(url, { token }).apply { connect() }
        val foreign = other.call("consultar", JSONObject().put("destino", destino).put("tarefa", "hx-1"), "r5")
        assertTrue(foreign.isError)
        assertNull(bridgeFinalText(foreign))
        // Segredo errado: recusado (pareamento).
        val wrong = runCatching { McpClient(url, { "x".repeat(64) }).connect() }.exceptionOrNull() as McpException
        assertEquals(McpFailureKind.REFUSED, wrong.kind)
        client.close(); other.close()
    }
}
