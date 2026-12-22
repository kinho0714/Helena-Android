package br.com.helena

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 0.8.4.1 · Simulação de ponta a ponta (sem aparelho, sem Codex real): o serviço por perfil da ponte (Node, adaptador
 * simulado) e o lado do app (pareamento por código, desafio /ola, token derivado, McpClient). Projetos A e B usam a mesma
 * conta configurada uma vez; respostas ficam no ID e no projeto certos; A conclui atrasado com B aberto, sem cruzamento.
 */
class CodexProfileE2E0841Test {
    private var process: Process? = null
    private val home: File = Files.createTempDirectory("codex-e2e").toFile()

    @After fun stop() { process?.destroy(); process?.waitFor(); home.deleteRecursively() }

    private fun node(): String? = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
        ?: System.getenv("PATH").orEmpty().split(':').map { File(it, "node") }.firstOrNull { it.canExecute() }?.path

    private fun start(): JSONObject {
        val bridge = listOf(File("../tools/helena-bridge"), File("tools/helena-bridge")).first { File(it, "service.js").isFile }.canonicalPath
        val script = """
            const {profileStore}=require('$bridge/private'); const service=require('$bridge/service'); const mode=require('$bridge/codex-mode')
            const ps=profileStore('default',process.argv[1]); ps.master(true)
            const m=mode(ps,()=>({close:async()=>{},status:async()=>({perfil:'default',autenticado:'sim',cota:'disponivel',origem:'app-server',observadoEm:new Date().toISOString()}),
              run:async({text})=>{ if(text.includes('A_OK')) await new Promise(r=>setTimeout(r,1200)); return {text:text.split(' ').pop()} }}),{lockWait:60000})
            const app=service(ps,m,{home:process.argv[1]})
            app.listen(ps.ports()).then(port=>{ process.stdout.write(JSON.stringify({port,code:app.pair(),instance:app.instance})+'\n') })
            process.stdin.on('end',()=>{app.close();process.exit(0)}); process.stdin.resume()
        """.trimIndent()
        val p = ProcessBuilder(node()!!, "--no-warnings", "-e", script, home.path).redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
            .apply { environment()["NODE_USE_ENV_PROXY"] = "0" }.start()
        process = p
        return JSONObject(p.inputStream.bufferedReader().readLine())
    }

    private fun final(c: McpClient, destino: String, tarefa: String): McpToolResult {
        repeat(100) {
            val r = c.call("consultar", JSONObject().put("destino", destino).put("tarefa", tarefa), "q-$tarefa-$it")
            if (r.structured?.optString("situacao") !in setOf("fila", "executando")) return r
            Thread.sleep(60)
        }
        error("sem conclusão")
    }

    @Test fun configureOnceThenProjectsAAndBStaySeparate() {
        assumeTrue("Node indisponível: simulação não executada", node() != null)
        val info = start()
        val port = info.getInt("port")
        // 1. Configuração única do perfil (código digitado), chave chega cifrada.
        val code = parseCodexPairCode(info.getString("code"))!!
        assertEquals(port, code.port)
        val pairing = CodexPairing(code, "default")
        val base = codexProfileBase(port)
        val one = loopbackPost(base + "parear/1", pairing.firstBody())
        val two = loopbackPost(base + "parear/2", pairing.secondBody(one.second!!)!!)
        val master = pairing.master(one.second!!, two.second!!)
        assertNotNull(master)
        assertTrue(port in codexProfilePorts(master!!, "default"))
        // 2. Cada projeto: desafio do serviço antes de qualquer token, endpoint e token próprios.
        fun connect(project: String): Pair<McpClient, String> {
            val c = randomHex(16)
            val hello = parseCodexHello(loopbackPost(base + "ola", JSONObject().put("perfil", "default").put("projeto", project).put("c", c)).second,
                master, "default", project, c)!!
            val client = McpClient(codexProjectEndpoint(base, project), { codexProjectToken(master, "default", project) })
            client.connect()
            val tools = client.listTools()
            assertTrue(tools.map { it.name }.containsAll(CodexBridgeTools))
            return client to hello.destino
        }
        val (a, destA) = connect("projA")
        val (b, destB) = connect("projB")
        assertTrue(destA.startsWith("projA-") && destB.startsWith("projB-"))
        // 3. Envio aprovado em A; B começa depois e termina antes; A chega atrasado no ID certo.
        a.call("iniciar", JSONObject().put("destino", destA).put("tarefa", "hx-a1").put("texto", "Responda somente A_OK"), "i-a")
        b.call("iniciar", JSONObject().put("destino", destB).put("tarefa", "hx-b1").put("texto", "Responda somente B_OK"), "i-b")
        val peek = b.call("consultar", JSONObject().put("destino", destB).put("tarefa", "hx-a1"), "peek")
        assertEquals("incerto", peek.structured?.optString("situacao"))
        val resultA = final(a, destA, "hx-a1")
        assertEquals("A_OK", bridgeFinalText(resultA))
        assertEquals("hx-a1", resultA.structured?.optString("tarefa"))
        val resultB = final(b, destB, "hx-b1")
        assertEquals("B_OK", bridgeFinalText(resultB))
        // 4. Token de A não abre B.
        val stolen = McpClient(codexProjectEndpoint(base, "projB"), { codexProjectToken(master, "default", "projA") })
        val refused = runCatching { stolen.connect() }.exceptionOrNull()
        assertTrue(refused is McpException)
        // 5. Repetir o mesmo ID não reenvia: devolve o mesmo resultado.
        val again = a.call("iniciar", JSONObject().put("destino", destA).put("tarefa", "hx-a1").put("texto", "Responda somente A_OK"), "i-a2")
        assertEquals("concluido", again.structured?.optString("situacao"))
    }
}
