package br.com.helena

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 0.7.9 · Central de integrações, canal da CLI pareada (código de uso único, validade, tentativas, revogação, Origin/Host,
 * isolamento por projeto, limite de propostas) e os comandos agentes/ferramentas/sugerir do Terminal. Os testes de HTTP
 * usam o servidor local real em 127.0.0.1 e, quando o Node está instalado, a CLI real de tools/lacreme-cli.js.
 */
class Integrations079Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2Id = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val start = 1_800_000_000_000L
    private val demo = McpDemoServer()
    private val demoUrl = demo.start()
    private var server: LoopbackServer? = null

    @After fun stop() { demo.stop(); server?.stop() }

    private inner class World : BridgePort {
        var clock = start
        var integrations = IntegrationsState()
        val defs = mutableListOf<WorkflowDefinition>()
        val runs = mutableListOf<WorkflowRun>()
        val titles = mutableMapOf(auroraId to "Aurora", aurora2Id to "Aurora II")
        override fun now() = clock
        override fun projectTitle(projectId: String) = titles[projectId]
        override fun agents(projectId: String) = integrationEntries(emptyList(), integrations, projectId)
        override fun integrations() = integrations
        override fun workflows(projectId: String) = defs.filter { it.projectId == projectId }
        override fun runs(projectId: String) = runs.filter { it.projectId == projectId }
    }

    private fun bridge(world: World) = AgentBridge(BridgeStore(temp.newFolder()), world)

    private fun req(method: String, path: String, body: JSONObject? = null, token: String? = null, headers: Map<String, String> = emptyMap(), port: Int = -1) =
        LoopbackRequest(method, path, buildMap {
            put("host", if (port > 0) "127.0.0.1:$port" else "127.0.0.1")
            if (body != null) put("content-type", "application/json")
            token?.let { put("authorization", "Bearer $it") }
            putAll(headers.mapKeys { it.key.lowercase() })
        }, body?.toString()?.toByteArray() ?: ByteArray(0))

    private fun LoopbackResponse.json() = JSONObject(String(body, Charsets.UTF_8))

    private fun pair(b: AgentBridge, project: String, title: String): String {
        val code = b.newCode(project, title)
        val r = b.handle(req("POST", "/v1/parear", JSONObject().put("codigo", code).put("nome", "teste")))
        assertEquals(String(r.body), 200, r.status)
        return r.json().getString("token")
    }

    private fun verifiedDemo(world: World, vararg projects: String): McpServerRecord {
        val (rec, issue) = newMcpServer(world.integrations, "Demonstração", demoUrl, false, world.clock, demo = true)
        assertNull(issue)
        val c = McpClient(demoUrl)
        return rec!!.verified(c.connect(), c.listTools(), world.clock).copy(activeProjects = projects.toSet()).also { c.close() }
    }

    private fun flow(project: String, id: String = "fluxo.contar") = WorkflowDefinition(id, "Contar palavras", project,
        listOf(workflowStepFor(BuiltinSkills.first { it.id == SummarySkillId }, SkillExecutor.DEVICE)), created = start)

    @Test fun pairingCodeIsSingleUseExpiresAndLimitsAttempts() {
        val world = World(); val b = bridge(world)
        // Sem código ativo.
        assertEquals(410, b.handle(req("POST", "/v1/parear", JSONObject().put("codigo", "ABCD-EFGH"))).status)
        // Uso único.
        val code = b.newCode(auroraId, "Aurora")
        assertEquals(200, b.handle(req("POST", "/v1/parear", JSONObject().put("codigo", code))).status)
        assertEquals(410, b.handle(req("POST", "/v1/parear", JSONObject().put("codigo", code))).status)
        // Expira em 5 minutos.
        val late = b.newCode(auroraId, "Aurora")
        world.clock += BridgeCodeTtl + 1
        assertEquals(410, b.handle(req("POST", "/v1/parear", JSONObject().put("codigo", late))).status)
        // 5 tentativas erradas invalidam até o código certo.
        val right = b.newCode(auroraId, "Aurora")
        repeat(BridgeCodeAttempts) { assertEquals(403, b.handle(req("POST", "/v1/parear", JSONObject().put("codigo", "ZZZZ-ZZZZ"))).status) }
        assertEquals(410, b.handle(req("POST", "/v1/parear", JSONObject().put("codigo", right))).status)
        // O arquivo guarda só o hash do token, nunca o token nem o código.
        val token = pair(b, auroraId, "Aurora")
        val stored = temp.root.walkTopDown().filter { it.isFile }.joinToString("\n") { it.readText() }
        assertFalse(stored.contains(token))
        assertTrue(stored.contains(sha256Hex(token)))
    }

    @Test fun revokedOrExpiredPairingAndBrowsersAreRefused() {
        val world = World(); val b = bridge(world)
        val token = pair(b, auroraId, "Aurora")
        assertEquals(200, b.handle(req("GET", "/v1/ajuda", token = token)).status)
        // Navegador (Origin ou Sec-Fetch-Site) e Host estranho (DNS rebinding).
        assertEquals(403, b.handle(req("GET", "/v1/ajuda", token = token, headers = mapOf("Origin" to "https://exemplo.invalid"))).status)
        assertEquals(403, b.handle(req("GET", "/v1/ajuda", token = token, headers = mapOf("Sec-Fetch-Site" to "cross-site"))).status)
        assertEquals(403, b.handle(req("GET", "/v1/ajuda", token = token, headers = mapOf("Host" to "atacante.invalid"))).status)
        // POST sem JSON.
        assertEquals(415, b.handle(LoopbackRequest("POST", "/v1/propostas", mapOf("host" to "127.0.0.1", "authorization" to "Bearer $token"), ByteArray(0))).status)
        // Token desconhecido e sem token.
        assertEquals(401, b.handle(req("GET", "/v1/ajuda", token = "lcp_falso")).status)
        assertEquals(401, b.handle(req("GET", "/v1/ajuda")).status)
        // Revogado.
        assertTrue(b.revoke(b.state.pairings.single().id))
        assertEquals(401, b.handle(req("GET", "/v1/ajuda", token = token)).status)
        // Expirado.
        val t2 = pair(b, auroraId, "Aurora")
        world.clock += BridgeTokenTtl + 1
        assertTrue(b.handle(req("GET", "/v1/ajuda", token = t2)).json().getString("erro").contains("expirou"))
        // Projeto removido.
        world.clock = start
        val t3 = pair(b, aurora2Id, "Aurora II")
        world.titles.remove(aurora2Id)
        assertEquals(410, b.handle(req("GET", "/v1/ajuda", token = t3)).status)
    }

    @Test fun cliSeesOnlyItsProjectAndProposalsWaitForTheApp() = runBlocking {
        val world = World(); val b = bridge(world)
        world.integrations = IntegrationsState(listOf(verifiedDemo(world, auroraId)))
        world.defs += flow(auroraId); world.defs += flow(aurora2Id, "fluxo.canela")
        val ta = pair(b, auroraId, "Aurora")
        val tb = pair(b, aurora2Id, "Aurora II")
        val toolsA = b.handle(req("GET", "/v1/ferramentas", token = ta)).json()
        assertEquals("contar_palavras", toolsA.getJSONArray("ferramentas").getJSONObject(0).getString("nome"))
        assertFalse(toolsA.getJSONArray("ferramentas").getJSONObject(1).getBoolean("suportada"))
        assertEquals("fluxo.contar", toolsA.getJSONArray("fluxos").getJSONObject(0).getString("id"))
        val toolsB = b.handle(req("GET", "/v1/ferramentas", token = tb)).json()
        assertEquals("Servidor ativo só em Aurora não aparece em Aurora II", 0, toolsB.getJSONArray("ferramentas").length())
        // Fluxo de outro projeto não pode ser proposto.
        assertEquals(404, b.handle(req("POST", "/v1/propostas", JSONObject().put("alvo", "fluxo.canela"), ta)).status)
        // Proposta: 202, espera o app; repetida não duplica.
        val p = b.handle(req("POST", "/v1/propostas", JSONObject().put("alvo", "fluxo.contar").put("nota", "demo"), ta))
        assertEquals(202, p.status)
        val pid = p.json().getString("id")
        assertTrue(b.handle(req("POST", "/v1/propostas", JSONObject().put("alvo", "fluxo.contar"), ta)).json().getBoolean("repetida"))
        assertEquals(1, b.pending(auroraId).size)
        assertTrue(b.pending(aurora2Id).isEmpty())
        // Status: Aurora II não enxerga a proposta de Aurora.
        assertEquals(200, b.handle(req("GET", "/v1/status/${pid.take(8)}", token = ta)).status)
        assertEquals(404, b.handle(req("GET", "/v1/status/${pid.take(8)}", token = tb)).status)
        assertEquals(400, b.handle(req("GET", "/v1/status/abc", token = ta)).status)
        // Nota com credencial é recusada.
        assertEquals(400, b.handle(req("POST", "/v1/propostas", JSONObject().put("alvo", "fluxo.contar").put("nota", "senha=hunter22"), ta)).status)
        // Recusar no app: nada inicia.
        var started = 0
        assertTrue(b.decide(pid, auroraId, false) { started++; WorkflowOutcome.Refused("x") }.contains("Nada foi iniciado"))
        assertEquals(0, started)
        assertEquals(ProposalState.REFUSED.title, b.handle(req("GET", "/v1/status/${pid.take(8)}", token = ta)).json().getString("estado"))
        // Segunda decisão não inicia nada.
        assertTrue(b.decide(pid, auroraId, true) { started++; WorkflowOutcome.Refused("x") }.contains("já está"))
        assertEquals(0, started)
    }

    @Test fun proposalLimitsRateLimitAndRevocationRefusesPending() = runBlocking {
        val world = World(); val b = bridge(world)
        (1..6).forEach { world.defs += flow(auroraId, "fluxo.f$it") }
        val t = pair(b, auroraId, "Aurora")
        (1..5).forEach { assertEquals(202, b.handle(req("POST", "/v1/propostas", JSONObject().put("alvo", "fluxo.f$it"), t)).status) }
        assertEquals(429, b.handle(req("POST", "/v1/propostas", JSONObject().put("alvo", "fluxo.f6"), t)).status)
        // Revogar recusa as pendentes; aprovar depois não inicia nada.
        val first = b.pending(auroraId).first()
        b.revoke(first.pairingId)
        assertTrue(b.pending(auroraId).isEmpty())
        var started = 0
        b.decide(first.id, auroraId, true) { started++; WorkflowOutcome.Refused("x") }
        assertEquals(0, started)
        // Propostas expiram sem decisão.
        val t2 = pair(b, auroraId, "Aurora")
        val p = b.handle(req("POST", "/v1/propostas", JSONObject().put("alvo", "fluxo.f6"), t2)).json().getString("id")
        world.clock += BridgeProposalTtl + 1
        assertTrue(b.pending(auroraId).isEmpty())
        assertEquals(ProposalState.EXPIRED, b.state.proposals.first { it.id == p }.state)
        // Limite por minuto.
        val t3 = pair(b, auroraId, "Aurora")
        val codes = (1..45).map { b.handle(req("GET", "/v1/ajuda", token = t3)).status }
        assertTrue(429 in codes)
    }

    @Test fun realLoopbackServerRefusesNonJsonHostsAndOversize() {
        val world = World(); val b = bridge(world)
        val s = LoopbackServer("bridge-test", b::handle).also { server = it }
        b.boundPort = s.start(0)
        val code = b.newCode(auroraId, "Aurora")
        /** Pedido HTTP cru: controla Origin e Host, que o HttpURLConnection não deixa definir. */
        fun call(path: String, body: String?, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
            java.net.Socket("127.0.0.1", b.boundPort).use { sock ->
                val bytes = body?.toByteArray() ?: ByteArray(0)
                val all = linkedMapOf("Host" to "127.0.0.1:${b.boundPort}") + headers +
                    (if (body != null) mapOf("Content-Type" to "application/json", "Content-Length" to bytes.size.toString()) else emptyMap())
                val head = "${if (body != null) "POST" else "GET"} $path HTTP/1.1\r\n" + all.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n"
                sock.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
                val text = sock.getInputStream().readBytes().toString(Charsets.UTF_8)
                return text.substringAfter(' ').take(3).toInt() to text.substringAfter("\r\n\r\n")
            }
        }
        val (st, text) = call("/v1/parear", JSONObject().put("codigo", code).toString())
        assertEquals(text, 200, st)
        val token = JSONObject(text).getString("token")
        assertTrue(token.startsWith("lcp_"))
        assertEquals(200, call("/v1/agentes", null, mapOf("Authorization" to "Bearer $token")).first)
        assertEquals(403, call("/v1/agentes", null, mapOf("Authorization" to "Bearer $token", "Origin" to "http://127.0.0.1")).first)
        assertEquals(403, call("/v1/agentes", null, mapOf("Authorization" to "Bearer $token", "Host" to "lacreme.attacker.invalid:${b.boundPort}")).first)
        // Corpo acima do limite: recusado antes de chegar ao canal.
        assertTrue(call("/v1/propostas", "x".repeat(70 * 1024), mapOf("Authorization" to "Bearer $token")).first in setOf(413, 400))
    }

    // ---- CLI real (Node) ----------------------------------------------------------------------------------------------

    private val node: String? = listOf("node", "/usr/bin/node", "/usr/local/bin/node").firstOrNull { runCatching {
        ProcessBuilder(it, "-v").redirectErrorStream(true).start().waitFor(5, TimeUnit.SECONDS)
    }.getOrDefault(false) }
    private val cli = File("../tools/lacreme-cli.js").absoluteFile

    data class Cli(val exit: Int, val out: String, val err: String)

    private fun cli(port: Int, config: File, vararg args: String, stdin: String? = null): Cli {
        val p = ProcessBuilder(listOf(node!!, cli.path, "--porta", port.toString(), "--config", config.path) + args).start()
        p.outputStream.use { if (stdin != null) it.write(stdin.toByteArray()) }
        assertTrue("CLI não terminou", p.waitFor(20, TimeUnit.SECONDS))
        return Cli(p.exitValue(), p.inputStream.readBytes().toString(Charsets.UTF_8), p.errorStream.readBytes().toString(Charsets.UTF_8))
    }

    @Test fun nodeCliPairsWithoutTheCodeInArgumentsAndKeepsTheTokenPrivate() {
        assumeTrue("Node ausente: teste da CLI real pulado", node != null && cli.isFile)
        val world = World(); val b = bridge(world)
        world.integrations = IntegrationsState(listOf(verifiedDemo(world, auroraId)))
        world.defs += flow(auroraId)
        val s = LoopbackServer("bridge-cli", b::handle).also { server = it }
        b.boundPort = s.start(0)
        val config = File(temp.newFolder(), "cli.json")
        // Código na linha de comando é recusado (ficaria no histórico do shell).
        assertEquals(2, cli(b.boundPort, config, "parear", "ABCD-EFGH").exit)
        val code = b.newCode(auroraId, "Aurora")
        val paired = cli(b.boundPort, config, "parear", "--nome", "teste", stdin = "$code\n")
        assertEquals(paired.err, 0, paired.exit)
        assertTrue(paired.out.contains("Aurora"))
        val token = JSONObject(config.readText()).getString("token")
        assertFalse("Token nunca vai para a saída", paired.out.contains(token) || paired.err.contains(token))
        val perms = java.nio.file.Files.getPosixFilePermissions(config.toPath()).map { it.name }.toSet()
        assertEquals(setOf("OWNER_READ", "OWNER_WRITE"), perms)
        assertTrue(cli(b.boundPort, config, "ferramentas").out.contains("contar_palavras"))
        assertTrue(cli(b.boundPort, config, "agentes").out.contains("Demonstração"))
        val prop = cli(b.boundPort, config, "--json", "propor", "fluxo.contar", "pela CLI")
        assertEquals(prop.err, 0, prop.exit)
        val pid = JSONObject(prop.out).getString("id")
        assertTrue(cli(b.boundPort, config, "status", pid.take(8)).out.contains(ProposalState.PENDING.title))
        // Revogado no app: código de saída 3 e mensagem clara.
        b.revoke(b.state.pairings.single().id)
        val after = cli(b.boundPort, config, "agentes")
        assertEquals(3, after.exit)
        assertTrue(after.err.contains("revogado"))
        // App sem o canal ligado.
        s.stop()
        assertEquals(4, cli(b.boundPort, config, "agentes").exit)
    }

    @Test fun kotlinClientTalksToTheNodeDemoServerInJsonAndSse() {
        assumeTrue("Node ausente: compatibilidade com o servidor Node pulada", node != null)
        for (sse in listOf(false, true)) {
            val p = ProcessBuilder(listOfNotNull(node, File("../tools/mcp-demo-server.js").absolutePath, "--porta", "0", if (sse) "--sse" else null))
                .redirectErrorStream(true).start()
            try {
                val first = p.inputStream.bufferedReader().readLine()
                val url = Regex("""http://127\.0\.0\.1:\d+/mcp""").find(first)!!.value
                val c = McpClient(url)
                val info = c.connect()
                assertEquals("lacreme-demo-contador", info.serverName)
                val tool = c.listTools().single()
                assertTrue(tool.support.supported)
                val r = c.call(tool.name, JSONObject().put("texto", "A paleta Nebulosa guia a Aurora"), "demo-$sse")
                assertFalse(r.isError)
                assertEquals("6", r.outputs()["palavras"])
                c.close()
            } finally { p.destroy() }
        }
    }

    // ---- Central, sugestão e Terminal ----------------------------------------------------------------------------------

    @Test fun configuredIsNeverReadyAndNothingIsActiveByDefault() {
        val world = World()
        val (rec, _) = newMcpServer(IntegrationsState(), "Externo", "https://mcp.exemplo.com/mcp", true, start)
        assertEquals(McpServerStatus.UNVERIFIED, rec!!.status)
        assertTrue(rec.activeProjects.isEmpty())
        val entry = integrationEntries(emptyList(), IntegrationsState(listOf(rec)), auroraId).single()
        assertFalse(entry.ready); assertFalse(entry.activeHere)
        // Estado gravado não contém token; http externo é recusado.
        assertFalse(IntegrationsState(listOf(rec)).encode().toString().contains("token\":\""))
        assertNotNull(newMcpServer(IntegrationsState(), "x", "http://mcp.exemplo.com/mcp", false, start).second)
        // Verificado e ativo só em Aurora.
        world.integrations = IntegrationsState(listOf(verifiedDemo(world, auroraId)))
        assertTrue(integrationEntries(emptyList(), world.integrations, auroraId).single().ready)
        assertFalse(integrationEntries(emptyList(), world.integrations, aurora2Id).single().activeHere)
    }

    @Test fun suggestionExplainsItsRuleAndNeverClaimsTheModel() {
        val world = World()
        world.integrations = IntegrationsState(listOf(verifiedDemo(world, auroraId)))
        val entries = integrationEntries(emptyList(), world.integrations, auroraId)
        val mcp = suggestExecutor("Contar palavras do resumo da Nebulosa", entries, world.integrations, auroraId)
        assertEquals("contar_palavras", mcp.tool)
        assertTrue(mcp.basis.contains("não é decisão do modelo"))
        assertNull("Em Aurora II a ferramenta não está ativa", suggestExecutor("Contar palavras", entries, world.integrations, aurora2Id).tool)
        val private = suggestExecutor("Resumo privado e offline: contar palavras", entries, world.integrations, auroraId)
        assertNull(private.tool)
        assertTrue(private.reason.contains("Nada sai do celular"))
    }

    private inner class TerminalWorldImpl(val bridge: World) : TerminalWorld {
        override fun project(projectId: String) = bridge.titles[projectId]?.let { TerminalProjectView(projectId, it, "", "", 0, 0) }
        override fun files(projectId: String) = emptyList<TerminalFile>()
        override fun memory(projectId: String, term: String) = MemoryRecall(term, emptyList())
        override fun skills(projectId: String) = emptyList<TerminalSkillView>()
        override fun runs(projectId: String) = emptyList<SkillRun>()
        override fun tasks(projectId: String) = emptyList<DelegationTask>()
        override fun ownsNode(projectId: String, nodeId: String) = false
        override fun agents(projectId: String) = bridge.agents(projectId)
        override fun integrations() = bridge.integrations
    }

    @Test fun terminalListsAgentsToolsAndSuggestionsPerProject() {
        val world = World()
        world.integrations = IntegrationsState(listOf(verifiedDemo(world, auroraId)))
        val tw = TerminalWorldImpl(world)
        val s = TerminalSession()
        var clock = start
        fun type(text: String) { s.setInput(text); clock += 2_000; s.submit(tw, clock) }
        fun out(id: String) = s.space(id)!!.output.joinToString("\n") { it.text }
        s.focus(auroraId, "Aurora", tw)
        type("ferramentas")
        assertFalse("Sem autorização da sessão nada é lido", out(auroraId).contains("contar_palavras"))
        s.authorize()
        type("ferramentas")
        assertTrue(out(auroraId).contains("contar_palavras (texto)"))
        assertTrue(out(auroraId).contains("organizar_lista · bloqueada"))
        type("agentes")
        assertTrue(out(auroraId).contains("Demonstração · MCP · pronto · ativo aqui"))
        type("sugerir \"contar palavras do briefing\"")
        assertTrue(out(auroraId).contains("ferramenta contar_palavras"))
        assertTrue(out(auroraId).contains("não é decisão do modelo"))
        type("sugerir")
        assertTrue(out(auroraId).contains("Descreva o pedido"))
        s.focus(aurora2Id, "Aurora II", tw)
        s.authorize()
        type("ferramentas")
        assertTrue(out(aurora2Id).contains("Nenhum servidor MCP ativo"))
        // Ajuda e documentação.
        assertTrue(TerminalCommands.any { it.name == "agentes" } && TerminalCommands.any { it.name == "sugerir" })
        assertTrue(File("../docs/TERMINAL.md").readText().contains("sugerir \"pedido\""))
    }

    @Test fun integrationsAndPairingsNeverEnterTheBackup() {
        // O backup v5 só carrega projetos, skills e fluxos: nada de integrações, tokens ou pareamentos.
        val sources = File("src/main/java/br/com/helena").listFiles()!!.filter { it.name.startsWith("PortableBackup") || it.name.startsWith("Backup") }
        assertTrue(sources.isNotEmpty())
        sources.forEach { f ->
            val text = f.readText()
            assertFalse(f.name, text.contains("integrations-v1") || text.contains("cli-bridge") || text.contains("IntegrationsState"))
        }
        // Backup automático do Android segue desligado: o cofre de tokens e os pareamentos não saem do aparelho.
        assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android:allowBackup=\"false\""))
    }
}
