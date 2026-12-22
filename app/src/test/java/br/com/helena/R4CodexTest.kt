package br.com.helena

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class R4CodexTest {
    private val receipt = R4CodexReceipt("p", "default","s","hx-01")
    private val channel = CodexChannel("p","default","s",CodexChannelState.VERIFIED,
        destino="p-new",instance="new",paired=true,
        status=CodexStatus("default",CodexAuth.YES,CodexQuota.UNKNOWN,null,null,"2026-01-01T00:00:00Z","app-server",true))
    private fun schema(dest: String = "p-new") = JSONObject("""{
        "name":"recuperar","annotations":{"readOnlyHint":true,"destructiveHint":false,"openWorldHint":false},
        "inputSchema":{"type":"object","additionalProperties":false,"required":["destino","tarefa"],
        "properties":{"destino":{"type":"string","enum":["$dest"],"minLength":1,"maxLength":100},
        "tarefa":{"type":"string","minLength":1,"maxLength":64}}}}""")
    private fun result(status: String, ready: Any, id: String="hx-01", text:String="Resposta salva") =
        McpToolResult(false,text,JSONObject().put("situacao",status).put("pronto",ready).put("tarefa",id),0)

    @Test fun optionalAndBound() {
        assertFalse("recuperar" in CodexBridgeTools)
        assertNull(receipt.query(channel,null))
        val tool = McpTool.parse(schema())!!
        assertNull(receipt.query(channel,tool.copy(readOnly=false)))
        assertNull(receipt.query(channel,tool.copy(name="iniciar")))
        assertNull(receipt.query(channel.copy(projectId="b"),tool))
        assertNull(receipt.query(channel.copy(profile="business1"),tool))
        assertNull(receipt.query(channel.copy(serverId="other"),tool))
        assertNull(receipt.query(channel.copy(paired=false),tool))
        assertNull(receipt.query(channel,McpTool.parse(schema("p-old"))))
        val args = receipt.query(channel,tool)!!
        assertEquals(2,args.length())
        assertEquals("p-new",args.getString("destino"))
        assertEquals("hx-01",args.getString("tarefa"))
    }

    @Test fun uncertainEvidenceNeverCompletes() {
        assertEquals(false,receipt.read(result("incerto",false))?.confirmed)
        assertEquals(true,receipt.read(result("concluido",true))?.confirmed)
        assertNull(receipt.read(result("concluido","true")))
        assertNull(receipt.read(result("incerto",true)))
        assertNull(receipt.read(result("concluido",true,"hx-02")))
        assertNull(receipt.read(result("concluido",true,text="HELENA:CHECK")))
        assertNull(receipt.read(result("concluido",true,text="{}")))
        assertNull(receipt.read(result("concluido",true).copy(isError=true)))
    }

    @Test fun attestationExpiresAtThirtySecondsOrOnChange() {
        val stamp = R4CodexStamp(channel,"sid",100L)
        assertTrue(stamp.fresh(channel,"sid",30099L))
        assertFalse(stamp.fresh(channel,"sid",30100L))
        assertFalse(stamp.fresh(channel,"sid",99L))
        assertFalse(stamp.fresh(channel,"new",101L))
        assertFalse(stamp.fresh(channel.copy(instance="old"),"sid",101L))
    }

    @Test fun localUnlessDirected() {
        assertEquals(R4CodexInventory.AI,r4Inventory("Helena, quais IAs tenho disponíveis?"))
        assertEquals(R4CodexInventory.PROJECTS,r4Inventory("Mostre meus projetos"))
        assertEquals(R4CodexInventory.TASKS,r4Inventory("Quais são minhas tarefas?"))
        assertNull(r4Inventory("Gere uma lista de projetos em Kotlin"))
        assertNull(r4Inventory("@codex/business1 quais IAs tenho?"))
        assertNull(r4Inventory("Peça ao Codex para listar minhas tarefas"))
        assertEquals("business1",codexAsk("@codex/business1 quais IAs tenho?")?.profile)
    }

    @Test fun quarantineIsNotATimeout() {
        assertTrue(r4Busy("A ponte não confirmou resposta para x: HELENA:BUSY indisponivel Confira antes de reenviar."))
        assertTrue(r4Busy("A ferramenta iniciar respondeu com erro: HELENA:BUSY indisponivel"))
        assertFalse(r4Busy("A ponte não confirmou resposta para x: HELENA:TIMEOUT incerto"))
        assertFalse(r4Busy("HELENA:BUSY"))
    }

    @Test fun mcpLostResponseThenTwoReadsNoExecution() {
        val calls = mutableListOf<String>()
        var session = 0
        val http = object : McpHttp {
            override fun exchange(method:String,url:String,headers:Map<String,String>,body:ByteArray?,
                written:()->Unit,connection:(abort:()->Unit)->Unit): McpHttpReply {
                val req = JSONObject(String(body!!))
                written()
                val res = when (req.getString("method")) {
                    "initialize" -> {
                        session++
                        JSONObject().put("protocolVersion", req.getJSONObject("params").getString("protocolVersion"))
                            .put("serverInfo",JSONObject().put("name",CodexServerName).put("version","0.8.5"))
                            .put("capabilities",JSONObject().put("tools",JSONObject()))
                    }
                    "tools/list" -> JSONObject().put("tools",JSONArray().put(schema()))
                    "tools/call" -> {
                        val params=req.getJSONObject("params")
                        calls += params.getString("name")
                        assertEquals("hx-01",params.getJSONObject("arguments").getString("tarefa"))
                        if (session==1) throw java.net.SocketTimeoutException()
                        JSONObject().put("structuredContent",result("concluido",true).structured)
                            .put("content",JSONArray().put(JSONObject().put("type","text").put("text","Mensagem final")))
                    }
                    else -> return McpHttpReply(202,emptyMap(),null){}
                }
                val response = JSONObject().put("jsonrpc","2.0").put("id",req.get("id")).put("result",res)
                return McpHttpReply(200,mapOf("content-type" to "application/json","mcp-session-id" to "session-$session"),
                    response.toString().byteInputStream()){}
            }
        }
        fun read(): R4CodexReceipt.Answer? {
            val client = McpClient("http://127.0.0.1:12345/mcp", http=http)
            val sid = client.connect().id
            val tool = client.listTools().single()
            return receipt.read(client.call(tool.name,receipt.query(channel,tool)!!,"read-$session",sid))
        }
        assertEquals(McpFailureKind.TIMEOUT,(runCatching { read() }.exceptionOrNull() as McpException).kind)
        repeat(2) { assertEquals("Mensagem final", read()?.text) }
        assertEquals(List(3){"recuperar"},calls)
    }
    @Test fun selectOnlyOnceEvenOnFailureOrConversationChange() {
        val s = R4CodexSelection()
        s.select("p","one","business1")
        assertEquals("business1",s.peek("p","one"))
        assertEquals(CodexAsk("business1","quais IAs?"),s.take("p","one","quais IAs?"))
        assertNull(s.take("p","one","quais IAs?"))
        s.select("p","one","business1")
        assertNull(s.take("p","two","quais IAs?"))
        assertNull(s.peek("p","one"))
        s.select("p","one","business1")
        assertNull(s.take("q","one","texto"))
        s.select("p","one","business1")
        assertEquals("default",s.take("p","one","@codex/default teste")?.profile)
        assertNull(s.peek("p","one"))
        s.select("p","one","business1")
        s.clear()
        assertNull(s.peek("p","one"))
    }

    @Test fun distinguishDiscoveryAndOldStatus() {
        assertNotEquals(r4ProbeIssue(403),r4ProbeIssue(null))
        assertNotEquals(r4ProbeIssue(200),r4ProbeIssue(404))
        val st = channel.status!!
        val now = java.time.Instant.parse(st.observedAt).toEpochMilli()
        assertTrue(r4Recent(st,now))
        assertFalse(r4Recent(st,now+30_000))
        assertFalse(r4Recent(st,now-1))
        assertFalse(r4Recent(st.copy(observedAt="invalid"),now))
    }
    @Test fun recoveryTransitionAcceptsExactlyOneConfirmedStep() {
        val first = workflowToolStep("s", McpTool.parse(schema())!!.copy(name="iniciar"))
        val step = WorkflowStepRun(first.id,WorkflowStepState.CHECK,attempts=listOf("sent"),
            inputs=mapOf("tarefa" to "hx-01","destino" to "p-old"))
        val run = WorkflowRun("r",WorkflowDefinition("d","Pedido","p",listOf(first)),"p","Projeto","t",
            WorkflowOrigin.HELENA,state=WorkflowRunState.CHECK,steps=listOf(step),created=10L,
            follow=BridgeFollow("hx-01","default",100L))
        val ok = result("concluido",true)
        val next = run.r4Recovered(receipt,run,ok,20L)!!
        assertNull(next.follow)
        assertEquals(WorkflowStepState.DONE,next.steps.first().state)
        assertNull(next.r4Recovered(receipt,run,ok,21L))
        assertNull(run.r4Recovered(receipt,run,result("incerto",false),21L))
        assertNull(run.r4Recovered(receipt.copy(profile="other"),run,ok,21L))
        assertNull(run.copy(state=WorkflowRunState.CANCELLED).r4Recovered(receipt,run,ok,21L))
        val two = run.copy(snapshot=run.snapshot.copy(steps=listOf(first,first.copy(id="review"))),
            steps=listOf(step,WorkflowStepRun("review")))
        val review = two.r4Recovered(receipt,two,ok,22L)!!
        assertEquals(WorkflowRunState.PAUSED,review.state)
        assertEquals(WorkflowStepState.PENDING,review.steps.last().state)
    }
}
