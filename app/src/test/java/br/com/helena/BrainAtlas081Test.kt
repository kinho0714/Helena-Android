package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.1 · Layout do grafo global: só dados fictícios em memória, nada gravado. */
class BrainAtlas081Test {
    private fun atlas(n: Int, scope: AtlasScope = AtlasScope()) = brainAtlas(demoBrainGraph(n), emptyList(), scope)

    @Test fun emptyAndSingle() {
        assertTrue(atlas(0).empty)
        val one = atlas(1)
        assertEquals(1, one.nodes.size)
        assertEquals("Sem conexões", one.clusters.single().title)
    }

    @Test fun clustersUseRealProjectTitlesAndOrphanRegion() {
        val l = atlas(85)
        assertEquals(85, l.nodes.size)
        assertTrue(l.clusters.any { it.title == "Cyberfield" })
        val orphan = l.clusters.single { it.orphan }
        assertEquals(l.nodes.count { it.degree == 0 }, orphan.count)
        assertEquals(85, l.clusters.sumOf { it.count })
        // Núcleos não se sobrepõem.
        l.clusters.forEach { a -> l.clusters.filter { it.index > a.index }.forEach { b ->
            val d = kotlin.math.hypot(a.x - b.x, a.y - b.y)
            assertTrue("${a.title} x ${b.title}", d >= a.r + b.r - 0.5f)
        } }
    }

    @Test fun deterministicAndFastFor1000() {
        val started = System.nanoTime()
        val a = atlas(1000)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals(1000, a.nodes.size)
        assertTrue("layout levou $ms ms", ms < 3000)
        assertEquals(a.nodes, atlas(1000).nodes)
    }

    @Test fun focusKeepsNeighbourhoodWithoutTwelveLimit() {
        val g = demoBrainGraph(85)
        val hub = g.nodes.first { it.kind == BrainKind.PROJECT }.id
        val degree = g.edges.count { it.from == hub || it.to == hub }
        assertTrue(degree > 12)
        val local = brainAtlas(g, emptyList(), AtlasScope(focus = hub))
        assertTrue(local.nodes.size > degree)
        assertTrue(local.nodes.size < 85)
    }

    @Test fun suggestionsAreDashedAndNeverFacts() {
        val g = demoBrainGraph(85)
        val p = BrainProposal("s1", "demo", "trecho", relation = BrainEdge("x", "n10", "n30", "sugestão", "similaridade", true, 0))
        val shown = brainAtlas(g, listOf(p), AtlasScope(suggestions = true))
        assertEquals(1, shown.edges.count { it.suggestion })
        val i = shown.index.getValue("n10"); val j = shown.index.getValue("n30")
        assertTrue(j !in shown.neighbors[i].orEmpty() || g.edges.any { (it.from == "n10" && it.to == "n30") || (it.from == "n30" && it.to == "n10") })
        val hidden = brainAtlas(g, listOf(p), AtlasScope(suggestions = false))
        assertEquals(0, hidden.edges.count { it.suggestion })
        assertEquals(g.edges.size, hidden.edges.size)
    }

    @Test fun filterCountsHiddenItems() {
        val l = atlas(85, AtlasScope(filter = setOf(BrainKind.PROJECT)))
        assertTrue(l.nodes.all { it.kind == BrainKind.PROJECT })
        assertEquals(85 - l.nodes.size, l.hiddenByFilter)
    }
}
