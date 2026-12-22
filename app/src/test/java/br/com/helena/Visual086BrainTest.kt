package br.com.helena

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.8.6 R2 · Grafo do Segundo Cérebro com grafos fictícios (demoBrainGraph). Nada é gravado. */
class Visual086BrainTest {
    private fun atlas(n: Int, scope: AtlasScope = AtlasScope()) = brainAtlas(demoBrainGraph(n), emptyList(), scope)

    @Test fun estadosDistintos() {
        val empty = AtlasLayout()
        assertEquals(Visual086GraphState.LOADING, visual086GraphState(10, empty, computing = true, filtered = false, focused = false))
        assertEquals(Visual086GraphState.EMPTY, visual086GraphState(0, empty, false, false, false))
        assertEquals(Visual086GraphState.FILTERED, visual086GraphState(10, empty, false, true, false))
        assertEquals(Visual086GraphState.FOCUS_EMPTY, visual086GraphState(10, empty, false, false, true))
        assertEquals(Visual086GraphState.READY, visual086GraphState(1, atlas(1), false, false, false))
    }

    @Test fun vazioEUmNo() {
        assertTrue(atlas(0).empty)
        val one = atlas(1)
        assertEquals(1, one.nodes.size)
        assertEquals("1 conhecimento · 0 áreas · 0 relações", visual086GraphStats(one))
        assertTrue(visual086Neighbors(one, 0).isEmpty())
        assertEquals(Muted, visual086AreaColors(one)[one.nodes[0].cluster])
    }

    @Test fun contagensReaisSemSugestoes() {
        val g = demoBrainGraph(50)
        val proposal = BrainProposal("s1", "demo", "", relation = BrainEdge("s1", "n10", "n45", "sugerida", "demo", false, 0))
        val l = brainAtlas(g, listOf(proposal), AtlasScope())
        val confirmed = l.edges.count { !it.suggestion }
        assertTrue(l.edges.any { it.suggestion })
        assertTrue(visual086GraphStats(l).endsWith("$confirmed relações"))
        assertEquals(g.nodes.size, l.nodes.size)
    }

    @Test fun areasOrdenadasEComCor() {
        val l = atlas(250)
        val order = visual086AreaOrder(l)
        assertTrue(order.last().orphan)
        val real = order.filter { !it.orphan }
        assertEquals(real.sortedByDescending { it.count }.map { it.count }, real.map { it.count })
        val colors = visual086AreaColors(l)
        assertEquals(l.clusters.size, colors.size)
        // Áreas vizinhas na ordem nunca repetem cor (até o tamanho da paleta).
        assertEquals(real.take(Visual086AreaPalette.size).size, real.take(Visual086AreaPalette.size).map { colors[it.index] }.toSet().size)
        assertEquals(l.clusters.size, l.clusters.map(::visual086AreaKey).toSet().size)
    }

    @Test fun selecaoEAreaAcendemSoOReal() {
        val l = atlas(50)
        val hub = l.index.getValue("p0")
        val lit = visual086Highlight(l, hub, null)
        assertEquals(setOf(hub) + l.neighbors.getValue(hub), lit)
        val area = visual086AreaKey(l.clusters[l.nodes[hub].cluster])
        val members = visual086Highlight(l, null, area)
        assertTrue(members.all { l.nodes[it].cluster == l.nodes[hub].cluster })
        assertTrue(visual086Highlight(l, null, null).isEmpty())
        assertTrue(visual086Highlight(l, null, "inexistente").isEmpty())
        val near = visual086Neighbors(l, hub, 4)
        assertEquals(4, near.size)
        assertTrue(near.all { it in l.neighbors.getValue(hub) })
    }

    @Test fun trocaDeEscopoMantemSoNosExistentes() {
        val g = demoBrainGraph(250)
        val all = brainAtlas(g, emptyList(), AtlasScope())
        val focus = brainAtlas(g, emptyList(), AtlasScope(focus = "p1"))
        val ids = g.nodes.map { it.id }.toSet()
        assertTrue(focus.nodes.size < all.nodes.size)
        assertTrue(focus.nodes.all { it.id in ids })
        val filtered = brainAtlas(g, emptyList(), AtlasScope(filter = setOf(BrainKind.GOAL)))
        assertTrue(filtered.nodes.all { it.kind == BrainKind.GOAL })
        assertTrue(filtered.hiddenByFilter > 0)
    }

    @Test fun nomesLongosNaoQuebramOLayout() {
        val g = demoBrainGraph(30).let { d -> d.copy(nodes = d.nodes.map { it.copy(title = it.title + " ".repeat(3) + "x".repeat(200)) }) }
        val l = brainAtlas(g, emptyList(), AtlasScope())
        assertEquals(30, l.nodes.size)
        assertTrue(l.width > 0f && l.height > 0f)
    }

    @Test fun camera() {
        val l = atlas(250)
        val fit = visual086Frame(l.minX, l.minY, l.maxX, l.maxY, 656, 1100)
        assertTrue(visual086AtOverview(fit, fit))
        val zoomed = visual086Zoom(fit, 1.6f, Offset(328f, 550f), .02f)
        assertFalse(visual086AtOverview(zoomed, fit))
        // O centro da tela fica parado no zoom pelos botões.
        val worldBefore = (Offset(328f, 550f) - fit.offset) / fit.scale
        val worldAfter = (Offset(328f, 550f) - zoomed.offset) / zoomed.scale
        assertEquals(worldBefore.x, worldAfter.x, .01f); assertEquals(worldBefore.y, worldAfter.y, .01f)
        assertEquals(.02f, visual086Zoom(fit, .0001f, Offset.Zero, .02f).scale, 1e-6f)
        val area = visual086FrameArea(l.clusters.first { !it.orphan }, 656, 1100)
        assertTrue(area.scale > fit.scale)
        assertTrue(visual086NodeMinDp(20, false) > visual086NodeMinDp(0, false))
        assertTrue(visual086NodeMinDp(1000, false) <= 7f)
    }

    @Test fun layout250RapidoNoJvm() {
        val start = System.nanoTime()
        repeat(3) { brainAtlas(demoBrainGraph(250, seed = it), emptyList(), AtlasScope()) }
        val ms = (System.nanoTime() - start) / 3_000_000
        assertTrue("layout de 250 nós levou $ms ms", ms < 1500)
    }

    @Test fun recortesDeMemoriaContamOReal() {
        val g = demoBrainGraph(20).copy(inactiveNodes = setOf("n5", "n6"), hiddenNodes = setOf("n6", "n7"))
        assertEquals(20, visual086MemoryCount(g, Visual086MemoryView.ALL))
        assertEquals(18, visual086MemoryCount(g, Visual086MemoryView.ACTIVE))
        assertEquals(2, visual086MemoryCount(g, Visual086MemoryView.INACTIVE))
        assertEquals(2, visual086MemoryCount(g, Visual086MemoryView.HIDDEN))
        assertTrue(visual086MemoryMatches(g, "n6", Visual086MemoryView.HIDDEN) && visual086MemoryMatches(g, "n6", Visual086MemoryView.INACTIVE))
        assertFalse(visual086MemoryMatches(g, "n1", Visual086MemoryView.INACTIVE))
    }
}
