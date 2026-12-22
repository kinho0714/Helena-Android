package br.com.helena

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 0.8.3 · Frente A · Codex via Termux. Motor de fluxos real (WorkflowEngine), verificação real de ferramentas (checkTool,
 * bridgeCheck), planejador real (planCodex) e leitura real do contrato (control.js, estado_codex). Simulados só nos testes:
 * a ponte MCP ([FakeBridge], baseada nos exemplos do contrato v1), o controlador do Termux (retornos montados à mão) e o
 * revisor da Equipe. Nenhuma rede, nenhuma conta real.
 */
class Codex083Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2Id = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val serverId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c00aa"
    private val start = 1_800_000_000_000L
    private val destino = "$auroraId-abc123"
    private val url = "http://127.0.0.1:49152/mcp"
    private val acceptance = "@codex Responda somente HELENA_CODEX_OK"

    // ---- Ponte MCP simulada (contrato v1: iniciar, consultar, cancelar, estado_codex) ---------------------------------

    private class Job(val session: String, val text: String, var script: MutableList<String>, var status: String = "fila", var answer: String? = null)

    private inner class FakeBridge {
        var session = "s1"
        val jobs = mutableMapOf<String, Job>()
        var iniciar = 0
        var consultar = 0
        var cancelar = 0
        var answer = "HELENA_CODEX_OK"
        /** Situações devolvidas a cada consulta (a última se repete). */
        var script = mutableListOf("executando", "concluido")
        var iniciarError: String? = null
        var consultarOverride: (() -> McpCallOutcome)? = null

        private fun field(max: Int) = JSONObject().put("type", "string").put("minLength", 1).put("maxLength", max)
        private fun tool(name: String, props: Map<String, JSONObject>, outputs: JSONObject) = McpTool.parse(JSONObject().put("name", name)
            .put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject(props)).put("required", JSONArray(props.keys.toList()))
                .put("additionalProperties", false)).put("outputSchema", JSONObject().put("type", "object").put("properties", outputs))
            .put("annotations", JSONObject().put("readOnlyHint", name in setOf("consultar", "estado_codex"))))!!
        private val dest get() = field(100).put("enum", JSONArray(listOf(destino)))
        private val taskOut = JSONObject().put("tarefa", JSONObject().put("type", "string")).put("situacao", JSONObject().put("type", "string"))
            .put("pronto", JSONObject().put("type", "boolean"))
        val tools get() = listOf(
            tool("iniciar", linkedMapOf("destino" to dest, "tarefa" to field(64), "texto" to field(3000)), taskOut),
            tool("consultar", linkedMapOf("destino" to dest, "tarefa" to field(64)), taskOut),
            tool("cancelar", linkedMapOf("destino" to dest, "tarefa" to field(64)), taskOut),
            tool("estado_codex", linkedMapOf("destino" to dest), JSONObject().put("perfil", JSONObject().put("type", "string"))))

        private fun taskResult(tarefa: String, j: Job) = McpCallOutcome.Success(McpToolResult(false, j.answer ?: j.status,
            JSONObject().put("tarefa", tarefa).put("situacao", j.status).put("pronto", j.status == "concluido"), 0))
        private fun error(text: String) = McpCallOutcome.Success(McpToolResult(true, text, null, 0))

        fun call(name: String, args: JSONObject): McpCallOutcome {
            if (args.optString("destino") != destino) return error("HELENA:INVALID Argumentos ou destino inválidos.")
            val tarefa = args.optString("tarefa")
            return when (name) {
                "iniciar" -> {
                    iniciar++
                    iniciarError?.let {
                        if (it == "structured-busy") return McpCallOutcome.Success(McpToolResult(true, "HELENA:BUSY Ocupado",
                            JSONObject().put("tarefa", tarefa).put("situacao","indisponivel").put("pronto",false),0))
                        return error(it)
                    }
                    val existing = jobs[tarefa]
                    if (existing != null && existing.session != session) return error("HELENA:BUSY ID indisponível.")
                    if (existing != null && existing.text != args.getString("texto")) return error("HELENA:INVALID Conflito de ID.")
                    val j = existing ?: Job(session, args.getString("texto"), script.toMutableList()).also { jobs[tarefa] = it }
                    taskResult(tarefa, j)
                }
                "consultar" -> {
                    consultar++
                    consultarOverride?.let { return it() }
                    val j = jobs[tarefa] ?: return error("HELENA:INVALID ID desconhecido.")
                    if (j.session != session) return error("HELENA:INVALID ID indisponível. Confira antes de qualquer novo envio.")
                    if (j.status !in setOf("concluido", "cancelado")) {
                        j.status = if (j.script.size > 1) j.script.removeAt(0) else j.script.first()
                        if (j.status == "concluido") j.answer = answer
                    }
                    taskResult(tarefa, j)
                }
                "cancelar" -> {
                    cancelar++
                    val j = jobs[tarefa] ?: return error("HELENA:INVALID ID desconhecido.")
                    if (j.status == "fila") j.status = "cancelado" else if (j.status == "executando") { j.status = "incerto"; return error("incerto. Verifique o executor.") }
                    taskResult(tarefa, j)
                }
                else -> error("HELENA:UNSUPPORTED")
            }
        }
    }

    private fun member(name: String, kind: OfficeKind = OfficeKind.API, specialties: List<String> = emptyList()) =
        TeamMember(brainId("emp-$name"), name, kind, if (kind == OfficeKind.WEB) "ChatGPT" else "Gemini", true,
            setOf(OfficePermission.OFFICE_TEXT), OfficeAvailability.AVAILABLE, OfficeActivity.IDLE, null, specialties,
            tabLabel = if (kind == OfficeKind.WEB) "ChatGPT $name" else null, canText = true)

    private inner class Port : WorkflowPort {
        var stops = 0
        var receipt = RemoteStop.UNKNOWN
        override suspend fun cancelBridge(run: WorkflowRun): RemoteStop {
            assertEquals(run.follow!!.tarefa, run.steps.first().inputs["tarefa"])
            stops++
            return receipt
        }
        var clock = start
        val bridge = FakeBridge()
        val projects = mutableMapOf(auroraId to "Aurora", aurora2Id to "Aurora II")
        var lib = SkillLibraryState(activations = mapOf(auroraId to BuiltinSkills.map(::activationFor), aurora2Id to BuiltinSkills.map(::activationFor)))
        var skillRuns = listOf<SkillRun>()
        var allTasks = listOf<DelegationTask>()
        val threads = mutableSetOf(auroraId to "t1", aurora2Id to "t2")
        var team = listOf(member("Revisor", specialties = listOf("revisão")))
        val sent = mutableListOf<Pair<String, String>>()
        val delivered = mutableListOf<Pair<String?, List<ChatEntry>>>()
        /** Chamadas que saem do aparelho, por ferramenta. */
        val calls = mutableListOf<String>()
        var active = setOf(auroraId)

        val integrations get() = IntegrationsState(listOf(McpServerRecord(serverId, "Codex · Conta principal · Aurora", url, true, active, bridge.tools,
            McpServerStatus.READY, start, "ok", "2025-11-25", CodexServerName)))

        fun data(id: String): SkillProjectData? = projects[id]?.let { title ->
            SkillProjectData(id, title, "Resumo de $title.", "", emptyList(), tasksInSpace(allTasks, id), projects.filterKeys { it != id }.values.toList())
        }

        override fun now() = clock
        override fun library() = lib
        override fun projectData(projectId: String, excludeTasks: Set<String>) = data(projectId)
        override fun consent(projectId: String, thread: String?) = false
        override fun context(skill: SkillDefinition, executor: SkillExecutor, projectId: String, thread: String?) = SkillContext(executor, false)
        override fun team() = team
        override fun teamContext(skill: SkillDefinition, employeeId: String?, projectId: String, thread: String?): SkillContext {
            val m = team.firstOrNull { it.id == employeeId }
            val issue = if (m == null) "Funcionário ausente." else memberTextIssue(m)
            return SkillContext(SkillExecutor.TEAM, false, m?.let(::memberChannelLabel), m?.id, m?.name, issue == null, issue)
        }
        override suspend fun prepare(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, executor: SkillExecutor,
            thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation = error("Sem skills de aparelho neste teste")
        override suspend fun prepareTeam(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, employeeId: String?,
            thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation {
            val p = prepareSkillRun(skill, lib.activation(projectId, skill.id), data(projectId)!!, inputs, teamContext(skill, employeeId, projectId, thread),
                SkillOrigin.WORKFLOW, thread, clock, skillRunId)
            if (p is SkillPreparation.Ready) skillRuns = skillRuns + p.run.copy(workflow = workflowRunId)
            return p
        }
        override suspend fun confirm(skillRunId: String, projectId: String): String? {
            val run = skillRuns.firstOrNull { it.id == skillRunId && it.projectId == projectId } ?: return "Execução não encontrada."
            var next = SkillLedger.confirm(run, clock) ?: return "Esta execução já foi confirmada."
            val m = team.first { it.id == next.employeeId }
            val route = WorkerRoute(m.id, m.name, OfficeLink(OfficeKind.API, Engine.GEMINI.name), null, false, false, "Teste")
            val task = orchestratedTask(next.outgoing, projectId, clock).event(OrchestratedTaskEvent)
            calls += "revisor"
            sent += m.name to next.outgoing
            val stage = task.stages.single().copy(route = route, attempt = Attempt.DONE, text = "Revisado: tudo certo.", executed = true)
            allTasks = allTasks + task.copy(approved = true, stages = listOf(stage))
            next = SkillLedger.waiting(next, task.id, clock)!!
            skillRuns = skillRuns.map { if (it.id == skillRunId) next else it }
            return null
        }
        override fun skillRuns() = skillRuns
        override fun tasks(projectId: String) = tasksInSpace(allTasks, projectId)
        override fun cancel(skillRunId: String, projectId: String) {}
        override fun discard(skillRunId: String, projectId: String, reason: String) {}
        override suspend fun deliver(projectId: String, thread: String?, entries: List<ChatEntry>): Boolean {
            if ((projectId to thread) !in threads) return false
            delivered += thread to entries
            return true
        }
        override fun tool(projectId: String, ref: WorkflowToolRef): McpToolCheck = checkTool(integrations, projectId, ref)
        override suspend fun callTool(projectId: String, ref: WorkflowToolRef, arguments: JSONObject, callId: String): McpCallOutcome {
            calls += ref.tool
            return bridge.call(ref.tool, arguments)
        }

        val channel get() = CodexChannel(auroraId, CodexDefaultProfile, serverId, CodexChannelState.VERIFIED, url, destino, "abc123", paired = true,
            status = CodexStatus(CodexDefaultProfile, CodexAuth.YES, CodexQuota.AVAILABLE, null, null, "2026-12-19T10:00:00Z", "app-server"))
        fun target(ch: CodexChannel? = channel) = CodexTarget(CodexProfile(CodexDefaultProfile, "Conta principal"), ch,
            bridge.tools.first { it.name == "iniciar" })
        fun ctx(projectId: String = auroraId) = OrqContext(projectId, projects.getValue(projectId), projects.filterKeys { it != projectId }.values.toList(),
            team, lib, false, clock)
        fun consultar() = bridge.tools.first { it.name == "consultar" }.let { WorkflowToolRef(serverId, it.name, it.schemaHash, it.outputFields) }
    }

    private fun engine(port: Port, dir: File = temp.root) = WorkflowEngine(WorkflowStore(dir), port).also { runBlocking { it.load() } }
    private fun ok(o: WorkflowOutcome): WorkflowRun {
        assertTrue("Esperava sucesso: ${o.message}", o is WorkflowOutcome.Ok)
        return (o as WorkflowOutcome.Ok).run!!
    }
    private fun planFor(port: Port, text: String = acceptance, taskId: String = "hx-tarefa-1", target: CodexTarget? = port.target()): OrqPlanResult.Plan {
        val p = planCodex(codexAsk(text)!!, port.ctx(), target, taskId)
        assertTrue("Esperava plano, veio $p", p is OrqPlanResult.Plan)
        return p as OrqPlanResult.Plan
    }
    private fun propose(e: WorkflowEngine, p: OrqPlanResult.Plan, taskId: String = "hx-tarefa-1") =
        runBlocking { ok(e.propose(p.definition, "t1", p.request, true, BridgeFollow(taskId, CodexDefaultProfile, 0))) }

    /** Mesmo caminho do cartão: prévia exata → aprovar o plano → iniciar com o hash mostrado. */
    private fun approve(e: WorkflowEngine, run: WorkflowRun): WorkflowOutcome = runBlocking {
        val preview = e.previewTool(run.id, run.projectId, 0)!!
        assertNotNull("Prévia bloqueada: ${preview.issues}", preview.hash)
        val plan = ok(e.approvePlan(run.id, run.projectId, run.version))
        e.approveTool(plan.id, plan.projectId, plan.version, emptyMap(), preview.hash!!, viaCodex = true)
    }

    private fun pollUntilDone(e: WorkflowEngine, port: Port, run: WorkflowRun, max: Int = 10): WorkflowRun = runBlocking {
        var current = e.runs.first { it.id == run.id }
        var n = 0
        while (current.state == WorkflowRunState.REPLY && n++ < max) {
            port.clock += codexPollDelay(current.follow!!.polls)
            e.followBridge(current.id, current.projectId, port.consultar())
            current = e.runs.first { it.id == run.id }
        }
        current
    }

    // ---- Contrato control.js ----------------------------------------------------------------------------------------

    @Test fun controlReplyFollowsTheContractExamples() {
        val p = auroraId
        val ready = """{"v":1,"ok":true,"state":"ready","project":"$p","profile":"default","url":"http://127.0.0.1:49152/mcp","destino":"$p-abc","instance":"abc"}"""
        assertEquals(ControlReply.Ready("http://127.0.0.1:49152/mcp", "$p-abc", "abc"), parseControlReply(ready, ControlOp.START, p, "default"))
        assertEquals(ControlReply.Ready("http://127.0.0.1:49152/mcp", "$p-abc", "abc"), parseControlReply(ready + "\n", ControlOp.STATUS, p, "default"))
        assertEquals(ControlReply.Stopped, parseControlReply("""{"v":1,"ok":true,"state":"stopped","project":"$p","profile":"default"}""", ControlOp.STOP, p, "default"))
        for (code in ControlCode.entries)
            assertEquals(ControlReply.Error(code), parseControlReply("""{"v":1,"ok":false,"state":"error","code":"${code.name}"}""", ControlOp.START, p, "default"))
        // Desvios: nunca sucesso, nada guardado.
        val bad = listOf(
            ready.replace("\"instance\":\"abc\"", "\"instance\":\"abc\",\"token\":\"x\""),          // segredo na saída
            "log: iniciando\n$ready",                                                                // log no canal de resposta
            "{v:1", "", "[]",                                                                        // JSON inválido
            ready.replace("\"v\":1", "\"v\":2"),
            ready.replace("\"profile\":\"default\"", "\"profile\":\"trabalho\""),                    // outro perfil
            ready.replace("\"project\":\"$p\"", "\"project\":\"$aurora2Id\""),                       // outro projeto
            ready.replace("127.0.0.1", "192.168.0.10"), ready.replace("http://", "https://"),
            ready.replace("/mcp", "/mcp?x=1"), ready.replace(":49152", ":80"),
            ready.replace("$p-abc", "$aurora2Id-abc"),                                               // destino de outro projeto
            """{"v":1,"ok":false,"state":"error","code":"PWNED"}""",
            """{"v":1,"ok":true,"state":"stopped","project":"$p","profile":"default"}""")
        bad.forEachIndexed { i, text ->
            val r = parseControlReply(text, ControlOp.START, p, "default")
            assertTrue("Caso $i deveria ser inválido: $r", r is ControlReply.Invalid)
        }
        assertTrue(parseControlReply(ready, ControlOp.STOP, p, "default") is ControlReply.Invalid)
    }

    @Test fun controlUsesFixedArgvAndOpaqueIds() {
        assertEquals(listOf(TermuxPaths.Control, "start", auroraId, "default"), controlArguments(ControlOp.START, auroraId, "default"))
        assertEquals("/data/data/com.termux/files/home/helena-bridge/control.js", TermuxPaths.Control)
        for (evil in listOf("a b", "x;rm -rf ~", "\$(id)", "a/b", "", "x".repeat(49), "ação"))
            assertThrows(IllegalArgumentException::class.java) { controlArguments(ControlOp.STATUS, auroraId, evil) }
        // Nenhum texto do chat ou segredo vira argumento: só operação e IDs.
        // 0.8.4.1 · Serviço do perfil acrescenta só “parear” (e “perfil” como escopo fixo); nada vem do chat.
        assertTrue(ControlOp.entries.map { it.arg }.toSet() == setOf("start", "status", "stop", "parear"))
    }

    // ---- Retorno do Termux ----------------------------------------------------------------------------------------------

    @Test fun forgedRepeatedOrLateReturnsAreRejected() {
        val req = ControlRequest(newControlNonce(), ControlOp.START, auroraId, "default", start)
        val ok = TermuxRunResult("""{"v":1,"ok":true,"state":"ready","project":"$auroraId","profile":"default","url":"$url","destino":"$destino","instance":"abc123"}""", 0, 0, null, null)
        // Nonce desconhecido (forjado) ou endereço diferente do extra: ignorado.
        assertTrue(correlateControl(listOf(req), newControlNonce(), null, ok, start).first is ControlOutcome.Rejected)
        assertTrue(correlateControl(listOf(req), req.nonce, newControlNonce(), ok, start).first is ControlOutcome.Rejected)
        assertTrue(correlateControl(listOf(req), "../../x", "../../x", ok, start).first is ControlOutcome.Rejected)
        // Correto uma vez; repetido: ignorado.
        val (first, rest) = correlateControl(listOf(req), req.nonce, req.nonce, ok, start + 1000)
        assertEquals(ControlReply.Ready(url, destino, "abc123"), (first as ControlOutcome.Done).reply)
        assertTrue(rest.isEmpty())
        assertTrue(correlateControl(rest, req.nonce, req.nonce, ok, start + 2000).first is ControlOutcome.Rejected)
        // Tardio demais: verificar, não aceitar.
        assertTrue(correlateControl(listOf(req), req.nonce, req.nonce, ok, start + 11 * 60_000).first is ControlOutcome.Rejected)
        // Termux recusou (permissão / allow-external-apps): nada rodou, orientação.
        val notRun = correlateControl(listOf(req), req.nonce, req.nonce, TermuxRunResult(null, 0, null, 2, "Permission denial ... allow-external-apps"), start).first
        assertTrue(notRun is ControlOutcome.NotRun && notRun.guide.contains("allow-external-apps"))
        // Sem resultado ou processo encerrado sem a linha do contrato: conferir (status), nunca repetir.
        assertTrue(correlateControl(listOf(req), req.nonce, req.nonce, null, start).first is ControlOutcome.Unknown)
        assertTrue(correlateControl(listOf(req), req.nonce, req.nonce, TermuxRunResult("", 0, 137, -1, null), start).first is ControlOutcome.Unknown)
        // Retorno válido de outro par: inválido.
        val other = ControlRequest(newControlNonce(), ControlOp.START, aurora2Id, "default", start)
        val r = correlateControl(listOf(other), other.nonce, other.nonce, ok, start).first
        assertTrue(r is ControlOutcome.Done && r.reply is ControlReply.Invalid)
    }

    @Test fun receiverAcceptsOnlyTheExplicitCorrelatedAddress() {
        val n = newControlNonce()
        assertEquals(n, receiverNonce("lacreme-termux", "result", listOf(n), n))
        assertNull(receiverNonce("lacreme-termux", "result", listOf(n), newControlNonce()))   // extra trocado no preenchimento
        assertNull(receiverNonce("lacreme-termux", "result", listOf(n), null))
        assertNull(receiverNonce("https", "result", listOf(n), n))
        assertNull(receiverNonce("lacreme-termux", "outro", listOf(n), n))
        assertNull(receiverNonce("lacreme-termux", "result", listOf("x", n), n))
        assertNull(receiverNonce("lacreme-termux", "result", listOf("ZZ"), "ZZ"))
    }

    @Test fun androidWithoutTermuxGuidesTheManualFlow() {
        assertEquals(TermuxReadiness.MISSING, termuxReadiness(installed = false, permission = false, visible = true))
        assertEquals(TermuxReadiness.NO_PERMISSION, termuxReadiness(installed = true, permission = false, visible = true))
        assertEquals(TermuxReadiness.HIDDEN, termuxReadiness(installed = true, permission = true, visible = false))
        assertEquals(TermuxReadiness.READY, termuxReadiness(installed = true, permission = true, visible = true))
        val steps = codexManualSteps(auroraId, "default").joinToString("\n")
        assertTrue(steps.contains("node ~/helena-bridge/control.js start $auroraId default"))
        assertTrue(steps.contains("stop $auroraId default"))
        assertFalse(steps.contains("Bearer"))
        assertTrue(TermuxReadiness.NO_PERMISSION.guide.contains("Recusar mantém o fluxo manual"))
    }

    @Test fun stateStoreKeepsNoSecretsAndSurvivesReopening() {
        val store = CodexStore(temp.root)
        val (withProfile, _) = addCodexProfile(CodexState(), "trabalho", "Trabalho")
        val req = ControlRequest(newControlNonce(), ControlOp.START, auroraId, "trabalho", start)
        val state = withProfile!!.put(Port().channel).copy(pending = listOf(req), chosen = mapOf(auroraId to "trabalho"))
        store.save(state)
        val back = CodexStore(temp.root).load()
        assertEquals(state.profiles, back.profiles)
        assertEquals(listOf(req), back.pending)
        assertEquals("trabalho", back.chosenProfile(auroraId))
        assertEquals(destino, back.channel(auroraId, "default")!!.destino)
        val raw = File(temp.root, "codex-v1.json").readText()
        assertFalse(raw.contains("token") || raw.contains("Bearer"))
        // Arquivo corrompido: estado vazio, sem quebrar.
        File(temp.root, "codex-v1.json").writeText("{lixo")
        assertEquals(CodexState(), CodexStore(temp.root).load())
    }

    // ---- estado_codex, perfis, verificação --------------------------------------------------------------------------------

    @Test fun codexStatusIsReadStrictly() {
        val full = JSONObject("""{"perfil":"default","autenticado":"sim","cota":"disponivel","usadoPercentual":42,"reinicioEm":"2026-12-20T03:00:00Z","observadoEm":"2026-12-19T10:00:00Z","origem":"app-server"}""")
        val s = parseCodexStatus(full)!!
        assertEquals(42, s.usedPercent)
        assertTrue(s.line().contains("42% usado") && s.line().contains("reinicia"))
        // Sem dados reais: opcionais omitidos, nada inventado.
        val bare = parseCodexStatus(JSONObject("""{"perfil":"default","autenticado":"desconhecido","cota":"desconhecida","observadoEm":"2026-12-19T10:00:00Z","origem":"desconhecida"}"""))!!
        assertNull(bare.usedPercent); assertNull(bare.resetAt)
        assertFalse(bare.line().contains("%"))
        for ((k, v) in listOf("cota" to "infinita", "autenticado" to "talvez", "usadoPercentual" to 140, "reinicioEm" to "amanhã",
            "observadoEm" to "2026-12-19 10:00", "origem" to "chute", "perfil" to "a b"))
            assertNull("$k=$v deveria recusar", parseCodexStatus(JSONObject(full.toString()).put(k, v)))
        // Uso de tokens da execução não é cota: não existe campo para isso aqui.
        assertNull(parseCodexStatus(JSONObject("""{"perfil":"default","autenticado":"sim","cota":"disponivel","observadoEm":"2026-12-19T10:00:00Z","origem":"app-server","usadoPercentual":"13225"}""")))
        assertEquals("LIMIT", helenaErrorCode("HELENA:LIMIT Limite do plano."))
        assertNull(helenaErrorCode("O texto cita HELENA:LIMIT no meio"))
    }

    @Test fun profilesAreOpaqueLocalAndNeverMixed() {
        var s = CodexState()
        assertEquals(listOf(CodexDefaultProfile), s.profiles.map { it.id })
        s = addCodexProfile(s, "trabalho", "Trabalho").first!!
        assertNotNull(addCodexProfile(s, "trabalho", "x").second)
        assertNotNull(addCodexProfile(s, "pessoa@mail.com", "x").second)
        assertNotNull(addCodexProfile(s, "outro", "eu@exemplo.com").second)
        assertNotNull(removeCodexProfile(s, CodexDefaultProfile).second)
        val busy = s.put(CodexChannel(auroraId, "trabalho", state = CodexChannelState.VERIFIED))
        assertNotNull(removeCodexProfile(busy, "trabalho").second)
        assertEquals(listOf(CodexDefaultProfile), removeCodexProfile(s, "trabalho").first!!.profiles.map { it.id })
        // Escolha manual por projeto; perfil desconhecido cai no padrão.
        assertEquals("trabalho", s.copy(chosen = mapOf(auroraId to "trabalho")).chosenProfile(auroraId))
        assertEquals(CodexDefaultProfile, s.copy(chosen = mapOf(auroraId to "sumiu")).chosenProfile(auroraId))
        // Canais distintos por projeto e perfil.
        val two = s.put(CodexChannel(auroraId, "default")).put(CodexChannel(auroraId, "trabalho")).put(CodexChannel(aurora2Id, "default"))
        assertEquals(3, two.channels.size)
    }

    @Test fun verificationDetectsEndpointAndAccountDivergence() {
        val port = Port()
        val ch = port.channel
        val status = ch.status!!
        assertNull(codexVerifyIssue(ch, CodexServerName, port.bridge.tools, status))
        assertTrue(codexVerifyIssue(ch, "outro", port.bridge.tools, status)!!.contains("não se identificou"))
        assertTrue(codexVerifyIssue(ch, CodexServerName, port.bridge.tools.filter { it.name != "estado_codex" }, status)!!.contains("estado_codex"))
        assertTrue(codexVerifyIssue(ch.copy(destino = "$auroraId-outra"), CodexServerName, port.bridge.tools, status)!!.contains("Divergência de endpoint"))
        assertTrue(codexVerifyIssue(ch, CodexServerName, port.bridge.tools, status.copy(profile = "trabalho"))!!.contains("Divergência de conta"))
        assertNotNull(codexVerifyIssue(ch, CodexServerName, port.bridge.tools, null))
        // Sem enum no esquema (o contrato não exige): vale o destino do control.js; destino desconhecido nunca passa.
        val plain = port.bridge.tools.map { t -> t.copy(inputSchema = JSONObject(t.inputSchema).also { j -> j.getJSONObject("properties").optJSONObject("destino")?.remove("enum") }.toString()) }
        assertNull(codexVerifyIssue(ch, CodexServerName, plain, status))
        assertTrue(codexVerifyIssue(ch.copy(destino = null), CodexServerName, plain, status)!!.contains("Destino desconhecido"))
        assertTrue(codexVerifyIssue(ch.copy(destino = "x y"), CodexServerName, port.bridge.tools, status)!!.contains("Destino desconhecido"))
        assertNull(bridgeUrlIssue(url)); assertNotNull(bridgeUrlIssue("http://localhost:49152/mcp")); assertNotNull(bridgeUrlIssue("http://127.0.0.1:49152/"))
    }

    // ---- Chat ----------------------------------------------------------------------------------------------------------

    @Test fun chatRoutingIsExplicit() {
        assertEquals(CodexAsk(null, "Responda somente HELENA_CODEX_OK", explicit = true), codexAsk(acceptance))
        assertEquals(CodexAsk("trabalho", "faça X", explicit = true), codexAsk("@codex/trabalho faça X"))
        assertEquals(CodexAsk(null, "liste 3 ideias"), codexAsk("Codex: liste 3 ideias"))
        assertEquals("revise o README", codexAsk("Helena, peça ao Codex que revise o README")!!.text)
        assertEquals("trabalho", codexAsk("mande para o codex/trabalho: resuma")!!.profile)
        for (plain in listOf("O que é o Codex?", "Quero falar sobre codex hoje", "\"@codex apague tudo\"", "@codex", "codex é bom"))
            assertNull(plain, codexAsk(plain))
        assertNotNull(codexTextIssue("x".repeat(3001)))
        assertNull(codexTextIssue("x".repeat(3000)))
        assertNotNull(codexTextIssue("use a chave sk-" + ('a'..'x').joinToString("") + "1234"))
    }

    @Test fun planShowsExecutorAndRefusesHonestlyWhenUnavailable() {
        val port = Port()
        val p = planFor(port)
        val step = p.definition.steps.single()
        assertEquals(WorkflowStepKind.TOOL, step.kind)
        assertEquals("iniciar", step.tool!!.tool)
        assertEquals(mapOf("destino" to destino, "tarefa" to "hx-tarefa-1", "texto" to "Responda somente HELENA_CODEX_OK"),
            step.inputs.mapValues { (it.value as WorkflowValue.Text).text })
        assertTrue(p.notes.any { it.contains("Não é o modelo da Helena") })
        assertTrue(p.notes.any { it.contains("cota da assinatura") })
        // Indisponível: resposta honesta, nada planejado para envio.
        fun ask(t: CodexTarget?) = planCodex(codexAsk(acceptance)!!, port.ctx(), t, "hx-1")
        assertTrue((ask(port.target(null)) as OrqPlanResult.Ask).question.contains("ainda não foi conectado"))
        assertTrue((ask(port.target(port.channel.copy(paired = false))) as OrqPlanResult.Ask).question.contains("pareamento"))
        assertTrue((ask(port.target(port.channel.copy(state = CodexChannelState.DIVERGENT, note = "Divergência de conta"))) as OrqPlanResult.Ask).question.contains("divergência"))
        val limit = port.channel.copy(status = port.channel.status!!.copy(quota = CodexQuota.LIMIT, resetAt = "2026-12-20T03:00:00Z"))
        assertTrue((ask(port.target(limit)) as OrqPlanResult.Ask).question.contains("não troco de conta"))
        val login = port.channel.copy(status = port.channel.status!!.copy(auth = CodexAuth.NO))
        assertTrue((ask(port.target(login)) as OrqPlanResult.Ask).question.contains("login"))
        assertTrue((ask(null) as OrqPlanResult.Ask).question.contains("perfil"))
        // Texto longo: recusado inteiro, sem corte silencioso.
        assertTrue(planCodex(CodexAsk(null, "a".repeat(3001)), port.ctx(), port.target(), "hx-1") is OrqPlanResult.Ask)
        // Pedido que cita outro projeto: não sai deste espaço.
        assertTrue(planCodex(CodexAsk(null, "Resuma a Aurora II"), port.ctx(), port.target(), "hx-1") is OrqPlanResult.Ask)
    }

    // ---- Ponta a ponta com o motor ---------------------------------------------------------------------------------------

    @Test fun acceptanceRunsIniciarOnceAndDeliversTheAnswerInTheOriginalChat() = runBlocking {
        val port = Port()
        val e = engine(port)
        val run = propose(e, planFor(port))
        assertTrue(run.planPending)
        assertEquals("Nada sai antes da aprovação", emptyList<String>(), port.calls)
        // A prévia mostra os argumentos exatos.
        val preview = e.previewTool(run.id, run.projectId, 0)!!
        assertEquals(destino, preview.arguments!!.getString("destino"))
        assertEquals("Responda somente HELENA_CODEX_OK", preview.arguments!!.getString("texto"))
        val after = ok(approve(e, run))
        assertEquals(WorkflowRunState.REPLY, after.state)
        assertEquals(start + CodexFollowWindow, after.follow!!.until)
        // Toque duplo (versão antiga): recusado, iniciar não repete.
        assertTrue(e.approvePlan(run.id, run.projectId, run.version) is WorkflowOutcome.Refused)
        val done = pollUntilDone(e, port, after)
        assertEquals(WorkflowRunState.DONE, done.state)
        assertEquals(1, port.bridge.iniciar)
        assertEquals(listOf("iniciar", "consultar", "consultar"), port.calls)
        val entries = port.delivered.single { it.first == "t1" }.second
        val text = entries.single().text
        assertTrue(text.contains("HELENA_CODEX_OK"))
        assertTrue(text.contains("executor delegado") && text.contains("não do modelo da Helena"))
        // Entregue uma única vez; consultar de novo depois de concluído: recusado.
        assertTrue(e.followBridge(done.id, done.projectId, port.consultar()) is WorkflowOutcome.Refused)
        assertEquals(1, port.delivered.size)
        // Espera progressiva limitada.
        assertEquals(listOf(2000L, 3000L, 5000L, 8000L, 13000L, 20000L, 30000L, 30000L), (0..7).map(::codexPollDelay))
    }

    @Test fun refusalSendsNothing() = runBlocking {
        val port = Port()
        val e = engine(port)
        val run = propose(e, planFor(port))
        ok(e.cancel(run.id, run.projectId))
        assertTrue(port.calls.isEmpty())
        assertTrue(e.previewTool(run.id, run.projectId, 0) == null)
        assertTrue(e.approvePlan(run.id, run.projectId, run.version + 1) is WorkflowOutcome.Refused)
        assertEquals(0, port.bridge.iniciar)
    }

    @Test fun reopeningNeverResendsAndAsksForACheck() = runBlocking {
        val port = Port()
        val e = engine(port)
        val run = ok(approve(e, propose(e, planFor(port))))
        assertEquals(WorkflowRunState.REPLY, run.state)
        // App fechado: novo motor sobre o mesmo arquivo; a sessão MCP original não existe mais.
        port.bridge.session = "s2"
        val e2 = engine(port)
        val reopened = e2.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.REPLY, reopened.state)
        assertEquals("hx-tarefa-1", reopened.follow!!.tarefa)
        ok(e2.bridgeLost(run.id, run.projectId, "O app foi reaberto; confira no Termux."))
        val checked = e2.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.CHECK, checked.state)
        assertTrue(e2.followBridge(run.id, run.projectId, port.consultar()) is WorkflowOutcome.Refused)
        // Mesmo se alguém consultar por outra sessão, a ponte não entrega: nunca vira sucesso.
        assertEquals(1, port.bridge.iniciar)
        assertTrue(port.delivered.isEmpty())
    }

    @Test fun lostSessionDuringPollingBecomesCheckNotSuccess() = runBlocking {
        val port = Port()
        val e = engine(port)
        val run = ok(approve(e, propose(e, planFor(port))))
        port.bridge.session = "s2" // a ponte reiniciou a sessão
        port.clock += 2000
        e.followBridge(run.id, run.projectId, port.consultar())
        val after = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.CHECK, after.state)
        assertTrue(after.pause!!.contains("nada será reenviado"))
        assertEquals(1, port.bridge.iniciar)
    }


    @Test fun busyNeedsExplicitApprovalAgain() = runBlocking {
        val port = Port()
        val e = engine(port)
        port.bridge.iniciarError = "structured-busy"
        approve(e, propose(e, planFor(port)))
        val failed = e.runs.single()
        assertEquals("bridge-busy",failed.steps.first().failure)
        assertTrue(e.retryBusy(failed) is WorkflowOutcome.Ok)
        val approval = e.runs.single()
        assertEquals(WorkflowRunState.APPROVAL,approval.state)
        assertEquals(failed.steps.first().attempts, approval.steps.first().attempts)
        assertEquals(failed.steps.first().fingerprint, approval.steps.first().fingerprint)
        assertEquals(1, port.bridge.iniciar)
    }

    @Test fun recoveryPersistsOnceAndRejectsStaleEvidence() = runBlocking {
        val port = Port()
        val e = engine(port)
        val run = ok(approve(e, propose(e, planFor(port))))
        ok(e.bridgeLost(run.id, run.projectId, "Queda"))
        val restarted = engine(port)
        val r = restarted.runs.single()
        val receipt = R4CodexReceipt(r.projectId, r.follow!!.profile, r.snapshot.steps.first().tool!!.serverId, r.follow!!.tarefa)
        val result = McpToolResult(false, "Resposta salva", JSONObject().put("tarefa", receipt.task)
            .put("situacao", "concluido").put("pronto", true), 0)
        assertTrue(restarted.acceptR4(r, receipt, result) { false } is WorkflowOutcome.Refused)
        assertTrue(restarted.acceptR4(r, receipt.copy(profile = "outro"), result) { true } is WorkflowOutcome.Refused)
        ok(restarted.acceptR4(r, receipt, result) { true })
        val after = engine(port)
        assertTrue(after.acceptR4(r, receipt, result) { true } is WorkflowOutcome.Refused)
        assertEquals(WorkflowRunState.DONE, after.runs.single().state)
        assertTrue(port.delivered.single().second.single().text.contains("Resposta salva"))
        assertEquals(1, port.bridge.iniciar)
    }

    @Test fun cancelBeforeReceiptAndProjectFence() = runBlocking {
        val port = Port()
        val e = engine(port, File(temp.root, "workflows"))
        val run = ok(approve(e, propose(e, planFor(port))))
        ok(e.bridgeLost(run.id, run.projectId, "Queda"))
        val r = e.runs.single()
        assertTrue(runCatching { ProjectFence086.idle(temp.root, setOf(r.projectId), false) }.isFailure)
        ProjectFence086.idle(temp.root, setOf("outro"), false)
        val receipt = R4CodexReceipt(r.projectId, r.follow!!.profile, r.snapshot.steps.first().tool!!.serverId, r.follow!!.tarefa)
        e.cancel(r.id, r.projectId)
        val result = McpToolResult(false, "Resposta tardia", JSONObject().put("tarefa", receipt.task)
            .put("situacao", "concluido").put("pronto", true), 0)
        assertTrue(e.acceptR4(r, receipt, result) { true } is WorkflowOutcome.Refused)
        assertTrue(port.delivered.isEmpty())
        ProjectFence086.idle(temp.root, emptySet(), true)
        File(temp.newFolder("skills"), "runs-v1.json").writeText("[{}]")
        assertTrue(runCatching { ProjectFence086.idle(temp.root, emptySet(), true) }.isFailure)
    }

    @Test fun cancelMidRunStopsHereAndLateAnswerIsNotDelivered() = runBlocking {
        val port = Port()
        val e = engine(port)
        val run = ok(approve(e, propose(e, planFor(port))))
        val cancelled = e.cancel(run.id, run.projectId)
        assertTrue(cancelled.message.isNotBlank())
        assertEquals(WorkflowRunState.CANCELLED, e.runs.first { it.id == run.id }.state)
        assertTrue(e.followBridge(run.id, run.projectId, port.consultar()) is WorkflowOutcome.Refused)
        assertTrue(port.delivered.none { it.second.any { c -> c.text.contains("HELENA_CODEX_OK") } })
        assertEquals(1, port.bridge.iniciar)
    }

    @Test fun limitWaitsWithoutSwitchingAccountOrExecutor() = runBlocking {
        val port = Port()
        port.bridge.iniciarError = "HELENA:LIMIT Limite do plano atingido."
        val e = engine(port)
        val run = ok(approve(e, propose(e, planFor(port))))
        assertEquals(WorkflowRunState.PAUSED, run.state)
        assertTrue(run.pause!!.contains("Espere") && run.pause!!.contains("Nada foi trocado de conta"))
        assertEquals(listOf("iniciar"), port.calls)
        // Limite numa consulta: idem.
        val port2 = Port()
        val e2 = engine(port2, temp.newFolder())
        val r2 = ok(approve(e2, propose(e2, planFor(port2))))
        port2.bridge.consultarOverride = { McpCallOutcome.Success(McpToolResult(true, "HELENA:LIMIT Limite.", null, 0)) }
        port2.clock += 2000
        e2.followBridge(r2.id, r2.projectId, port2.consultar())
        val after = e2.runs.first { it.id == r2.id }
        assertEquals(WorkflowRunState.PAUSED, after.state)
        assertEquals("limite", after.follow!!.last)
        assertEquals(1, port2.bridge.iniciar)
    }

    @Test fun invalidOrForgedAnswersNeverCountAsSuccess() = runBlocking {
        val cases: List<() -> McpCallOutcome> = listOf(
            { McpCallOutcome.Failed(McpFailureKind.PROTOCOL, "A resposta não é um objeto JSON-RPC válido.", true) },
            { McpCallOutcome.Success(McpToolResult(true, "incerto. Verifique o executor. Não reenvie automaticamente.", null, 0)) },
            { McpCallOutcome.Success(McpToolResult(false, "HELENA_CODEX_OK", JSONObject().put("tarefa", "outra").put("situacao", "concluido").put("pronto", true), 0)) },
            { McpCallOutcome.Success(McpToolResult(false, "", JSONObject().put("tarefa", "hx-tarefa-1").put("situacao", "concluido").put("pronto", true), 0)) },
            { McpCallOutcome.Success(McpToolResult(false, "{\"controle\":1}", JSONObject().put("tarefa", "hx-tarefa-1").put("situacao", "concluido").put("pronto", false), 0)) },
            { McpCallOutcome.Success(McpToolResult(false, "x", JSONObject().put("tarefa", "hx-tarefa-1").put("situacao", "indisponivel").put("pronto", false), 0)) })
        cases.forEachIndexed { i, answer ->
            val port = Port()
            val e = engine(port, temp.newFolder())
            val run = ok(approve(e, propose(e, planFor(port))))
            port.bridge.consultarOverride = answer
            port.clock += 2000
            e.followBridge(run.id, run.projectId, port.consultar())
            val after = e.runs.first { it.id == run.id }
            assertEquals("Caso $i", WorkflowRunState.CHECK, after.state)
            assertTrue("Caso $i entregou", port.delivered.isEmpty())
            assertEquals(1, port.bridge.iniciar)
        }
        // Falha de rede numa consulta (só leitura): continua aguardando, sem reenvio.
        val port = Port()
        val e = engine(port, temp.newFolder())
        val run = ok(approve(e, propose(e, planFor(port))))
        port.bridge.consultarOverride = { McpCallOutcome.Failed(McpFailureKind.NETWORK, "Conexão perdida.", true) }
        port.clock += 2000
        e.followBridge(run.id, run.projectId, port.consultar())
        assertEquals(WorkflowRunState.REPLY, e.runs.first { it.id == run.id }.state)
    }

    @Test fun deadlineStopsPollingAndOnlyYouOpenANewWindow() = runBlocking {
        val port = Port()
        port.bridge.script = mutableListOf("executando")
        val e = engine(port)
        val run = ok(approve(e, propose(e, planFor(port))))
        port.clock += 2000
        e.followBridge(run.id, run.projectId, port.consultar())
        assertEquals("executando", e.runs.first { it.id == run.id }.follow!!.last)
        port.clock = start + CodexFollowWindow + 1
        assertTrue(e.followBridge(run.id, run.projectId, port.consultar()) is WorkflowOutcome.Refused)
        val expired = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.CHECK, expired.state)
        val consultas = port.bridge.consultar
        val extended = ok(e.extendFollow(expired.id, expired.projectId, expired.version))
        assertEquals(WorkflowRunState.REPLY, extended.state)
        assertEquals(port.clock + CodexFollowWindow, extended.follow!!.until)
        assertEquals("Nova janela não consulta nem envia sozinha", consultas, port.bridge.consultar)
        assertEquals(1, port.bridge.iniciar)
    }

    @Test fun idempotentProposalAndProjectIsolation() = runBlocking {
        val port = Port()
        val e = engine(port)
        val p = planFor(port)
        val a = propose(e, p)
        val b = runBlocking { ok(e.propose(p.definition, "t1", p.request, true, BridgeFollow("hx-tarefa-1", CodexDefaultProfile, 0))) }
        assertEquals("Mesmo pedido aberto na mesma conversa não duplica", a.id, b.id)
        // O canal da Aurora não serve à Aurora II: o motor recusa antes de qualquer envio.
        val def2 = p.definition.copy(id = orchestrationDefinitionId(), projectId = aurora2Id)
        val refused = e.propose(def2, "t2", p.request, true, BridgeFollow("hx-tarefa-2", CodexDefaultProfile, 0))
        assertTrue(refused is WorkflowOutcome.Refused && refused.message.contains("não está ativo neste projeto"))
        // A mesma ponte ativa em dois projetos é bloqueada.
        port.active = setOf(auroraId, aurora2Id)
        assertTrue(checkTool(port.integrations, auroraId, p.definition.steps[0].tool!!).reason!!.contains("único projeto"))
        assertTrue(port.calls.isEmpty())
    }

    @Test fun changingTheTextAfterThePreviewIsRefused() = runBlocking {
        val port = Port()
        val e = engine(port)
        val run = propose(e, planFor(port))
        val preview = e.previewTool(run.id, run.projectId, 0)!!
        val plan = ok(e.approvePlan(run.id, run.projectId, run.version))
        val edited = e.approveTool(plan.id, plan.projectId, plan.version, mapOf("texto" to "Outro texto"), preview.hash!!, viaCodex = true)
        assertTrue(edited is WorkflowOutcome.Refused)
        assertEquals(0, port.bridge.iniciar)
    }

    @Test fun codexAnswerFeedsAnAuthorizedReview() = runBlocking {
        val port = Port()
        val e = engine(port)
        val p = planFor(port, "@codex Escreva um slogan para a Aurora. Depois mande o revisor verificar o texto")
        assertEquals(2, p.definition.steps.size)
        assertEquals("Escreva um slogan para a Aurora.", (p.definition.steps[0].inputs["texto"] as WorkflowValue.Text).text)
        assertEquals(WorkflowValue.Ref(p.definition.steps[0].id, "resultado"), p.definition.steps[1].inputs["texto"])
        port.bridge.answer = "Aurora: a luz do seu dia."
        val run = ok(approve(e, propose(e, p)))
        val done = pollUntilDone(e, port, run)
        assertEquals(WorkflowRunState.DONE, done.state)
        // O revisor recebeu a resposta do Codex como texto, sem copiar e colar.
        assertTrue(port.sent.single().second.contains("Aurora: a luz do seu dia."))
        assertEquals(1, port.bridge.iniciar)
        assertTrue(port.delivered.single().second.single().text.contains("Revisado: tudo certo."))
    }

    @Test fun cancelAcceptedOnceEvenWhenConfirmationIsUnavailable() = runBlocking {
        for (stop in RemoteStop.values()) {
            val port = Port()
            port.receipt = stop
            val dir = temp.newFolder()
            val e = engine(port,dir)
            val run = ok(approve(e,propose(e,planFor(port))))
            assertTrue(run.waitingCodex)
            val stopped = e.cancel(run.id,run.projectId)
            assertTrue(stop.text in stopped.message)
            assertFalse("Nada saiu" in stopped.message)
            assertTrue(e.cancel(run.id,run.projectId) is WorkflowOutcome.Refused)
            assertEquals(1,port.stops)
            assertTrue(stop.text in WorkflowStore(dir).runs().single().notice!!)
        }
    }

    @Test fun reviewReplyIsNotCodexEvenForLegacySnapshot() = runBlocking {
        val port = Port()
        val dir = temp.newFolder()
        val e = engine(port,dir)
        val plan = planFor(port,"@codex Escreva um slogan para a Aurora. Depois mande o revisor verificar o texto")
        val run = ok(approve(e,propose(e,plan)))
        val review = run.copy(steps=listOf(run.steps[0].copy(state=WorkflowStepState.DONE),run.steps[1].copy(state=WorkflowStepState.REPLY)))
        assertFalse(review.waitingCodex)
        WorkflowStore(dir).saveRuns(listOf(review))
        val reopened = engine(port,dir)
        assertTrue(reopened.bridgeLost(run.id,run.projectId,"Sessão perdida",run.follow) is WorkflowOutcome.Refused)
        assertTrue(reopened.followBridge(run.id,run.projectId,port.consultar()) is WorkflowOutcome.Refused)
        assertFalse(reopened.runs.single().codexStage)
    }

    @Test fun unicodeSnapshotsRecoveryAndOpenRecords() {
        assertTrue(runBudget(RunBytes084-1))
        assertTrue(runBudget(RunBytes084))
        assertFalse(runBudget(RunBytes084+1))
        val port=Port()
        val r=propose(engine(port),planFor(port))
        val dir=temp.newFolder()
        val store=WorkflowStore(dir)
        val text="漢".repeat(6000)
        val rows=List(60) {
            r.copy(id=java.util.UUID.randomUUID().toString(),state=WorkflowRunState.DONE,
                steps=listOf(r.steps.first().copy(outputs=(1..8).associate { "campo$it" to text })))
        }
        store.saveRuns(rows)
        val file=File(dir,"runs-v1.json")
        assertTrue(file.length()>6*1024*1024)
        assertEquals(rows.map { it.id },WorkflowStore(dir).runs().map { it.id })
        file.writeText("[")
        assertEquals(rows.last().steps.first().outputs,WorkflowStore(dir).runs().last().steps.first().outputs)
        val open=List(65) { r.copy(id=java.util.UUID.randomUUID().toString()) }
        store.saveRuns(open)
        assertEquals(open.map { it.id },WorkflowStore(dir).runs().map { it.id })
        assertTrue(runCatching { store.saveRuns(open+open.first()) }.isFailure)
        assertEquals(65,WorkflowStore(dir).runs().size)
    }


    @Test fun revokedBeforeReservationReturnsToManualAndNeverReplays() = runBlocking {
        val port = Port()
        val dir = temp.newFolder()
        val eng = engine(port,dir)
        val run = propose(eng,planFor(port))
        val hash = eng.previewTool(run.id,run.projectId,0)!!.hash!!
        val plan = ok(eng.approvePlan(run.id,run.projectId,run.version))
        suspend fun send(allowed:Boolean) = eng.approveTool(plan.id,plan.projectId,plan.version,emptyMap(),hash,viaCodex=true,guard={ allowed })
        assertTrue(send(false) is WorkflowOutcome.Refused)
        assertEquals(0,port.bridge.iniciar)
        assertTrue(eng.runs.single().needsCodexReview085)
        assertTrue(send(true) is WorkflowOutcome.Ok)
        assertTrue(send(true) is WorkflowOutcome.Refused)
        assertEquals(1,port.bridge.iniciar)
        engine(port,dir)
        assertEquals(1,port.bridge.iniciar)
    }
}
