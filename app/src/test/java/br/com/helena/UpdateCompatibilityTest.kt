package br.com.helena

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A 0.7.4 lê os dados gravados pela 0.7.3 sem migração e sem perder campos. */
class UpdateCompatibilityTest {
    private val node = BrainNode(brainId("decisao-aurora"), "Decisão: Aurora usa Postgres", "Aurora usa Postgres.",
        BrainKind.DECISION, BrainOrigin.MARKDOWN, "Conversa", 1, 1)

    @Test
    fun proposalFrom073WithoutLinksIsStillRead() {
        val legacy = JSONObject().put("id", brainId("p1")).put("source", "Conversa").put("quote", "Aurora usa Postgres.")
            .put("to", brainNodeJson(node)).put("reason", "Nova decisão").put("topic", "Aurora")
        val proposal = readBrainProposal(legacy)
        assertTrue(proposal.links.isEmpty())
        assertEquals("Aurora", proposal.topic)
        assertTrue(!proposal.encode().has("links"))
    }

    @Test
    fun linksRoundTrip() {
        val target = brainId("aurora")
        val proposal = BrainProposal(brainId("p2"), "Conversa", "Aurora usa Postgres.", to = node,
            reason = "Nova decisão", topic = "Aurora", links = listOf(ProposalLink(target, "decide sobre")))
        val back = readBrainProposal(proposal.encode())
        assertEquals(proposal.links, back.links)
    }
}
