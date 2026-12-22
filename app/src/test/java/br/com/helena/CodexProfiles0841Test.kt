package br.com.helena

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.4.1 · Codex por perfil: mesmos vetores do service.js (Node), estado, autorização por projeto e correções de auditoria. */
class CodexProfiles0841Test {
    private val master = "ab".repeat(32)
    private val instance = "00112233445566778899aabb"

    @Test fun derivationMatchesBridge() {
        assertEquals("ad4cd9707aa5da172a608da33cff5b15a6fc0ad2ddc6c2ff30d9ad3661f96824", codexProjectToken(master, "default", "projA"))
        assertEquals(listOf(27081, 35576, 42166, 50868), codexProfilePorts(master, "default"))
        // O token de A nunca é o de B, nem o de outro perfil.
        assert(codexProjectToken(master, "default", "projA") != codexProjectToken(master, "default", "projB"))
        assert(codexProjectToken(master, "default", "projA") != codexProjectToken(master, "trabalho", "projA"))
    }

    @Test fun helloNeedsProofOfTheProfileKey() {
        val c = "0123456789abcdef0123456789abcdef"
        val ok = JSONObject().put("v", 1).put("perfil", "default").put("projeto", "projA").put("instancia", instance)
            .put("destino", "projA-$instance").put("mac", "51599a29edd4f6d7d5f80011bc5273219c93d91921716c7c581703921e75011a")
        assertEquals(CodexHello(instance, "projA-$instance"), parseCodexHello(ok, master, "default", "projA", c))
        // Porta ocupada por outro processo: sem a chave, a prova não confere e nenhum token é enviado.
        assertNull(parseCodexHello(JSONObject(ok.toString()).put("mac", "0".repeat(64)), master, "default", "projA", c))
        assertNull(parseCodexHello(ok, master, "default", "projA", "f".repeat(32)))
        assertNull(parseCodexHello(ok, master, "default", "projB", c))
        assertNull(parseCodexHello(JSONObject(ok.toString()).put("destino", "projB-$instance"), master, "default", "projA", c))
        assertNull(parseCodexHello(ok, master, "trabalho", "projA", c))
    }

    @Test fun pairingDecryptsOnlyWithMatchingProofs() {
        val code = parseCodexPairCode("41873-abcde-12345")!!
        assertEquals(CodexPairCode(41873, "ABCDE12345"), code)
        assertEquals("ABCDE12345", parseCodexPairCode(" 41873 abcde 1234s".replace('s', '5'))!!.secret)
        assertEquals("0A1B1C1D1E", parseCodexPairCode("41873-OAIBL-CIDLE")!!.secret)
        assertNull(parseCodexPairCode("80-ABCDE-12345"))
        assertNull(parseCodexPairCode("41873-ABCDE-1234"))
        assertNull(parseCodexPairCode("41873-ABCDE-1234U"))
        val pairing = CodexPairing(code, "default", "11".repeat(16))
        val first = JSONObject().put("v", 1).put("perfil", "default").put("instancia", instance).put("sn", "22".repeat(16))
        val second = pairing.secondBody(first)!!
        assertEquals("85eed7a12ee727af65c982680e1a3724c89c7f3504e2304dbc56582cece5ee28", second.getString("prova"))
        val reply = JSONObject().put("v", 1).put("perfil", "default").put("instancia", instance).put("iv", "BwcHBwcHBwcHBwcH")
            .put("ct", "bMLrcLhcxIOY/rkca+xbm+O4CzUiaTJfd0CatoIIsnLnE5TDMrrbOVdt7hFlA5gt")
            .put("prova", "47de028a88e31264ac1cc6f23fa8b769216070eebd0698f1120c8e90912ceaac")
        assertEquals(master, pairing.master(first, reply))
        assertNull(pairing.master(first, JSONObject(reply.toString()).put("prova", "0".repeat(64))))
        assertNull(pairing.master(first, JSONObject(reply.toString()).put("ct", "AAAA" + reply.getString("ct").drop(4))))
        assertNull(CodexPairing(parseCodexPairCode("41873-ABCDE-12346")!!, "default", "11".repeat(16)).master(first, reply))
    }

    @Test fun profileEndpointsAndControlReplies() {
        assertNull(bridgeUrlIssue("http://127.0.0.1:27081/p/projA/mcp"))
        assertNull(bridgeUrlIssue("http://127.0.0.1:27081/mcp"))
        assertNotNull(bridgeUrlIssue("http://127.0.0.1:27081/p/../mcp"))
        assertNotNull(bridgeUrlIssue("http://127.0.0.1:27081/p/a/b/mcp"))
        assertEquals("http://127.0.0.1:27081/p/projA/mcp", codexProjectEndpoint("http://127.0.0.1:27081/", "projA"))
        assertNotNull(codexProfileBaseIssue("http://localhost:27081/"))
        val ready = """{"v":1,"ok":true,"state":"ready","escopo":"perfil","profile":"default","url":"http://127.0.0.1:27081/","instance":"$instance"}"""
        assertEquals(ControlReply.ProfileReady("http://127.0.0.1:27081/", instance, null), parseProfileControlReply(ready, ControlOp.PROFILE_START, "default"))
        assertTrue(parseProfileControlReply(ready, ControlOp.PROFILE_START, "trabalho") is ControlReply.Invalid)
        assertTrue(parseProfileControlReply(ready, ControlOp.PROFILE_PAIR, "default") is ControlReply.Invalid)
        val pair = ready.dropLast(1) + ""","codigo":"27081-ABCDE-12345"}"""
        assertEquals("27081-ABCDE-12345", (parseProfileControlReply(pair, ControlOp.PROFILE_PAIR, "default") as ControlReply.ProfileReady).code)
        assertTrue(parseProfileControlReply(pair.replace("27081-", "27082-"), ControlOp.PROFILE_PAIR, "default") is ControlReply.Invalid)
        assertTrue(parseProfileControlReply(ready.dropLast(1) + ""","token":"x"}""", ControlOp.PROFILE_START, "default") is ControlReply.Invalid)
        assertEquals(listOf(TermuxPaths.Control, "perfil", "parear", "default"), controlArguments(ControlOp.PROFILE_PAIR, "projA", "default"))
        assertEquals(listOf(TermuxPaths.Control, "start", "projA", "default"), controlArguments(ControlOp.START, "projA", "default"))
    }

    @Test fun stateKeepsLinksAuthorizationsAndOldFiles() {
        val a = "11111111-1111-1111-1111-111111111111"; val b = "22222222-2222-2222-2222-222222222222"
        var s = CodexState().putLink(CodexLink("default", "http://127.0.0.1:27081/", instance, CodexLinkState.ONLINE))
        s = authorizeProfile(authorizeProfile(s, a, "default"), b, "default")
        s = addCodexProfile(s, "trabalho", "Trabalho").first!!
        s = authorizeProfile(s, a, "trabalho")
        s = s.put(CodexChannel(a, "default", state = CodexChannelState.VERIFIED, paired = true, via = "perfil", instance = instance))
        val back = CodexState.decode(JSONObject(s.encode().toString()))
        assertEquals(setOf("default", "trabalho"), back.authorized[a])
        assertEquals(setOf("default"), back.authorized[b])
        assertEquals(CodexLinkState.ONLINE, back.link("default")!!.state)
        // AUD-COD-03 · “verificado” não sobrevive a reabrir o app.
        assertEquals(CodexChannelState.READY, back.channel(a, "default")!!.state)
        assertEquals("perfil", back.channel(a, "default")!!.via)
        // Revogar um projeto não afeta o outro nem o perfil.
        val revoked = revokeProjectProfile(back, b, "default")
        assertNull(revoked.authorized[b]); assertTrue(revoked.isAuthorized(a, "default"))
        // Arquivo da 0.8.4 (sem links/authorized) continua legível.
        val old = JSONObject(s.encode().toString()).apply { remove("links"); remove("authorized") }
        assertTrue(CodexState.decode(old).links.isEmpty())
        // Remover perfil apaga ligação e autorizações dele.
        val removed = removeCodexProfile(back.copy(channels = emptyList()), "trabalho").first!!
        assertEquals(setOf("default"), removed.authorized[a])
    }

    @Test fun summaryOffersOneNextAction() {
        val ch = CodexChannel("p", "default", serverId = "s", state = CodexChannelState.VERIFIED, paired = true)
        assertEquals(CodexAction.PAIR, codexSummary(null, null, false, "Conta principal").action)
        assertEquals(CodexAction.CONNECT, codexSummary(CodexLink("default", state = CodexLinkState.ONLINE), null, false, "C").action)
        assertNull(codexSummary(CodexLink("default", state = CodexLinkState.ONLINE), ch, true, "C").action)
        assertEquals(CodexAction.RECONNECT, codexSummary(CodexLink("default", state = CodexLinkState.OFFLINE), ch, true, "C").action)
    }

    @Test fun auditFixesDedupAndChoiceScope() {
        // AUD-COD-07 · texto integral; acima do limite gravado nunca vira “o mesmo pedido”.
        assertTrue(sameOrchestrationRequest("Faça X", "Faça X"))
        val long = "a".repeat(MaxOrchestrationRequest)
        assertFalse(sameOrchestrationRequest(long, long + "b"))
        assertFalse(sameOrchestrationRequest("Faça X", "Faça X agora"))
        // AUD-ORQ-03 · escolha pendente só no mesmo projeto e conversa, até vencer.
        val choice = OrqChoice(true, listOf("r1"), "A", "t1", created = 1_000)
        assertTrue(choice.matches("A", "t1", 2_000))
        assertFalse(choice.matches("B", "t1", 2_000))
        assertFalse(choice.matches("A", "t2", 2_000))
        assertFalse(choice.matches("A", "t1", 1_000 + OrqChoice.ChoiceTtl + 1))
    }

    @Test fun bridgeAssetMatchesSourceWithoutTests() {
        val asset = listOf(java.io.File("src/main/assets/helena-bridge.zip"), java.io.File("app/src/main/assets/helena-bridge.zip")).first { it.isFile }
        val names = java.util.zip.ZipFile(asset).use { z -> z.entries().toList().map { it.name } }
        assertTrue("helena-bridge/service.js" in names && "helena-bridge/control.js" in names)
        assertFalse(names.any { it.endsWith(".test.js") || it.endsWith("fixture.js") })
        val control = java.util.zip.ZipFile(asset).use { z -> z.getInputStream(z.getEntry("helena-bridge/control.js")).readBytes().toString(Charsets.UTF_8) }
        assertTrue(control.contains("const Versao='$BridgeAssetVersion'"))
        val source = listOf(java.io.File("../tools/helena-bridge/control.js"), java.io.File("tools/helena-bridge/control.js")).first { it.isFile }.readText()
        assertEquals(source, control)
    }
}
