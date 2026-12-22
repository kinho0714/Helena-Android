package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 0.7.7 · Terminal do Workspace. Aurora (Nebulosa) × Aurora II (Canela), gramática, autorização, escopo por ID,
 * troca durante a confirmação, retorno tardio, toque duplo, processo recriado, zEric 1/1, 503, 429 e pausa térmica.
 * Provedores simulados: nenhuma API real é chamada.
 */
class Terminal077Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2Id = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val now = 1_800_000_000_000L

    private fun node(id: String, title: String, body: String, kind: BrainKind = BrainKind.KNOWLEDGE, source: String = "Manual") =
        BrainNode(id, title, body, kind, BrainOrigin.USER, source, 1, 1)

    /** Mundo simulado com o grafo real. runs() e tasks() devolvem TUDO de propósito: a sessão precisa filtrar. */
    private inner class World : TerminalWorld {
        val a = node(brainProjectId(auroraId), "Aurora", "", BrainKind.PROJECT)
        val b = node(brainProjectId(aurora2Id), "Aurora II", "", BrainKind.PROJECT)
        val na = node(brainId("nebulosa"), "Paleta Nebulosa", "A interface da Aurora usa a paleta Nebulosa.")
        val nb = node(brainId("canela"), "Tema Canela", "Aurora II adota o tema Canela.")
        val da = node(brainId("doc-a"), "briefing-aurora.md", "Documento da Aurora", BrainKind.DOCUMENT, "Documento briefing-aurora.md")
        val db = node(brainId("doc-b"), "briefing-canela.md", "Documento da Aurora II", BrainKind.DOCUMENT, "Documento briefing-canela.md")
        val graph = BrainGraph(listOf(a, b, na, nb, da, db), listOf(
            BrainEdge(brainId("e1"), a.id, na.id, "usa", "Manual", false, 1),
            BrainEdge(brainId("e2"), b.id, nb.id, "usa", "Manual", false, 1),
            BrainEdge(brainId("e3"), a.id, da.id, "contém", "Manual", false, 1),
            BrainEdge(brainId("e4"), b.id, db.id, "contém", "Manual", false, 1)))
        val projects = mutableMapOf(
            auroraId to Triple("Aurora", "Aplicativo com paleta Nebulosa.", "Testar contraste"),
            aurora2Id to Triple("Aurora II", "Variante com tema Canela.", "Publicar teste"))
        var library = SkillLibraryState(activations = mapOf(
            auroraId to BuiltinSkills.map(::activationFor), aurora2Id to BuiltinSkills.map(::activationFor)))
        var runs = listOf<SkillRun>()
        var tasks = listOf(draftDelegation("Revisar paleta Nebulosa", auroraId, 10), draftDelegation("Ajustar tema Canela", aurora2Id, 10))
        var reads = 0

        fun scoped(id: String) = graph.forSpace(id, SpaceLinks())
        fun data(id: String): SkillProjectData {
            val (title, summary, next) = projects.getValue(id)
            return SkillProjectData(id, title, summary, next, scopedKnowledge(scoped(id), id), tasksInSpace(tasks, id),
                projects.filterKeys { it != id }.values.map { it.first })
        }

        override fun project(projectId: String): TerminalProjectView? {
            reads++
            val (title, summary, next) = projects[projectId] ?: return null
            val nodes = scoped(projectId).nodes.filter { it.id != brainProjectId(projectId) }
            return TerminalProjectView(projectId, title, summary, next, nodes.count { it.kind == BrainKind.DOCUMENT }, nodes.count { it.kind != BrainKind.DOCUMENT })
        }
        override fun files(projectId: String): List<TerminalFile> { reads++
            return scoped(projectId).nodes.filter { it.kind == BrainKind.DOCUMENT }.map { TerminalFile(it.id, it.title, it.source) } }
        override fun memory(projectId: String, term: String): MemoryRecall { reads++
            return recallMemory(scoped(projectId), term, brainProjectId(projectId)) }
        override fun skills(projectId: String) = library.all.map { s ->
            val act = library.activation(projectId, s.id)
            TerminalSkillView(s, act?.covers(s) == true, act != null && act.enabled && act.covers(s).not())
        }
        override fun runs(projectId: String) = runs
        override fun tasks(projectId: String) = tasks
        override fun ownsNode(projectId: String, nodeId: String) =
            projects.containsKey(projectId) && scoped(projectId).nodes.any { it.id == nodeId && it.id != brainProjectId(projectId) }

        /** O que o SkillRunner faz na preparação, com os dados deste mundo. */
        fun prepare(effect: TerminalEffect.Prepare, id: String, thread: String? = "t1", consent: Boolean = false): SkillPreparation {
            val skill = library.find(effect.skillId)!!
            val ctx = when (effect.executor) {
                SkillExecutor.WEB_ASSISTED -> SkillContext(effect.executor, consent, employeeId = brainId("zeric"), employeeName = "zEric")
                else -> SkillContext(effect.executor, consent)
            }
            return prepareSkillRun(skill, library.activation(effect.projectId, skill.id), data(effect.projectId), effect.inputs, ctx,
                SkillOrigin.TERMINAL, thread, now, id)
        }
    }

    private fun TerminalSession.type(text: String, world: World, at: Long = now): List<TerminalEffect> { setInput(text); return submit(world, at) }
    private fun TerminalSession.out(id: String) = space(id)!!.output.joinToString("\n") { it.text }
    private fun TerminalSession.last(id: String) = space(id)!!.output.last()
    private fun runId(n: Int) = "4c4b0a1e-0000-4000-8000-00000000000$n"

    private fun authorized(world: World, id: String = auroraId): TerminalSession {
        val s = TerminalSession()
        s.focus(id, world.projects.getValue(id).first, world)
        s.authorize()
        return s
    }

    // ---- Gramática -----------------------------------------------------------------------------------------

    @Test fun grammarAcceptsQuotesFieldsAndAliases() {
        assertEquals(TerminalCommand.Memory("Nebulosa escura"), parseTerminalCommand("memoria \"Nebulosa escura\""))
        assertEquals(TerminalCommand.Memory("Nebulosa"), parseTerminalCommand("Memória “Nebulosa”"))
        assertEquals(TerminalCommand.Memory("Nebulosa"), parseTerminalCommand("memoria “Nebulosa\""))
        assertEquals(TerminalCommand.Memory("Nebulosa"), parseTerminalCommand("memoria Nebulosa"))
        assertEquals(TerminalCommand.Project, parseTerminalCommand("  PROJETO "))
        assertEquals(TerminalCommand.Help(null), parseTerminalCommand("?"))
        assertEquals(TerminalCommand.Help("executar"), parseTerminalCommand("ajuda executar"))
        assertEquals(TerminalCommand.History, parseTerminalCommand("histórico"))
        assertEquals(TerminalCommand.Run("lacreme.briefing_zeric", "Escreva um parágrafo", emptyMap()),
            parseTerminalCommand("executar lacreme.briefing_zeric \"Escreva um parágrafo\""))
        assertEquals(TerminalCommand.Run("lacreme.resumir_projeto", null, mapOf("foco" to "contraste da Nebulosa", "executor" to "aparelho")),
            parseTerminalCommand("executar lacreme.resumir_projeto foco=\"contraste da Nebulosa\" executor=aparelho"))
        assertEquals(TerminalCommand.Status("4c4b0a1e"), parseTerminalCommand("status 4C4B0A1E"))
        assertEquals(TerminalCommand.Cancel(runId(1)), parseTerminalCommand("cancelar ${runId(1)}"))
        // Texto entre aspas é dado: ponto e vírgula, barra e cifrão dentro das aspas não são encadeamento.
        assertEquals(TerminalCommand.Memory("a; b | c \$d"), parseTerminalCommand("memoria \"a; b | c \$d\""))
    }

    private fun code(input: String): TerminalErrorCode = try { parseTerminalCommand(input); fail("aceitou: $input"); error("") }
        catch (e: TerminalError) { assertFalse(e.message.isNullOrBlank()); e.code }

    @Test fun invalidInputIsRefusedWithAUsefulMessage() {
        assertEquals(TerminalErrorCode.UNKNOWN, code("rm -rf /"))
        assertEquals(TerminalErrorCode.UNKNOWN, code("projetos"))
        assertTrue((runCatching { parseTerminalCommand("projetu") }.exceptionOrNull() as TerminalError).message!!.contains("projeto"))
        assertEquals(TerminalErrorCode.MISSING_ARGUMENT, code("memoria"))
        assertEquals(TerminalErrorCode.MISSING_ARGUMENT, code("executar"))
        assertEquals(TerminalErrorCode.MISSING_ARGUMENT, code("status"))
        assertEquals(TerminalErrorCode.UNCLOSED_QUOTE, code("memoria \"Nebulosa"))
        assertEquals(TerminalErrorCode.UNCLOSED_QUOTE, code("memoria Nebulosa”"))
        assertEquals(TerminalErrorCode.TOO_LONG, code("memoria \"" + "a".repeat(MaxTerminalInput) + "\""))
        assertEquals(TerminalErrorCode.CHAINING, code("projeto; arquivos"))
        assertEquals(TerminalErrorCode.CHAINING, code("projeto && skills"))
        assertEquals(TerminalErrorCode.CHAINING, code("projeto | grep x"))
        assertEquals(TerminalErrorCode.CHAINING, code("arquivos > saida.txt"))
        assertEquals(TerminalErrorCode.CHAINING, code("memoria \$(whoami)"))
        assertEquals(TerminalErrorCode.CHAINING, code("projeto\narquivos"))
        assertEquals(TerminalErrorCode.PATH, code("arquivos \"/sdcard/Download\""))
        assertEquals(TerminalErrorCode.PATH, code("arquivos ../../data"))
        assertEquals(TerminalErrorCode.PATH, code("executar content://x"))
        assertEquals(TerminalErrorCode.CREDENTIAL, code("memoria \"senha: 123456\""))
        assertEquals(TerminalErrorCode.CREDENTIAL, code("memoria token=abc123"))
        assertEquals(TerminalErrorCode.EXTRA_ARGUMENT, code("projeto Aurora"))
        assertEquals(TerminalErrorCode.EXTRA_ARGUMENT, code("memoria Nebulosa escura"))
        assertEquals(TerminalErrorCode.INVALID_ARGUMENT, code("status ../x"))
        assertEquals(TerminalErrorCode.EMPTY, code("   "))
    }

    @Test fun errorsNeverPrepareCreateTasksOrCallProviders() {
        val world = World()
        val s = authorized(world)
        val bad = listOf("comando", "memoria", "memoria \"aberta", "executar", "executar lacreme.inexistente", "projeto; skills",
            "memoria \"" + "x".repeat(500) + "\"", "executar lacreme.briefing_zeric", "executar lacreme.revisar_pendencias \"texto\"",
            "executar lacreme.resumir_projeto executor=api_paga", "executar lacreme.resumir_projeto campo=\"x\"", "status 99999999", "cancelar 99999999")
        for (input in bad) {
            val effects = s.type(input, world, now + input.length * 2000L)
            assertTrue("$input → $effects", effects.none { it is TerminalEffect.Prepare || it is TerminalEffect.Confirm || it is TerminalEffect.Cancel })
            assertEquals(input, TerminalLineKind.ERROR, s.last(auroraId).kind)
        }
        // Skill inativa: recusa antes da prévia.
        world.library = world.library.copy(activations = mapOf(auroraId to emptyList()))
        assertTrue(s.type("executar lacreme.resumir_projeto", world, now + 99_000).none { it is TerminalEffect.Prepare })
        assertTrue(s.out(auroraId).contains("não está ativa em Aurora"))
        assertNull(s.space(auroraId)!!.pending)
    }

    // ---- Autorização -------------------------------------------------------------------------------------------

    @Test fun nothingIsReadBeforeAuthorizationAndRevocationBlocksAgain() {
        val world = World()
        val s = TerminalSession()
        s.focus(auroraId, "Aurora", world)
        assertEquals(TerminalAccess.ASK, s.current!!.access)
        s.type("ajuda", world)
        assertEquals(TerminalLineKind.OUTPUT, s.last(auroraId).kind)
        assertTrue(s.out(auroraId).contains("Permissões"))
        val before = world.reads
        s.type("memoria \"Nebulosa\"", world, now + 5_000)
        assertTrue(s.last(auroraId).text.contains("Autorize o Terminal em Aurora"))
        assertTrue(world.reads - before <= 1) // só a existência do projeto
        assertFalse(s.out(auroraId).contains("paleta Nebulosa."))
        s.deny()
        s.type("projeto", world, now + 10_000)
        assertTrue(s.last(auroraId).text.contains("Autorização negada"))
        s.authorize()
        s.type("projeto", world, now + 15_000)
        assertTrue(s.last(auroraId).text.contains("Aplicativo com paleta Nebulosa."))
        // Revogar descarta a prévia em aberto e bloqueia a leitura de novo.
        s.type("executar lacreme.resumir_projeto", world, now + 20_000)
        val prep = s.type("", world).let { s.space(auroraId)!!.pending }
        assertTrue(prep is TerminalPending.Preparing)
        s.prepared(auroraId, world.prepare(TerminalEffect.Prepare(auroraId, SummarySkillId, emptyMap(), SkillExecutor.DEVICE), runId(1)))
        assertTrue(s.space(auroraId)!!.pending is TerminalPending.Preview)
        val revoked = s.revoke()
        assertEquals(listOf(TerminalEffect.Discard(auroraId, runId(1))), revoked)
        assertNull(s.space(auroraId)!!.pending)
        assertTrue(s.confirmPreview(world).isEmpty())
        s.type("arquivos", world, now + 25_000)
        assertEquals(TerminalLineKind.ERROR, s.last(auroraId).kind)
    }

    // ---- Isolamento Aurora × Aurora II -----------------------------------------------------------------------

    @Test fun auroraAndAuroraIINeverSeeEachOther() {
        val world = World()
        val s = authorized(world)
        s.type("projeto", world, now)
        s.type("arquivos", world, now + 2_000)
        s.type("memoria \"Nebulosa\"", world, now + 4_000)
        s.type("memoria \"Canela\"", world, now + 6_000)
        s.type("tarefas", world, now + 8_000)
        val a = s.out(auroraId)
        assertTrue("Nebulosa" in a && "briefing-aurora.md" in a && "Revisar paleta Nebulosa" in a)
        assertFalse("Tema Canela" in a || "briefing-canela.md" in a || "Ajustar tema Canela" in a || "Variante com tema Canela" in a)
        assertTrue(s.last(auroraId).text.contains("Tarefas do escritório (1)"))
        assertTrue(s.out(auroraId).contains("Nenhum registro aprovado sobre “Canela” em Aurora"))

        // Aurora II: nada de autorização, texto, saída ou histórico herdados.
        s.setInput("memoria \"Nebu")
        s.focus(aurora2Id, "Aurora II", world)
        val b0 = s.current!!
        assertEquals(TerminalAccess.ASK, b0.access)
        assertEquals("", b0.input)
        assertTrue(b0.output.isEmpty())
        assertTrue(s.history(aurora2Id).isEmpty())
        s.authorize()
        s.type("projeto", world, now + 10_000)
        s.type("arquivos", world, now + 12_000)
        s.type("memoria \"Nebulosa\"", world, now + 14_000)
        s.type("resultados", world, now + 16_000)
        val b = s.out(aurora2Id)
        assertTrue("Variante com tema Canela." in b && "briefing-canela.md" in b)
        assertFalse("Paleta Nebulosa" in b || "briefing-aurora.md" in b || "Aplicativo com paleta" in b)
        // Voltar à Aurora devolve o rascunho e a saída dela, nunca os da Aurora II.
        s.focus(auroraId, "Aurora", world)
        assertEquals("memoria \"Nebu", s.current!!.input)
        assertFalse(s.out(auroraId).contains("Variante com tema Canela."))
    }

    @Test fun sameSkillInBothSpacesKeepsResultsApart() {
        val world = World()
        val s = authorized(world)
        val eff = s.type("executar lacreme.resumir_projeto", world).filterIsInstance<TerminalEffect.Prepare>().single()
        assertEquals(TerminalEffect.Prepare(auroraId, SummarySkillId, emptyMap(), SkillExecutor.DEVICE), eff)
        s.prepared(auroraId, world.prepare(eff, runId(1)))
        val preview = s.current!!.pending as TerminalPending.Preview
        assertEquals(auroraId, preview.run.projectId)
        assertEquals(SkillOrigin.TERMINAL, preview.run.origin)
        assertTrue(preview.run.selected.any { "Aurora" in it })
        assertEquals(listOf(TerminalEffect.Confirm(auroraId, runId(1))), s.confirmPreview(world))
        // O SkillRunner executa no aparelho com os dados do projeto da execução.
        val runA = SkillLedger.finish(SkillLedger.confirm(preview.run, now + 1)!!, deviceSkillResult(BuiltinSkills[0], preview.run, world.data(auroraId)), now + 2)!!

        s.focus(aurora2Id, "Aurora II", world); s.authorize()
        val effB = s.type("executar lacreme.resumir_projeto", world, now + 3_000).filterIsInstance<TerminalEffect.Prepare>().single()
        assertEquals(aurora2Id, effB.projectId)
        s.prepared(aurora2Id, world.prepare(effB, runId(2)))
        val runBPrep = (s.current!!.pending as TerminalPending.Preview).run
        s.confirmPreview(world)
        val runB = SkillLedger.finish(SkillLedger.confirm(runBPrep, now + 4)!!, deviceSkillResult(BuiltinSkills[0], runBPrep, world.data(aurora2Id)), now + 5)!!

        world.runs = listOf(runA, runB)
        s.observe(world.runs, world)
        val outA = s.out(auroraId); val outB = s.out(aurora2Id)
        assertTrue("Nebulosa" in outA && "Canela" !in outA.substringAfter("Confirmado"))
        assertTrue("Canela" in outB && "Paleta Nebulosa" !in outB)
        // status pelo ID do outro projeto: não existe para este espaço.
        // (IDs simulados compartilham o prefixo de 8 caracteres; usa-se o ID completo da Aurora.)
        s.type("status ${runId(1)}", world, now + 6_000)
        assertTrue(s.last(aurora2Id).text.contains("Nenhuma execução com ID"))
        s.type("cancelar ${runId(1)}", world, now + 8_000)
        assertEquals(TerminalLineKind.ERROR, s.last(aurora2Id).kind)
        assertNull(s.current!!.pending)
        assertEquals(TerminalErrorCode.NOT_FOUND, (runCatching { findTerminalRun(world.runs, aurora2Id, runId(1)) }.exceptionOrNull() as TerminalError).code)
        // Abrir uma origem ou tarefa da Aurora estando na Aurora II é recusado.
        assertTrue(s.open(TerminalAction("x", TerminalAction.Kind.OPEN_NODE, world.na.id), world).isEmpty())
        assertTrue(s.open(TerminalAction("x", TerminalAction.Kind.OPEN_TASK, world.tasks.first { it.projectId == auroraId }.id), world).isEmpty())
        assertEquals(listOf(TerminalEffect.OpenNode(aurora2Id, world.nb.id)), s.open(TerminalAction("x", TerminalAction.Kind.OPEN_NODE, world.nb.id), world))
    }

    @Test fun switchingDuringConfirmationDiscardsAndLateResultsStayAtOrigin() {
        val world = World()
        val s = authorized(world)
        val eff = s.type("executar lacreme.resumir_projeto", world).filterIsInstance<TerminalEffect.Prepare>().single()
        s.prepared(auroraId, world.prepare(eff, runId(1)))
        // Troca de projeto com a prévia aberta: a execução preparada é descartada, nada roda.
        assertEquals(listOf(TerminalEffect.Discard(auroraId, runId(1))), s.focus(aurora2Id, "Aurora II", world))
        assertNull(s.space(auroraId)!!.pending)
        assertTrue(s.out(auroraId).contains("trocou de projeto"))
        s.authorize()
        assertTrue(s.confirmPreview(world).isEmpty())

        // Preparação que chega depois da troca: descartada também.
        s.focus(auroraId, "Aurora", world)
        val eff2 = s.type("executar lacreme.resumir_projeto", world, now + 5_000).filterIsInstance<TerminalEffect.Prepare>().single()
        s.focus(aurora2Id, "Aurora II", world)
        assertEquals(listOf(TerminalEffect.Discard(auroraId, runId(2))), s.prepared(auroraId, world.prepare(eff2, runId(2))))
        assertNull(s.space(aurora2Id)!!.pending)

        // Retorno tardio: confirmada na Aurora, concluída com o usuário na Aurora II → linha só na Aurora.
        s.focus(auroraId, "Aurora", world)
        val eff3 = s.type("executar lacreme.resumir_projeto", world, now + 10_000).filterIsInstance<TerminalEffect.Prepare>().single()
        s.prepared(auroraId, world.prepare(eff3, runId(3)))
        val run = (s.current!!.pending as TerminalPending.Preview).run
        s.confirmPreview(world)
        s.focus(aurora2Id, "Aurora II", world)
        val bBefore = s.space(aurora2Id)!!.output.size
        val done = SkillLedger.finish(SkillLedger.confirm(run, now + 11)!!, deviceSkillResult(BuiltinSkills[0], run, world.data(auroraId)), now + 12)!!
        world.runs = listOf(done)
        s.observe(world.runs, world)
        assertEquals(bBefore, s.space(aurora2Id)!!.output.size)
        assertEquals(TerminalLineKind.RESULT, s.last(auroraId).kind)
        assertTrue(s.last(auroraId).text.contains("Paleta Nebulosa"))
        // Um registro forjado com o ID observado, mas de outro projeto, não entra.
        s.focus(auroraId, "Aurora", world)
        val eff4 = s.type("executar lacreme.resumir_projeto", world, now + 20_000).filterIsInstance<TerminalEffect.Prepare>().single()
        s.prepared(auroraId, world.prepare(eff4, runId(4)))
        s.confirmPreview(world)
        val size = s.space(auroraId)!!.output.size
        s.observe(listOf(done.copy(id = runId(4), projectId = aurora2Id, state = SkillRunState.DONE)), world)
        assertEquals(size, s.space(auroraId)!!.output.size)
        assertTrue(s.space(auroraId)!!.watched.isEmpty())
    }

    // ---- Toque duplo, cancelamento e processo ------------------------------------------------------------------

    @Test fun doubleTapAndSimultaneousEnterDoNotDuplicate() {
        val world = World()
        val s = authorized(world)
        s.setInput("executar lacreme.resumir_projeto")
        val first = s.submit(world, now)
        s.setInput("executar lacreme.resumir_projeto")
        val second = s.submit(world, now + 200)
        assertEquals(1, first.count { it is TerminalEffect.Prepare })
        assertTrue(second.isEmpty())
        assertEquals(1, s.current!!.output.count { it.kind == TerminalLineKind.COMMAND })
        // Mesmo fora da janela, com a prévia sendo preparada, nada novo começa.
        val third = s.type("executar lacreme.resumir_projeto", world, now + 5_000)
        assertTrue(third.none { it is TerminalEffect.Prepare })
        s.prepared(auroraId, world.prepare(first.single { it is TerminalEffect.Prepare } as TerminalEffect.Prepare, runId(1)))
        assertEquals(1, s.confirmPreview(world).size)
        assertTrue(s.confirmPreview(world).isEmpty())
        // Ledger: o segundo confirmar do mesmo ID não transita.
        val prepared = SkillRun(runId(1), SummarySkillId, "Resumir projeto", "1.0.0", auroraId, "Aurora", "t1", SkillOrigin.TERMINAL,
            SkillExecutor.DEVICE, destination = "x", created = now)
        val running = SkillLedger.confirm(prepared, now)!!
        assertNull(SkillLedger.confirm(running, now + 1))
    }

    @Test fun cancelAsksForConfirmationAndNeverUndoesAManualSend() {
        val world = World()
        val s = authorized(world)
        val waiting = SkillRun(runId(5), BriefingSkillId, "Preparar briefing para zEric", "1.0.0", auroraId, "Aurora", "t1",
            SkillOrigin.TERMINAL, SkillExecutor.WEB_ASSISTED, destination = "zEric", state = SkillRunState.WAITING,
            taskId = world.tasks.first().id, created = now)
        world.runs = listOf(waiting, waiting.copy(id = runId(6), state = SkillRunState.DONE, result = "ok", taskId = null))
        assertTrue(s.type("cancelar ${runId(5)}", world).none { it is TerminalEffect.Cancel })
        val pending = s.current!!.pending as TerminalPending.CancelRequest
        assertEquals(runId(5), pending.run.id)
        s.keepRunning()
        assertNull(s.current!!.pending)
        s.type("cancelar ${runId(5)}", world, now + 5_000)
        assertEquals(listOf(TerminalEffect.Cancel(auroraId, runId(5))), s.confirmCancel(world))
        assertTrue(s.last(auroraId).text.contains("não desfaz um envio manual"))
        assertTrue(s.confirmCancel(world).isEmpty())
        // Prefixo comum a duas execuções pede mais caracteres; execução encerrada não é cancelável.
        s.type("cancelar 4c4b0a1e", world, now + 10_000)
        assertTrue(s.last(auroraId).text.contains("Mais de uma execução"))
        s.type("cancelar ${runId(6).take(36)}", world, now + 15_000)
        assertTrue(s.last(auroraId).text.contains("Nada a cancelar"))
        assertEquals(SkillRunState.CANCELLED, SkillLedger.cancel(waiting, now)!!.state)
    }

    @Test fun processRecreationSignalsInterruptionAndNeverResends() {
        val dir = temp.newFolder()
        val store = SkillStore(dir)
        val world = World()
        val running = SkillRun(runId(7), SummarySkillId, "Resumir projeto", "1.0.0", auroraId, "Aurora", "t1", SkillOrigin.TERMINAL,
            SkillExecutor.HELENA_LOCAL, destination = "Helena Local", state = SkillRunState.RUNNING, created = now)
        val waiting = running.copy(id = runId(8), skillId = BriefingSkillId, executor = SkillExecutor.WEB_ASSISTED, state = SkillRunState.WAITING,
            taskId = world.tasks.first().id)
        store.saveRun(running); store.saveRun(waiting)
        // Novo processo: o disco é a fonte. RUNNING vira interrompida; WAITING continua aguardando o retorno manual.
        world.runs = SkillStore(dir).recover(now + 100)
        assertEquals(SkillRunState.INTERRUPTED, world.runs.first { it.id == runId(7) }.state)
        assertEquals(SkillRunState.WAITING, world.runs.first { it.id == runId(8) }.state)
        val s = TerminalSession()
        val effects = s.focus(auroraId, "Aurora", world)
        assertTrue(effects.isEmpty())
        val text = s.out(auroraId)
        assertTrue(text.contains("interrompidas quando o app fechou") && text.contains("Nada foi reenviado"))
        assertTrue(text.contains("aguardando retorno manual"))
        assertEquals(setOf(runId(8)), s.current!!.watched.keys)
        // Autorização não volta sozinha depois do processo.
        assertEquals(TerminalAccess.ASK, s.current!!.access)
        // Na Aurora II nada disso aparece.
        s.focus(aurora2Id, "Aurora II", world)
        assertTrue(s.out(aurora2Id).isEmpty())
    }

    // ---- zEric ----------------------------------------------------------------------------------------------

    @Test fun zEricBriefingFromTerminalKeepsAssistedFlowAndRecordsOneOfOne() {
        val world = World()
        val s = authorized(world)
        val eff = s.type("executar lacreme.briefing_zeric \"Escreva uma apresentação curta\"", world).filterIsInstance<TerminalEffect.Prepare>().single()
        assertEquals(SkillExecutor.WEB_ASSISTED, eff.executor)
        assertEquals(mapOf("pedido" to "Escreva uma apresentação curta"), eff.inputs)
        s.prepared(auroraId, world.prepare(eff, runId(1)))
        val run = (s.current!!.pending as TerminalPending.Preview).run
        assertEquals("zEric", run.destination.substringBefore(" ·"))
        assertTrue("Escreva uma apresentação curta" in run.outgoing && "Canela" !in run.outgoing)
        assertTrue(run.sources.isEmpty()) // sem consentimento, memória aprovada não vai no texto
        s.confirmPreview(world)
        // SkillRunner: confirma, cria UMA tarefa assistida e espera o envio manual.
        val task = draftDelegation(run.outgoing, auroraId, now)
        val waiting = SkillLedger.waiting(SkillLedger.confirm(run, now)!!, task.id, now + 1)!!
        world.tasks = world.tasks + task
        world.runs = listOf(waiting)
        s.observe(world.runs, world)
        assertTrue(s.last(auroraId).text.contains("envie manualmente"))
        assertTrue(s.last(auroraId).actions.any { it.kind == TerminalAction.Kind.OPEN_TASK && it.value == task.id })
        // Usuário cola a resposta: a tarefa termina 1/1 e a execução acompanha, sem cópia divergente.
        val route = WorkerRoute(brainId("zeric"), "zEric", OfficeLink(OfficeKind.WEB, brainId("tab")), null, true, false, "Teste")
        val finished = task.copy(approved = true, stages = listOf(task.stages.single().copy(route = route, text = "Apresentação pronta", attempt = Attempt.DONE)))
        world.tasks = world.tasks.filterNot { it.id == task.id } + finished
        world.runs = listOf(SkillLedger.syncWithTask(waiting, finished, now + 2))
        s.observe(world.runs, world)
        assertEquals(TerminalLineKind.RESULT, s.last(auroraId).kind)
        assertTrue(s.last(auroraId).text.contains("Apresentação pronta"))
        assertNull(world.runs.single().result)
        assertEquals("1/1", "${finished.stages.count { it.attempt == Attempt.DONE }}/${finished.stages.size}")
        s.type("resultados", world, now + 5_000)
        assertEquals(1, Regex("Apresentação pronta").findAll(s.last(auroraId).text).count())
    }

    @Test fun officeReturnGoesToTheOriginConversation() {
        val threads = listOf(HelenaThread("t1", "Primeira"), HelenaThread("t2", "Segunda"))
        // Regra 0.7.6 (reproduzida): com a conversa t1 aberta, a tarefa da skill preparada em t2 ia para t1.
        fun oldRule(projectId: String?, active: String?, thread: String) = if (projectId == active) thread else LegacyHelenaThread
        assertEquals("t1", oldRule(auroraId, auroraId, "t1"))
        assertEquals("t2", officeThreadTarget(auroraId, auroraId, "t1", "t2", threads))
        // Sem pedido explícito, mantém a conversa ativa do mesmo projeto.
        assertEquals("t1", officeThreadTarget(auroraId, auroraId, "t1", null, threads))
        // Conversa pedida que não existe no projeto da tarefa não é usada.
        assertEquals("t1", officeThreadTarget(auroraId, auroraId, "t1", "t9", threads))
        // Outro projeto sem a conversa original: antes ia para "original" e o retorno se perdia.
        assertEquals(LegacyHelenaThread, oldRule(aurora2Id, auroraId, "t1"))
        assertEquals("t1", officeThreadTarget(aurora2Id, auroraId, "x", null, threads))
        assertEquals(LegacyHelenaThread, officeThreadTarget(aurora2Id, auroraId, "x", null, listOf(HelenaThread(LegacyHelenaThread, "Anterior"))))
        assertEquals(LegacyHelenaThread, officeThreadTarget(aurora2Id, auroraId, "x", null, emptyList()))
    }

    // ---- Reconferência na confirmação -------------------------------------------------------------------------

    @Test fun confirmationRechecksProjectAuthorizationAndStalePreview() {
        val world = World()
        val skill = BuiltinSkills.first { it.id == SummarySkillId }
        val act = activationFor(skill)
        val run = (world.prepare(TerminalEffect.Prepare(auroraId, SummarySkillId, emptyMap(), SkillExecutor.DEVICE), runId(1)) as SkillPreparation.Ready).run
        assertNotNull(run.fingerprint)
        val fresh = skillPreviewFingerprint(skill, act, world.data(auroraId))
        assertNull(skillConfirmationIssue(run, auroraId, true, skill, act, fresh, false))
        assertTrue(skillConfirmationIssue(run, aurora2Id, true, skill, act, fresh, false)!!.contains("outro projeto"))
        assertTrue(skillConfirmationIssue(run, auroraId, false, skill, act, null, false)!!.contains("não existe mais"))
        assertTrue(skillConfirmationIssue(run, auroraId, true, skill, act.copy(enabled = false), fresh, false)!!.contains("revogada"))
        assertTrue(skillConfirmationIssue(run, auroraId, true, null, null, null, false)!!.contains("removida"))
        // O resumo mudou depois da prévia: a prévia está desatualizada.
        world.projects[auroraId] = Triple("Aurora", "Resumo novo", "Testar contraste")
        val changed = skillPreviewFingerprint(skill, act, world.data(auroraId))
        assertNotEquals(fresh, changed)
        assertTrue(skillConfirmationIssue(run, auroraId, true, skill, act, changed, false)!!.contains("desatualizada"))
        // Mudança fora do que a skill lê não invalida a prévia (Resumir projeto não lê tarefas).
        world.projects[auroraId] = Triple("Aurora", "Aplicativo com paleta Nebulosa.", "Testar contraste")
        world.tasks = world.tasks + draftDelegation("Outra tarefa", auroraId, now)
        assertEquals(fresh, skillPreviewFingerprint(skill, act, world.data(auroraId)))
        // API: consentimento da conversa de origem desligado na confirmação.
        val api = run.copy(executor = SkillExecutor.API)
        assertTrue(skillConfirmationIssue(api, auroraId, true, skill, act, fresh, false)!!.contains("APIs"))
        assertNull(skillConfirmationIssue(api, auroraId, true, skill, act, fresh, true))
        // Já confirmada (toque duplo): sem motivo de recusa; o ledger ignora.
        assertNull(skillConfirmationIssue(run.copy(state = SkillRunState.RUNNING), auroraId, true, skill, act, changed, false))
        val discarded = SkillLedger.discard(run, "A prévia ficou desatualizada", now)!!
        assertEquals(SkillRunState.CANCELLED, discarded.state)
        assertNull(SkillLedger.discard(discarded, "x", now))
        // Registros antigos (0.7.6) sem impressão continuam válidos e decodificam.
        val legacy = JSONish.withoutFingerprint(run)
        assertNull(SkillRun.decode(legacy).fingerprint)
        assertNull(skillConfirmationIssue(SkillRun.decode(legacy), auroraId, true, skill, act, changed, false))
        assertEquals(run, SkillRun.decode(run.encode()))
    }

    private object JSONish {
        fun withoutFingerprint(run: SkillRun) = run.encode().apply { remove("fingerprint") }
    }

    // ---- 503, 429 e pausa térmica (simulados) --------------------------------------------------------------------

    @Test fun providerAndThermalPausesAreNamedWithTheWait() {
        val base = SkillRun(runId(1), SummarySkillId, "Resumir projeto", "1.0.0", auroraId, "Aurora", "t1", SkillOrigin.TERMINAL,
            SkillExecutor.API, "Gemini", "Gemini", created = now, state = SkillRunState.RUNNING)
        val later = now + 5 * 60_000
        val s503 = SkillLedger.fail(base, failureLabel(ApiFailure("Tente mais tarde.", ApiIssue.SERVER, later, httpStatus = 503), now), now)!!
        val s429 = SkillLedger.fail(base, failureLabel(ApiFailure("Cota por minuto.", ApiIssue.RATE, later, httpStatus = 429), now), now)!!
        val heat = SkillLedger.fail(base.copy(executor = SkillExecutor.HELENA_LOCAL),
            "Temperatura alta: a Helena Local pausou para proteger o aparelho.", now)!!
        val l503 = terminalRunState(s503); val l429 = terminalRunState(s429); val lHeat = terminalRunState(heat)
        assertTrue(l503.contains("Serviço indisponível") && l503.contains("Aguarde até"))
        assertTrue(l429.contains("Limite de uso") && l429.contains("Aguarde até"))
        assertFalse(l503.contains("Limite de uso"))
        assertTrue(lHeat.contains("Pausa térmica do aparelho"))
        // Nova tentativa é outra execução preparada, nunca reenvio automático.
        val retry = SkillLedger.retry(s503, now + 1, runId(2))!!
        assertEquals(SkillRunState.PREPARED, retry.state)
        assertNull(retry.fingerprint)
        // No Terminal, a falha chega como linha de erro no espaço de origem.
        val world = World()
        val s = authorized(world)
        val eff = s.type("executar lacreme.resumir_projeto executor=aparelho", world).filterIsInstance<TerminalEffect.Prepare>().single()
        s.prepared(auroraId, world.prepare(eff, runId(1)))
        s.confirmPreview(world)
        world.runs = listOf(s503)
        s.observe(world.runs, world)
        assertEquals(TerminalLineKind.ERROR, s.last(auroraId).kind)
        assertTrue(s.last(auroraId).text.contains("Serviço indisponível"))
    }

    // ---- Histórico, limpar e limites -------------------------------------------------------------------------

    @Test fun historyIsPerProjectWithoutCredentialsAndSeparateFromClear() {
        val world = World()
        val s = authorized(world)
        s.type("projeto", world, now)
        s.type("memoria \"senha: 123456\"", world, now + 2_000)
        s.type("skills", world, now + 4_000)
        assertEquals(listOf("projeto", "skills"), s.history(auroraId))
        assertTrue(s.out(auroraId).contains("(entrada com credencial omitida)"))
        assertFalse(s.out(auroraId).contains("123456"))
        // Recuperar o comando anterior preenche, não executa.
        val size = s.current!!.output.size
        s.recall(true)
        assertEquals("skills", s.current!!.input)
        s.recall(true)
        assertEquals("projeto", s.current!!.input)
        s.recall(false)
        assertEquals("skills", s.current!!.input)
        assertEquals(size, s.current!!.output.size)
        // Exemplos e IDs tocados só preenchem.
        assertTrue(s.open(TerminalAction("status", TerminalAction.Kind.FILL, "status 4c4b0a1e"), world).isEmpty())
        assertEquals("status 4c4b0a1e", s.current!!.input)
        // limpar: só a saída.
        s.type("limpar", world, now + 6_000)
        assertTrue(s.current!!.output.isEmpty())
        assertEquals(listOf("projeto", "skills", "limpar"), s.history(auroraId))
        // Apagar histórico: ação separada.
        assertEquals(listOf(TerminalEffect.SaveHistory(auroraId)), s.eraseHistory())
        assertTrue(s.history(auroraId).isEmpty())
        // Persistência por projeto, limitada, sem credenciais e tolerante a arquivo adulterado.
        val store = TerminalHistoryStore(temp.newFolder())
        store.write(mapOf(auroraId to (1..60).map { "projeto $it" } + "memoria \"token: abc123def\"", aurora2Id to listOf("skills")))
        val back = store.read()
        assertEquals(MaxTerminalHistory, back.getValue(auroraId).size)
        assertTrue(back.getValue(auroraId).none { "token" in it })
        assertEquals(listOf("skills"), back[aurora2Id])
        val restored = TerminalSession(back)
        restored.focus(aurora2Id, "Aurora II", world)
        assertEquals(listOf("skills"), restored.history(aurora2Id))
        assertEquals(TerminalAccess.ASK, restored.current!!.access)
        File(temp.root, "bad").apply { mkdirs(); File(this, "history-v1.json").writeText("{nao json") }
        assertTrue(TerminalHistoryStore(File(temp.root, "bad")).read().isEmpty())
    }

    @Test fun longOutputIsClippedAndScreenStaysBounded() {
        val world = World()
        val s = authorized(world)
        repeat(MaxTerminalLines + 40) { s.type("ajuda", world, now + it * 2_000L) }
        assertEquals(MaxTerminalLines, s.current!!.output.size)
        val clipped = clipTerminalText("x".repeat(MaxTerminalOutputChars + 500))
        assertTrue(clipped.length < MaxTerminalOutputChars + 200 && clipped.contains("500 caracteres omitidos"))
        assertTrue(terminalHelp(null).contains("$MaxTerminalInput caracteres"))
        assertTrue(TerminalCommands.map { it.name }.containsAll(listOf("ajuda", "projeto", "arquivos", "memoria", "skills", "executar",
            "tarefas", "resultados", "status", "cancelar", "limpar")))
    }

    @Test fun pendingSkillKeepsRegisteredAndSuggestionsApartFromTerminal() {
        val world = World()
        val s = authorized(world)
        val eff = s.type("executar lacreme.revisar_pendencias", world).filterIsInstance<TerminalEffect.Prepare>().single()
        s.prepared(auroraId, world.prepare(eff, runId(1)))
        val run = (s.current!!.pending as TerminalPending.Preview).run
        s.confirmPreview(world)
        val text = deviceSkillResult(BuiltinSkills.first { it.id == PendingSkillId }, run, world.data(auroraId))
        world.runs = listOf(SkillLedger.finish(SkillLedger.confirm(run, now)!!, text, now + 1)!!)
        s.observe(world.runs, world)
        val out = s.last(auroraId).text
        assertTrue(out.indexOf("### Registrado") in 0 until out.indexOf("### Sugestões (não registradas)"))
        assertFalse(out.contains("Canela"))
    }

    @Test fun projectRemovedBlocksReadsAndExecution() {
        val world = World()
        val s = authorized(world)
        val eff = s.type("executar lacreme.resumir_projeto", world).filterIsInstance<TerminalEffect.Prepare>().single()
        s.prepared(auroraId, world.prepare(eff, runId(1)))
        world.projects.remove(auroraId)
        // Confirmar com o projeto apagado: recusado e a prévia descartada.
        assertEquals(listOf(TerminalEffect.Discard(auroraId, runId(1))), s.confirmPreview(world))
        assertTrue(s.last(auroraId).text.contains("não existe mais"))
        s.type("projeto", world, now + 5_000)
        assertTrue(s.last(auroraId).text.contains("não existe mais"))
        assertTrue(s.projectGone(auroraId).isEmpty())
        assertNull(s.currentId)
    }

    /** Evidência estática: o Terminal não chega a shell, processos, scripts nem WebView. */
    @Test fun terminalSourcesNeverReachShellProcessesOrWebView() {
        val root = File("src/main/java/br/com/helena")
        val sources = listOf("Terminal.kt", "TerminalController.kt", "TerminalScreen.kt").map { File(root, it) }
        assertTrue(sources.all(File::isFile))
        val forbidden = listOf("Runtime.getRuntime", "ProcessBuilder", ".exec(", "WebView", "evaluateJavascript", "ScriptEngine",
            "loadUrl", "CookieManager", "ConnectionVault")
        sources.forEach { file ->
            val code = file.readLines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
            forbidden.forEach { assertFalse("${file.name} contém $it", it in code) }
        }
    }
}
