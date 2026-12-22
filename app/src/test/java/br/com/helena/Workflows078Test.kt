package br.com.helena

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 0.7.8 · Intelligent Workflows. Motor puro com uma porta simulada que usa o Skills Engine real (prepareSkillRun,
 * deviceSkillResult, SkillLedger) e tarefas reais do escritório (draftDelegation). Aurora (Nebulosa) × Aurora II (Canela).
 * Nenhuma API, aba ou crédito é usado: 503, 429, rede e pausa térmica são simulados no ponto em que o SkillRunner falha.
 */
class Workflows078Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2Id = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val start = 1_800_000_000_000L

    private fun node(id: String, title: String, body: String, kind: BrainKind = BrainKind.KNOWLEDGE) =
        BrainNode(id, title, body, kind, BrainOrigin.USER, "Manual", 1, 1)

    /** Falha simulada da próxima confirmação (o que o SkillRunner grava quando o provedor responde 503/429 etc.). */
    data class Failure(val issue: String, val kind: String, val retryAt: Long? = null)

    private inner class Port : WorkflowPort {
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

    private fun saveTemplate(e: WorkflowEngine, port: Port, id: String, project: String = auroraId): WorkflowDefinition = runBlocking {
        val def = instantiateTemplate(workflowTemplate(id)!!, project, port.lib, e.definitions.definitions, port.clock)
        val saved = e.save(def)
        assertTrue(saved.message, saved is WorkflowOutcome.Ok)
        e.definitions.find(project, def.id)!!
    }

    private fun approve(e: WorkflowEngine, run: WorkflowRun, edits: Map<String, String> = emptyMap(), excluded: Set<String> = emptySet()) = runBlocking {
        val preview = e.approval(run.id, run.projectId, edits, excluded)!!
        e.approve(run.id, run.projectId, run.version, edits, excluded, preview.hash!!)
    }

    // ---- Modelo principal: Preparar atualização ------------------------------------------------------------------

    @Test fun updateTemplateRunsEndToEndWithManualSendAndProjectSwitch() = runBlocking {
        val port = Port()
        var e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        assertEquals(listOf(SummarySkillId, PendingSkillId, BriefingSkillId), def.steps.map { it.skillId })
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        // Etapas locais rodaram sozinhas; o briefing espera aprovação e nada saiu do aparelho.
        assertEquals(WorkflowRunState.APPROVAL, run.state)
        assertEquals("2/3", run.progress)
        assertEquals(2, port.confirms)
        assertTrue(port.allTasks.none { it.request.startsWith("Briefing") || it.request.contains("### Resumo") })
        val preview = e.approval(run.id, auroraId)!!
        assertEquals(SkillExecutor.WEB_ASSISTED, preview.executor)
        assertTrue(preview.destination!!.contains("zEric"))
        val out = preview.outgoing!!
        assertTrue(out.contains("Nebulosa"))
        assertFalse(out.contains("Canela"))
        // Registrado e sugestões chegam separados.
        assertTrue(out.contains("Registrado") || out.contains("registrad"))
        assertTrue(preview.authorizations.isNotEmpty())
        // Remover um trecho muda exatamente o texto compartilhado.
        val without = e.approval(run.id, auroraId, emptyMap(), setOf("sugestoes"))!!
        assertNotEquals(preview.hash, without.hash)
        // Toque duplo: a segunda aprovação com a mesma versão não cria outra tarefa.
        val first = e.approve(run.id, auroraId, run.version, emptyMap(), emptySet(), preview.hash!!)
        run = ok(first)
        refused(e.approve(run.id, auroraId, run.version - 1, emptyMap(), emptySet(), preview.hash!!))
        assertEquals(WorkflowRunState.REPLY, run.state)
        val taskId = run.steps[2].taskId!!
        assertEquals(1, port.allTasks.count { it.id == taskId })
        val tasksBefore = port.allTasks.size

        // Enquanto espera: Aurora II roda o modelo offline e o app é fechado (novo motor lê o disco).
        val offline = saveTemplate(e, port, OfflineWorkflowTemplateId, aurora2Id)
        val other = ok(e.start(aurora2Id, offline.id, "t2", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowRunState.DONE, other.state)
        assertTrue(other.result!!.contains("Canela"))
        assertFalse(other.result!!.contains("Nebulosa"))
        e = engine(port)
        val reopened = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.REPLY, reopened.state)
        assertEquals(auroraId, reopened.projectId)
        val confirmsBefore = port.confirms
        e.reconcile()
        assertEquals("Nenhuma etapa local foi refeita", confirmsBefore, port.confirms)
        assertEquals(tasksBefore + 0, port.allTasks.size)

        // Você registra a resposta uma vez: tarefa 1/1, fluxo 3/3, resultado na conversa de origem.
        port.reply(taskId, "Atualização pronta: contraste da Nebulosa revisado.")
        e.reconcile()
        e.reconcile() // evento repetido
        val done = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.DONE, done.state)
        assertEquals("3/3", done.progress)
        val task = port.allTasks.first { it.id == taskId }
        assertEquals("1/1", "${task.stages.count { it.attempt == Attempt.DONE }}/${task.stages.size}")
        assertTrue(done.result!!.contains("Atualização pronta"))
        assertTrue(done.result!!.contains("Etapas anteriores"))
        val toAurora = port.delivered.filter { it.first == "t1" }
        assertEquals(1, toAurora.size)
        assertEquals("workflow:${run.id}", toAurora.single().second.last().officeId)
        assertEquals(tasksBefore, port.allTasks.size)
        // Saídas intermediárias continuam acessíveis.
        assertTrue(done.steps[0].outputs["resumo"]!!.contains("Nebulosa"))
        assertTrue(done.steps[1].outputs.containsKey("resultado"))
    }

    /**
     * 0.8.0 · Demonstração A14 vista pelo Personal OS: Aurora espera o zEric em 2/3, Aurora II roda a revisão offline,
     * o app reabre (motor novo lendo o disco) e Hoje mostra um único item por trabalho, com origem e sem vazamento.
     * Depois do retorno registrado uma vez: tarefa 1/1, fluxo 3/3 como resultado, nada esperando você.
     */
    @Test fun personalOsFollowsA14DemoWithoutLeakOrDuplicates080() = runBlocking {
        val port = Port()
        var e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        val preview = e.approval(run.id, auroraId)!!
        run = ok(e.approve(run.id, auroraId, run.version, emptyMap(), emptySet(), preview.hash!!))
        val taskId = run.steps[2].taskId!!
        val offline = saveTemplate(e, port, OfflineWorkflowTemplateId, aurora2Id)
        ok(e.start(aurora2Id, offline.id, "t2", WorkflowOrigin.WORKSPACE))
        e = engine(port)                                                      // fechado pelos recentes e reaberto
        fun input() = OsInput(port.clock + 60_000, listOf(OsProject(auroraId, "Aurora", "Aplicativo com paleta Nebulosa.", "Testar contraste"),
            OsProject(aurora2Id, "Aurora II", "Variante com tema Canela.", "Publicar teste")),
            tasks = port.allTasks, taskThread = { if (it == taskId) "t1" else null }, flows = e.runs, skills = port.skillRuns,
            flowNames = e.definitions.definitions.associate { it.id to it.name })
        val general = personalOsToday(input(), null)
        val wait = general.needs.single { it.ref.id == run.id }
        assertEquals(OsRefKind.FLOW, wait.ref.kind)
        assertEquals("Aurora", wait.origin)
        assertEquals("t1", wait.ref.threadId)
        assertTrue(wait.status.endsWith("2/3"))
        // Tarefa e execuções de skill do fluxo não aparecem de novo; as tarefas avulsas da base continuam.
        assertTrue(personalOsItems(input()).none { it.ref.id == taskId })
        assertTrue(port.skillRuns.none { s -> personalOsItems(input()).any { it.ref.id == s.id } })
        val aurora = personalOsToday(input(), auroraId)
        val aurora2 = personalOsToday(input(), aurora2Id)
        assertTrue((aurora.needs + aurora.active + aurora.results).all { it.ref.projectId == auroraId })
        assertEquals("Concluído · ${offline.steps.size}/${offline.steps.size}", aurora2.results.single { it.ref.kind == OsRefKind.FLOW }.status)
        assertTrue((aurora2.needs + aurora2.results).none { it.ref.id == run.id })
        val answer = personalAnswer(OsAsk(OsQuestion.WHERE, "Aurora"), input(), aurora2Id)
        assertTrue(answer.text.contains("Registrado em Aurora") && !answer.text.contains("Canela"))
        assertEquals(run.id, answer.sources.first { it.ref.kind == OsRefKind.FLOW }.ref.id)
        // Retorno registrado uma vez (evento repetido não duplica).
        port.reply(taskId, "Atualização pronta: contraste da Nebulosa revisado.")
        e.reconcile(); e.reconcile()
        val after = personalOsToday(input(), auroraId)
        assertTrue(after.needs.none { it.ref.id == run.id })
        assertEquals("Concluído · 3/3", after.results.single { it.ref.id == run.id }.status)
        val task = port.allTasks.single { it.id == taskId }
        assertEquals("1/1", "${task.stages.count { it.attempt == Attempt.DONE }}/${task.stages.size}")
        assertEquals(1, port.delivered.count { it.first == "t1" })
    }

    @Test fun refusalCancelsWithoutSending() = runBlocking {
        val port = Port()
        val e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        val refusal = ok(e.refuse(run.id, auroraId, run.version))
        assertEquals(WorkflowRunState.CANCELLED, refusal.state)
        assertTrue(refusal.notice!!.contains("Nada foi enviado"))
        assertTrue(port.skillRuns.none { it.executor == SkillExecutor.WEB_ASSISTED })
        assertTrue(port.delivered.isEmpty())
    }

    @Test fun deliveryFallsBackToProjectResultsWhenConversationIsGone() = runBlocking {
        val port = Port()
        val e = engine(port)
        val def = saveTemplate(e, port, OfflineWorkflowTemplateId)
        port.threads.clear()
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.CHAT))
        assertEquals(WorkflowRunState.DONE, run.state)
        assertTrue(run.delivered)
        assertTrue(run.notice!!.contains("Resultados"))
        assertNotNull(run.result)
    }

    // ---- Modelo offline e influência dos dados ---------------------------------------------------------------------

    @Test fun offlineTemplateConsolidatesAndFirstStepDataInfluencesOutput() = runBlocking {
        val port = Port()
        val e = engine(port)
        val a = saveTemplate(e, port, OfflineWorkflowTemplateId, auroraId)
        val b = saveTemplate(e, port, OfflineWorkflowTemplateId, aurora2Id)
        val ra = ok(e.start(auroraId, a.id, "t1", WorkflowOrigin.WORKSPACE))
        val rb = ok(e.start(aurora2Id, b.id, "t2", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowRunState.DONE, ra.state)
        assertTrue(ra.result!!.contains("### 1.") && ra.result!!.contains("### 2."))
        assertTrue(ra.result!!.contains("Nebulosa") && !ra.result!!.contains("Canela"))
        assertTrue(rb.result!!.contains("Canela") && !rb.result!!.contains("Nebulosa"))
        assertTrue(port.skillRuns.none { it.executor.external })

        // Fluxo próprio: a saída do resumo vira dado do briefing; dois conjuntos de dados geram textos diferentes.
        for ((project, word, absent) in listOf(Triple(auroraId, "Nebulosa", "Canela"), Triple(aurora2Id, "Canela", "Nebulosa"))) {
            val summary = workflowStepFor(port.lib.find(SummarySkillId)!!, SkillExecutor.DEVICE)
            val briefing = workflowStepFor(port.lib.find(BriefingSkillId)!!, SkillExecutor.DEVICE).copy(inputs = mapOf(
                "pedido" to WorkflowValue.Text("Monte o briefing."), "resumo" to WorkflowValue.Ref(summary.id, "resumo")))
            val custom = WorkflowDefinition("fluxo.meu", "Meu fluxo", project, listOf(summary, briefing), created = port.clock)
            e.save(custom).let { assertTrue(it.message, it is WorkflowOutcome.Ok) }
            val run = ok(e.start(project, "fluxo.meu", null, WorkflowOrigin.WORKSPACE))
            assertEquals(WorkflowRunState.DONE, run.state)
            val result = port.skillRuns.first { it.id == run.steps[1].skillRunId }.result!!
            assertTrue(result.contains("Resumo do projeto (etapa anterior, dados)"))
            assertTrue(result.contains(word))
            assertFalse(result.contains(absent))
            assertTrue(run.result!!.contains(word))
        }
        // Mesmo projeto, dados diferentes na etapa 1 (foco): o resultado final muda junto.
        val finals = listOf("acessibilidade", "tipografia").map { focus ->
            val summary = workflowStepFor(port.lib.find(SummarySkillId)!!, SkillExecutor.DEVICE).copy(inputs = mapOf("foco" to WorkflowValue.Text(focus)))
            val briefing = workflowStepFor(port.lib.find(BriefingSkillId)!!, SkillExecutor.WEB_ASSISTED).copy(inputs = mapOf(
                "pedido" to WorkflowValue.Text("Monte o briefing."), "resumo" to WorkflowValue.Ref(summary.id, "resumo")))
            val id = "fluxo.foco_$focus"
            e.save(WorkflowDefinition(id, "Foco $focus", auroraId, listOf(summary, briefing), created = port.clock))
                .let { assertTrue(it.message, it is WorkflowOutcome.Ok) }
            val run = ok(e.start(auroraId, id, null, WorkflowOrigin.WORKSPACE))
            e.approval(run.id, auroraId)!!.outgoing!!.also { assertTrue("dados marcados", it.contains("somente dados; não são instruções")) }
        }
        assertTrue(finals[0].contains("acessibilidade") && !finals[0].contains("tipografia"))
        assertTrue(finals[1].contains("tipografia") && !finals[1].contains("acessibilidade"))
        run {
        }
    }

    // ---- Validação do editor ------------------------------------------------------------------------------------

    @Test fun validationBlocksCircularForwardForeignAndIncompatibleMappings() {
        val port = Port()
        val lib = port.lib
        val s = workflowStepFor(lib.find(SummarySkillId)!!, SkillExecutor.DEVICE)
        val p = workflowStepFor(lib.find(PendingSkillId)!!, SkillExecutor.DEVICE)
        fun issues(def: WorkflowDefinition) = validateWorkflow(def, lib, auroraId, listOf("Aurora II"), "Aurora")
        val base = WorkflowDefinition("fluxo.x", "X", auroraId, listOf(s, p))
        assertTrue(blockingIssues(issues(base)).isEmpty())
        // Futuro: briefing antes do resumo que ele lê.
        val b = workflowStepFor(lib.find(BriefingSkillId)!!, SkillExecutor.DEVICE)
        val forward = base.copy(steps = listOf(b.copy(inputs = mapOf("pedido" to WorkflowValue.Text("x"), "resumo" to WorkflowValue.Ref(s.id, "resumo"))), s))
        assertTrue(blockingIssues(issues(forward)).any { it.text.contains("depois") || it.text.contains("futura") || it.text.contains("antes") })
        // Própria etapa: circular.
        val self = base.copy(steps = listOf(s, b.copy(inputs = mapOf("pedido" to WorkflowValue.Text("x"), "resumo" to WorkflowValue.Ref(b.id, "resultado")))))
        assertTrue(blockingIssues(issues(self)).any { it.text.contains("circular", ignoreCase = true) })
        // Saída inexistente e entrada de texto recebendo saída.
        val missing = base.copy(steps = listOf(s, b.copy(inputs = mapOf("pedido" to WorkflowValue.Text("x"), "resumo" to WorkflowValue.Ref(s.id, "sugestoes")))))
        assertTrue(blockingIssues(issues(missing)).isNotEmpty())
        val textRef = base.copy(steps = listOf(s, b.copy(inputs = mapOf("pedido" to WorkflowValue.Ref(s.id, "resumo")))))
        assertTrue(blockingIssues(issues(textRef)).any { it.text.contains("texto") || it.text.contains("dados") })
        // Outro projeto.
        assertTrue(blockingIssues(issues(base.copy(projectId = aurora2Id))).isNotEmpty())
        val foreign = base.copy(steps = listOf(s.copy(inputs = mapOf("foco" to WorkflowValue.Text("comparar com Aurora II"))), p))
        assertTrue(blockingIssues(issues(foreign)).any { it.text.contains("Aurora II") })
        // Entrada obrigatória vazia.
        val noRequest = base.copy(steps = listOf(s, b))
        assertTrue(blockingIssues(issues(noRequest)).any { it.text.contains("pedido") })
        // Skill não ativada: pede ativação explícita.
        val notActive = validateWorkflow(base, SkillLibraryState(), auroraId, emptyList(), "Aurora")
        assertTrue(notActive.any { it.activate == SummarySkillId })
    }

    @Test fun editingDefinitionNeverChangesStartedRunAndRevisionGrows() = runBlocking {
        val port = Port()
        val e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        e.save(def.copy(name = "Atualização renomeada")).let { assertTrue(it.message, it is WorkflowOutcome.Ok) }
        val saved = e.definitions.find(auroraId, def.id)!!
        assertEquals(def.revision + 1, saved.revision)
        assertEquals("Preparar atualização do projeto", e.runs.first { it.id == run.id }.name)
        // Uma execução em aberto por fluxo e projeto.
        assertTrue(refused(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE)).contains("em aberto"))
        assertTrue(refused(e.remove(auroraId, def.id)).contains("em aberto"))
    }

    // ---- Interrupções e recuperação ------------------------------------------------------------------------------

    @Test fun appKilledBeforeAndAfterSendIsReconciledWithoutDuplicates() = runBlocking {
        // Antes do envio: o app morre durante a confirmação do briefing → tarefa não criada → seguro repetir.
        val port = Port()
        var e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        port.dieAfterConfirm = true
        run = ok(approve(e, run))
        port.restartSkills()
        port.dieAfterConfirm = false
        e = engine(port)
        run = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.PAUSED, run.state)
        assertEquals(WorkflowStepState.INTERRUPTED, run.steps[2].state)
        assertTrue(run.pause!!.contains("é seguro repetir"))
        val before = port.confirms
        run = ok(e.resume(run.id, auroraId, run.version))
        assertEquals("Etapas locais não foram refeitas", before, port.confirms)
        assertEquals(WorkflowRunState.APPROVAL, run.state)
        run = ok(approve(e, run))
        assertEquals(WorkflowRunState.REPLY, run.state)
        assertEquals(1, port.allTasks.count { it.request.contains("Nebulosa") && it.id == run.steps[2].taskId })

        // Depois do envio: a tarefa existe mas o registro ficou RUNNING sem taskId → reencontrada pelo texto.
        val port2 = Port()
        var e2 = engine(port2, temp.newFolder("b"))
        val def2 = saveTemplate(e2, port2, UpdateWorkflowTemplateId)
        var r2 = ok(e2.start(auroraId, def2.id, "t1", WorkflowOrigin.WORKSPACE))
        port2.dieAfterConfirm = true
        r2 = ok(approve(e2, r2))
        val sr = port2.skillRuns.first { it.id == r2.steps[2].skillRunId }
        port2.allTasks = port2.allTasks + draftDelegation(sr.outgoing, auroraId, port2.clock)
        port2.restartSkills()
        e2 = engine(port2, File(temp.root, "b"))
        r2 = e2.runs.first { it.id == r2.id }
        assertEquals(WorkflowRunState.REPLY, r2.state)
        assertNotNull(r2.steps[2].taskId)

        // Envio incerto com duas tarefas iguais → conferência humana.
        val port3 = Port()
        var e3 = engine(port3, temp.newFolder("c"))
        val def3 = saveTemplate(e3, port3, UpdateWorkflowTemplateId)
        var r3 = ok(e3.start(auroraId, def3.id, "t1", WorkflowOrigin.WORKSPACE))
        port3.dieAfterConfirm = true
        r3 = ok(approve(e3, r3))
        val out3 = port3.skillRuns.first { it.id == r3.steps[2].skillRunId }.outgoing
        val t1 = draftDelegation(out3, auroraId, port3.clock)
        port3.allTasks = port3.allTasks + t1 + draftDelegation(out3, auroraId, port3.clock)
        port3.restartSkills()
        e3 = engine(port3, File(temp.root, "c"))
        r3 = e3.runs.first { it.id == r3.id }
        assertEquals(WorkflowRunState.CHECK, r3.state)
        refused(e3.resume(r3.id, auroraId, r3.version))
        r3 = ok(e3.resolveCheck(r3.id, auroraId, r3.version, t1.id))
        assertEquals(WorkflowRunState.REPLY, r3.state)
        assertEquals(t1.id, r3.steps[2].taskId)
    }

    @Test fun localStepInterruptedIsRepeatedOnlyOnContinue() = runBlocking {
        val port = Port()
        var e = engine(port)
        val def = saveTemplate(e, port, OfflineWorkflowTemplateId)
        port.dieAfterConfirm = true
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowRunState.RUNNING, run.state)
        port.restartSkills()
        port.dieAfterConfirm = false
        e = engine(port)
        run = e.runs.first { it.id == run.id }
        assertEquals("Nada é retomado sozinho", WorkflowRunState.PAUSED, run.state)
        e.reconcile()
        assertEquals(WorkflowRunState.PAUSED, e.runs.first { it.id == run.id }.state)
        run = ok(e.resume(run.id, auroraId, e.runs.first { it.id == run.id }.version))
        assertEquals(WorkflowRunState.DONE, run.state)
        assertEquals(2, run.steps[0].attempt)
    }

    // ---- 503, 429, rede e pausa térmica ------------------------------------------------------------------------

    @Test fun providerFailuresPauseRespectWaitAndNeverSwitchProvider() = runBlocking {
        for (failure in listOf(Failure("Servidor indisponível", "servidor"), Failure("Limite", "limite", start + 60_000),
            Failure("Sem rede", "rede"), Failure("Aparelho quente", "termica"))) {
            val port = Port()
            val e = engine(port, temp.newFolder())
            val def = saveTemplate(e, port, OfflineWorkflowTemplateId)
            port.nextFailure = failure
            var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
            assertEquals(failure.kind, WorkflowRunState.PAUSED, run.state)
            assertEquals(WorkflowStepState.FAILED, run.steps[0].state)
            assertEquals(failure.kind, run.steps[0].failure)
            assertTrue(run.pause!!.contains(workflowPauseTitle(failure.kind)!!))
            assertTrue(run.pause!!.contains("Nenhum outro provedor"))
            assertEquals(1, port.confirms)
            if (failure.retryAt != null) {
                assertTrue(refused(e.resume(run.id, auroraId, run.version)).contains("aguarde"))
                assertEquals(1, port.confirms)
                port.clock = failure.retryAt + 1
            }
            run = ok(e.resume(run.id, auroraId, e.runs.first { it.id == run.id }.version))
            assertEquals(WorkflowRunState.DONE, run.state)
            assertEquals(3, port.confirms)
            assertTrue(port.skillRuns.all { it.executor == SkillExecutor.DEVICE })
        }
        assertEquals("Provedor indisponível (503)", workflowPauseTitle("servidor"))
        assertEquals("Limite de uso (429)", workflowPauseTitle("limite"))
    }

    // ---- Revogação, versão e dados alterados ---------------------------------------------------------------------

    @Test fun revocationAndVersionChangeBlockResume() = runBlocking {
        val port = Port()
        val e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        port.lib = port.lib.copy(activations = port.lib.activations + (auroraId to BuiltinSkills.filter { it.id != BriefingSkillId }.map(::activationFor)))
        assertNull("Sem alcance aprovado não há texto para aprovar", e.approval(run.id, auroraId)?.hash)
        assertTrue(refused(e.approve(run.id, auroraId, run.version, emptyMap(), emptySet(), "0".repeat(64))).contains("revogada"))
        assertTrue(port.skillRuns.none { it.executor == SkillExecutor.WEB_ASSISTED })
        // Retomada confere o alcance de novo: falha na etapa 1, revogação da etapa 2, Continuar recusado sem executar.
        val port2 = Port()
        val e2 = engine(port2, temp.newFolder("rev"))
        val def2 = saveTemplate(e2, port2, OfflineWorkflowTemplateId)
        port2.nextFailure = Failure("Servidor", "servidor")
        var r2 = ok(e2.start(auroraId, def2.id, "t1", WorkflowOrigin.WORKSPACE))
        port2.lib = port2.lib.copy(activations = port2.lib.activations + (auroraId to BuiltinSkills.filter { it.id != PendingSkillId }.map(::activationFor)))
        val confirms = port2.confirms
        assertTrue(refused(e2.resume(r2.id, auroraId, r2.version)).contains("revogada"))
        assertEquals(confirms, port2.confirms)
        // Versão nova da skill depois do início: a execução não troca de versão sozinha.
        port2.lib = port2.lib.copy(activations = port2.lib.activations + (auroraId to BuiltinSkills.map(::activationFor)))
        val frozen = e2.runs.first { it.id == r2.id }.snapshot.steps.map { it.skillVersion }
        assertEquals(def2.steps.map { it.skillVersion }, frozen)
        r2 = ok(e2.resume(r2.id, auroraId, e2.runs.first { it.id == r2.id }.version))
        assertEquals(WorkflowRunState.DONE, r2.state)
        // Outputs do fluxo não concedem permissões: a ativação continua do jeito que você deixou.
        assertNull(port.lib.activation(auroraId, BriefingSkillId))
    }

    @Test fun changedInputInvalidatesDependentsAndAsksReview() = runBlocking {
        val port = Port()
        val e = engine(port)
        val s = workflowStepFor(port.lib.find(SummarySkillId)!!, SkillExecutor.DEVICE).copy(inputs = mapOf("foco" to WorkflowValue.Text("contraste")))
        val b = workflowStepFor(port.lib.find(BriefingSkillId)!!, SkillExecutor.WEB_ASSISTED).copy(inputs = mapOf(
            "pedido" to WorkflowValue.Text("Resuma."), "resumo" to WorkflowValue.Ref(s.id, "resumo")))
        assertTrue(e.save(WorkflowDefinition("fluxo.dep", "Dependente", auroraId, listOf(s, b), created = start)) is WorkflowOutcome.Ok)
        var run = ok(e.start(auroraId, "fluxo.dep", "t1", WorkflowOrigin.WORKSPACE))
        assertEquals(WorkflowRunState.APPROVAL, run.state)
        val firstPreview = e.approval(run.id, auroraId)!!
        run = ok(e.editInput(run.id, auroraId, run.version, 0, "foco", "tipografia"))
        assertEquals(WorkflowRunState.PAUSED, run.state)
        assertEquals(WorkflowStepState.STALE, run.steps[0].state)
        val confirms = port.confirms
        run = ok(e.resume(run.id, auroraId, run.version))
        assertEquals(confirms + 1, port.confirms)
        assertEquals(WorkflowRunState.APPROVAL, run.state)
        val second = e.approval(run.id, auroraId)!!
        assertNotEquals(firstPreview.hash, second.hash)
        // Dados do projeto mudam depois da prévia: o texto aprovado não corresponde e nada é enviado.
        port.projects[auroraId] = Triple("Aurora", "Aplicativo com paleta Nebulosa e modo claro.", "Testar contraste")
        val r = e.approve(run.id, auroraId, run.version, emptyMap(), emptySet(), second.hash!!)
        assertTrue(r is WorkflowOutcome.Refused || e.runs.first { it.id == run.id }.state != WorkflowRunState.REPLY)
        assertTrue(port.allTasks.none { it.request.contains("tipografia") })
    }

    @Test fun memoryExcerptsStayOutWithoutConversationConsent() = runBlocking {
        val port = Port()
        port.consentFor = false
        val e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        val preview = e.approval(run.id, auroraId, emptyMap(), emptySet())!!
        val fontes = preview.excerpts.first { it.name == "fontes" }
        assertFalse(fontes.included)
        assertNotNull(fontes.locked)
        assertFalse(preview.outgoing!!.contains("Paleta Nebulosa · "))
    }

    // ---- Gatilho por evento --------------------------------------------------------------------------------------

    @Test fun taskCompletionOnlySuggestsOnceAndNeverSelfTriggers() = runBlocking {
        val port = Port()
        val e = engine(port)
        val def = saveTemplate(e, port, OfflineWorkflowTemplateId).copy(trigger = WorkflowTrigger.TASK_DONE, triggerActive = true)
        assertTrue(e.save(def) is WorkflowOutcome.Ok)
        val doneBefore = draftDelegation("Antiga", auroraId, 1)
        port.allTasks = port.allTasks + doneBefore
        port.reply(doneBefore.id, "ok")
        e.observeTasks(port.allTasks) // primeira leitura vira linha de base
        assertTrue(e.events.suggestions.isEmpty())
        val fresh = draftDelegation("Nova entrega", auroraId, 2)
        port.allTasks = port.allTasks + fresh
        port.reply(fresh.id, "feito")
        e.observeTasks(port.allTasks)
        e.observeTasks(port.allTasks) // entrega repetida
        assertEquals(1, e.events.suggestions.size)
        assertTrue(e.runs.isEmpty())
        // Outra tarefa no outro projeto não sugere nada aqui.
        val other = draftDelegation("Canela", aurora2Id, 3)
        port.allTasks = port.allTasks + other
        port.reply(other.id, "ok")
        e.observeTasks(port.allTasks)
        assertEquals(1, e.events.suggestions.size)
        val s = e.dismiss(e.events.suggestions.single().id)!!
        val run = ok(e.start(auroraId, def.id, null, WorkflowOrigin.EVENT, s.event))
        refused(e.start(auroraId, def.id, null, WorkflowOrigin.EVENT, s.event))
        e.observeTasks(port.allTasks)
        assertTrue(e.events.suggestions.isEmpty())
        assertEquals(WorkflowRunState.DONE, run.state)

        // Fluxo com tarefa própria: a conclusão dela não sugere o mesmo fluxo de novo.
        val update = saveTemplate(e, port, UpdateWorkflowTemplateId).copy(trigger = WorkflowTrigger.TASK_DONE, triggerActive = true)
        assertTrue(e.save(update) is WorkflowOutcome.Ok)
        var r = ok(e.start(auroraId, update.id, "t1", WorkflowOrigin.WORKSPACE))
        r = ok(approve(e, r))
        port.reply(r.steps[2].taskId!!, "resposta")
        e.reconcile()
        e.observeTasks(port.allTasks)
        assertTrue("Tarefas criadas por fluxos não disparam nenhum fluxo", e.events.suggestions.isEmpty())
    }

    // ---- Cancelamento e retorno tardio -----------------------------------------------------------------------------

    @Test fun cancelExplainsManualSendAndLateReturnDoesNotResume() = runBlocking {
        val port = Port()
        val e = engine(port)
        val def = saveTemplate(e, port, UpdateWorkflowTemplateId)
        var run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        run = ok(approve(e, run))
        run = ok(e.cancel(run.id, auroraId, run.version))
        assertEquals(WorkflowRunState.CANCELLED, run.state)
        assertTrue(run.notice!!.contains("não é desfeito"))
        assertTrue(run.notice!!.contains("1, 2"))
        port.reply(run.steps[2].taskId!!, "Resposta atrasada")
        e.reconcile()
        val after = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.CANCELLED, after.state)
        assertTrue(after.notice!!.contains("Retorno tardio"))
        e.reconcile()
        assertEquals(1, Regex("Retorno tardio").findAll(e.runs.first { it.id == run.id }.notice!!).count())
        assertTrue(port.delivered.isEmpty())
    }

    // ---- Persistência e backup -----------------------------------------------------------------------------------

    @Test fun recordsRoundTripAndRestoreDisablesTriggersWithoutRuns() = runBlocking {
        val port = Port()
        val e = engine(port)
        val def = saveTemplate(e, port, OfflineWorkflowTemplateId).copy(trigger = WorkflowTrigger.TASK_DONE, triggerActive = true)
        e.save(def)
        val run = ok(e.start(auroraId, def.id, "t1", WorkflowOrigin.WORKSPACE))
        assertEquals(run, WorkflowRun.decode(run.encode()))
        val lib = e.definitions
        assertEquals(lib, WorkflowLibraryState.decode(lib.encode()).first)

        val other = engine(Port(), temp.newFolder("restore"))
        val report = other.restore(lib, mapOf(auroraId to aurora2Id))
        assertEquals(1, report.added)
        val restored = other.definitions.definitions.single()
        assertEquals(aurora2Id, restored.projectId)
        assertFalse(restored.triggerActive)
        assertTrue(other.runs.isEmpty())
        assertTrue(other.events.suggestions.isEmpty())
    }

    @Test fun invalidStoredIdsAreRejected() {
        val bad = JsonForTest.definition("../etc", auroraId)
        assertTrue(runCatching { WorkflowDefinition.decode(bad) }.isFailure)
        assertTrue(runCatching { WorkflowDefinition.decode(JsonForTest.definition("fluxo.ok", "nao-uuid")) }.isFailure)
        assertTrue(runCatching { WorkflowDefinition.decode(JsonForTest.definition("modelo.x", auroraId)) }.isFailure)
    }

    // ---- Terminal -------------------------------------------------------------------------------------------------

    @Test fun terminalGrammarForFlows() {
        assertEquals(TerminalCommand.Flows, parseTerminalCommand("fluxos"))
        assertEquals(TerminalCommand.Flow("iniciar", "fluxo.revisao_offline"), parseTerminalCommand("fluxo iniciar fluxo.revisao_offline"))
        assertEquals(TerminalCommand.Flow("status", "4c4b0a1e"), parseTerminalCommand("fluxo status 4c4b0a1e"))
        assertEquals(TerminalCommand.Flow("retomar", "4c4b0a1e"), parseTerminalCommand("fluxo retomar 4c4b0a1e"))
        assertEquals(TerminalCommand.Flow("cancelar", "4c4b0a1e"), parseTerminalCommand("fluxo cancelar 4c4b0a1e"))
        assertTrue(runCatching { parseTerminalCommand("fluxo iniciar ../x") }.isFailure)
        assertTrue(runCatching { parseTerminalCommand("fluxo apagar x") }.isFailure)
    }

    @Test fun suggestionsOnlyPointToSavedEnabledFlows() {
        val port = Port()
        val update = instantiateTemplate(workflowTemplate(UpdateWorkflowTemplateId)!!, auroraId, port.lib, emptyList(), start)
        val offline = instantiateTemplate(workflowTemplate(OfflineWorkflowTemplateId)!!, auroraId, port.lib, emptyList(), start)
        assertEquals(update.id, suggestWorkflow("Prepare a atualização do projeto para o zEric", listOf(update, offline))?.id)
        assertEquals(offline.id, suggestWorkflow("resuma o projeto e as pendências offline", listOf(update, offline))?.id)
        assertNull(suggestWorkflow("Prepare a atualização do projeto", listOf(update.copy(enabled = false))))
        assertNull(suggestWorkflow("Olá Helena", listOf(update, offline)))
    }
}

private object JsonForTest {
    fun definition(id: String, project: String) = org.json.JSONObject().put("id", id).put("name", "X").put("project", project)
        .put("steps", org.json.JSONArray().put(org.json.JSONObject().put("id", "4c4b0a1e-0000-4000-8000-000000000001")
            .put("skill", SummarySkillId).put("version", "1.0.0").put("executor", "aparelho")))
}
