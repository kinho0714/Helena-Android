package br.com.helena

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * 0.8.7 PRE R1 · Fase 1: reserva → marca de envio → efeito, recuperação sem repetir efeito externo incerto.
 * Executores falsos com contadores reais (prepare, confirm, callTool). Skills Engine real (prepareSkillRun, SkillLedger).
 * Quedas: [Die] (Error, o processo "morre" naquela gravação) e [IOException] (gravação falhou, o app segue vivo).
 * Ferramenta: o servidor de demonstração em 127.0.0.1 só é usado para verificar o contrato; a chamada é falsa e contada.
 */
class Orq087R1Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2Id = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val start = 1_800_000_000_000L
    private val demo = McpDemoServer()
    private val demoUrl = demo.start()

    @After fun stop() = demo.stop()

    class Die : Error("queda simulada")

    private fun node(id: String, title: String, body: String, kind: BrainKind = BrainKind.KNOWLEDGE) =
        BrainNode(id, title, body, kind, BrainOrigin.USER, "Manual", 1, 1)

    private inner class Port : WorkflowPort {
        var clock = start
        val a = node(brainProjectId(auroraId), "Aurora", "", BrainKind.PROJECT)
        val b = node(brainProjectId(aurora2Id), "Aurora II", "", BrainKind.PROJECT)
        val na = node(brainId("nebulosa"), "Paleta Nebulosa", "A interface da Aurora usa a paleta Nebulosa.")
        val graph = BrainGraph(listOf(a, b, na), listOf(BrainEdge(brainId("e1"), a.id, na.id, "usa", "Manual", false, 1)))
        val projects = mutableMapOf(auroraId to Triple("Aurora", "Aplicativo com paleta Nebulosa.", "Testar contraste"),
            aurora2Id to Triple("Aurora II", "Variante com tema Canela.", "Publicar teste"))
        /** Skill própria que aceita API (as embutidas não aceitam). */
        val apiSkill = duplicateSkill(BuiltinSkills.first { it.id == ShortPlanSkillId }, BuiltinSkills)
            .let { it.copy(capabilities = it.capabilities + SkillCapability.EXTERNAL_SEND) }
        var lib = SkillLibraryState(listOf(apiSkill), activations = mapOf(auroraId to (BuiltinSkills + apiSkill).map(::activationFor),
            aurora2Id to (BuiltinSkills + apiSkill).map(::activationFor)))
        var skillRuns = listOf<SkillRun>()
        var allTasks = listOf(draftDelegation("Revisar paleta Nebulosa", auroraId, 10))
        val threads = mutableSetOf(auroraId to "t1")
        var integrations = IntegrationsState()
        val prepares = AtomicInteger()
        val confirms = AtomicInteger()
        val toolCalls = AtomicInteger()
        /** O Skills Engine confirmou (efeito começou) e o processo morre antes da resposta. */
        var dieInConfirm = false
        var dieBeforePrepare = false
        var confirmAfterEffectException: Exception? = null
        /** A chamada saiu e o processo morre antes da resposta. */
        var dieInCall = false
        var gate: CompletableDeferred<Unit>? = null
        val delivered = mutableListOf<List<ChatEntry>>()
        val discarded = mutableListOf<String>()

        fun data(id: String, exclude: Set<String> = emptySet()): SkillProjectData? {
            val (title, summary, next) = projects[id] ?: return null
            return SkillProjectData(id, title, summary, next, scopedKnowledge(graph.forSpace(id, SpaceLinks()), id),
                tasksInSpace(allTasks, id).filter { it.id !in exclude }, projects.filterKeys { it != id }.values.map { it.first })
        }
        override fun now() = clock
        override fun library() = lib
        override fun projectData(projectId: String, excludeTasks: Set<String>) = data(projectId, excludeTasks)
        override fun consent(projectId: String, thread: String?) = true
        override fun context(skill: SkillDefinition, executor: SkillExecutor, projectId: String, thread: String?) = when (executor) {
            SkillExecutor.WEB_ASSISTED -> SkillContext(executor, true, employeeId = brainId("zeric"), employeeName = "zEric")
            SkillExecutor.API -> SkillContext(executor, true, "Gemini")
            else -> SkillContext(executor, true)
        }
        override suspend fun prepare(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, executor: SkillExecutor,
            thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation {
            prepares.incrementAndGet()
            if (dieBeforePrepare) throw Die()
            require(skillRuns.none { it.id == skillRunId }) { "ID reservado repetido" }
            val p = prepareSkillRun(skill, lib.activation(projectId, skill.id), data(projectId)!!, inputs, context(skill, executor, projectId, thread),
                SkillOrigin.WORKFLOW, thread, clock, skillRunId)
            if (p is SkillPreparation.Ready) skillRuns = skillRuns + p.run.copy(workflow = workflowRunId)
            return p
        }
        override suspend fun confirm(skillRunId: String, projectId: String): String? {
            confirms.incrementAndGet()
            val run = skillRuns.firstOrNull { it.id == skillRunId && it.projectId == projectId } ?: return "Execução não encontrada."
            var next = SkillLedger.confirm(run, clock) ?: return "Esta execução já foi confirmada."
            if (dieInConfirm) { skillRuns = skillRuns.map { if (it.id == skillRunId) next else it }; throw Die() }
            if (run.executor.external) confirmAfterEffectException?.let { failure ->
                skillRuns = skillRuns.map { if (it.id == skillRunId) next else it }
                throw failure
            }
            next = when (next.executor) {
                SkillExecutor.WEB_ASSISTED -> draftDelegation(next.outgoing, projectId, clock).let { t -> allTasks = allTasks + t; SkillLedger.waiting(next, t.id, clock)!! }
                SkillExecutor.API -> SkillLedger.finish(next, "Resposta simulada da API.", clock)!!
                SkillExecutor.TEAM -> teamDone(next, projectId)
                else -> SkillLedger.finish(next, deviceSkillResult(lib.find(next.skillId)!!, next, data(projectId)!!), clock)!!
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
            delivered += entries
            return true
        }
        override fun tool(projectId: String, ref: WorkflowToolRef) = checkTool(integrations, projectId, ref)
        override suspend fun callTool(projectId: String, ref: WorkflowToolRef, arguments: JSONObject, callId: String): McpCallOutcome {
            toolCalls.incrementAndGet()
            gate?.await()
            if (dieInCall) throw kotlinx.coroutines.CancellationException("queda simulada durante a chamada")
            return McpCallOutcome.Success(McpToolResult(false, "6", JSONObject().put("palavras", 6), 0))
        }
        // ---- TEAM: funcionário por API (contador real de envios) ----
        var team = listOf<TeamMember>()
        val teamSends = AtomicInteger()
        override fun team() = team
        override fun teamContext(skill: SkillDefinition, employeeId: String?, projectId: String, thread: String?): SkillContext {
            val m = team.firstOrNull { it.id == employeeId }
            val issue = if (m == null) "Funcionário ausente." else memberTextIssue(m)
            return SkillContext(SkillExecutor.TEAM, true, m?.let(::memberChannelLabel), m?.id, m?.name, issue == null, issue)
        }
        override suspend fun prepareTeam(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, employeeId: String?,
            thread: String?, skillRunId: String, workflowRunId: String): SkillPreparation {
            prepares.incrementAndGet()
            val p = prepareSkillRun(skill, lib.activation(projectId, skill.id), data(projectId)!!, inputs, teamContext(skill, employeeId, projectId, thread),
                SkillOrigin.WORKFLOW, thread, clock, skillRunId)
            if (p is SkillPreparation.Ready) skillRuns = skillRuns + p.run.copy(workflow = workflowRunId)
            return p
        }
        fun teamDone(next: SkillRun, projectId: String): SkillRun {
            val m = team.first { it.id == next.employeeId }
            teamSends.incrementAndGet()
            val task = orchestratedTask(next.outgoing, projectId, clock).event(OrchestratedTaskEvent)
            val stage = task.stages.single().copy(route = WorkerRoute(m.id, m.name, OfficeLink(OfficeKind.API, Engine.GEMINI.name), null, false, false, "Teste"),
                attempt = Attempt.DONE, text = "Apresentação do redator.", executed = true)
            allTasks = allTasks + task.copy(approved = true, stages = listOf(stage))
            return SkillLedger.waiting(next, task.id, clock)!!
        }
        fun ctx() = OrqContext(auroraId, "Aurora", listOf("Aurora II"), team, lib, true, clock)

        fun restartSkills() { skillRuns = skillRuns.map { SkillLedger.afterRestart(it, clock) ?: it } }
    }

    /** Falha programada de gravação: [kind] "die" (queda) ou "io" (erro de gravação), quando [at] reconhece a fronteira. */
    private class Faults {
        var at: ((List<WorkflowRun>) -> Boolean)? = null
        var kind = "die"
        var hits = 0
        val hook: (List<WorkflowRun>) -> Unit = { runs ->
            val p = at
            if (p != null && p(runs)) { at = null; hits++; if (kind == "die") throw Die() else throw IOException("disco cheio (simulado)") }
        }
    }

    private val reservedNoMark: (List<WorkflowRun>) -> Boolean = { rs -> rs.any { r -> r.steps.any { it.key != null && it.sentAt == null } } }
    private val marked: (List<WorkflowRun>) -> Boolean = { rs -> rs.any { r -> r.steps.any { it.sentAt != null && it.state == WorkflowStepState.RUNNING } } }

    private var flag = true
    private fun engine(port: Port, faults: Faults = Faults()) =
        WorkflowEngine(WorkflowStore(temp.root, faults.hook), port, durable = { flag }).also { runBlocking { it.load() } }

    private fun ok(o: WorkflowOutcome): WorkflowRun {
        assertTrue("Esperava sucesso: ${o.message}", o is WorkflowOutcome.Ok)
        return (o as WorkflowOutcome.Ok).run!!
    }

    private fun saveTemplate(e: WorkflowEngine, port: Port): WorkflowDefinition = runBlocking {
        val def = instantiateTemplate(workflowTemplate(UpdateWorkflowTemplateId)!!, auroraId, port.lib, e.definitions.definitions, port.clock)
        assertTrue(e.save(def) is WorkflowOutcome.Ok)
        e.definitions.find(auroraId, def.id)!!
    }

    private fun saveApiFlow(e: WorkflowEngine, port: Port): WorkflowDefinition = runBlocking {
        val def = WorkflowDefinition("fluxo.api", "Plano pela API", auroraId,
            listOf(workflowStepFor(port.apiSkill, SkillExecutor.API)), created = port.clock)
        val saved = e.save(def)
        assertTrue(saved.message, saved is WorkflowOutcome.Ok)
        e.definitions.find(auroraId, def.id)!!
    }

    private fun register(port: Port): McpServerRecord {
        val (rec, issue) = newMcpServer(port.integrations, "Demonstração", demoUrl, false, port.clock, demo = true)
        assertNull(issue)
        val c = McpClient(demoUrl)
        val verified = rec!!.verified(c.connect(), c.listTools(), port.clock).copy(activeProjects = setOf(auroraId))
        c.close()
        port.integrations = IntegrationsState(listOf(verified))
        return verified
    }

    private fun saveToolFlow(e: WorkflowEngine, port: Port, server: McpServerRecord): WorkflowDefinition = runBlocking {
        val call = workflowToolStep(server.id, server.tool("contar_palavras")!!).copy(inputs = linkedMapOf("texto" to WorkflowValue.Text("Nebulosa guia a Aurora")))
        val def = WorkflowDefinition("fluxo.contar", "Contar", auroraId, listOf(call), created = port.clock)
        val saved = e.save(def)
        assertTrue(saved.message, saved is WorkflowOutcome.Ok)
        e.definitions.find(auroraId, def.id)!!
    }

    private fun approveSkill(e: WorkflowEngine, run: WorkflowRun): WorkflowOutcome = runBlocking {
        val r = e.runs.first { it.id == run.id }
        val preview = e.approval(r.id, r.projectId)!!
        e.approve(r.id, r.projectId, r.version, emptyMap(), emptySet(), preview.hash!!)
    }

    private fun approveTool(e: WorkflowEngine, run: WorkflowRun): WorkflowOutcome = runBlocking {
        val r = e.runs.first { it.id == run.id }
        e.approveTool(r.id, r.projectId, r.version, emptyMap(), e.toolApproval(r.id, r.projectId)!!.hash!!)
    }

    private fun WorkflowEngine.run(id: String) = runs.first { it.id == id }

    // ---- Política pura --------------------------------------------------------------------------------------

    @Test fun keyIsStableAndChangesWithEveryIdentityPart() {
        val h = orqPayloadHash("conteúdo")
        val base = orqEffectKey("m1", "s1", 1, auroraId, "api:Gemini", "Gemini", h)
        assertEquals(base, orqEffectKey("m1", "s1", 1, auroraId, "api:Gemini", "Gemini", h))
        assertTrue(base.matches(OrqKeyPattern))
        val variants = listOf(
            orqEffectKey("m2", "s1", 1, auroraId, "api:Gemini", "Gemini", h),
            orqEffectKey("m1", "s2", 1, auroraId, "api:Gemini", "Gemini", h),
            orqEffectKey("m1", "s1", 2, auroraId, "api:Gemini", "Gemini", h),
            orqEffectKey("m1", "s1", 1, aurora2Id, "api:Gemini", "Gemini", h),
            orqEffectKey("m1", "s1", 1, auroraId, "api:Claude", "Gemini", h),
            orqEffectKey("m1", "s1", 1, auroraId, "api:Gemini", "Claude", h),
            orqEffectKey("m1", "s1", 1, auroraId, "api:Gemini", "Gemini", orqPayloadHash("outro")))
        assertEquals(variants.size + 1, (variants + base).toSet().size)
        // Separadores não colam campos ("a|b" + "c" ≠ "a" + "b|c").
        assertNotEquals(orqEffectKey("a", "bc", 1, auroraId, "p", "d", h), orqEffectKey("ab", "c", 1, auroraId, "p", "d", h))
        assertFalse("nenhum texto na chave", base.contains("conteúdo"))
    }

    @Test fun recoveryNeverAutoResendsAnUncertainExternalEffect() {
        for (kind in OrqEffectKind.entries) for (receipt in OrqReceipt.entries) {
            assertEquals(OrqRecovery.NOT_SENT, orqRecovery(OrqWindow.RESERVED, kind, receipt))
            val sent = orqRecovery(OrqWindow.SENT, kind, receipt)
            if (kind != OrqEffectKind.LOCAL) assertNotEquals("$kind/$receipt", OrqRecovery.REDO_LOCAL, sent)
        }
        assertEquals(OrqRecovery.CHECK, orqRecovery(OrqWindow.SENT, OrqEffectKind.TOOL, OrqReceipt.NONE))
        assertEquals(OrqRecovery.CHECK, orqRecovery(OrqWindow.SENT, OrqEffectKind.EXTERNAL, OrqReceipt.MISSING))
        assertEquals(OrqRecovery.REDO_LOCAL, orqRecovery(OrqWindow.SENT, OrqEffectKind.LOCAL, OrqReceipt.MISSING))
        assertEquals(OrqRecovery.NOT_SENT, orqRecovery(OrqWindow.SENT, OrqEffectKind.EXTERNAL, OrqReceipt.PREPARED))
        // Legado: regra anterior do motor (que já manda a conferência quando não há recibo).
        assertEquals(OrqRecovery.LEGACY, orqRecovery(OrqWindow.LEGACY, OrqEffectKind.EXTERNAL, OrqReceipt.MISSING))
        // Tentativa lógica: reserva não enviada não conta; envio marcado e legado contam.
        assertEquals(2, orqNextAttempt(WorkflowStepRun("s", attempt = 2, key = "hx-" + "0".repeat(40))))
        assertEquals(3, orqNextAttempt(WorkflowStepRun("s", attempt = 2, key = "hx-" + "0".repeat(40), sentAt = 1)))
        assertEquals(3, orqNextAttempt(WorkflowStepRun("s", attempt = 2)))
    }

    @Test fun legacyJsonDecodesAndNewFieldsRoundTripOnlyWhenPresent() {
        val legacy = JSONObject("""{"step":"s1","state":"RUNNING","attempt":1,"run":"r1","attempts":["r1"],"inputs":{},"excluded":[],"edits":{},"outputs":{},"updated":5}""")
        val old = WorkflowStepRun.decode(legacy)
        assertNull(old.key); assertNull(old.payloadHash); assertNull(old.sentAt)
        assertEquals(OrqWindow.LEGACY, orqWindow(old))
        val enc = old.encode()
        assertFalse(enc.has("key") || enc.has("payloadHash") || enc.has("sentAt") || enc.has("earlyReservation"))
        val early = old.copy(state = WorkflowStepState.PREPARING, earlyReservation = true)
        assertEquals(early, WorkflowStepRun.decode(early.encode()))
        assertEquals(OrqWindow.RESERVED, orqWindow(early))
        assertEquals(1, orqNextAttempt(early))
        assertEquals(OrqWindow.SENT, orqWindow(early.copy(sentAt = 9)))
        val key = orqEffectKey("m", "s1", 1, auroraId, "p", "d", orqPayloadHash("x"))
        val full = old.copy(key = key, payloadHash = orqPayloadHash("x"), sentAt = 9)
        assertEquals(full, WorkflowStepRun.decode(full.encode()))
        // Valor adulterado é ignorado (nunca vira uma chave falsa que libere reenvio).
        val bad = WorkflowStepRun.decode(full.encode().put("key", "qualquer").put("payloadHash", "curto"))
        assertNull(bad.key); assertNull(bad.payloadHash)
    }

    // ---- Chave desligada: comportamento anterior -------------------------------------------------------------

    @Test fun flagOffKeepsPreviousRecordsAndDeliversOnce() = runBlocking {
        flag = false
        val port = Port(); var e = engine(port)
        val def = saveTemplate(e, port)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        ok(approveSkill(e, run))
        val r = e.run(run.id)
        assertEquals(WorkflowRunState.REPLY, r.state)
        assertTrue(r.steps.all { it.key == null && it.sentAt == null })
        assertEquals(3, port.confirms.get())
        val task = r.steps[2].taskId!!
        port.allTasks = port.allTasks.map { t -> if (t.id != task) t else t.copy(approved = true, stages = listOf(t.stages.single().copy(
            route = WorkerRoute(brainId("emp"), "zEric", OfficeLink(OfficeKind.WEB, brainId("tab")), null, true, false, "Teste"), text = "Pronto.", attempt = Attempt.DONE))) }
        e.reconcile(); e = engine(port); e.reconcile(); e = engine(port)
        assertEquals(WorkflowRunState.DONE, e.run(run.id).state)
        assertEquals("resultado entregue uma vez", 1, port.delivered.count { l -> l.any { it.officeId == "workflow:${run.id}" } })
        assertEquals(3, port.confirms.get())
    }

    // ---- SKILL / assistida ---------------------------------------------------------------------------------

    @Test fun flagOnReservesThenMarksBeforeConfirm() = runBlocking {
        val port = Port(); val faults = Faults(); val e = engine(port, faults)
        val def = saveTemplate(e, port)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        // Locais também recebem chave e marca.
        assertTrue(e.run(run.id).steps.take(2).all { it.key != null && it.sentAt != null && it.payloadHash?.length == 64 })
        val before = port.confirms.get()
        val order = mutableListOf<String>()
        faults.at = { rs -> rs.first { it.id == run.id }.steps[2].let { s ->
            order += "${if (s.key != null) "K" else "-"}${if (s.sentAt != null) "S" else "-"}@${port.confirms.get() - before}" }; false }
        ok(approveSkill(e, run))
        // Reserva (sem chave) → chave → marca, todas antes do primeiro confirm; depois o resultado.
        // (a primeira gravação é a aprovação registrada, ainda sem reserva)
        val firstKey = order.indexOf("K-@0")
        assertTrue(order.toString(), firstKey > 0 && order.subList(0, firstKey).all { it == "--@0" })
        assertEquals(order.toString(), "KS@0", order[firstKey + 1])
        assertTrue(order.toString(), order.drop(firstKey + 2).all { it.endsWith("@1") })
        val disk = WorkflowStore(temp.root).runs().first { it.id == run.id }.steps[2]
        assertNotNull(disk.key); assertNotNull(disk.sentAt)
        assertEquals(WorkflowStepState.REPLY, disk.state)
        assertEquals(1, port.confirms.get() - before)
        // Campos novos guardam só hashes; o registro não ganha texto do projeto.
        assertTrue(e.run(run.id).log.none { it.text.contains("Nebulosa") })
    }

    @Test fun crashAfterReservationBeforeMarkRecoversWithoutSendingAndKeepsAttempt() = runBlocking {
        val port = Port(); val faults = Faults(); var e = engine(port, faults)
        val def = saveTemplate(e, port)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        val confirmsBefore = port.confirms.get()
        val tasksBefore = port.allTasks.size
        faults.at = { rs -> rs.first { it.id == run.id }.steps[2].sentAt != null }
        assertThrows(Die::class.java) { approveSkill(e, run) }
        port.restartSkills()
        e = engine(port)
        val step = e.run(run.id).steps[2]
        assertEquals(WorkflowStepState.APPROVAL, step.state)
        assertEquals(confirmsBefore, port.confirms.get())
        assertEquals(tasksBefore, port.allTasks.size)
        assertEquals(1, port.discarded.size)
        assertEquals(1, step.attempt)
        // Segundo reinício seguido: nada muda.
        e = engine(port); e.reconcile()
        assertEquals(confirmsBefore, port.confirms.get())
        ok(approveSkill(e, run))
        assertEquals(confirmsBefore + 1, port.confirms.get())
        assertEquals(tasksBefore + 1, port.allTasks.size)
        assertEquals("reserva não enviada não consome tentativa", 1, e.run(run.id).steps[2].attempt)
    }

    @Test fun writeFailureAtEachBoundaryNeverDispatches() = runBlocking {
        for (boundary in listOf("reserva", "conteudo", "marca")) {
            temp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val port = Port(); val faults = Faults().apply { kind = "io" }; var e = engine(port, faults)
            val def = saveTemplate(e, port)
            val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
            val confirmsBefore = port.confirms.get()
            faults.at = when (boundary) {
                "reserva" -> { rs -> rs.first { it.id == run.id }.steps[2].state == WorkflowStepState.PREPARING && rs.first { it.id == run.id }.steps[2].key == null }
                "conteudo" -> reservedNoMark
                else -> { rs -> rs.first { it.id == run.id }.steps[2].sentAt != null }
            }
            approveSkill(e, run)
            assertEquals(boundary, 1, faults.hits)
            assertEquals(boundary, confirmsBefore, port.confirms.get())
            val mem = e.run(run.id).steps[2]
            assertEquals(boundary, WorkflowStepState.APPROVAL, mem.state)
            assertEquals(boundary, OrqWriteFailed, mem.issue)
            // Reaberto: o disco tem o último estado seguro e nada sai sozinho.
            port.restartSkills(); e = engine(port)
            assertEquals(boundary, WorkflowStepState.APPROVAL, e.run(run.id).steps[2].state)
            assertEquals(boundary, confirmsBefore, port.confirms.get())
            ok(approveSkill(e, run))
            assertEquals(boundary, confirmsBefore + 1, port.confirms.get())
        }
    }

    @Test fun crashAfterMarkWithApiIsCheckEvenIfFlagIsTurnedOff() = runBlocking {
        val port = Port(); var e = engine(port)
        val def = saveApiFlow(e, port)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowRunState.APPROVAL, run.state)
        port.dieInConfirm = true
        assertThrows(Die::class.java) { approveSkill(e, run) }
        port.dieInConfirm = false
        assertEquals(1, port.confirms.get())
        port.restartSkills()
        flag = false
        e = engine(port); e.reconcile()
        assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[0].state)
        e = engine(port); e.reconcile()
        assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[0].state)
        assertEquals("nunca reenviado sozinho", 1, port.confirms.get())
    }

    @Test fun lostSkillRecordAfterMarkIsCheckForApiAndRedoForLocal() = runBlocking {
        // API: marca gravada, recibo do Skills Engine perdido → conferência.
        var port = Port(); var e = engine(port)
        val api = saveApiFlow(e, port)
        val run = ok(e.start(auroraId, api.id, "t1", WorkflowOrigin.WORKSPACE))
        port.dieInConfirm = true
        assertThrows(Die::class.java) { approveSkill(e, run) }
        port.skillRuns = emptyList()
        e = engine(port)
        assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[0].state)
        // Local: mesma situação → refazer é seguro (nada saiu do aparelho).
        temp.root.listFiles()!!.forEach { it.deleteRecursively() }
        port = Port(); val faults = Faults(); e = engine(port, faults)
        val def = WorkflowDefinition("fluxo.local", "Local", auroraId, listOf(workflowStepFor(port.lib.find(SummarySkillId)!!, SkillExecutor.DEVICE)), created = port.clock)
        assertTrue(e.save(def) is WorkflowOutcome.Ok)
        port.dieInConfirm = true
        assertThrows(Die::class.java) { runBlocking { e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE) } }
        port.dieInConfirm = false
        port.skillRuns = emptyList()
        e = engine(port)
        val local = e.runs.single()
        assertEquals(WorkflowStepState.INTERRUPTED, local.steps[0].state)
        assertNotNull(local.steps[0].sentAt)
    }

    // ---- TOOL ------------------------------------------------------------------------------------------------

    @Test fun toolCrashOnMarkWriteReturnsToApprovalWithoutCalling() = runBlocking {
        val port = Port(); val faults = Faults(); var e = engine(port, faults); val server = register(port)
        val def = saveToolFlow(e, port, server)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        faults.at = { rs -> rs.first { it.id == run.id }.steps[0].sentAt != null }
        assertThrows(Die::class.java) { approveTool(e, run) }
        e = engine(port)
        assertEquals(WorkflowStepState.APPROVAL, e.run(run.id).steps[0].state)
        assertEquals(0, port.toolCalls.get())
        e = engine(port)
        assertEquals(0, port.toolCalls.get())
        val done = ok(approveTool(e, run))
        assertEquals(1, port.toolCalls.get())
        assertEquals(WorkflowRunState.DONE, done.state)
        assertEquals(1, done.steps[0].attempt)
    }

    @Test fun toolCrashAfterSendBeforeResponseIsCheckAndNeverRecalled() = runBlocking {
        val port = Port(); var e = engine(port); val server = register(port)
        val def = saveToolFlow(e, port, server)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        port.dieInCall = true
        assertThrows(kotlinx.coroutines.CancellationException::class.java) { approveTool(e, run) }
        port.dieInCall = false
        for (flagNow in listOf(true, false)) {
            flag = flagNow
            e = engine(port); e.reconcile()
            assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[0].state)
        }
        assertEquals(1, port.toolCalls.get())
    }

    @Test fun toolWriteFailureRefusesWithoutCalling() = runBlocking {
        for (at in listOf(reservedNoMark, marked)) {
            temp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val port = Port(); val faults = Faults().apply { kind = "io" }; var e = engine(port, faults); val server = register(port)
            val def = saveToolFlow(e, port, server)
            val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
            faults.at = at
            val out = approveTool(e, run)
            assertTrue(out is WorkflowOutcome.Refused)
            assertEquals(OrqWriteFailed, out.message)
            assertEquals(0, port.toolCalls.get())
            e = engine(port)
            assertEquals(WorkflowStepState.APPROVAL, e.run(run.id).steps[0].state)
            ok(approveTool(e, run))
            assertEquals(1, port.toolCalls.get())
        }
    }

    @Test fun concurrentApprovalsCallOnceAndLockIsNotHeldDuringCall() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port)
        val def = saveToolFlow(e, port, server)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        val hash = e.toolApproval(run.id, auroraId)!!.hash!!
        port.gate = CompletableDeferred()
        val first = async(Dispatchers.Default) { e.approveTool(run.id, auroraId, run.version, emptyMap(), hash) }
        val second = async(Dispatchers.Default) { e.approveTool(run.id, auroraId, run.version, emptyMap(), hash) }
        withTimeout(5000) { while (port.toolCalls.get() == 0) kotlinx.coroutines.delay(5) }
        // O motor responde enquanto a chamada está pendente (lock não fica preso na rede).
        withTimeout(2000) { e.reconcile() }
        assertEquals(WorkflowStepState.RUNNING, e.run(run.id).steps[0].state)
        port.gate!!.complete(Unit)
        val outs = listOf(first.await(), second.await())
        assertEquals(1, port.toolCalls.get())
        assertEquals(1, outs.count { it is WorkflowOutcome.Ok })
        assertEquals(WorkflowRunState.DONE, e.run(run.id).state)
    }

    @Test fun cancelDuringCallIgnoresLateReturn() = runBlocking {
        val port = Port(); val e = engine(port); val server = register(port)
        val def = saveToolFlow(e, port, server)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        val hash = e.toolApproval(run.id, auroraId)!!.hash!!
        port.gate = CompletableDeferred()
        val call = async(Dispatchers.Default) { e.approveTool(run.id, auroraId, run.version, emptyMap(), hash) }
        withTimeout(5000) { while (port.toolCalls.get() == 0) kotlinx.coroutines.delay(5) }
        e.cancel(run.id, auroraId)
        port.gate!!.complete(Unit)
        call.await()
        assertEquals(WorkflowRunState.CANCELLED, e.run(run.id).state)
        assertEquals(1, port.toolCalls.get())
        assertTrue(port.delivered.isEmpty())
    }

    private fun redator() = TeamMember(brainId("emp-Redator"), "Redator", OfficeKind.API, "Gemini", true, setOf(OfficePermission.OFFICE_TEXT),
        OfficeAvailability.AVAILABLE, OfficeActivity.IDLE, null, listOf("redação"), tabLabel = null, canText = true, cost = false)

    private fun teamRun(e: WorkflowEngine, port: Port): WorkflowRun = runBlocking {
        val p = planOrchestration("Peça ao redator uma apresentação do projeto.", port.ctx())
        assertTrue("$p", p is OrqPlanResult.Plan)
        p as OrqPlanResult.Plan
        assertTrue(p.definition.steps.any { it.executor == SkillExecutor.TEAM })
        ok(e.propose(p.definition, "t1", p.request, p.approval))
    }

    @Test fun teamCrashAtEachBoundaryNeverSendsTwice() = runBlocking {
        // 1) Queda na gravação da marca: nada enviado; reaberto volta à aprovação; aprovado de novo envia uma vez.
        var port = Port().apply { team = listOf(redator()) }; val faults = Faults(); var e = engine(port, faults)
        var run = teamRun(e, port)
        val t = run.snapshot.steps.indexOfFirst { it.executor == SkillExecutor.TEAM }
        faults.at = { rs -> rs.first { it.id == run.id }.steps[t].sentAt != null }
        assertThrows(Die::class.java) { runBlocking { e.approvePlan(run.id, auroraId, e.run(run.id).version) } }
        assertEquals(0, port.teamSends.get())
        port.restartSkills(); e = engine(port); e.reconcile()
        assertEquals(0, port.teamSends.get())
        assertNotEquals(WorkflowStepState.CHECK, e.run(run.id).steps[t].state)
        // 2) Queda depois do envio (Skills Engine confirmou, sem resposta): conferência, nunca reenvio.
        temp.root.listFiles()!!.forEach { it.deleteRecursively() }
        port = Port().apply { team = listOf(redator()) }; e = engine(port)
        run = teamRun(e, port)
        port.dieInConfirm = true
        assertThrows(Die::class.java) { runBlocking { e.approvePlan(run.id, auroraId, e.run(run.id).version) } }
        port.dieInConfirm = false
        val confirms = port.confirms.get()
        val marked = WorkflowStore(temp.root).runs().first { it.id == run.id }.steps[t]
        assertNotNull(marked.key); assertNotNull(marked.sentAt)
        port.restartSkills(); flag = false
        repeat(2) { e = engine(port); e.reconcile() }
        assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[t].state)
        assertEquals(confirms, port.confirms.get())
    }

    @Test fun teamFlagOnCompletesOnceAndDeliversOnce() = runBlocking {
        val port = Port().apply { team = listOf(redator()) }; var e = engine(port)
        val run = teamRun(e, port)
        ok(e.approvePlan(run.id, auroraId, run.version))
        repeat(2) { e = engine(port); e.reconcile() }
        assertEquals(WorkflowRunState.DONE, e.run(run.id).state)
        assertEquals(1, port.teamSends.get())
        assertEquals(1, port.delivered.count { l -> l.any { it.officeId == "workflow:${run.id}" } })
    }

    @Test fun projectSwitchDoesNotReuseAnotherProjectsReservation() = runBlocking {
        val port = Port(); val e = engine(port)
        val def = saveApiFlow(e, port)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        ok(approveSkill(e, run))
        val k1 = e.run(run.id).steps[0].key!!
        // Mesmo fluxo no outro projeto: outra chave, outro envio, nada herdado.
        val def2 = runBlocking { e.save(def.copy(projectId = aurora2Id)); e.definitions.find(aurora2Id, def.id)!! }
        val run2 = ok(e.start(aurora2Id, def2.id, null, WorkflowOrigin.WORKSPACE))
        ok(approveSkill(e, run2))
        val k2 = e.run(run2.id).steps[0].key!!
        assertNotEquals(k1, k2)
        assertEquals(2, port.confirms.get())
    }

    // ---- Integração final 086: lacunas da primeira reserva e confirmação ambígua -----------------------------

    @Test fun earlyReservationSurvivesRepeatedCrashesBeforePrepareAndHash() = runBlocking {
        val port = Port()
        val faults = Faults()
        var e = engine(port, faults)
        val def = saveApiFlow(e, port)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        repeat(MaxOrchestrationAttempts + 1) { n ->
            if (n % 2 == 0) port.dieBeforePrepare = true
            else faults.at = reservedNoMark
            assertThrows(Die::class.java) { approveSkill(e, run) }
            port.dieBeforePrepare = false
            port.restartSkills()
            val disk = WorkflowStore(temp.root).runs().first { it.id == run.id }.steps[0]
            assertTrue(disk.earlyReservation)
            assertNull(disk.key)
            assertNull(disk.sentAt)
            assertEquals(1, disk.attempt)
            e = engine(port, faults)
            assertEquals(WorkflowStepState.APPROVAL, e.run(run.id).steps[0].state)
            assertEquals(0, port.confirms.get())
        }
        ok(approveSkill(e, run))
        assertEquals(1, port.confirms.get())
        assertEquals(1, e.run(run.id).steps[0].attempt)
        assertEquals(WorkflowRunState.DONE, e.run(run.id).state)
    }

    @Test fun failedHashWriteAndFlagOffStillPreserveUnsentAttempt() = runBlocking {
        val port = Port(); val faults = Faults().apply { kind = "io" }
        var e = engine(port, faults)
        val run = ok(e.start(auroraId, saveApiFlow(e, port).id, "t1", WorkflowOrigin.WORKSPACE))
        faults.at = reservedNoMark
        approveSkill(e, run)
        assertEquals(0, port.confirms.get())
        flag = false
        port.restartSkills()
        e = engine(port)
        assertEquals(WorkflowStepState.APPROVAL, e.run(run.id).steps[0].state)
        ok(approveSkill(e, run))
        assertEquals(1, port.confirms.get())
        assertEquals(1, e.run(run.id).steps[0].attempt)
    }

    @Test fun ioExceptionAfterConfirmationCannotBecomeRetryableFailureInEitherMode() = runBlocking {
        for (enabled in listOf(true, false)) {
            temp.root.listFiles()!!.forEach { it.deleteRecursively() }
            flag = enabled
            val port = Port()
            var e = engine(port)
            val run = ok(e.start(auroraId, saveApiFlow(e, port).id, "t1", WorkflowOrigin.WORKSPACE))
            port.confirmAfterEffectException = IOException("falha simulada depois da confirmação")
            approveSkill(e, run)
            assertEquals(1, port.confirms.get())
            assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[0].state)
            port.confirmAfterEffectException = null
            assertTrue(e.resume(run.id, auroraId) is WorkflowOutcome.Refused)
            port.restartSkills(); e = engine(port)
            assertTrue(e.resume(run.id, auroraId) is WorkflowOutcome.Refused)
            assertEquals(1, port.confirms.get())
        }
    }

    @Test fun cancellationExceptionAfterConfirmationLeavesMarkedEffectForReconciliation() = runBlocking {
        val port = Port(); var e = engine(port)
        val run = ok(e.start(auroraId, saveApiFlow(e, port).id, "t1", WorkflowOrigin.WORKSPACE))
        port.confirmAfterEffectException = kotlinx.coroutines.CancellationException("cancelamento sintético após confirmar")
        assertThrows(kotlinx.coroutines.CancellationException::class.java) { approveSkill(e, run) }
        assertEquals(1, port.confirms.get())
        val disk = WorkflowStore(temp.root).runs().first { it.id == run.id }
        assertNotNull(disk.steps[0].sentAt)
        assertEquals(WorkflowStepState.RUNNING, disk.steps[0].state)
        port.confirmAfterEffectException = null
        port.restartSkills(); flag = false; e = engine(port)
        assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[0].state)
        assertTrue(e.resume(run.id, auroraId) is WorkflowOutcome.Refused)
        assertEquals(1, port.confirms.get())
    }

    @Test fun teamPreapprovalCannotReuseAnUncertainConfirmation() = runBlocking {
        val port = Port().apply { team = listOf(redator()) }
        var e = engine(port)
        val run = teamRun(e, port)
        val t = run.snapshot.steps.indexOfFirst { it.executor == SkillExecutor.TEAM }
        port.confirmAfterEffectException = IOException("falha sintética depois da confirmação")
        e.approvePlan(run.id, auroraId, e.run(run.id).version)
        assertEquals(WorkflowStepState.CHECK, e.run(run.id).steps[t].state)
        val confirms = port.confirms.get()
        port.confirmAfterEffectException = null
        assertTrue(e.resume(run.id, auroraId) is WorkflowOutcome.Refused)
        port.restartSkills(); e = engine(port)
        assertTrue(e.resume(run.id, auroraId) is WorkflowOutcome.Refused)
        assertEquals(confirms, port.confirms.get())
    }

    @Test fun directAuthorizationRevokedDuringMarkDoesNotCallAndManualApprovalRemains() = runBlocking {
        val port = Port(); val faults = Faults(); val e = engine(port, faults)
        val run = ok(e.start(auroraId, saveToolFlow(e, port, register(port)).id, "t1", WorkflowOrigin.WORKSPACE))
        var allowed = true
        faults.at = { rs ->
            if (marked(rs)) allowed = false
            false
        }
        val hash = e.toolApproval(run.id, auroraId)!!.hash!!
        val outcome = e.approveTool(run.id, auroraId, run.version, emptyMap(), hash, guard = { allowed })
        assertTrue(outcome is WorkflowOutcome.Refused)
        assertEquals(0, port.toolCalls.get())
        val current = e.run(run.id).steps[0]
        assertEquals(WorkflowStepState.APPROVAL, current.state)
        assertNull(current.sentAt)
        faults.at = null
        ok(approveTool(e, run))
        assertEquals(1, port.toolCalls.get())
        assertEquals(1, e.run(run.id).steps[0].attempt)
    }

    @Test fun final086ProjectFenceStillBlocksOpenRunsForRemovedProject() = runBlocking {
        val port = Port(); val e = engine(port)
        val run = ok(e.start(auroraId, saveApiFlow(e, port).id, "t1", WorkflowOrigin.WORKSPACE))
        val isolated = temp.newFolder("fenced-root")
        val docs = java.io.File(isolated, "project-documents").apply { mkdirs() }
        val workflowDir = java.io.File(isolated, "workflows")
        val store = WorkflowStore(workflowDir)
        assertThrows(IllegalStateException::class.java) { store.saveRuns(listOf(e.run(run.id))) }
        assertFalse(java.io.File(workflowDir, "runs-v1.json").exists())
        java.io.File(docs, "$auroraId.md").writeText("# Projeto sintético")
        store.saveRuns(listOf(e.run(run.id)))
        assertEquals(run.id, store.runs().single().id)
    }
}
