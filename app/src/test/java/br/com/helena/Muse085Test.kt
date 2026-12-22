package br.com.helena

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 0.8.5 · Frente Muse: titulo, origem explicita, concessao, integridade, downloads e Gemini. */
class Muse085Test {
    @get:Rule val temp = TemporaryFolder()

    @Test fun tituloCodexRespeitaLimiteSemAlterarPedido() {
        for (n in listOf(42, 43, 44, 48, 80)) {
            val text = "a".repeat(n)
            val title = codexPlanTitle(text)
            assertTrue("$n -> ${title.length}", title.length <= MaxWorkflowNameLength)
            assertEquals("a".repeat(n), text)
        }
        assertEquals(60, codexPlanTitle("a".repeat(43)).length)
        // Multilinha: so a primeira linha no titulo.
        assertEquals("Pedido ao Codex · primeira", codexPlanTitle("primeira\nsegunda linha longa"))
        // Emoji cruzando o orcamento nao deixa surrogate orfao.
        val emoji = codexPlanTitle("a".repeat(41) + "🌙" + "b".repeat(10))
        assertFalse(emoji.last().isHighSurrogate())
        assertTrue(emoji.length <= MaxWorkflowNameLength)
        // Controle ISO (tab) removido.
        assertFalse(codexPlanTitle("com\ttab").any(Char::isISOControl))
    }

    @Test fun origemExplicitaSoArrobaCodex() {
        assertTrue(codexAsk("@codex faca X")!!.explicit)
        assertTrue(codexAsk("@codex/trabalho faca X")!!.explicit)
        assertFalse(codexAsk("Codex: faca X")!!.explicit)
        assertFalse(codexAsk("peca ao Codex que faca X")!!.explicit)
        assertFalse(CodexAsk("default", "texto do seletor armado").explicit)
    }

    @Test fun statusRestritoEstritoEAusenteFechado() {
        val base = JSONObject("""{"perfil":"default","autenticado":"sim","cota":"disponivel","observadoEm":"2026-12-20T10:00:00Z","origem":"app-server"}""")
        assertFalse(parseCodexStatus(base)!!.restricted)
        assertTrue(parseCodexStatus(JSONObject(base.toString()).put("restrito", true))!!.restricted)
        assertNull(parseCodexStatus(JSONObject(base.toString()).put("restrito", "sim")))
    }

    @Test fun concessaoDiretaSoComAutorizacaoEPerfil() {
        val project = "11111111-1111-4111-8111-111111111111"
        val server = "22222222-2222-4222-8222-222222222222"
        val grant = DirectGrant(project, "default", 7, "proj1-inst", "inst", server, "a".repeat(64), 1)
        val state = CodexState(
            authorized = mapOf(project to setOf("default")),
            direct = listOf(grant), manualApprovals = setOf("$project/default"))
        val decoded = CodexState.decode(state.encode())
        assertEquals(grant, decoded.directGrant(project, "default"))
        assertTrue("$project/default" in decoded.manualApprovals)
        // Sem autorizacao no projeto, a concessao cai na leitura (fail-closed).
        val orphan = CodexState.decode(state.copy(authorized = emptyMap()).encode())
        assertNull(orphan.directGrant(project, "default"))
        // Arquivo antigo sem os campos novos abre sem concessao.
        val legacy = state.encode().apply { remove("direct"); remove("manualApprovals") }
        assertTrue(CodexState.decode(legacy).direct.isEmpty())
        // Revogar projeto limpa concessao e aprovacao manual daquele par.
        val revoked = revokeProjectProfile(state, project, "default")
        assertTrue(revoked.direct.isEmpty() && revoked.manualApprovals.isEmpty())
    }

    @Test fun codexStoreCorrompidoQuarentenaSemSobrescrever() {
        val dir = temp.newFolder("codex")
        val file = File(dir, "codex-v1.json")
        file.writeText("{ truncado")
        val store = CodexStore(dir)
        store.load()
        assertTrue(store.corrupt)
        assertEquals("{ truncado", file.readText())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("codex-v1.json.corrupt-") })
        try {
            store.save(CodexState())
            fail("save deveria recusar sobrescrever registro corrompido")
        } catch (_: IllegalStateException) {
            // esperado
        }
        assertEquals("{ truncado", file.readText())
    }

    @Test fun skillsAbertasNuncaPodadasPorAntiguidade() {
        fun run(id: String, state: SkillRunState) = SkillRun(
            id = java.util.UUID.nameUUIDFromBytes(id.toByteArray()).toString(), skillId = "s", skillName = "S", skillVersion = "1", projectId = "11111111-1111-4111-8111-111111111111",
            projectTitle = "P", thread = null, origin = SkillOrigin.WORKSPACE,
            executor = SkillExecutor.DEVICE, destination = "aparelho", state = state, created = 1)
        val runs = listOf(run("aberta-antiga", SkillRunState.WAITING)) +
            (1..130).map { run("fechada-$it", SkillRunState.DONE) }
        val decoded = decodeSkillRuns(encodeSkillRuns(runs))
        assertEquals(runs.first().id, decoded.first().id)
        assertEquals(SkillRunState.WAITING, decoded.first().state)
        assertEquals(runs.takeLast(MaxSkillRuns - 1).map { it.id }, decoded.drop(1).map { it.id })
        assertEquals(MaxSkillRuns, decoded.size)
    }

    @Test fun escopoProjetoPreservaInativos() {
        val projectId = "proj1"
        val root = BrainNode(brainProjectId(projectId), "Projeto", "", BrainKind.PROJECT, BrainOrigin.PROJECT_STORE, projectId, 1, 1)
        val doc = BrainNode(brainId("doc1"), "Doc", "corpo", BrainKind.DOCUMENT, BrainOrigin.MARKDOWN, "doc.md", 1, 1)
        val graph = BrainGraph(
            nodes = listOf(root, doc),
            edges = listOf(BrainEdge(brainId("e1"), root.id, doc.id, "documento original", "evidencia", true, 1)),
            inactiveNodes = setOf(doc.id))
        val scoped = graph.forSpace(projectId, SpaceLinks())
        assertTrue(doc.id in scoped.inactiveNodes)
        assertTrue(scoped.withoutInactive().nodes.none { it.id == doc.id })
    }

    @Test fun hostsPonteSeparadosDeLogin() {
        val chatgpt = AccountTab("1", Provider.CHATGPT, "ChatGPT", Provider.CHATGPT.home)
        assertTrue("chatgpt.com" in chatgpt.bridgeHosts)
        assertFalse("auth.openai.com" in chatgpt.bridgeHosts)
        assertFalse("auth0.openai.com" in chatgpt.bridgeHosts)
        val gemini = AccountTab("2", Provider.GEMINI, "Gemini", Provider.GEMINI.home)
        assertTrue(gemini.bridgeHosts.isEmpty())
        val muse = AccountTab("3", Provider.MUSE, "Muse", Provider.MUSE.home)
        assertTrue(muse.bridgeHosts.isEmpty())
    }

    @Test fun scriptDownloadFluxoComTetoEGesto() {
        val script = TabDownloadScript.install
        assertTrue(script.contains("declared > 0")) // blob() so com tamanho declarado no teto
        assertTrue(script.contains("getReader()"))
        assertTrue(script.contains("AbortController"))
        assertTrue(script.contains("recentTap"))
        assertTrue(TabDownloadScript.prepare("blob:https://chatgpt.com/x", "a.png").contains(", true)"))
    }

    @Test fun opcoesGeminiExplicitasSemPromessa() {
        val options = geminiOptions(apiConfigured = false, apiFreeConfirmed = false)
        assertEquals(3, options.size)
        assertTrue(options[1].detail.contains("não entra nesta aba") || options[1].detail.contains("nao entra"))
        assertFalse(options[2].available)
        val configured = geminiOptions(apiConfigured = true, apiFreeConfirmed = false)
        assertTrue(configured[2].available)
        assertTrue(configured[2].detail.contains("sem promessa"))
    }

    @Test fun versaoAtivaPonteNoContrato() {
        val reply = parseProfileControlReply(
            """{"v":1,"ok":true,"state":"ready","escopo":"perfil","profile":"default","url":"http://127.0.0.1:27081/","instance":"0123456789abcdef01234567","versao":"0.8.5"}""",
            ControlOp.PROFILE_START, "default")
        assertTrue(reply is ControlReply.ProfileReady)
        assertEquals("0.8.5", (reply as ControlReply.ProfileReady).bridgeVersion)
        val bad = parseProfileControlReply(
            """{"v":1,"ok":true,"state":"ready","escopo":"perfil","profile":"default","url":"http://127.0.0.1:27081/","instance":"0123456789abcdef01234567","versao":"x"}""",
            ControlOp.PROFILE_START, "default")
        assertTrue(bad is ControlReply.Invalid)
    }
}
