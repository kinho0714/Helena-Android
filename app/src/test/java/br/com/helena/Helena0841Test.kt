package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.4.1 · 004 (origem do bloqueio de credencial) e 005 (tarefa simples local sem duplicação). */
class Helena0841Test {
    private val calculator = "Crie uma tarefa para desenvolver um aplicativo de calculadora."

    @Test fun `004 pedido da calculadora nao parece credencial`() {
        assertFalse(sensitiveField(calculator))
        assertNull(credentialOrigin(calculator, listOf("Olá"), null, null, "[execution] Planeje por etapas."))
    }

    @Test fun `004 texto do modulo Genesis dispara o filtro e a origem vira CONTEXT`() {
        // Texto equivalente ao módulo 11 (Autenticação/OTP: preserve …) que bloqueava pedidos de tarefa.
        val genesis = "[execution] Autenticação/OTP: preserve conta e sessão."
        assertTrue(sensitiveField(genesis))
        assertEquals(CredentialOrigin.CONTEXT, credentialOrigin(calculator, emptyList(), null, null, genesis))
    }

    @Test fun `004 origem por categoria segue a ordem pedido historico projeto memoria`() {
        val fake = "token: sk-proj-" + "FAKE".repeat(5) + "1234"
        assertEquals(CredentialOrigin.REQUEST, credentialOrigin("use $fake", listOf(fake), fake, fake, fake))
        assertEquals(CredentialOrigin.HISTORY, credentialOrigin(calculator, listOf(fake), fake, fake))
        assertEquals(CredentialOrigin.PROJECT, credentialOrigin(calculator, emptyList(), fake, fake))
        assertEquals(CredentialOrigin.MEMORY, credentialOrigin(calculator, emptyList(), null, fake))
    }

    @Test fun `005 reconhece criar tarefa simples e extrai o pedido`() {
        assertEquals("Desenvolver um aplicativo de calculadora", simpleTaskRequest(calculator))
        assertEquals("Revisar o contrato", simpleTaskRequest("Helena, crie uma nova tarefa: revisar o contrato"))
        assertEquals("Ligar para o fornecedor", simpleTaskRequest("anote uma tarefa ligar para o fornecedor"))
        assertNull(simpleTaskRequest("Quantas tarefas eu tenho?"))
        assertNull(simpleTaskRequest("crie uma tarefa"))
        assertNull(simpleTaskRequest("Explique como criar uma tarefa para a equipe"))
    }

    @Test fun `005 tarefa aberta igual no mesmo projeto e reaproveitada`() {
        val task = draftDelegation("Desenvolver um aplicativo de calculadora", "p1")
        assertEquals(task.id, existingOpenTask(listOf(task), "p1", "desenvolver um aplicativo de calculadora")?.id)
        assertNull(existingOpenTask(listOf(task), "p2", "Desenvolver um aplicativo de calculadora"))
        assertNull(existingOpenTask(listOf(task.copy(cancelled = true)), "p1", "Desenvolver um aplicativo de calculadora"))
        assertNull(existingOpenTask(listOf(task), "p1", "Outro pedido"))
    }

    @Test fun `006 pausa termica diz que nada repete sob calor e runtime ocupado tem texto claro`() {
        val thermal = localFailureText("temperatura elevada (nível Android 3)")
        assertTrue(thermal.contains("Nenhuma nova geração local"))
        assertTrue(thermal.contains("só é usada se você autorizar"))
        assertEquals(PauseKind.THERMAL, pauseKind(thermal))
        assertTrue(localFailureText("Runtime ocupado por outra inferência local.").contains("encerrando a geração anterior"))
        assertEquals("Outro erro", localFailureText("Outro erro"))
    }

    @Test fun `007 pergunta sobre IAs e respondida localmente separando API aba equipe e aparelho`() {
        assertTrue(asksExecutors("Quais inteligências artificiais estão disponíveis para você utilizar?"))
        assertTrue(asksExecutors("Helena, quais IAs você pode usar?"))
        assertFalse(asksExecutors("Quais modelos de contrato temos?"))
        assertFalse(asksExecutors("Explique o que são inteligências artificiais disponíveis hoje"))
        val text = executorsOverview(listOf("Gemini"), listOf(TabInfo("t", "ChatGPT", "ChatGPT", "Conectada", null)), emptyList(), null)
        assertTrue(text.contains("**APIs conectadas**") && text.contains("• Gemini"))
        assertTrue(text.contains("**Abas assistidas**") && text.contains("ChatGPT"))
        assertTrue(text.contains("0 funcionários, 0 prontos"))
        assertTrue(text.contains("não entra na equipe sozinha"))
    }

    @Test fun `008 escopo explicito e mesmo titulo agrupado sem deduplicar`() {
        fun node(id: String, kind: BrainKind) = BrainNode(id, "Projeto 084", "", kind, BrainOrigin.entries.first(), "s", 0, 0)
        val found = listOf(BrainKind.PROJECT, BrainKind.KNOWLEDGE, BrainKind.TASK).mapIndexed { i, k ->
            RecalledKnowledge(node("n$i", k), KnowledgeStatus.FACT, "Origem $i") }
        val answer = memoryAnswer(MemoryRecall("projetos", found, projectScoped = true))
        assertTrue(answer.contains("Escopo: só este projeto"))
        assertTrue(answer.contains("3 registros distintos"))
        listOf("Projeto ·", "Conhecimento ·", "Tarefa ·").forEach { assertTrue(it, answer.contains(it)) }
        assertTrue(memoryAnswer(MemoryRecall("x", found.take(1), projectScoped = false)).contains("Escopo: memória geral"))
    }

    @Test fun `008 busca global so quando o pedido diz todos os projetos`() {
        assertEquals("calculadora", globalSearchTerm("Busque em todos os projetos por calculadora"))
        assertEquals("Wan", globalSearchTerm("procure nos todos os projetos: Wan?"))
        assertNull(globalSearchTerm("Busque calculadora"))
    }
}
