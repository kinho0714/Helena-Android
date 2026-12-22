package br.com.helena
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class Integration085Test {
    @get:Rule val temp = TemporaryFolder()
    private val p = "11111111-1111-4111-8111-111111111111"
    private val srv = "22222222-2222-4222-8222-222222222222"
    private val status = CodexStatus("default",CodexAuth.YES,CodexQuota.UNKNOWN,null,null,"","",true)
    private val channel = CodexChannel(p,"default",srv,CodexChannelState.VERIFIED,destino="d",instance="i",paired=true,status=status)
    private val state = CodexState(channels=listOf(channel),authorized=mapOf(p to setOf("default")), manualApprovals=setOf("$p/default"))
    private val schema = "a".repeat(64)
    @Test fun directRequiresVerifiedCurrentPairAndManualHistory() {
        assertTrue(state.directReady(p,"default",schema))
        assertFalse(state.directReady(srv,"default",schema))
        assertFalse(state.directReady(p,"business",schema))
        assertFalse(state.directReady(p,"default",null))
        assertFalse(state.copy(manualApprovals=emptySet()).directReady(p,"default",schema))
        for (ch in listOf(channel.copy(paired=false),channel.copy(status=null),
            channel.copy(status=status.copy(restricted=false)),channel.copy(status=status.copy(quota=CodexQuota.LIMIT)),
            channel.copy(status=status.copy(profile="business")),channel.copy(state=CodexChannelState.OFF)))
            assertFalse(state.copy(channels=listOf(ch)).directReady(p,"default",schema))
    }
    @Test fun staleConsentAfterWriteFailureNeverRearmsOnRestart() {
        val old=state.copy(direct=listOf(DirectGrant(p,"default",7,"proj1-inst","inst",srv,schema,1)))
        val home=temp.newFolder()
        val original=File(home,"codex-v1.json")
        original.writeText(old.encode().toString())
        val backup = File(home.parentFile,"prior")
        assertTrue(home.renameTo(backup))
        val bad=home
        bad.writeText("not a directory")
        assertTrue(runCatching { CodexStore(bad).save(old.withoutDirect(p,"default")) }.isFailure)
        assertTrue(bad.delete())
        assertTrue(backup.renameTo(home))
        val restored=CodexStore(home).load()
        assertTrue(restored.direct.isEmpty())
        assertTrue(restored.isAuthorized(p,"default"))
        assertEquals(state.manualApprovals,restored.manualApprovals)
        CodexStore(home).save(old)
        assertTrue(CodexStore(home).load().direct.isEmpty())
    }
    @Test fun riskyRequestsNeedReview() {
        val plain=codexAsk("@codex escreva um slogan")!!
        assertTrue(directText085(plain))
        assertFalse(directText085(plain,true))
        for (s in listOf("Codex: escreva um slogan","@codex use o anexo","@codex leia o arquivo","@codex publicar agora","@codex token: ficticio"))
            assertFalse(directText085(codexAsk(s)!!))
    }
    @Test fun exportVersion() { assertEquals("0.8.5",BridgeAssetVersion) }

    @Test fun pageCannotGrantDownloadOrReuseOtherDocumentsGesture() {
        val g = DownloadGesture085()
        assertFalse(g.consume(20,"a"))
        g.mark(25,"a")
        assertFalse(g.consume(26,"b"))
        assertTrue(g.consume(27,"a"))
        assertFalse(g.consume(28,"a"))
        g.mark(30,"a")
        assertFalse(g.consume(30030,"a"))
    }
    @Test fun originIsOptionalAndProfileIsUnchanged() {
        val tab=AccountTab("tab1",Provider.GEMINI,"Gemini","https://gemini.google.com",originProject=p)
        assertEquals(tab,decodeAccountTabs(encodeAccountTabs(listOf(tab))).single())
        val legacy=decodeAccountTabs(encodeAccountTabs(listOf(tab.copy(originProject=null)))).single()
        assertNull(legacy.originProject)
        assertEquals(tab.profile,legacy.profile)
    }
}
