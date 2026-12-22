package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelenaToolsTest {
    private val text = setOf(OfficePermission.OFFICE_TEXT)
    private fun member(name: String, kind: OfficeKind, availability: OfficeAvailability = OfficeAvailability.AVAILABLE,
        enabled: Boolean = true, permissions: Set<OfficePermission> = text, tab: String? = null) =
        TeamMember(brainId("m:$name"), name, kind, if (kind == OfficeKind.WEB) "ChatGPT" else name, enabled, permissions,
            availability, OfficeActivity.IDLE, null, tabLabel = tab, canText = true)

    private fun world() = ToolWorld(
        team = listOf(
            member("zEric · ChatGPT", OfficeKind.WEB, OfficeAvailability.AVAILABLE, tab = "zEric"),
            member("Gemini", OfficeKind.API),
            member("OpenRouter", OfficeKind.API, OfficeAvailability.UNAVAILABLE),
            member("Redator", OfficeKind.WEB, enabled = false, tab = "Claude pessoal")
        ),
        tabs = listOf(TabInfo("t1", "zEric", "ChatGPT", "sessão ativa", "zEric · ChatGPT"),
            TabInfo("t2", "Pesquisa", "Gemini", "status indeterminado", null)),
        activities = listOf(ActivityInfo("a", "Laboratório · LFM", WorkStatus.PAUSED, "Pausada")),
        memory = { recallMemory(BrainGraph(), it) }
    )

    @Test fun registryDescribesToolsAndReservedSkills() {
        val registry = HelenaTools.registry
        assertTrue(registry.tools.size >= 10)
        registry.tools.forEach { assertTrue(it.description.isNotBlank() && it.output.isNotBlank()) }
        val skills = registry.tools.filter { it.name.startsWith("skill.") }
        assertEquals(3, skills.size)
        assertTrue(skills.none { it.available })
        val manifest = registry.manifest()
        assertTrue(HelenaTools.ListTeam in manifest && "skill." !in manifest && HelenaTools.MemoryReorganize !in manifest)
        val custom = ToolRegistry()
        custom.register(ToolSpec("skill.teste", "Teste", "d", emptyList(), "o", ToolPermission.READ, ToolEnvironment.DEVICE))
        assertTrue(runCatching { custom.register(custom.tools.single()) }.isFailure)
    }

    @Test fun parsesAndValidatesStructuredCalls() {
        val call = parseToolCall("```json\n{\"ferramenta\":\"memoria.consultar\",\"argumentos\":{\"consulta\":\"Cyberfield\"}}\n```")
        assertEquals(ToolCall(HelenaTools.MemoryQuery, mapOf("consulta" to "Cyberfield")), call)
        assertNull(parseToolCall("Claro! Aqui está a resposta."))
        assertNull(parseToolCall("{\"ferramenta\":\"x\",\"extra\":1}"))
        assertTrue(validateToolCall(ToolCall("nada")).single().startsWith("Ferramenta desconhecida"))
        assertTrue(validateToolCall(ToolCall(HelenaTools.MemoryQuery)).contains("Informe consulta."))
        assertTrue(validateToolCall(ToolCall(HelenaTools.ListTeam, mapOf("filtro" to "metade"))).isNotEmpty())
        assertTrue(validateToolCall(ToolCall(HelenaTools.ListTeam, mapOf("x" to 1))).any { "desconhecida" in it })
        assertTrue(validateToolCall(ToolCall(HelenaTools.Delegate, mapOf("pedido" to "senha: hunter2 password=abc123456"))).isNotEmpty())
        assertTrue(validateToolCall(ToolCall("skill.editar_midia", mapOf("arquivo" to "a.png"))).any { "reservada" in it })
        assertTrue(validateToolCall(ToolCall(HelenaTools.MemoryReorganize), fromModel = true).any { "usuário" in it })
    }

    @Test fun identifiesReallyAvailableEmployees() {
        val all = executeTool(ToolCall(HelenaTools.ListTeam), world())
        assertEquals(ToolOutcome.EXECUTED, all.outcome)
        assertTrue(all.real)
        assertTrue("zEric · ChatGPT" in all.text && "fluxo assistido" in all.text && "atribuições desligadas" in all.text)
        val ready = executeTool(ToolCall(HelenaTools.ListTeam, mapOf("filtro" to "disponiveis")), world())
        assertTrue("zEric" in ready.text && "Gemini" in ready.text)
        assertFalse("OpenRouter" in ready.text.substringBefore("de 4"))
        assertFalse("Redator" in ready.text)
        assertTrue("2 de 4 pronto(s)" in ready.text)
    }

    @Test fun parsesDelegationWithAndWithoutSeparators() {
        val names = world().team.flatMap(::memberAliases)
        assertEquals(Delegation("zeric", "escrever um resumo do Cyberfield"), parseDelegation("Peça para o zEric escrever um resumo do Cyberfield", names))
        assertEquals(Delegation("zeric", "escreva um slogan"), parseDelegation("Helena, delegue para zEric: escreva um slogan", names))
        assertEquals(Delegation("zeric", "resuma o texto abaixo"), parseDelegation("Na aba zEric, resuma o texto abaixo", names))
        assertEquals(Delegation("gemini", "traduzir o release"), parseDelegation("Use o Gemini para traduzir o release", names))
        assertEquals(Delegation(null, "escreva três títulos"), parseDelegation("/equipe escreva três títulos", names))
        assertEquals(Delegation("zeric · chatgpt", "criar a legenda"), parseDelegation("Mande pro zEric · ChatGPT criar a legenda", names))
        assertNull(parseDelegation("Escreva um poema sobre o mar", names))
        assertNull(parseDelegation("O que você acha do zEric?", names))
    }

    @Test fun resolvesEmployeeByNameTabOrProvider() {
        val w = world()
        assertEquals("zEric · ChatGPT", (resolveMember("zeric", w) as TargetMatch.Found).member.name)
        assertEquals("zEric · ChatGPT", (resolveMember("aba zEric", w) as TargetMatch.Found).member.name)
        assertEquals("Gemini", (resolveMember("gemini", w) as TargetMatch.Found).member.name)
        assertEquals("Pesquisa", (resolveMember("Pesquisa", w) as TargetMatch.TabOnly).tab.label)
        assertEquals(TargetMatch.Missing, resolveMember("Netuno", w))
    }

    @Test fun delegationCreatesApprovalPlanAndExplainsAssistedWebFlow() {
        val web = executeTool(ToolCall(HelenaTools.Delegate, mapOf("pedido" to "Escreva um resumo do Cyberfield", "funcionario" to "zEric")), world())
        assertEquals(ToolOutcome.ASSISTED, web.outcome)
        val effect = web.effect as ToolEffect.CreateTask
        assertEquals(world().team.first().id, effect.employeeId)
        assertTrue("Nada foi enviado" in web.text && "Copiar pedido e abrir aba" in web.text)
        val api = executeTool(ToolCall(HelenaTools.Delegate, mapOf("pedido" to "Escreva um resumo", "funcionario" to "Gemini")), world())
        assertEquals(ToolOutcome.PLANNED, api.outcome)
        // Indisponível, desligado, aba não cadastrada e nome desconhecido são recusados com motivo.
        assertEquals(ToolOutcome.REJECTED, executeTool(ToolCall(HelenaTools.Delegate, mapOf("pedido" to "Escreva", "funcionario" to "OpenRouter")), world()).outcome)
        assertTrue("desligadas" in executeTool(ToolCall(HelenaTools.Delegate, mapOf("pedido" to "Escreva", "funcionario" to "Redator")), world()).text)
        assertTrue("não está cadastrada" in executeTool(ToolCall(HelenaTools.Delegate, mapOf("pedido" to "Escreva", "funcionario" to "Pesquisa")), world()).text)
        assertNull(executeTool(ToolCall(HelenaTools.Delegate, mapOf("pedido" to "Escreva", "funcionario" to "Netuno")), world()).effect)
    }

    @Test fun taskResultIsRecoveredFromOffice() {
        val draft = draftDelegation("Escreva um slogan", null, 5)
        val route = WorkerRoute(brainId("m:Gemini"), "Gemini", OfficeLink(OfficeKind.API, Engine.GEMINI.name), "gemini-2.5-flash", false, false, "")
        val done = draft.copy(approved = true, stages = draft.stages.map { it.copy(route = route, attempt = Attempt.DONE, text = "laCreme, sua equipe de IA", executed = true) })
        val result = executeTool(ToolCall(HelenaTools.TaskResult), world().copy(tasks = listOf(done)))
        assertEquals(ToolOutcome.EXECUTED, result.outcome)
        assertTrue("Concluída" in result.text && "laCreme, sua equipe de IA" in result.text)
        assertEquals(ToolOutcome.NOT_FOUND, executeTool(ToolCall(HelenaTools.TaskResult), world()).outcome)
    }

    @Test fun naturalStateIntents() {
        assertEquals(HelenaIntent.TEAM_READY, stateIntent("Quais funcionários estão disponíveis?")?.first)
        assertEquals(HelenaIntent.TEAM, stateIntent("Helena, liste a equipe")?.first)
        assertEquals(HelenaIntent.TABS, stateIntent("Quais abas estão abertas?")?.first)
        assertNull(stateIntent("Verifique os logins das abas"))
        assertEquals(HelenaIntent.ACTIVITIES, stateIntent("O que está rodando agora?")?.first)
        assertEquals(HelenaIntent.TASK_RESULT, stateIntent("Mostre o resultado da tarefa")?.first)
        assertEquals(HelenaIntent.CAPABILITIES to "zeric", stateIntent("O que o zEric pode fazer?"))
        assertEquals(HelenaIntent.REORGANIZE, stateIntent("Reorganize a memória")?.first)
        assertNull(stateIntent("Escreva um texto sobre equipes de futebol"))
    }

    @Test fun memoryQuestionsAreRecognizedWithoutHijackingGeneralChat() {
        val graph = BrainGraph(nodes = listOf(BrainNode(brainId("c"), "Cyberfield", "Jogo tático", BrainKind.PROJECT, BrainOrigin.USER, "x", 1, 1),
            BrainNode(brainId("f"), "Flutter", "Framework", BrainKind.TECHNOLOGY, BrainOrigin.USER, "x", 1, 1)))
        assertEquals(MemoryAsk("O que você sabe sobre o Cyberfield?", true), memoryQuestion("O que você sabe sobre o Cyberfield?", graph))
        assertTrue(memoryQuestion("Como está o Cyberfield?", graph)!!.explicit)
        assertTrue(memoryQuestion("Qual o status do projeto Abacaxi Lunar 987654?", graph)!!.explicit)
        assertTrue(memoryQuestion("Consulte a memória Projeto Abacaxi Lunar 987654", graph)!!.explicit)
        assertFalse(memoryQuestion("Como configuro o Flutter no Windows?", graph)!!.explicit)
        assertNull(memoryQuestion("Escreva um poema", graph))
        val tool = executeTool(ToolCall(HelenaTools.MemoryQuery, mapOf("consulta" to "Projeto Abacaxi Lunar 987654")),
            world().copy(memory = { recallMemory(graph, it) }))
        assertEquals(ToolOutcome.NOT_FOUND, tool.outcome)
        assertTrue(tool.sources.isEmpty())
    }

    @Test fun protocolAndResultForModel() {
        val protocol = toolProtocol()
        assertTrue("SOMENTE com JSON" in protocol && HelenaTools.MemoryQuery in protocol)
        val json = toolResultForModel(executeTool(ToolCall(HelenaTools.ListTabs), world()))
        assertTrue("\"real\":true" in json && "zEric" in json)
        assertNotNull(parseToolCall("{\"ferramenta\":\"abas.listar\"}"))
    }
}
