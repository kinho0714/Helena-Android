package br.com.helena

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/** 0.8.4 · Regras puras da reforma visual: prioridade de Tarefas, roteiro do Codex, ordem da Equipe, busca de Skills e Workspace. */
class Visual084Test {
    private val route = WorkerRoute(UUID.randomUUID().toString(), "Redatora", OfficeLink(OfficeKind.API, Engine.GEMINI.name), null, false, false, "Teste")
    private fun stage(attempt: Attempt, routed: Boolean = true, text: String? = null, issue: String? = null) =
        DelegationStage(UUID.randomUUID().toString(), Deliverable.TEXT, "Escreva", route = if (routed) route else null, attempt = attempt, text = text, issue = issue)
    private fun task(vararg stages: DelegationStage, approved: Boolean = true, paused: Boolean = false, cancelled: Boolean = false, created: Long = 1) =
        DelegationTask(UUID.randomUUID().toString(), "Pedido de teste", "p1", created, stages.toList(), approved = approved, paused = paused, cancelled = cancelled)

    @Test fun tasksNeedingActionComeFirstThenProgressThenDone() {
        val planning = task(stage(Attempt.READY, routed = false), approved = false, created = 5)
        val manual = task(stage(Attempt.MANUAL), created = 2)
        val failed = task(stage(Attempt.FAILED, issue = "Aba desconectada"), created = 3)
        val paused = task(stage(Attempt.READY), paused = true, created = 4)
        val running = task(stage(Attempt.DISPATCHED), created = 9)
        val done = task(stage(Attempt.DONE, text = "Texto final entregue"), created = 7)
        val cancelled = task(stage(Attempt.READY), cancelled = true, created = 8)
        val groups = groupTasks(listOf(done, running, cancelled, manual, failed, paused, planning))
        assertEquals(listOf(V84TaskBucket.ACTION, V84TaskBucket.PROGRESS, V84TaskBucket.DONE, V84TaskBucket.CANCELLED), groups.map { it.first })
        assertEquals(listOf(planning, paused, failed, manual), groups[0].second) // mais recentes primeiro
        assertEquals(V84TaskBucket.ACTION, taskBucket(planning))
        // O texto diz o que falta e mostra o bloqueio real; o concluído mostra o resultado.
        assertEquals("Escolha quem executa e aprove o plano", taskLine(planning))
        assertTrue(taskLine(failed).contains("Aba desconectada"))
        assertTrue(taskLine(paused).startsWith("Pausada por você"))
        assertTrue(taskLine(done).contains("Texto final entregue"))
        assertEquals(listOf("Redatora"), taskAgents(done))
        assertNull(taskResult(running))
        assertTrue(groupTasks(emptyList()).isEmpty())
    }

    @Test fun codexStepsSeparateInstallPermitConnectPairVerify() {
        val fresh = codexSetupSteps(TermuxReadiness.NO_PERMISSION, null)
        assertEquals(listOf("install", "permit", "connect", "pair", "verify"), fresh.map { it.id })
        assertEquals(V84StepState.CURRENT, fresh[0].state)
        assertEquals(1, fresh.count { it.state == V84StepState.CURRENT })
        val missing = codexSetupSteps(TermuxReadiness.MISSING, null)
        assertEquals(V84StepState.BLOCKED, missing[1].state)
        assertTrue(missing[1].detail!!.contains("Termux"))
        val pairing = CodexChannel("p1", "default", serverId = "s1", state = CodexChannelState.PAIRING, url = "http://127.0.0.1:49152/mcp", destino = "p1-abc")
        val p = codexSetupSteps(TermuxReadiness.READY, pairing).associateBy { it.id }
        assertEquals(V84StepState.DONE, p.getValue("install").state)
        assertEquals(V84StepState.DONE, p.getValue("connect").state)
        assertEquals(V84StepState.CURRENT, p.getValue("pair").state)
        val divergent = pairing.copy(state = CodexChannelState.DIVERGENT, paired = true, note = "Divergência de conta")
        val d = codexSetupSteps(TermuxReadiness.READY, divergent).associateBy { it.id }
        assertEquals(V84StepState.BLOCKED, d.getValue("verify").state)
        assertEquals("Divergência de conta", d.getValue("verify").detail)
        val verified = pairing.copy(state = CodexChannelState.VERIFIED, paired = true)
        assertTrue(codexSetupSteps(TermuxReadiness.READY, verified).all { it.state == V84StepState.DONE })
        assertEquals("Não configurado neste projeto", codexStateSentence(null))
    }

    @Test fun teamIsOrderedByWhatNeedsYouAndSummarizedInOneLine() {
        val working = OfficeStatus(OfficeAvailability.AVAILABLE, OfficeActivity.WORKING)
        val waiting = OfficeStatus(OfficeAvailability.AVAILABLE, OfficeActivity.WAITING)
        val broken = OfficeStatus(OfficeAvailability.UNAVAILABLE)
        val ok = OfficeStatus(OfficeAvailability.AVAILABLE)
        assertEquals(listOf(working, waiting, broken, ok), listOf(ok, broken, waiting, working).sortedBy(::teamRank))
        assertEquals("1 trabalhando · 1 aguarda você · 2 prontos para texto", teamSummary(listOf(working, waiting, ok), 2))
        val e = Employee(UUID.randomUUID().toString(), OfficeLink(OfficeKind.API, Engine.GEMINI.name), "Ana", enabled = true,
            permissions = setOf(OfficePermission.OFFICE_TEXT))
        assertEquals("Só tarefas de texto · recebe atribuições", permissionSummary(e))
        assertEquals("Sem permissões de tarefa · não recebe atribuições", permissionSummary(e.copy(enabled = false, permissions = emptySet())))
    }

    @Test fun skillSearchIgnoresAccentsAndCase() {
        val skill = SkillDefinition("custom.revisao", "Revisão de texto", "1.0.0", "Confere ortografia e coerência", "x")
        assertTrue(skillMatches(skill, "revisao"))
        assertTrue(skillMatches(skill, "COERÊNCIA"))
        assertTrue(skillMatches(skill, ""))
        assertFalse(skillMatches(skill, "vídeo"))
    }

    @Test fun workspaceShowsRecentFilesAndARealNextAction() {
        fun node(kind: BrainKind, updated: Long) = BrainNode(UUID.randomUUID().toString(), "n$updated", "", kind, BrainOrigin.entries.first(), "", 0, updated)
        val docs = listOf(node(BrainKind.DOCUMENT, 1), node(BrainKind.CONCEPT, 9), node(BrainKind.DOCUMENT, 5), node(BrainKind.DOCUMENT, 3))
        assertEquals(listOf(5L, 3L), recentDocuments(docs, 2).map { it.updated })
        val open = task(stage(Attempt.READY), created = 2).copy(request = "Revisar   capítulo 2")
        val old = task(stage(Attempt.DONE), created = 1)
        assertEquals("Ligar para a gráfica", workspaceNextAction(SpaceLinks(next = "Ligar para a gráfica"), listOf(open)))
        assertEquals("Revisar capítulo 2", workspaceNextAction(SpaceLinks(), listOf(old, open)))
        assertNull(workspaceNextAction(SpaceLinks(), listOf(old)))
    }
}
