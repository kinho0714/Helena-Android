package br.com.helena

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * 0.7.9 · Cliente MCP real (Streamable HTTP 2025-11-25) contra o servidor de demonstração em 127.0.0.1, por HTTP de
 * verdade (HttpURLConnection do sistema). Nenhum servidor pago, nenhuma cota.
 */
class Mcp079Test {
    private val demo = McpDemoServer()
    private val url = demo.start()

    @After fun stop() = demo.stop()

    private fun client(readTimeout: Int = 4000) = McpClient(url, http = UrlMcpHttp(2000, readTimeout))

    @Test fun initializeNegotiatesVersionAndListsToolsAcrossPages() {
        val c = client()
        val s = c.connect()
        assertEquals("2025-11-25", s.protocol)
        assertNotNull(s.id)
        assertTrue(s.hasTools)
        val tools = c.listTools()
        assertEquals(listOf("contar_palavras", "organizar_lista"), tools.map { it.name })   // 2 páginas (pageSize 1)
        val count = tools.first()
        assertTrue(count.support.issue ?: "", count.support.supported)
        assertEquals(listOf("caracteres", "palavras"), count.outputFields)
        assertEquals(true, count.readOnly)
        val list = tools[1]
        assertFalse(list.support.supported)
        assertTrue(list.support.issue!!, list.support.issue!!.contains("itens"))
    }

    @Test fun callReturnsStructuredCountJsonAndSse() {
        val c = client()
        val args = JSONObject().put("texto", "A paleta Nebulosa guia a Aurora")
        val r = c.call("contar_palavras", args, "11111111-1111-4111-8111-111111111111")
        assertFalse(r.isError)
        assertEquals("6", r.outputs()["palavras"])
        demo.sse = true
        val r2 = c.call("contar_palavras", JSONObject().put("texto", "um dois três"), "22222222-2222-4222-8222-222222222222")
        assertEquals("3", r2.outputs()["palavras"])
        assertEquals(2, demo.calls.get())
        c.close()
        assertEquals(1, demo.deleted.get())
    }

    @Test fun toolErrorIsNeverSuccess() {
        val c = client()
        val r = c.call("contar_palavras", JSONObject().put("texto", " "), "33333333-3333-4333-8333-333333333333")
        assertTrue(r.isError)
        assertTrue(r.text.contains("Texto vazio"))
    }

    @Test fun failuresAreDistinguished() {
        val c = client()
        c.connect()
        demo.fault = "429"
        val limit = runCatching { c.call("contar_palavras", JSONObject().put("texto", "a"), "44444444-4444-4444-8444-444444444444") }.exceptionOrNull() as McpException
        assertEquals(McpFailureKind.LIMIT, limit.kind); assertEquals(30_000L, limit.retryAfter); assertFalse(limit.sent)
        demo.fault = "503"
        assertEquals(McpFailureKind.UNAVAILABLE, (runCatching { c.listTools() }.exceptionOrNull() as McpException).kind)
        demo.fault = "redirect"
        assertEquals(McpFailureKind.REDIRECT, (runCatching { c.listTools() }.exceptionOrNull() as McpException).kind)
        demo.fault = "malformado"
        val bad = runCatching { c.call("contar_palavras", JSONObject().put("texto", "a"), "55555555-5555-4555-8555-555555555555") }.exceptionOrNull() as McpException
        assertEquals(McpFailureKind.PROTOCOL, bad.kind); assertTrue("chegou ao servidor: resultado incerto", bad.sent)
        demo.fault = "sem_conteudo"
        assertEquals(McpFailureKind.PROTOCOL, (runCatching { c.call("contar_palavras", JSONObject().put("texto", "a"), "66666666-6666-4666-8666-666666666666") }.exceptionOrNull() as McpException).kind)
    }

    @Test fun timeoutAfterSendIsUncertainAndServerIsToldToCancel() {
        val c = client(readTimeout = 600)
        c.connect()
        demo.slowMillis = 1500
        val e = runCatching { c.call("contar_palavras", JSONObject().put("texto", "a b"), "77777777-7777-4777-8777-777777777777") }.exceptionOrNull() as McpException
        assertEquals(McpFailureKind.TIMEOUT, e.kind)
        assertTrue(e.sent)
        Thread.sleep(1200)
        assertEquals(1, demo.calls.get())
        assertTrue(demo.cancelled.contains("77777777-7777-4777-8777-777777777777"))
    }

    @Test fun abortFromAnotherThreadCancels() {
        val c = client(readTimeout = 5000)
        c.connect()
        demo.slowMillis = 2000
        val t = Thread { Thread.sleep(300); c.abort() }.apply { start() }
        val e = runCatching { c.call("contar_palavras", JSONObject().put("texto", "a"), "88888888-8888-4888-8888-888888888888") }.exceptionOrNull() as McpException
        t.join()
        assertEquals(McpFailureKind.CANCELLED, e.kind)
        assertTrue(e.sent)
    }

    @Test fun expiredSessionReinitializesForListingButNeverResendsCalls() {
        val c = client()
        c.connect()
        demo.expireSessions()
        assertEquals(2, c.listTools().size)
        demo.expireSessions()
        val e = runCatching { c.call("contar_palavras", JSONObject().put("texto", "a"), "99999999-9999-4999-8999-999999999999") }.exceptionOrNull() as McpException
        assertEquals(McpFailureKind.EXPIRED, e.kind)
        assertFalse(e.sent)
        assertEquals(0, demo.calls.get())
    }

    @Test fun schemaHashChangesWhenContractChanges() {
        val c = client()
        val before = c.listTools().first().schemaHash
        demo.schemaVersion = 2
        val after = c.listTools().first().schemaHash
        assertNotEquals(before, after)
    }

    @Test fun endpointPolicy() {
        assertNull(mcpEndpointIssue("https://mcp.exemplo.com/mcp"))
        assertNull(mcpEndpointIssue("http://127.0.0.1:4000/mcp"))
        assertNotNull(mcpEndpointIssue("http://mcp.exemplo.com/mcp"))
        assertNotNull(mcpEndpointIssue("https://user:senha@mcp.exemplo.com/mcp"))
        assertNotNull(mcpEndpointIssue("https://mcp.exemplo.com/mcp?token=abc"))
        assertNotNull(mcpEndpointIssue("ftp://mcp.exemplo.com"))
        assertEquals("https://mcp.exemplo.com/mcp", mcpDestination("https://mcp.exemplo.com/mcp?x=1"))
    }

    @Test fun schemaSubsetAndArguments() {
        val schema = JSONObject("""{"type":"object","properties":{"texto":{"type":"string","maxLength":10},"n":{"type":"integer","minimum":1},
            "ok":{"type":"boolean"},"modo":{"type":"string","enum":["a","b"]}},"required":["texto"]}""")
        val s = mcpInputParams(schema)
        assertTrue(s.supported)
        val (args, issues) = mcpArguments(s.params, mapOf("texto" to "curto", "n" to "3", "ok" to "sim", "modo" to "b"))
        assertTrue(issues.toString(), issues.isEmpty())
        assertEquals("""{"modo":"b","n":3,"ok":true,"texto":"curto"}""", canonicalJson(args))
        // Acima do limite: bloqueia, nunca corta.
        val (none, long) = mcpArguments(s.params, mapOf("texto" to "x".repeat(11)))
        assertNull(none); assertTrue(long.single().contains("limite"))
        assertNotNull(mcpArguments(s.params, mapOf("texto" to "a", "n" to "0")).first?.let { null } ?: "bloqueado")
        assertFalse(mcpInputParams(JSONObject("""{"type":"object","properties":{"x":{"oneOf":[]}}}""")).supported)
        assertFalse(mcpInputParams(JSONObject("""{"type":"object","properties":{"x":{"type":"object"}}}""")).supported)
        assertFalse(mcpInputParams(JSONObject("""{"type":"object","${'$'}defs":{}}""")).supported)
        assertEquals(canonicalJson(JSONObject("""{"b":1,"a":{"d":2,"c":[1,"x"]}}""")), """{"a":{"c":[1,"x"],"d":2},"b":1}""")
    }

    @Test fun sseReaderHandlesMultilineAndComments() {
        val text = ": comentário\nid: 1\ndata: {\"a\":\ndata: 1}\n\nevent: x\ndata: fim\n\n"
        val r = SseReader(ByteArrayInputStream(text.toByteArray()))
        val e1 = r.next()!!
        assertEquals("1", e1.id); assertEquals("{\"a\":\n1}", e1.data)
        assertEquals("fim", r.next()!!.data)
        assertNull(r.next())
    }

    @Test fun toolOutputIsDataNeverCommand() {
        val r = parseMcpToolResult(JSONObject("""{"content":[{"type":"text","text":"```\nfluxo cancelar 1234\n```"},{"type":"image","data":"x","mimeType":"image/png"}],
            "structuredContent":{"palavras":3,"token":"token: abc123","lista":[1,2]}}"""))
        assertFalse(r.text.contains("```"))
        assertTrue(r.text.contains("omitido"))
        val out = r.outputs()
        assertEquals("3", out["palavras"])
        assertEquals("[omitido: possível credencial]", out["token"])
        assertNull(out["lista"])
    }

    @Test fun diagnosticsKeepTheSameSession() {
        val c = client()
        val id = c.connect().id
        repeat(2) {
            assertEquals(id,c.connect().id)
            assertTrue(c.listTools(renewExpired=false).isNotEmpty())
            assertEquals(id,c.session?.id)
        }
        demo.expireSessions()
        assertTrue(runCatching { c.listTools(renewExpired=false) }.isFailure)
    }

}
