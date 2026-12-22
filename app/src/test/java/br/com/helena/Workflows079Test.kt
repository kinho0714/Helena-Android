package br.com.helena

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * 0.7.9 · Motor dos fluxos com etapa MCP real (cliente HTTP contra o servidor de demonstração em 127.0.0.1), ramos
 * locais com junção, condição e agendamento. Mesmo simulador do Skills Engine da 0.7.8 (prepareSkillRun real,
 * deviceSkillResult real, SkillLedger real). Aurora (Nebulosa) × Aurora II (Canela). Nenhuma cota, nenhum servidor pago.
 */
class Workflows079Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2Id = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val start = 1_800_000_000_000L
    private val demo = McpDemoServer()
    private val demoUrl = demo.start()

    @After fun stop() = demo.stop()

    private fun node(id: String, title: String, body: String, kind: BrainKind = BrainKind.KNOWLEDGE) =
        BrainNode(id, title, body, kind, BrainOrigin.USER, "Manual", 1, 1)


    /** Falha simulada da próxima confirmação (o que o SkillRunner grava quando o provedor responde 503/429 etc.). */
    data class Failure(val issue: String, val kind: String, val retryAt: Long? = null)

    private inner class Port : WorkflowPort {
        // 0.7.9 · ferramentas MCP reais (cliente HTTP de verdade contra o servidor de demonstração em 127.0.0.1)
        var integrations = IntegrationsState()
        val clients = mutableMapOf<String, McpClient>()
        var readTimeout = 4000
        var toolCalls = 0
        override fun tool(projectId: String, ref: WorkflowToolRef) = checkTool(integrations, projectId, ref)
        override suspend fun callTool(projectId: String, ref: WorkflowToolRef, arguments: org.json.JSONObject, callId: String): McpCallOutcome {
            toolCalls++
            val s = integrations.server(ref.serverId)!!
            val c = clients.getOrPut(s.id) { McpClient(s.url, http = UrlMcpHttp(2000, readTimeout)) }
            return try { McpCallOutcome.Success(c.call(ref.tool, arguments, callId)) }
                catch (e: McpException) { McpCallOutcome.Failed(e.kind, e.message ?: "", e.sent, e.retryAfter) }
        }
        override fun abortTool(callId: String) { clients.values.forEach { it.abort() } }

        var clock = start
        val a = node(brainProjectId(auroraId), "Aurora", "", BrainKind.PROJECT)
        val b = node(brainProjectId(aurora2Id), "Aurora II", "", BrainKind.PROJECT)
        val na = node(brainId("nebulosa"), "Paleta Nebulosa", "A interface da Aurora usa a paleta Nebulosa.")
        val nb = node(brainId("canela"), "Tema Canela", "Aurora II adota o tema Canela.")
        val graph = BrainGraph(listOf(a, b, na, nb), listOf(
            BrainEdge(brainId("e1"), a.id, na.id, "usa", "Manual", false, 1),
            BrainEdge(brainId("e2"), b.id, nb.id, "usa", "Manual", false, 1)))
        val projects = mutableMapOf(
            auroraId to Triple("Aurora", "Aplicativo com paleta Nebulosa.", "Testar contraste"),
            aurora2Id to Triple("Aurora II", "Variante com tema Canela.", "Publicar teste"))
        var lib = SkillLibraryState(activations = mapOf(auroraId to BuiltinSkills.map(::activationFor), aurora2Id to BuiltinSkills.map(::activationFor)))
        var skillRuns = listOf<SkillRun>()
        var allTasks = listOf(draftDelegation("Revisar paleta Nebulosa", auroraId, 10), draftDelegation("Ajustar tema Canela", aurora2Id, 10))
        val threads = mutableSetOf(auroraId to "t1", aurora2Id to "t2")
        var consentFor = true
        var nextFailure: Failure? = null
        /** Simula o app encerrado logo depois da confirmação (a execução fica RUNNING no registro). */
        var dieAfterConfirm = false
        var prepares = 0
        var confirms = 0
        val delivered = mutableListOf<Pair<String?, List<ChatEntry>>>()
        val discarded = mutableListOf<String>()

        fun data(id: String, exclude: Set<String> = emptySet()): SkillProjectData? {
            val (title, summary, next) = projects[id] ?: return null
            return SkillProjectData(id, title, summary, next, scopedKnowledge(graph.forSpace(id, SpaceLinks()), id),
                tasksInSpace(allTasks, id).filter { it.id !in exclude }, projects.filterKeys { it != id }.values.map { it.first })
        }

        override fun now() = clock
        override fun library() = lib
        override fun projectData(projectId: String, excludeTasks: Set<String>) = data(projectId, excludeTasks)
        override fun consent(projectId: String, thread: String?) = consentFor
        override fun context(skill: SkillDefinition, executor: SkillExecutor, projectId: String, thread: String?) = when (executor) {
            SkillExecutor.WEB_ASSISTED -> SkillContext(executor, consentFor, employeeId = brainId("zeric"), employeeName = "zEric")
            SkillExecutor.API -> SkillContext(executor, consentFor, "Gemini")
            else -> SkillContext(executor, consentFor)
        }
        override suspend fun prepare(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, executor: SkillExecutor,
            thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation {
            prepares++
            require(skillRuns.none { it.id == skillRunId }) { "ID reservado repetido" }
            val p = prepareSkillRun(skill, lib.activation(projectId, skill.id), data(projectId)!!, inputs, context(skill, executor, projectId, thread),
                SkillOrigin.WORKFLOW, thread, clock, skillRunId)
            if (p is SkillPreparation.Ready) skillRuns = skillRuns + p.run.copy(workflow = workflowRunId)
            return p
        }
        override suspend fun confirm(skillRunId: String, projectId: String): String? {
            confirms++
            val run = skillRuns.firstOrNull { it.id == skillRunId && it.projectId == projectId } ?: return "Execução não encontrada."
            var next = SkillLedger.confirm(run, clock) ?: return "Esta execução já foi confirmada."
            if (!dieAfterConfirm) {
                val failure = nextFailure
                next = when {
                    failure != null -> { nextFailure = null; SkillLedger.fail(next, failure.issue, clock, failure.retryAt, failure.kind)!! }
                    next.executor == SkillExecutor.WEB_ASSISTED -> {
                        val task = draftDelegation(next.outgoing, projectId, clock)
                        allTasks = allTasks + task
                        SkillLedger.waiting(next, task.id, clock)!!
                    }
                    else -> SkillLedger.finish(next, deviceSkillResult(lib.find(next.skillId)!!, next, data(projectId)!!), clock)!!
                }
            }
            skillRuns = skillRuns.map { if (it.id == skillRunId) next else it }
            return null
        }
        override fun skillRuns() = skillRuns
        override fun tasks(projectId: String) = tasksInSpace(allTasks, projectId)
        override fun cancel(skillRunId: String, projectId: String) {
            skillRuns = skillRuns.map { if (it.id == skillRunId) SkillLedger.cancel(it, clock) ?: it else it }
        }
        override fun discard(skillRunId: String, projectId: String, reason: String) {
            discarded += skillRunId
            skillRuns = skillRuns.map { if (it.id == skillRunId) SkillLedger.discard(it, reason, clock) ?: it else it }
        }
        override suspend fun deliver(projectId: String, thread: String?, entries: List<ChatEntry>): Boolean {
            if ((projectId to thread) !in threads) return false
            delivered += thread to entries
            return true
        }

        /** Você registra a resposta do zEric na tarefa (fluxo assistido: envio manual, resposta colada). */
        fun reply(taskId: String, text: String) {
            val route = WorkerRoute(brainId("emp"), "zEric", OfficeLink(OfficeKind.WEB, brainId("tab")), null, true, false, "Teste")
            allTasks = allTasks.map { t -> if (t.id != taskId) t else t.copy(approved = true,
                stages = listOf(t.stages.single().copy(route = route, text = text, attempt = Attempt.DONE))) }
        }
        /** O app reinicia: execuções RUNNING do Skills Engine viram INTERRUPTED (SkillLedger.afterRestart). */
        fun restartSkills() { skillRuns = skillRuns.map { SkillLedger.afterRestart(it, clock) ?: it } }
    }

    private fun engine(port: Port, dir: File = temp.root) = WorkflowEngine(WorkflowStore(dir), port).also { runBlocking { it.load() } }

    private fun ok(o: WorkflowOutcome): WorkflowRun {
        assertTrue("Esperava sucesso: ${o.message}", o is WorkflowOutcome.Ok)
        return (o as WorkflowOutcome.Ok).run!!
    }
    private fun refused(o: WorkflowOutcome): String {
        assertTrue("Esperava recusa: ${o.message}", o is WorkflowOutcome.Refused)
        return o.message
    }

    /** Registra o servidor de demonstração, verifica de verdade (initialize + tools/list) e ativa só no projeto pedido. */
    private fun register(port: Port, vararg projects: String): McpServerRecord {
        val (rec, issue) = newMcpServer(port.integrations, "Demonstração", demoUrl, false, port.clock, demo = true)
        assertNull(issue)
        val c = McpClient(demoUrl)
        val verified = rec!!.verified(c.connect(), c.listTools(), port.clock).copy(activeProjects = projects.toSet())
        c.close()
        port.integrations = IntegrationsState(listOf(verified))
        return verified
    }

    private fun countTool(s: McpServerRecord) = s.tool("contar_palavras")!!

    /** Resumo local (Nebulosa) → contar_palavras com o resumo como argumento. */
    private fun saveCountFlow(e: WorkflowEngine, port: Port, server: McpServerRecord, project: String = auroraId, extra: (List<WorkflowStep>) -> List<WorkflowStep> = { it }): WorkflowDefinition = runBlocking {
        val summary = workflowStepFor(port.lib.find(SummarySkillId)!!, SkillExecutor.DEVICE)
        val call = workflowToolStep(server.id, countTool(server)).copy(inputs = linkedMapOf("texto" to WorkflowValue.Ref(summary.id, "resumo")))
        val def = WorkflowDefinition("fluxo.contar", "Contar palavras do resumo", project, extra(listOf(summary, call)), created = port.clock)
        val saved = e.save(def)
        assertTrue(saved.message, saved is WorkflowOutcome.Ok)
        e.definitions.find(project, def.id)!!
    }

    private fun toolApproval(e: WorkflowEngine, run: WorkflowRun, edits: Map<String, String> = emptyMap()) =
        runBlocking { e.toolApproval(run.id, run.projectId, edits) }!!

    private val excerpt = "A paleta Nebulosa guia a Aurora"

    @Test fun mcpStepCountsOnlyTheApprovedExcerpt() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val def = saveCountFlow(e, port, server)
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowRunState.APPROVAL, run.state)
        assertEquals(WorkflowStepState.DONE, run.steps[0].state)
        val a = toolApproval(e, run)
        assertTrue("o resumo local traz Nebulosa", a.values["texto"]!!.contains("Nebulosa"))
        assertEquals("http://127.0.0.1:${demo.port}/mcp", a.check.destination)
        assertEquals(0, demo.calls.get())
        // Você escolhe o trecho: só ele sai.
        val chosen = toolApproval(e, run, mapOf("texto" to excerpt))
        assertEquals("""{"texto":"$excerpt"}""", canonicalJson(chosen.arguments))
        run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), chosen.hash!!))
        assertEquals(WorkflowRunState.DONE, run.state)
        assertEquals("6", run.steps[1].outputs["palavras"])
        assertEquals(listOf("""{"texto":"$excerpt"}"""), demo.received.toList())
        assertTrue(run.result!!.contains("Palavras: 6"))
        assertEquals(1, port.delivered.size)
    }

    /**
     * 0.8.0 · Demonstração repetida com o fluxo MCP. Real: servidor de demonstração em 127.0.0.1 e cliente HTTP.
     * Simulado: projetos, grafo, skills e o relógio. Hoje mostra a aprovação da chamada, depois a conferência do
     * resultado incerto (tempo esgotado depois do envio), e nunca repete a chamada sozinho.
     */
    @Test fun personalOsShowsMcpApprovalThenUncertainCheck080() = runBlocking {
        val port = Port().apply { readTimeout = 500 }; var e = engine(port); val server = register(port, auroraId)
        val def = saveCountFlow(e, port, server)
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        fun hoje(p: String?) = personalOsToday(OsInput(port.clock, listOf(OsProject(auroraId, "Aurora"), OsProject(aurora2Id, "Aurora II")),
            flows = e.runs, skills = port.skillRuns, flowNames = mapOf(def.id to def.name)), p)
        assertEquals(OsItemKind.APPROVAL, hoje(auroraId).needs.single().kind)
        assertTrue(hoje(aurora2Id).empty || hoje(aurora2Id).needs.isEmpty())
        assertEquals(0, demo.calls.get())
        demo.slowMillis = 1500
        val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
        run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash))
        demo.slowMillis = 0
        e = engine(port)                                         // reaberto
        val check = hoje(null).needs.single()
        assertEquals(OsItemKind.CHECK, check.kind)
        assertEquals(run.id, check.ref.id)
        assertEquals("Aurora", check.origin)
        val next = personalAnswer(OsAsk(OsQuestion.NEXT, null), OsInput(port.clock, listOf(OsProject(auroraId, "Aurora")), flows = e.runs,
            flowNames = mapOf(def.id to def.name)), auroraId)
        assertTrue(next.text.contains("Confira o envio incerto antes de qualquer repetição"))
        Thread.sleep(1300)
        assertEquals(1, demo.calls.get())
    }

    @Test fun limitsWarnOnTruncationAndOverLimitArgumentsAreNeverSent() = runBlocking {
        // 6.000 por saída e 12.000 na consolidação: o corte é avisado no próprio texto.
        val big = "Nebulosa ".repeat(2_000)
        val out = clipWorkflowText(big, MaxWorkflowOutput)
        assertTrue(out.length <= MaxWorkflowOutput && out.contains("trecho truncado"))
        val fin = clipWorkflowText(big.repeat(2), MaxWorkflowFinal)
        assertTrue(fin.length <= MaxWorkflowFinal && fin.contains("trecho truncado"))
        // 3.000 entre etapas: argumento estruturado acima do limite nunca é cortado nem enviado.
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val param = countTool(server).support.params.single()
        assertEquals(MaxSkillDataLength, param.limit)
        val (args, issues) = mcpArguments(listOf(param), mapOf("texto" to "x".repeat(MaxSkillDataLength + 1)))
        assertNull(args); assertTrue(issues.isNotEmpty())
        val run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
        val long = "palavra ".repeat(400)
        val over = toolApproval(e, run, mapOf("texto" to long))
        assertNull("Sem hash: não há o que aprovar", over.hash)
        assertTrue(over.issues.isNotEmpty())
        refused(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to long), hash))
        assertEquals(0, demo.calls.get())
    }

    @Test fun refusedApprovalMeansZeroCalls() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val def = saveCountFlow(e, port, server)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        val after = ok(e.refuse(run.id, auroraId, run.version))
        assertEquals(WorkflowRunState.CANCELLED, after.state)
        assertEquals(0, demo.calls.get())
        assertEquals(0, port.toolCalls)
        assertTrue(after.notice!!.contains("Nada foi enviado"))
    }

    @Test fun doubleConfirmationCallsOnce() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
        ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash))
        refused(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash))
        assertEquals(1, demo.calls.get())
    }

    @Test fun changingContentSchemaPermissionOrProjectInvalidatesApproval() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
        // Conteúdo diferente do aprovado.
        assertTrue(refused(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to "outro trecho"), hash)).contains("mudaram"))
        // Outro projeto: a execução não existe lá.
        assertNull(e.toolApproval(run.id, aurora2Id))
        refused(e.approveTool(run.id, aurora2Id, run.version, mapOf("texto" to excerpt), hash))
        // Permissão revogada no projeto.
        val active = port.integrations
        port.integrations = IntegrationsState(active.servers.map { it.copy(activeProjects = emptySet()) })
        assertTrue(refused(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash)).contains("não está ativo"))
        port.integrations = active
        // Contrato da ferramenta mudou no servidor (nova verificação traz outro hash).
        demo.schemaVersion = 2
        val c = McpClient(demoUrl)
        port.integrations = IntegrationsState(listOf(active.servers.single().verified(c.connect(), c.listTools(), port.clock)))
        assertTrue(refused(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash)).contains("contrato"))
        assertEquals(0, demo.calls.get())
        val def = e.definitions.find(auroraId, "fluxo.contar")!!
        assertTrue(blockingIssues(validateWorkflow(def, port.lib, auroraId) { port.tool(auroraId, it) }).any { it.text.contains("contrato") })
    }

    @Test fun toolErrorIsNeverSuccess() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        demo.fault = "erro_ferramenta"
        val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
        val after = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash))
        assertEquals(WorkflowRunState.FAILED, after.state)
        assertEquals(WorkflowStepState.FAILED, after.steps[1].state)
        assertTrue(after.steps[1].outputs.isEmpty())
        assertNull(after.result)
        assertTrue(after.pause!!.contains("não conta como sucesso"))
    }

    @Test fun timeoutAfterSendNeedsCheckAndNeverResends() = runBlocking {
        val port = Port().apply { readTimeout = 500 }; val e = engine(port); val server = register(port, auroraId)
        var run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        demo.slowMillis = 1500
        val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
        run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash))
        assertEquals(WorkflowRunState.CHECK, run.state)
        assertEquals(WorkflowStepState.CHECK, run.steps[1].state)
        demo.slowMillis = 0
        Thread.sleep(1300)
        assertEquals(1, demo.calls.get())
        refused(e.resume(run.id, auroraId))                       // conferir antes de qualquer coisa
        run = ok(e.resolveCheck(run.id, auroraId, run.version, null))
        run = ok(e.resume(run.id, auroraId, run.version))
        assertEquals("repetir pede nova aprovação", WorkflowRunState.APPROVAL, run.state)
        assertEquals(1, demo.calls.get())
    }

    @Test fun malformedOutputIsUncertainAndLimitsAreDistinguished() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        var run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        demo.fault = "malformado"
        run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), toolApproval(e, run, mapOf("texto" to excerpt)).hash!!))
        assertEquals(WorkflowRunState.CHECK, run.state)
        assertTrue(run.pause!!.contains("Resposta fora do protocolo"))
        assertEquals(1, demo.calls.get())
    }

    @Test fun rateLimitPausesWithWaitAndNoCall() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        var run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
        demo.fault = "429"
        run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash))
        assertEquals(WorkflowRunState.PAUSED, run.state)
        assertEquals("limite", run.steps[1].failure)
        assertEquals(port.clock + 30_000, run.steps[1].retryAt)
        assertTrue(refused(e.resume(run.id, auroraId, run.version)).contains("aguarde"))
        assertEquals(0, demo.calls.get())
        demo.fault = "503"
        port.clock += 31_000
        run = ok(e.resume(run.id, auroraId, run.version))
        run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), toolApproval(e, run, mapOf("texto" to excerpt)).hash!!))
        assertEquals("servidor", run.steps[1].failure)
        assertEquals(0, demo.calls.get())
    }

    @Test fun restartDuringCallBecomesUncertain() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val run = ok(e.start(auroraId, saveCountFlow(e, port, server).id, "t1", WorkflowOrigin.WORKSPACE))
        // O app morre depois de gravar a chamada e antes da resposta: o registro fica RUNNING com o ID reservado.
        val store = WorkflowStore(temp.root)
        store.saveRuns(store.runs().map { r -> if (r.id != run.id) r else r.copy(state = WorkflowRunState.RUNNING,
            steps = r.steps.mapIndexed { i, s -> if (i == 1) s.copy(state = WorkflowStepState.RUNNING, skillRunId = "11111111-2222-4333-8444-555555555555") else s }) })
        val e2 = engine(port)
        val after = e2.runs.single { it.id == run.id }
        assertEquals(WorkflowRunState.CHECK, after.state)
        assertEquals(WorkflowStepState.CHECK, after.steps[1].state)
        assertEquals(0, demo.calls.get())
    }

    @Test fun branchFailureLetsOtherBranchFinishAndRetryRedoesOnlyTheFailure() = runBlocking {
        val port = Port(); val e = engine(port)
        val def = instantiateTemplate(workflowTemplate(BranchWorkflowTemplateId)!!, auroraId, port.lib, emptyList(), port.clock)
        assertTrue(e.save(def) is WorkflowOutcome.Ok)
        port.nextFailure = Failure("Servidor do modelo indisponível", "servidor")
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowStepState.FAILED, run.steps[0].state)           // ramo A
        assertEquals(WorkflowStepState.DONE, run.steps[1].state)             // ramo B seguiu
        assertEquals(WorkflowStepState.PENDING, run.steps[2].state)          // junção espera
        assertEquals(WorkflowRunState.PAUSED, run.state)
        assertTrue(run.pause!!.contains("junção"))
        val confirmsBefore = port.confirms
        run = ok(e.resume(run.id, auroraId, run.version))
        assertEquals(WorkflowRunState.DONE, run.state)
        assertEquals("só o ramo A foi refeito", confirmsBefore + 1, port.confirms)
        assertTrue(run.steps[2].outputs["resultado"]!!.contains("Resumir projeto"))
        assertTrue(run.result!!.contains("Revisar pendências"))
    }

    @Test fun thermalPauseStopsBothBranches() = runBlocking {
        val port = Port(); val e = engine(port)
        val def = instantiateTemplate(workflowTemplate(BranchWorkflowTemplateId)!!, auroraId, port.lib, emptyList(), port.clock)
        assertTrue(e.save(def) is WorkflowOutcome.Ok)
        port.nextFailure = Failure("Aparelho quente", "termica", port.clock + 60_000)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowStepState.FAILED, run.steps[0].state)
        assertEquals("ramo B não começa sob pausa térmica", WorkflowStepState.PENDING, run.steps[1].state)
        assertEquals(WorkflowRunState.PAUSED, run.state)
    }

    @Test fun conditionsSkipOrRunOnStateAndTypedField() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val def = saveCountFlow(e, port, server) { steps ->
            val pending = workflowStepFor(port.lib.find(PendingSkillId)!!, SkillExecutor.DEVICE)
                .copy(condition = WorkflowCondition(steps[1].id, "palavras", ConditionOp.GE, "10"))
            val offline = workflowStepFor(port.lib.find(PendingSkillId)!!, SkillExecutor.DEVICE)
                .copy(condition = WorkflowCondition(steps[1].id, ConditionStateField, ConditionOp.EQ, "concluida"))
            steps + pending + offline
        }
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), toolApproval(e, run, mapOf("texto" to excerpt)).hash!!))
        assertEquals(WorkflowRunState.DONE, run.state)
        assertEquals("6 palavras < 10: pulada", WorkflowStepState.SKIPPED, run.steps[2].state)
        assertEquals(WorkflowStepState.DONE, run.steps[3].state)
        assertEquals("4/4", run.progress)
        assertTrue(run.result!!.contains("Pulada"))
    }

    @Test fun validationBlocksUnsafeGraphs() {
        val port = Port(); register(port, auroraId)
        val server = port.integrations.servers.single()
        val lib = port.lib
        val summary = workflowStepFor(lib.find(SummarySkillId)!!, SkillExecutor.DEVICE)
        val pending = workflowStepFor(lib.find(PendingSkillId)!!, SkillExecutor.DEVICE)
        fun issues(vararg steps: WorkflowStep, trigger: WorkflowTrigger = WorkflowTrigger.MANUAL, schedule: String? = null) =
            blockingIssues(validateWorkflow(WorkflowDefinition("fluxo.x", "X", auroraId, steps.toList(), trigger = trigger, schedule = schedule), lib, auroraId) { port.tool(auroraId, it) })
        // Etapa externa dentro de ramo.
        val tool = workflowToolStep(server.id, countTool(server)).copy(inputs = mapOf("texto" to WorkflowValue.Text("abc")))
        assertTrue(issues(summary, tool.copy(branch = "A")).any { it.text.contains("ramos paralelos") })
        // Referência entre ramos.
        val a = summary.copy(branch = "A")
        val b = workflowJoinStep().copy(inputs = mapOf("x" to WorkflowValue.Ref(a.id, "resumo")))
        assertTrue(issues(a, pending.copy(branch = "B"), b).isEmpty())
        val cross = workflowStepFor(lib.find(BriefingSkillId)!!, SkillExecutor.DEVICE).copy(branch = "B",
            inputs = mapOf("pedido" to WorkflowValue.Text("x"), "resumo" to WorkflowValue.Ref(a.id, "resumo")))
        assertTrue(issues(a, cross).any { it.text.contains("Ramos não se enxergam") })
        // Junção dentro de ramo e condição para frente.
        assertTrue(issues(a, b.copy(branch = "B")).any { it.text.contains("junção não pode") })
        assertTrue(issues(summary.copy(condition = WorkflowCondition(pending.id, "estado", ConditionOp.EQ, "concluida")), pending).any { it.text.contains("ainda não terá rodado") })
        assertTrue(issues(summary, pending.copy(condition = WorkflowCondition(summary.id, "palavras", ConditionOp.GT, "x"))).size >= 2)
        // Horário inválido.
        assertTrue(issues(summary, trigger = WorkflowTrigger.SCHEDULE, schedule = "25:00").any { it.text.contains("HH:mm") })
        // Ferramenta de outro projeto não ativa aqui.
        assertTrue(blockingIssues(validateWorkflow(WorkflowDefinition("fluxo.y", "Y", aurora2Id, listOf(summary, tool)), lib, aurora2Id) { port.tool(aurora2Id, it) })
            .any { it.text.contains("não está ativo") })
        // Codificação ida e volta preserva tipo, ramo, condição e horário.
        val def = WorkflowDefinition("fluxo.z", "Z", auroraId, listOf(a, pending.copy(branch = "B", condition = WorkflowCondition(a.id, "estado", ConditionOp.EQ, "concluida")), b, tool),
            trigger = WorkflowTrigger.SCHEDULE, schedule = "08:30")
        assertEquals(def, WorkflowDefinition.decode(def.encode()))
    }

    @Test fun scheduleCreatesOneDedupedSuggestionAndShowsAndroidDelay() = runBlocking {
        val utc = TimeZone.getTimeZone("UTC")
        val day = Calendar.getInstance(utc).apply { timeInMillis = start; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val port = Port().apply { clock = day + 7 * 3600_000L }
        val e = engine(port)
        val def = instantiateTemplate(workflowTemplate(OfflineWorkflowTemplateId)!!, auroraId, port.lib, emptyList(), port.clock)
            .copy(trigger = WorkflowTrigger.SCHEDULE, triggerActive = true, schedule = "08:30")
        assertTrue(e.save(def) is WorkflowOutcome.Ok)
        port.clock = day + (8 * 60 + 10) * 60_000L
        e.observeSchedule(utc)
        assertTrue(e.events.suggestions.isEmpty())
        port.clock = day + (8 * 60 + 47) * 60_000L
        e.observeSchedule(utc); e.observeSchedule(utc)
        val s = e.events.suggestions.single()
        assertTrue(s.title, s.title.contains("17 min"))
        assertTrue(e.runs.isEmpty())                                    // nunca inicia sozinho
        e.dismiss(s.id)
        e.observeSchedule(utc)
        assertTrue("dispensada não volta no mesmo dia", e.events.suggestions.isEmpty())
        port.clock += 24 * 3600_000L
        e.observeSchedule(utc)
        assertEquals(1, e.events.suggestions.size)
        // Restaurado de backup: gatilho desligado.
        val (merged, report) = mergeWorkflowLibrary(WorkflowLibraryState(), WorkflowLibraryState(listOf(e.definitions.definitions.single())), mapOf(auroraId to auroraId), port.lib)
        assertFalse(merged.definitions.single().triggerActive)
        assertEquals(1, report.triggersOff)
    }

    /**
     * 0.8.0 · F4 (auditoria): app fechado no horário e reaberto no dia seguinte ANTES do horário perdia a ocorrência
     * anterior sem aviso. Agora gera uma única sugestão com o atraso real; a ocorrência nova substitui a antiga (sem
     * acumular); dispensada não volta; nada inicia sozinho.
     */
    @Test fun scheduleRecoversMissedDayOnceAndNeverAccumulates080() = runBlocking {
        val utc = TimeZone.getTimeZone("UTC")
        val day = Calendar.getInstance(utc).apply { timeInMillis = start; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val port = Port().apply { clock = day + 7 * 3600_000L }
        val e = engine(port)
        val def = instantiateTemplate(workflowTemplate(OfflineWorkflowTemplateId)!!, auroraId, port.lib, emptyList(), port.clock)
            .copy(trigger = WorkflowTrigger.SCHEDULE, triggerActive = true, schedule = "08:30")
        assertTrue(e.save(def) is WorkflowOutcome.Ok)
        // App fechado o dia todo; reaberto no dia seguinte às 07:00 (antes das 08:30).
        port.clock = day + 24 * 3600_000L + 7 * 3600_000L
        e.observeSchedule(utc); e.observeSchedule(utc)
        val missed = e.events.suggestions.single()
        assertTrue(missed.event, missed.event.startsWith("agenda:") && missed.event.endsWith("@08:30"))
        assertTrue(missed.title, missed.title.contains("22 h 30 min"))
        assertTrue(e.runs.isEmpty())
        // No horário do dia: a nova ocorrência substitui a anterior, ainda uma única pendente.
        port.clock = day + 24 * 3600_000L + (8 * 60 + 31) * 60_000L
        e.observeSchedule(utc)
        val current = e.events.suggestions.single()
        assertNotEquals(missed.event, current.event)
        assertTrue(current.title.contains("substitui"))
        assertTrue("${missed.event}|${def.id}" in e.events.handled)
        // Persistido: outro motor no mesmo diretório não duplica.
        val reopened = engine(port)
        reopened.observeSchedule(utc)
        assertEquals(1, reopened.events.suggestions.size)
        reopened.dismiss(current.id)
        reopened.observeSchedule(utc)
        assertTrue(reopened.events.suggestions.isEmpty())
        assertTrue(reopened.runs.isEmpty())
    }

    @Test fun scheduleOccurrenceAndTitle080() {
        val utc = TimeZone.getTimeZone("UTC")
        val day = Calendar.getInstance(utc).apply { timeInMillis = start; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        assertEquals(day + 510 * 60_000L, latestScheduleOccurrence(day + 600 * 60_000L, 510, utc).at)
        assertEquals(day - 24 * 3600_000L + 510 * 60_000L, latestScheduleOccurrence(day + 400 * 60_000L, 510, utc).at)
        assertEquals("Horário 08:30 de 2027-01-15", scheduleSuggestionTitle("08:30", "2027-01-15", 1))
        assertTrue(scheduleSuggestionTitle("08:30", "2027-01-15", 17).contains("17 min"))
        assertTrue(scheduleSuggestionTitle("08:30", "2027-01-15", 185).contains("3 h 5 min"))
    }

    @Test fun restoreOfToolFlowNeedsReviewAndNeverReactivates() {
        val port = Port(); val server = register(port, auroraId)
        val summary = workflowStepFor(port.lib.find(SummarySkillId)!!, SkillExecutor.DEVICE)
        val tool = workflowToolStep(server.id, countTool(server)).copy(inputs = mapOf("texto" to WorkflowValue.Ref(summary.id, "resumo")))
        val def = WorkflowDefinition("fluxo.contar", "Contar", auroraId, listOf(summary, tool))
        // Mesmo conteúdo de workflows/definitions.json no backup v5.
        val decoded = WorkflowLibraryState.decode(JSONObject(WorkflowLibraryState(listOf(def)).encode().toString())).first
        val (merged, report) = mergeWorkflowLibrary(WorkflowLibraryState(), decoded, mapOf(auroraId to aurora2Id), port.lib)
        assertEquals(1, report.needsReview)
        assertEquals(aurora2Id, merged.definitions.single().projectId)
        // O registro de integrações não faz parte do backup: nada é reativado em Aurora II.
        assertFalse(port.integrations.servers.single().activeIn(aurora2Id))
    }

    // ---- Demonstração obrigatória de ponta a ponta (motor + MCP real + canal local + CLI Node real) --------------------

    private val node: String? = listOf("node", "/usr/bin/node", "/usr/local/bin/node").firstOrNull { runCatching {
        ProcessBuilder(it, "-v").redirectErrorStream(true).start().waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
    }.getOrDefault(false) }

    private fun cli(port: Int, config: File, vararg args: String, stdin: String? = null): Triple<Int, String, String> {
        val p = ProcessBuilder(listOf(node!!, File("../tools/lacreme-cli.js").absolutePath, "--porta", port.toString(), "--config", config.path) + args).start()
        p.outputStream.use { if (stdin != null) it.write(stdin.toByteArray()) }
        assertTrue(p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS))
        return Triple(p.exitValue(), p.inputStream.readBytes().toString(Charsets.UTF_8), p.errorStream.readBytes().toString(Charsets.UTF_8))
    }

    @Test fun mandatoryDemoAuroraNebulosaCountThroughPairedCliAndAuroraIIDenied() = runBlocking {
        org.junit.Assume.assumeTrue("Node ausente: demonstração com a CLI real pulada", node != null)
        val port = Port(); val e = engine(port); val server = register(port, auroraId)
        val def = saveCountFlow(e, port, server)
        val world = object : BridgePort {
            override fun now() = port.clock
            override fun projectTitle(projectId: String) = port.projects[projectId]?.first
            override fun agents(projectId: String) = integrationEntries(emptyList(), port.integrations, projectId)
            override fun integrations() = port.integrations
            override fun workflows(projectId: String) = e.definitions.forProject(projectId)
            override fun runs(projectId: String) = e.runsFor(projectId)
        }
        val bridge = AgentBridge(BridgeStore(temp.newFolder()), world)
        val loop = LoopbackServer("demo-bridge", bridge::handle)
        bridge.boundPort = loop.start(0)
        try {
            // 1. Aurora: pareia a CLI (código lido da entrada, sem eco e fora do histórico) e propõe o fluxo.
            val cfgA = File(temp.newFolder(), "aurora.json")
            assertEquals(0, cli(bridge.boundPort, cfgA, "parear", stdin = bridge.newCode(auroraId, "Aurora") + "\n").first)
            val prop = cli(bridge.boundPort, cfgA, "--json", "propor", def.id, "demo Nebulosa")
            assertEquals(prop.third, 0, prop.first)
            val proposalId = JSONObject(prop.second).getString("id")
            assertEquals("A CLI não executa nada: só propõe", 0, e.runsFor(auroraId).size)
            // 2. Aprovação no app inicia o fluxo pelo motor real; o resumo local roda e a etapa MCP espera você.
            bridge.decide(proposalId, auroraId, true) { p -> e.start(p.projectId, p.definitionId, "t1", WorkflowOrigin.CLI) }
            var run = e.runsFor(auroraId).single()
            assertEquals(WorkflowOrigin.CLI, run.origin)
            assertEquals(WorkflowRunState.APPROVAL, run.state)
            assertTrue(toolApproval(e, run).values["texto"]!!.contains("Nebulosa"))
            assertEquals(0, demo.calls.get())
            // 3. Você envia só o trecho escolhido.
            val hash = toolApproval(e, run, mapOf("texto" to excerpt)).hash!!
            run = ok(e.approveTool(run.id, auroraId, run.version, mapOf("texto" to excerpt), hash))
            assertEquals("6", run.steps[1].outputs["palavras"])
            assertEquals(listOf("""{"texto":"$excerpt"}"""), demo.received.toList())
            // 4. A mesma contagem pela CLI pareada (proposta e execução).
            val byProposal = cli(bridge.boundPort, cfgA, "status", proposalId.take(8))
            assertTrue(byProposal.second, byProposal.second.contains("palavras=6"))
            val byRun = cli(bridge.boundPort, cfgA, "--json", "status", run.id.take(8))
            assertEquals(0, byRun.first)
            assertEquals("6", JSONObject(byRun.second).getJSONArray("etapas").getJSONObject(1).getJSONObject("saidas").getString("palavras"))
            // 5. Aurora II (Canela): outro pareamento não enxerga o ID de Aurora.
            val cfgB = File(temp.newFolder(), "aurora2.json")
            assertEquals(0, cli(bridge.boundPort, cfgB, "parear", stdin = bridge.newCode(aurora2Id, "Aurora II") + "\n").first)
            val denied = cli(bridge.boundPort, cfgB, "status", run.id.take(8))
            assertEquals(1, denied.first)
            assertTrue(denied.third.contains("Nenhuma proposta ou execução"))
            assertFalse(denied.second.contains("palavras"))
            assertTrue(cli(bridge.boundPort, cfgB, "ferramentas").second.contains("Nenhum servidor MCP ativo"))
            // 6. Repetição com a aprovação recusada: zero tools/call.
            val again = JSONObject(cli(bridge.boundPort, cfgA, "--json", "propor", def.id).second).getString("id")
            bridge.decide(again, auroraId, true) { p -> e.start(p.projectId, p.definitionId, "t1", WorkflowOrigin.CLI) }
            val second = e.runsFor(auroraId).first { it.id != run.id }
            assertEquals(WorkflowRunState.APPROVAL, second.state)
            val refusedRun = ok(e.refuse(second.id, auroraId, second.version))
            assertEquals(WorkflowRunState.CANCELLED, refusedRun.state)
            assertEquals("Nenhuma chamada nova", 1, demo.calls.get())
            assertTrue(cli(bridge.boundPort, cfgA, "status", second.id.take(8)).second.contains(WorkflowRunState.CANCELLED.title))
        } finally { loop.stop() }
    }
}
