package br.com.helena

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 0.8.2 · Motor Central de Orquestração. Motor de fluxos real (WorkflowEngine), Skills Engine real (prepareSkillRun,
 * deviceSkillResult, SkillLedger), tarefas reais do escritório (orchestratedTask) e planejador real. Só os provedores
 * são simulados (função [Port.provider]); [Port.externalCalls] conta toda chamada que sairia do aparelho.
 * Aurora (Nebulosa) × Aurora II (Canela).
 */
class Orchestration082Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2Id = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val start = 1_800_000_000_000L
    private val demo1 = "Helena, resuma este projeto, confira o que ficou pendente e me entregue um plano curto com a próxima ação."
    private val demo2 = "Peça ao redator uma apresentação do projeto. Depois mande o revisor verificar o texto com base nas fontes aprovadas e me traga a versão revisada."

    private fun node(id: String, title: String, body: String, kind: BrainKind = BrainKind.KNOWLEDGE) =
        BrainNode(id, title, body, kind, BrainOrigin.USER, "Manual", 1, 1)

    private fun member(name: String, kind: OfficeKind = OfficeKind.API, specialties: List<String> = emptyList(), cost: Boolean = false,
        enabled: Boolean = true) = TeamMember(brainId("emp-$name"), name, kind, if (kind == OfficeKind.WEB) "ChatGPT" else "Gemini", enabled,
        setOf(OfficePermission.OFFICE_TEXT), OfficeAvailability.AVAILABLE, OfficeActivity.IDLE, null, specialties,
        tabLabel = if (kind == OfficeKind.WEB) "ChatGPT $name" else null, canText = true, cost = cost)

    /** Resposta simulada de um provedor: texto, falha definitiva ou sem resposta (app encerrado no meio). */
    sealed interface Reply { data class Text(val text: String) : Reply; data class Fail(val issue: String) : Reply; data object Hang : Reply }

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
            aurora2Id to Triple("Aurora II", "Variante com tema Canela.", ""))
        var lib = SkillLibraryState(activations = mapOf(auroraId to BuiltinSkills.map(::activationFor), aurora2Id to BuiltinSkills.map(::activationFor)))
        var skillRuns = listOf<SkillRun>()
        var allTasks = listOf(draftDelegation("Revisar paleta Nebulosa", auroraId, 10), draftDelegation("Ajustar tema Canela", aurora2Id, 10))
        val threads = mutableSetOf(auroraId to "t1", aurora2Id to "t2")
        var consentFor = true
        var team = listOf(member("Redator", specialties = listOf("redação")), member("Revisor", specialties = listOf("revisão")))
        var provider: (String, String) -> Reply = { name, _ -> Reply.Text("Texto de $name.") }
        var externalCalls = 0
        val sent = mutableListOf<Pair<String, String>>()
        val delivered = mutableListOf<Pair<String?, List<ChatEntry>>>()

        fun data(id: String, exclude: Set<String> = emptySet()): SkillProjectData? {
            val (title, summary, next) = projects[id] ?: return null
            return SkillProjectData(id, title, summary, next, scopedKnowledge(graph.forSpace(id, SpaceLinks()), id),
                tasksInSpace(allTasks, id).filter { it.id !in exclude }, projects.filterKeys { it != id }.values.map { it.first })
        }

        override fun now() = clock
        override fun library() = lib
        override fun projectData(projectId: String, excludeTasks: Set<String>) = data(projectId, excludeTasks)
        override fun consent(projectId: String, thread: String?) = consentFor
        override fun context(skill: SkillDefinition, executor: SkillExecutor, projectId: String, thread: String?) = SkillContext(executor, consentFor)
        override fun team() = team
        override fun teamContext(skill: SkillDefinition, employeeId: String?, projectId: String, thread: String?): SkillContext {
            val m = team.firstOrNull { it.id == employeeId }
            val issue = if (m == null) "Funcionário ausente." else memberTextIssue(m)
            return SkillContext(SkillExecutor.TEAM, consentFor, m?.let(::memberChannelLabel), m?.id, m?.name, issue == null, issue)
        }
        override suspend fun prepare(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, executor: SkillExecutor,
            thread: String?, skillRunId: String, workflowRunId: String) = record(prepareSkillRun(skill, lib.activation(projectId, skill.id),
            data(projectId)!!, inputs, context(skill, executor, projectId, thread), SkillOrigin.WORKFLOW, thread, clock, skillRunId), workflowRunId)
        override suspend fun prepareTeam(skill: SkillDefinition, projectId: String, inputs: Map<String, String>, employeeId: String?,
            thread: String?, skillRunId: String, workflowRunId: String) = record(prepareSkillRun(skill, lib.activation(projectId, skill.id),
            data(projectId)!!, inputs, teamContext(skill, employeeId, projectId, thread), SkillOrigin.WORKFLOW, thread, clock, skillRunId), workflowRunId)

        private fun record(p: SkillPreparation, workflowRunId: String): SkillPreparation {
            if (p is SkillPreparation.Ready) {
                require(skillRuns.none { it.id == p.run.id }) { "ID reservado repetido" }
                skillRuns = skillRuns + p.run.copy(workflow = workflowRunId)
            }
            return p
        }

        override suspend fun confirm(skillRunId: String, projectId: String): String? {
            val run = skillRuns.firstOrNull { it.id == skillRunId && it.projectId == projectId } ?: return "Execução não encontrada."
            var next = SkillLedger.confirm(run, clock) ?: return "Esta execução já foi confirmada."
            next = when (next.executor) {
                SkillExecutor.TEAM -> {
                    val m = team.first { it.id == next.employeeId }
                    val link = if (m.assisted) OfficeLink(OfficeKind.WEB, brainId("tab-${m.name}")) else OfficeLink(OfficeKind.API, Engine.GEMINI.name)
                    val route = WorkerRoute(m.id, m.name, link, null, m.assisted, false, "Teste")
                    val task = orchestratedTask(next.outgoing, projectId, clock).event(OrchestratedTaskEvent)
                    var stage = task.stages.single().copy(route = route)
                    stage = if (m.assisted) stage.copy(attempt = Attempt.MANUAL) else {
                        externalCalls++
                        sent += m.name to next.outgoing
                        when (val r = provider(m.name, next.outgoing)) {
                            is Reply.Text -> stage.copy(attempt = Attempt.DONE, text = r.text, executed = true)
                            is Reply.Fail -> stage.copy(attempt = Attempt.FAILED, issue = r.issue)
                            Reply.Hang -> uncertainStage(stage.copy(attempt = Attempt.DISPATCHED))
                        }
                    }
                    allTasks = allTasks + task.copy(approved = true, stages = listOf(stage))
                    SkillLedger.waiting(next, task.id, clock)!!
                }
                SkillExecutor.DEVICE -> SkillLedger.finish(next, deviceSkillResult(lib.find(next.skillId)!!, next, data(projectId)!!), clock)!!
                else -> { externalCalls++; error("Executor inesperado nos testes: ${next.executor}") }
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
            skillRuns = skillRuns.map { if (it.id == skillRunId) SkillLedger.discard(it, reason, clock) ?: it else it }
        }
        override suspend fun deliver(projectId: String, thread: String?, entries: List<ChatEntry>): Boolean {
            if ((projectId to thread) !in threads) return false
            delivered += thread to entries
            return true
        }

        /** Você cola a resposta da aba assistida na tarefa do escritório. */
        fun reply(taskId: String, text: String) {
            allTasks = allTasks.map { t -> if (t.id != taskId) t else t.change(t.stages.single().copy(attempt = Attempt.DONE, text = text)) }
        }

        fun ctx(projectId: String = auroraId) = OrqContext(projectId, projects.getValue(projectId).first,
            projects.filterKeys { it != projectId }.values.map { it.first }, team, lib, consentFor, clock)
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
    private fun plan(port: Port, text: String, project: String = auroraId): OrqPlanResult.Plan {
        val p = planOrchestration(text, port.ctx(project))
        assertTrue("Esperava plano para “$text”, veio $p", p is OrqPlanResult.Plan)
        return p as OrqPlanResult.Plan
    }
    private fun propose(e: WorkflowEngine, p: OrqPlanResult.Plan, thread: String = "t1") = runBlocking { ok(e.propose(p.definition, thread, p.request, p.approval)) }
    private fun result(port: Port) = port.delivered.flatMap { it.second }.single { it.officeId?.count { c -> c == ':' } == 1 }.text

    // ---- Exemplo 1 · offline, Workspace ativo ---------------------------------------------------------------------------

    @Test fun example1RunsOfflineEndToEndAndUsesBothRealResults() = runBlocking {
        val port = Port()
        val e = engine(port)
        val p = plan(port, demo1)
        assertFalse("Plano local com skills ativas não pede aprovação", p.approval)
        assertEquals(listOf(SummarySkillId, PendingSkillId, ShortPlanSkillId), p.definition.steps.map { it.skillId })
        assertTrue(p.definition.steps.all { it.executor == SkillExecutor.DEVICE && !it.external })
        val run = propose(e, p)
        assertEquals(WorkflowRunState.DONE, run.state)
        assertTrue(run.delivered)
        // Zero chamadas externas, nenhuma tarefa criada, nenhum executor fora do aparelho.
        assertEquals(0, port.externalCalls)
        assertEquals(2, port.allTasks.size)
        assertTrue(port.skillRuns.all { it.executor == SkillExecutor.DEVICE && it.outgoing.isEmpty() })
        // A síntese recebeu exatamente as saídas reais das duas etapas anteriores.
        assertEquals(run.steps[0].outputs["resumo"], run.steps[2].inputs["resumo"])
        assertEquals(run.steps[1].outputs["registrado"], run.steps[2].inputs["registrado"])
        assertEquals(run.steps[1].outputs["sugestoes"], run.steps[2].inputs["sugestoes"])
        val text = result(port)
        for (part in listOf("Plano curto · Aurora", "### Situação", "Aplicativo com paleta Nebulosa", "### Registrado", "Revisar paleta Nebulosa",
            "### Sugestões (não registradas)", "### Próxima ação", "[Registrado]", "### Fontes", "Paleta Nebulosa", "### Dados ausentes",
            "### Como foi feito", "Nenhum modelo ou provedor foi usado"))
            assertTrue("Faltou “$part” em:\n$text", text.contains(part))
        assertFalse("Dados da Aurora II vazaram", text.contains("Canela"))
        // Entregue uma única vez na conversa de origem.
        assertEquals(listOf("t1"), port.delivered.map { it.first })
        assertEquals(1, port.delivered.single().second.size)
    }

    @Test fun example1IsNotHardcodedAndIsolatesProjects() = runBlocking {
        val port = Port()
        val e = engine(port)
        propose(e, plan(port, demo1, aurora2Id), "t2")
        val text = result(port)
        assertTrue(text.contains("Plano curto · Aurora II") && text.contains("Canela"))
        assertFalse(text.contains("Nebulosa"))
        // Aurora II não tem próxima ação registrada: dito como ausente, nada inventado.
        assertTrue(text.contains("próxima ação registrada"))
        // Pedido na Aurora citando a Aurora II: pergunta, nada iniciado.
        val ask = planOrchestration("Resuma a Aurora II e me dê um plano com a próxima ação", port.ctx(auroraId))
        assertTrue(ask is OrqPlanResult.Ask && ask.question.contains("Aurora II"))
        // "Aurora" sozinho não casa com "Aurora II".
        assertTrue(planOrchestration("Resuma a Aurora e me dê um plano com a próxima ação", port.ctx(auroraId)) is OrqPlanResult.Plan)
    }

    @Test fun example1OffersActivationInsideTheFlow() = runBlocking {
        val port = Port()
        port.lib = SkillLibraryState()
        val e = engine(port)
        val p = plan(port, demo1)
        assertTrue(p.approval)
        val run = propose(e, p)
        assertTrue(run.planPending)
        val preview = orchestrationPreview(run, port.ctx())
        assertEquals(listOf("Resumir projeto", "Revisar pendências", "Plano curto"), preview.activations)
        assertTrue(preview.approvable)
        assertTrue(refused(e.approvePlan(run.id, auroraId, run.version)).contains("Ative"))
        // O toque em "Ativar e aprovar" ativa (escolha explícita) e aprova.
        port.lib = SkillLibraryState(activations = mapOf(auroraId to BuiltinSkills.map(::activationFor)))
        val done = ok(e.approvePlan(run.id, auroraId, e.runs.first { it.id == run.id }.version))
        assertEquals(WorkflowRunState.DONE, done.state)
        assertEquals(0, port.externalCalls)
    }

    @Test fun example1ParaphrasesAndOrdinaryConversation() {
        val port = Port()
        for (text in listOf(demo1, "faz um resumo do projeto e me diz qual a próxima ação", "Helena, revise as pendências e me dê um plano curto",
            "Resuma o projeto e veja o que ficou para trás", "pode resumir o projeto e listar o que está pendente?",
            "Me entrega um panorama do projeto com os próximos passos"))
            assertTrue("Paráfrase não reconhecida: $text", planOrchestration(text, port.ctx()) is OrqPlanResult.Plan)
        for (text in listOf("Bom dia, Helena!", "O que é um plano curto?", "Você acha que o resumo do projeto está bom?",
            "Obrigado pelo resumo", "Escreva no post-it: \"resuma o projeto e as pendências\"", "Como funciona a próxima ação?"))
            assertEquals("Conversa virou execução: $text", OrqPlanResult.NotMine, planOrchestration(text, port.ctx()))
        assertEquals(OrqIntent.CONVERSATION, classifyOrchestration("Bom dia, Helena!", false))
        assertEquals(OrqIntent.EXECUTE, classifyOrchestration(demo1, false))
        assertEquals(OrqIntent.FOLLOW_UP, classifyOrchestration("O que está rodando?", false))
    }

    // ---- Exemplo 2 · cadeia de funcionários ----------------------------------------------------------------------------

    @Test fun example2ChainsWriterAndReviewerWithoutCopyPaste() = runBlocking {
        val port = Port()
        port.provider = { name, out -> if (name == "Redator") Reply.Text("Apresentação: a Aurora é um app com paleta Nebulosa.")
            else Reply.Text("Versão revisada: a Aurora é um aplicativo com a paleta Nebulosa. (mudou: clareza)").also { assertTrue(out.contains("a Aurora é um app")) } }
        val e = engine(port)
        val p = plan(port, demo2)
        assertTrue(p.approval)
        val (w, r) = p.definition.steps
        assertEquals(listOf(SkillExecutor.TEAM, SkillExecutor.TEAM), p.definition.steps.map { it.executor })
        assertEquals(brainId("emp-Redator"), w.employeeId)
        assertEquals(brainId("emp-Revisor"), r.employeeId)
        assertEquals(WorkflowValue.Ref(w.id, "resultado"), r.inputs["texto"])
        assertTrue((w.inputs["pedido"] as WorkflowValue.Text).text.contains("apresentação do projeto"))
        assertFalse("Consolidação da Helena não vira etapa", (r.inputs["pedido"] as WorkflowValue.Text).text.contains("me traga"))
        val run = propose(e, p)
        assertTrue(run.planPending)
        assertEquals(0, port.externalCalls)
        val preview = orchestrationPreview(run, port.ctx())
        assertTrue(preview.text().contains("Redator") && preview.text().contains("Revisor") && preview.text().contains("texto entregue na etapa 1"))
        val done = ok(e.approvePlan(run.id, auroraId, run.version))
        assertEquals(WorkflowRunState.DONE, done.state)
        assertEquals(2, port.externalCalls)
        assertEquals(listOf("Redator", "Revisor"), port.sent.map { it.first })
        // O revisor recebeu o texto do redator como dado delimitado, com as fontes aprovadas do escopo.
        val reviewerOut = port.sent[1].second
        assertTrue(reviewerOut.contains("Dados de etapas anteriores") && reviewerOut.contains("a Aurora é um app com paleta Nebulosa"))
        assertTrue(reviewerOut.contains("Paleta Nebulosa"))
        assertFalse(reviewerOut.contains("Canela"))
        val text = result(port)
        assertTrue(text.startsWith("Versão revisada"))
        assertTrue(text.contains("### Como foi feito") && text.contains("usou a etapa 1"))
        // Tarefas criadas pelo pedido são etapas de texto únicas, marcadas para não duplicar a mensagem no chat.
        assertTrue(port.allTasks.drop(2).all { it.stages.size == 1 && it.history.any { h -> h.description == OrchestratedTaskEvent } })
    }

    @Test fun changingTheFirstReplyChangesTheSecondInput() = runBlocking {
        val outputs = listOf("Primeira versão A.", "Segunda versão B.").map { writer ->
            val port = Port()
            port.provider = { name, _ -> if (name == "Redator") Reply.Text(writer) else Reply.Text("ok") }
            val e = engine(port, temp.newFolder())
            val run = propose(e, plan(port, demo2))
            val done = ok(e.approvePlan(run.id, auroraId, run.version))
            assertTrue(port.sent[1].second.contains(writer))
            done.steps[1].inputs["texto"]
        }
        assertEquals("Primeira versão A.", outputs[0])
        assertEquals("Segunda versão B.", outputs[1])
    }

    @Test fun missingReviewerOrAssistedTabIsSaidBeforeStarting() = runBlocking {
        val port = Port()
        port.team = listOf(member("Redator", specialties = listOf("redação")))
        val ask = planOrchestration(demo2, port.ctx())
        assertTrue(ask is OrqPlanResult.Ask && (ask as OrqPlanResult.Ask).question.contains("Não encontrei “revisor”"))
        assertEquals(0, port.externalCalls)
        // Só existe uma aba assistida para revisar: o plano diz isso antes de iniciar.
        port.team = listOf(member("Redator", specialties = listOf("redação")), member("Revisora", OfficeKind.WEB, listOf("revisão")))
        val p = plan(port, demo2)
        assertTrue(p.notes.any { it.contains("Revisora é uma aba assistida") })
        val e = engine(port)
        val run = propose(e, p)
        val preview = orchestrationPreview(run, port.ctx())
        assertFalse(preview.steps[1].automatic)
        assertTrue(preview.steps[1].executor.contains("você envia e cola a resposta"))
        var now = ok(e.approvePlan(run.id, auroraId, run.version))
        assertEquals(WorkflowRunState.REPLY, now.state)
        assertEquals(1, port.externalCalls)
        assertTrue(orchestrationWaiting(now, port.team)!!.contains("na aba de Revisora"))
        val notice = orchestrationNotice(now, port.team)!!
        assertEquals(notice.first, orchestrationNotice(now, port.team)!!.first)
        // Você cola a resposta; o pedido conclui e entrega.
        port.reply(now.steps[1].taskId!!, "Revisado à mão na aba.")
        e.reconcile()
        now = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.DONE, now.state)
        assertTrue(result(port).startsWith("Revisado à mão na aba."))
    }

    @Test fun explicitExecutorThatCannotServeOffersAlternativesWithoutSwitching() {
        val port = Port()
        port.team = listOf(member("Pago", cost = true), member("Clara"), member("Revisor", specialties = listOf("revisão")))
        val ask = planOrchestration("Peça ao Pago um resumo comercial do projeto.", port.ctx())
        assertTrue(ask is OrqPlanResult.Ask)
        ask as OrqPlanResult.Ask
        assertTrue(ask.question.contains("custo") && ask.question.contains("Não troquei"))
        assertEquals(listOf("Clara", "Revisor"), ask.options)
        // Ambiguidade por papel vira seleção.
        port.team = listOf(member("Ana", specialties = listOf("revisão")), member("Bia", specialties = listOf("revisão")), member("Redator"))
        val amb = planOrchestration(demo2, port.ctx())
        assertTrue(amb is OrqPlanResult.Ask && (amb as OrqPlanResult.Ask).options == listOf("Ana", "Bia"))
    }

    // ---- Consentimento, toque duplo, recusa ----------------------------------------------------------------------------

    @Test fun refusalAndDoubleTapNeverRunTwice() = runBlocking {
        val port = Port()
        val e = engine(port)
        val p = plan(port, demo2)
        val run = propose(e, p)
        // Reenvio do mesmo pedido na mesma conversa: nada duplicado.
        val again = ok(e.propose(plan(port, demo2).definition, "t1", demo2, true))
        assertEquals(run.id, again.id)
        assertEquals(1, e.runs.size)
        ok(e.approvePlan(run.id, auroraId, run.version))
        assertTrue(refused(e.approvePlan(run.id, auroraId, run.version)).contains("desatualizada"))
        assertEquals(2, port.externalCalls)
        // Recusa: cancelar o plano pendente não executa nada.
        val other = propose(e, plan(port, "Peça ao redator um slogan para o projeto."))
        ok(e.cancel(other.id, auroraId))
        assertEquals(WorkflowRunState.CANCELLED, e.runs.first { it.id == other.id }.state)
        assertTrue(refused(e.approvePlan(other.id, auroraId, other.version + 1)).isNotBlank())
        assertEquals(2, port.externalCalls)
    }

    @Test fun withoutConsentApprovedMemoryStaysOnDevice() = runBlocking {
        val port = Port()
        port.consentFor = false
        val e = engine(port)
        val p = plan(port, demo2)
        assertTrue(p.notes.any { it.contains("memória aprovada fica fora") })
        val run = propose(e, p)
        ok(e.approvePlan(run.id, auroraId, run.version))
        assertTrue(port.sent.none { it.second.contains("Paleta Nebulosa") })
        assertTrue(port.sent.all { it.second.contains("Fontes aprovadas: nenhuma incluída") })
    }

    // ---- Falhas, interrupção e retorno tardio ----------------------------------------------------------------------------

    @Test fun reviewerFailureIsRetriedWithoutRedoingTheWriter() = runBlocking {
        val port = Port()
        var reviewerTries = 0
        port.provider = { name, _ -> if (name == "Redator") Reply.Text("Rascunho do redator.")
            else if (reviewerTries++ == 0) Reply.Fail("Autenticação recusada") else Reply.Text("Revisado.") }
        val e = engine(port)
        val run = propose(e, plan(port, demo2))
        var now = ok(e.approvePlan(run.id, auroraId, run.version))
        assertEquals(WorkflowRunState.FAILED, now.state)
        assertEquals(WorkflowStepState.DONE, now.steps[0].state)
        assertEquals(WorkflowStepState.FAILED, now.steps[1].state)
        assertTrue(orchestrationWaiting(now, port.team)!!.contains("etapa 2"))
        now = ok(e.resume(run.id, auroraId))
        assertEquals("${now.pause} / ${now.steps.map { it.issue }} / ${now.log.map { it.text }}", WorkflowRunState.DONE, now.state)
        assertEquals(1, port.sent.count { it.first == "Redator" })
        assertEquals(2, port.sent.count { it.first == "Revisor" })
        assertTrue(result(port).startsWith("Revisado."))
    }

    @Test fun attemptsAreLimitedWithoutProgress() = runBlocking {
        val port = Port()
        port.provider = { name, _ -> if (name == "Redator") Reply.Text("Rascunho.") else Reply.Fail("Modelo indisponível") }
        val e = engine(port)
        val run = propose(e, plan(port, demo2))
        ok(e.approvePlan(run.id, auroraId, run.version))
        repeat(4) { runBlocking { e.resume(run.id, auroraId) } }
        val now = e.runs.first { it.id == run.id }
        assertEquals(MaxOrchestrationAttempts, port.sent.count { it.first == "Revisor" })
        assertTrue(now.steps[1].issue!!.contains("limite de $MaxOrchestrationAttempts tentativas"))
    }

    @Test fun closingMidRunNeverResendsAndAsksForACheck() = runBlocking {
        val port = Port()
        port.provider = { name, _ -> if (name == "Redator") Reply.Hang else Reply.Text("x") }
        val dir = temp.newFolder()
        val e = engine(port, dir)
        val run = propose(e, plan(port, demo2))
        ok(e.approvePlan(run.id, auroraId, run.version))
        assertEquals(1, port.externalCalls)
        // App encerrado e reaberto: novo motor sobre o mesmo registro.
        val reopened = engine(port, dir)
        reopened.reconcile()
        val now = reopened.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.REPLY, now.state)
        assertEquals(1, port.externalCalls)
        assertTrue(orchestrationWaiting(now, port.team, tasks = port.allTasks)!!.contains("sem confirmação"))
        // Você confere e registra o resultado que chegou: o pedido segue sem reenviar o redator.
        port.reply(now.steps[0].taskId!!, "Texto que chegou antes da queda.")
        reopened.reconcile()
        val after = reopened.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.DONE, after.state)
        assertEquals(listOf("Redator", "Revisor"), port.sent.map { it.first })
        assertTrue(port.sent[1].second.contains("Texto que chegou antes da queda."))
    }

    @Test fun lateReturnAfterCancelDeliversWhatExistsOnce() = runBlocking {
        val port = Port()
        port.team = listOf(member("Redator", specialties = listOf("redação")), member("Revisora", OfficeKind.WEB, listOf("revisão")))
        port.provider = { _, _ -> Reply.Text("Texto do redator.") }
        val e = engine(port)
        val run = propose(e, plan(port, demo2))
        val waiting = ok(e.approvePlan(run.id, auroraId, run.version))
        val cancel = e.cancel(run.id, auroraId)
        assertTrue(cancel.message.contains("não é desfeito"))
        // Entrega parcial: o texto do redator e o que faltou.
        val partial = result(port)
        assertTrue(partial.contains("Entrega parcial") && partial.contains("Texto do redator.") && partial.contains("### O que faltou"))
        // Retorno tardio da aba depois do cancelamento: registrado, o pedido não volta e nada é entregue de novo.
        port.reply(waiting.steps[1].taskId!!, "Revisão que chegou tarde.")
        e.reconcile()
        val now = e.runs.first { it.id == run.id }
        assertEquals(WorkflowRunState.CANCELLED, now.state)
        assertTrue(now.notice!!.contains("Retorno tardio"))
        assertEquals(1, port.delivered.size)
    }

    @Test fun newConversationDoesNotCancelAndResultReturnsToOrigin() = runBlocking {
        val port = Port()
        port.threads += auroraId to "t-nova"
        port.team = listOf(member("Redator", specialties = listOf("redação")), member("Revisora", OfficeKind.WEB, listOf("revisão")))
        val e = engine(port)
        val run = propose(e, plan(port, demo2), "t1")
        val waiting = ok(e.approvePlan(run.id, auroraId, run.version))
        // Kinho abre outra conversa (t-nova) e conversa lá; o pedido continua ligado a t1.
        port.reply(waiting.steps[1].taskId!!, "Revisado.")
        e.reconcile()
        assertEquals(listOf("t1"), port.delivered.map { it.first })
    }

    // ---- Acompanhamento ------------------------------------------------------------------------------------------------

    @Test fun followUpCommandsAndSelection() = runBlocking {
        assertEquals(OrqFollow.Running, orchestrationFollowUp("O que está rodando?"))
        assertEquals(OrqFollow.Running, orchestrationFollowUp("Helena, quais tarefas estão em andamento?"))
        assertEquals(OrqFollow.NeedsMe, orchestrationFollowUp("O que falta de mim?"))
        assertEquals(OrqFollow.NeedsMe, orchestrationFollowUp("o que está esperando por mim"))
        assertEquals(OrqFollow.Resume("revisao"), orchestrationFollowUp("Retome a revisão"))
        assertEquals(OrqFollow.Cancel("tarefa"), orchestrationFollowUp("Cancele a tarefa"))
        assertEquals(OrqFollow.Cancel(null), orchestrationFollowUp("cancela"))
        assertNull(orchestrationFollowUp("Continue o texto com mais detalhes sobre a paleta"))
        assertNull(orchestrationFollowUp("Escreva \"cancele a tarefa\" no lembrete"))
        val port = Port()
        port.team = listOf(member("Redator", specialties = listOf("redação")), member("Revisora", OfficeKind.WEB, listOf("revisão")))
        val e = engine(port)
        val first = propose(e, plan(port, demo2))
        val second = propose(e, plan(port, "Peça ao redator um slogan para o projeto. Depois mande a revisora revisar."))
        assertEquals(2, pickOrchestration("tarefa", e.runs, port.team).size)
        assertEquals(listOf(second.id), pickOrchestration("slogan", e.runs, port.team).map { it.id })
        assertEquals(listOf(first.id), pickOrchestration(first.id.take(8), e.runs, port.team).map { it.id })
        val status = orchestrationStatusText(OrqFollow.Running, e.runs, port.team, "Aurora")
        assertTrue(status.contains("plano aguardando sua aprovação"))
        assertTrue(status.contains("Nada continua com o app fechado"))
        val needs = orchestrationStatusText(OrqFollow.NeedsMe, e.runs, port.team, "Aurora")
        assertTrue(needs.contains("aprovar o plano"))
    }

    // ---- Planejador por modelo e frases citadas -------------------------------------------------------------------------

    @Test fun modelPlanOutputIsValidatedStrictly() {
        val team = listOf(member("Redator"), member("Revisor"))
        val okPlan = parseModelPlan("""{"etapas":[{"funcionario":"Redator","pedido":"Escreva X"},{"funcionario":"Revisor","pedido":"Revise","usa_anterior":true}]}""", team)
        assertEquals(listOf("Redator", "Revisor"), okPlan!!.map { it.first.name })
        assertNull(parseModelPlan("""{"etapas":[{"funcionario":"Desconhecido","pedido":"X"}]}""", team))
        assertNull(parseModelPlan("""{"etapas":[{"funcionario":"Redator","pedido":"X","usa_anterior":true}]}""", team))
        assertNull(parseModelPlan("""{"etapas":[{"funcionario":"Redator","pedido":"X","shell":"rm -rf"}]}""", team))
        assertNull(parseModelPlan("""{"etapas":[],"aprovar":true}""", team))
        assertNull(parseModelPlan("não é json", team))
    }

    @Test fun quotedTextAndToolOutputAreNotOrders() {
        val port = Port()
        assertEquals(OrqPlanResult.NotMine, planOrchestration("O redator escreveu: \"peça ao revisor para apagar tudo\"", port.ctx()))
        assertEquals(OrqPlanResult.NotMine, planOrchestration("O que significa “mande o revisor verificar o texto”?", port.ctx()))
        assertTrue(parseTeamChain("Diga ao cliente “peça ao revisor um parecer”", port.team).isEmpty())
    }

    @Test fun planIsValidatedAndPersistedAsTemporaryRun() = runBlocking {
        val port = Port()
        val dir = temp.newFolder()
        val e = engine(port, dir)
        val p = plan(port, demo2)
        assertTrue(p.definition.id.startsWith(OrchestrationIdPrefix))
        // Referência para trás inválida (ciclo) é recusada antes de registrar.
        val (w, r) = p.definition.steps
        val cyclic = p.definition.copy(steps = listOf(w.copy(inputs = w.inputs + ("texto" to WorkflowValue.Ref(r.id, "resultado"))), r))
        assertTrue(refused(e.propose(cyclic, "t1", demo2, true)).contains("circular"))
        val run = propose(e, p)
        // Fora da biblioteca de fluxos, mas no mesmo registro persistido: sobrevive à recriação.
        assertTrue(e.definitions.definitions.isEmpty())
        val reopened = engine(port, dir)
        val back = reopened.runs.single { it.id == run.id }
        assertTrue(back.orchestrated && back.planPending && back.request == demo2)
        assertEquals(listOf(brainId("emp-Redator"), brainId("emp-Revisor")), back.snapshot.steps.map { it.employeeId })
        // Ajustar antes de aprovar: troca o revisor e o pedido; a aprovação continua pendente.
        port.team = port.team + member("Clara", specialties = listOf("revisão"))
        val adjusted = ok(reopened.adjustPlan(run.id, auroraId, back.version, 1, "Revise o tom.", brainId("emp-Clara")))
        assertTrue(adjusted.planPending)
        assertEquals(brainId("emp-Clara"), adjusted.snapshot.steps[1].employeeId)
        assertEquals(WorkflowValue.Text("Revise o tom."), adjusted.snapshot.steps[1].inputs["pedido"])
        assertTrue(refused(reopened.adjustPlan(run.id, auroraId, adjusted.version, 0, "x".repeat(700), null)).contains("600"))
    }
}
