package br.com.helena

import org.junit.Assert.*
import org.junit.Test

/**
 * 0.8.0 · Núcleo do Personal OS: Hoje por projeto e geral, prioridades, ID único por registro (sem duplicar fluxo,
 * skill e tarefa), respostas "Onde parei?", "O que precisa de mim?" e "Qual é o próximo passo?" com fontes, registros
 * separados de sugestões, ambiguidade e ausência de invenção. Dois conjuntos de dados diferentes impedem respostas fixas.
 */
class PersonalOs080Test {
    private val aurora = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val aurora2 = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val sandbox = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0003"
    private val vila = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0004"
    private val now = 1_800_000_000_000L
    private val min = 60_000L

    private fun lib(p: String) = SkillLibraryState(activations = mapOf(p to BuiltinSkills.map(::activationFor)))
    private val route = WorkerRoute(brainId("emp"), "zEric", OfficeLink(OfficeKind.WEB, brainId("tab")), null, true, false, "Teste")

    private fun manualTask(text: String, project: String, at: Long) = draftDelegation(text, project, at).let { t ->
        t.copy(approved = true, stages = listOf(t.stages.single().copy(route = route, attempt = Attempt.MANUAL)))
    }

    /** Aurora: atualização com zEric parada em 2/3 esperando o envio manual. Aurora II: revisão offline concluída. */
    private fun datasetAurora(): OsInput {
        val update = instantiateTemplate(workflowTemplate(UpdateWorkflowTemplateId)!!, aurora, lib(aurora), emptyList(), now)
        val offline = instantiateTemplate(workflowTemplate(OfflineWorkflowTemplateId)!!, aurora2, lib(aurora2), emptyList(), now)
        val task = manualTask("Briefing da paleta Nebulosa", aurora, now - 30 * min)
        val skillRun = "4c4b0a1e-0000-4000-8000-0000000000a1"
        val run = WorkflowRun("4c4b0a1e-0000-4000-8000-0000000000f1", update, aurora, "Aurora", "t-aurora", WorkflowOrigin.WORKSPACE,
            state = WorkflowRunState.REPLY, steps = listOf(WorkflowStepRun(update.steps[0].id, WorkflowStepState.DONE),
                WorkflowStepRun(update.steps[1].id, WorkflowStepState.DONE),
                WorkflowStepRun(update.steps[2].id, WorkflowStepState.REPLY, skillRunId = skillRun, taskId = task.id)),
            created = now - 40 * min, updated = now - 30 * min)
        val done = WorkflowRun("4c4b0a1e-0000-4000-8000-0000000000f2", offline, aurora2, "Aurora II", null, WorkflowOrigin.WORKSPACE,
            state = WorkflowRunState.DONE, steps = offline.steps.map { WorkflowStepRun(it.id, WorkflowStepState.DONE) },
            result = "Canela", created = now - 20 * min, updated = now - 10 * min)
        val skill = SkillRun(skillRun, BriefingSkillId, "Preparar briefing", "1.1.0", aurora, "Aurora", "t-aurora", SkillOrigin.WORKFLOW,
            SkillExecutor.WEB_ASSISTED, destination = "zEric", state = SkillRunState.WAITING, taskId = task.id, created = now - 31 * min,
            workflow = run.id)
        return OsInput(now, listOf(OsProject(aurora, "Aurora", "Aplicativo com paleta Nebulosa.", "Testar contraste"),
            OsProject(aurora2, "Aurora II", "Variante com tema Canela.", "Publicar teste")),
            threads = listOf(OsThread(aurora, "4c4b0a1e-0000-4000-8000-0000000000c1", "Paleta Nebulosa", now - 35 * min),
                OsThread(aurora2, "4c4b0a1e-0000-4000-8000-0000000000c2", "Tema Canela", now - 12 * min),
                OsThread(null, LegacyHelenaThread, "Conversa anterior", now - 300 * min)),
            tasks = listOf(task), taskThread = { "t-aurora" }, flows = listOf(run, done), skills = listOf(skill),
            flowNames = mapOf(update.id to update.name, offline.id to offline.name))
    }

    /** Outro conjunto: Sandbox3D com tarefa que falhou e skill aguardando confirmação; Vila Sônia com proposta da CLI. */
    private fun datasetSandbox(): OsInput {
        val failed = draftDelegation("Gerar mapa do Sandbox3D", sandbox, now - 90 * min).let { t ->
            t.copy(approved = true, stages = listOf(t.stages.single().copy(route = route, attempt = Attempt.FAILED, issue = "Limite de uso (429)")))
        }
        val prepared = SkillRun("4c4b0a1e-0000-4000-8000-0000000000b1", SummarySkillId, "Resumir projeto", "1.0.0", sandbox, "Sandbox3D",
            null, SkillOrigin.CHAT, SkillExecutor.DEVICE, destination = "aparelho", created = now - 5 * min)
        val proposal = BridgeProposal("4c4b0a1e-0000-4000-8000-0000000000d1", vila, "4c4b0a1e-0000-4000-8000-0000000000d2",
            "fluxo.revisao_offline", "pela CLI", created = now - 2 * min)
        return OsInput(now, listOf(OsProject(sandbox, "Sandbox3D", "Jogo de blocos.", ""), OsProject(vila, "Vila Sônia", "Bairro do jogo.", "Mapear ruas")),
            tasks = listOf(failed), skills = listOf(prepared), proposals = listOf(proposal), flowNames = mapOf("fluxo.revisao_offline" to "Revisão offline"))
    }

    @Test fun todayPrioritizesWhatNeedsYouAndNeverDuplicatesTheSameWork() {
        val input = datasetAurora()
        val today = personalOsToday(input, aurora)
        assertEquals("Aurora", today.title)
        // Fluxo em 2/3 com a tarefa manual do zEric: um único item, o fluxo, marcado como esperando você.
        val top = today.needs.single()
        assertEquals(OsRefKind.FLOW, top.ref.kind)
        assertEquals(OsItemKind.MANUAL, top.kind)
        assertEquals("Aguardando resposta · 2/3", top.status)
        assertEquals("t-aurora", top.ref.threadId)
        val all = personalOsItems(input)
        assertTrue("Tarefa e skill do fluxo não duplicam", all.none { it.ref.kind == OsRefKind.TASK || it.ref.kind == OsRefKind.SKILL })
        // Isolamento: nada de Aurora II (Canela) em Aurora, e vice-versa.
        assertTrue(today.results.isEmpty())
        assertEquals(listOf("Conversa “Paleta Nebulosa”"), today.conversations.map { it.title })
        val other = personalOsToday(input, aurora2)
        assertEquals(OsRefKind.FLOW, other.results.single().ref.kind)
        assertTrue(other.needs.isEmpty())
        assertTrue((other.results + other.conversations).none { it.ref.projectId == aurora })
        assertEquals("Publicar teste", other.next)
        // Geral: todos os espaços com origem; conversas só do geral.
        val general = personalOsToday(input, null)
        assertEquals("Aurora", general.needs.single().origin)
        assertEquals(listOf(OsGeneralTitle), general.conversations.map { it.origin })
    }

    @Test fun secondDatasetGivesDifferentPriorities() {
        val input = datasetSandbox()
        val general = personalOsToday(input, null)
        assertEquals(listOf(OsItemKind.APPROVAL, OsItemKind.PROPOSAL, OsItemKind.FAILED), general.needs.map { it.kind })
        assertEquals(listOf("Sandbox3D", "Vila Sônia", "Sandbox3D"), general.needs.map { it.origin })
        assertTrue(general.needs[2].detail!!.contains("429"))
        assertEquals("CLI propõe “Revisão offline”", general.needs[1].title)
        assertTrue(personalOsToday(input, vila).needs.all { it.ref.projectId == vila })
    }

    @Test fun questionsAreRecognizedWithOptionalSpace() {
        assertEquals(OsAsk(OsQuestion.WHERE, null), personalQuestion("Onde parei?"))
        assertEquals(OsAsk(OsQuestion.WHERE, "cyberfield"), personalQuestion("Helena, onde parei em Cyberfield?"))
        assertEquals(OsAsk(OsQuestion.NEEDS, null), personalQuestion("O que precisa de mim?"))
        assertEquals(OsAsk(OsQuestion.NEEDS, "aurora ii"), personalQuestion("o que precisa de mim no projeto Aurora II"))
        assertEquals(OsAsk(OsQuestion.NEXT, null), personalQuestion("Qual é o próximo passo?"))
        assertEquals(OsAsk(OsQuestion.NEXT, "aurora"), personalQuestion("qual o próximo passo em Aurora?"))
        assertNull(personalQuestion("Onde fica a paleta Nebulosa?"))
        assertNull(personalQuestion("Resuma o projeto"))
    }

    @Test fun whereStoppedUsesOnlyRecordsOfTheProjectWithSources() {
        val input = datasetAurora()
        val a = personalAnswer(OsAsk(OsQuestion.WHERE, null), input, aurora)
        assertTrue(a.text.contains("**Registrado em Aurora**"))
        assertTrue(a.text.contains("Paleta Nebulosa"))
        assertTrue(a.text.contains("Aguardando resposta · 2/3"))
        assertTrue(a.text.contains("Próxima ação registrada no projeto: Testar contraste"))
        assertTrue("Sugestão separada e marcada", a.text.indexOf("**Sugestão (regra da laCreme") > a.text.indexOf("**Registrado"))
        assertFalse(a.text.contains("Canela"))
        assertTrue(a.sources.map { it.ref.kind }.containsAll(listOf(OsRefKind.THREAD, OsRefKind.FLOW)))
        assertTrue(a.sources.all { it.ref.projectId == aurora })
        val b = personalAnswer(OsAsk(OsQuestion.WHERE, null), input, aurora2)
        assertTrue(b.text.contains("Tema Canela") && !b.text.contains("Nebulosa"))
        assertNotEquals(a.text, b.text)
    }

    @Test fun nothingRecordedMeansNothingInvented() {
        val empty = OsInput(now, listOf(OsProject(aurora, "Aurora")))
        val a = personalAnswer(OsAsk(OsQuestion.WHERE, null), empty, aurora)
        assertTrue(a.text.contains("Não há registros") && a.text.contains("Nada foi inventado"))
        assertTrue(a.sources.isEmpty())
        assertEquals("Nada está esperando por você em Aurora agora.", personalAnswer(OsAsk(OsQuestion.NEEDS, null), empty, aurora).text)
        val missing = personalAnswer(OsAsk(OsQuestion.WHERE, "Abacaxi Lunar 987654"), empty, null)
        assertTrue(missing.text.contains("Não encontrei um espaço chamado “Abacaxi Lunar 987654”"))
        assertTrue(missing.sources.isEmpty())
    }

    @Test fun ambiguityAsksForSelectionAndExactNameWins() {
        val input = datasetAurora().let { it.copy(skills = it.skills + SkillRun("4c4b0a1e-0000-4000-8000-0000000000a9", SummarySkillId,
            "Resumir projeto", "1.0.0", aurora2, "Aurora II", null, SkillOrigin.CHAT, SkillExecutor.DEVICE, destination = "aparelho",
            state = SkillRunState.PREPARED, created = now)) }
        // Geral sem espaço citado, atividade em dois: pede seleção.
        val ask = personalAnswer(OsAsk(OsQuestion.NEXT, null), input, null)
        assertEquals(setOf("Aurora", "Aurora II"), ask.choices.map { it.title }.toSet())
        assertTrue(ask.sources.isEmpty())
        // "Aurora" é exato: não pega Aurora II. "Aur" é ambíguo.
        assertTrue(resolveOsTarget("Aurora", input.projects, null) == OsTarget.Project(input.projects[0]))
        assertTrue(resolveOsTarget("aur", input.projects, null) is OsTarget.Choose)
        // "O que precisa de mim" no geral não é ambíguo: lista tudo com a origem.
        val needs = personalAnswer(OsAsk(OsQuestion.NEEDS, null), input, null)
        assertTrue(needs.text.contains("_Aurora_") && needs.text.contains("_Aurora II_"))
        assertEquals(2, needs.sources.size)
    }

    @Test fun nextStepSeparatesRecordFromSuggestionPerDataset() {
        val a = personalAnswer(OsAsk(OsQuestion.NEXT, null), datasetAurora(), aurora)
        assertTrue(a.text.contains("Pendência mais urgente: Fluxo “Preparar atualização do projeto”"))
        assertTrue(a.text.contains("Resolva “Fluxo “Preparar atualização do projeto”” primeiro"))
        val b = personalAnswer(OsAsk(OsQuestion.NEXT, null), datasetSandbox(), sandbox)
        assertTrue(b.text.contains("Skill “Resumir projeto”"))
        assertFalse(b.text.contains("Preparar atualização"))
        val c = personalAnswer(OsAsk(OsQuestion.NEXT, "Vila Sônia"), datasetSandbox(), sandbox)
        assertTrue(c.text.contains("Mapear ruas") && c.text.contains("CLI propõe"))
    }

    @Test fun refsRoundTripAndRejectForeignIds() {
        val ref = OsRef(OsRefKind.FLOW, "4c4b0a1e-0000-4000-8000-0000000000f1", aurora, "t1")
        assertEquals(ref, OsRef.decode(ref.encode()))
        assertEquals(OsRef(OsRefKind.THREAD, LegacyHelenaThread, null, LegacyHelenaThread),
            OsRef.decode(OsRef(OsRefKind.THREAD, LegacyHelenaThread, null, LegacyHelenaThread).encode()))
        assertNull(OsRef.decode("fluxo|../../etc|$aurora||"))
        assertNull(OsRef.decode("desconhecido|$aurora|||"))
        assertNull(OsRef.decode("fluxo|$aurora|nao-uuid||"))
    }

    @Test fun chatSourcesKeepLegacyMemoryAndAcceptOnlyValidRecords() {
        val memory = ChatSource("4c4b0a1e-0000-4000-8000-0000000000e1", "Paleta", "Aprovado", "Grafo")
        assertTrue(chatSourceValid(memory))
        val item = personalOsToday(datasetAurora(), aurora).needs.single()
        val source = item.asChatSource()
        assertTrue(chatSourceValid(source))
        assertEquals(item.ref, OsRef.decode(source.ref))
        // Ref adulterado (ID diferente do nodeId) ou id que não é UUID: descartado na leitura.
        assertFalse(chatSourceValid(source.copy(nodeId = "4c4b0a1e-0000-4000-8000-0000000000e9")))
        assertFalse(chatSourceValid(ChatSource("../x", "X", "", "")))
        // Conversa legada do geral é aceita como registro.
        val legacy = OsItem(OsRef(OsRefKind.THREAD, LegacyHelenaThread, null, LegacyHelenaThread), OsItemKind.CONVERSATION, "Conversa", "Conversa", null, OsGeneralTitle, 0)
        assertTrue(chatSourceValid(legacy.asChatSource()))
        val choice = OsProject(aurora2, "Aurora II").asChatSource()
        assertEquals(OsRefKind.PROJECT, OsRef.decode(choice.ref)!!.kind)
    }

    /** Hoje e as respostas dependem só dos registros: mudar os dados muda a resposta, sem texto fixo. */
    @Test fun answersFollowDataChanges() {
        val base = datasetAurora()
        val before = personalAnswer(OsAsk(OsQuestion.NEEDS, null), base, aurora)
        // zEric respondeu e o fluxo concluiu 3/3: nada mais espera você em Aurora; o fluxo vira resultado.
        val finished = base.copy(flows = base.flows.map { r -> if (r.projectId != aurora) r else r.copy(state = WorkflowRunState.DONE,
            steps = r.steps.map { it.copy(state = WorkflowStepState.DONE) }, result = "Nebulosa ok", updated = now - min) },
            tasks = base.tasks.map { t -> t.copy(stages = t.stages.map { it.copy(attempt = Attempt.DONE, text = "Feito") }) })
        val after = personalAnswer(OsAsk(OsQuestion.NEEDS, null), finished, aurora)
        assertTrue(before.text.contains("Esperando por você em Aurora"))
        assertTrue(after.text.startsWith("Nada está esperando por você em Aurora"))
        val today = personalOsToday(finished, aurora)
        assertEquals("Concluído · 3/3", today.results.single().status)
        assertTrue(personalOsItems(finished).none { it.ref.kind == OsRefKind.TASK })   // tarefa 1/1 do fluxo não duplica
    }
}
