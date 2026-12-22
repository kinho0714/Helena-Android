package br.com.helena

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

// 0.8.6 R2 · Regras puras do grafo do Segundo Cérebro (cores de área, ordem, contagens, câmera e estados).
// Nada aqui cria nós ou relações: tudo deriva do AtlasLayout calculado a partir do grafo real.

/** Paleta das áreas: tons da identidade roxa da laCreme, com contraste entre vizinhos. */
internal val Visual086AreaPalette = listOf(
    Color(0xFFC6A4F2), // lavanda
    Color(0xFF8CC8F2), // céu
    Color(0xFF9EDCC4), // menta
    Color(0xFFF59AAA), // rosa
    Color(0xFFB4BFFA), // pervinca
    Color(0xFFF2C872), // âmbar
    Color(0xFFE6B2E0), // orquídea
    Color(0xFFFFB48F)  // pêssego
)

/** Chave estável de uma área entre recálculos: o nó-âncora, ou a região sem conexões. */
internal const val Visual086OrphanArea = "__sem_conexoes__"

internal fun visual086AreaKey(cluster: AtlasCluster): String = if (cluster.orphan) Visual086OrphanArea else cluster.anchorId ?: "area-${cluster.title}"

/** Áreas na ordem da tela: maiores primeiro, "Sem conexões" por último. */
internal fun visual086AreaOrder(layout: AtlasLayout): List<AtlasCluster> =
    layout.clusters.sortedWith(compareBy<AtlasCluster> { it.orphan }.thenByDescending { it.count }.thenBy { it.title.lowercase() })

/** Cor de cada área pelo índice do núcleo. A posição na ordem por tamanho escolhe o tom; sem conexões fica neutra. */
internal fun visual086AreaColors(layout: AtlasLayout): Map<Int, Color> {
    val colors = HashMap<Int, Color>()
    var rank = 0
    visual086AreaOrder(layout).forEach { c ->
        colors[c.index] = if (c.orphan) Muted else Visual086AreaPalette[rank++ % Visual086AreaPalette.size]
    }
    return colors
}

/** Resumo com contagens reais: só relações confirmadas, sem sugestões. */
internal fun visual086GraphStats(layout: AtlasLayout): String {
    val nodes = layout.nodes.size
    val areas = layout.clusters.count { !it.orphan }
    val relations = layout.edges.count { !it.suggestion }
    return listOf(
        if (nodes == 1) "1 conhecimento" else "$nodes conhecimentos",
        if (areas == 1) "1 área" else "$areas áreas",
        if (relations == 1) "1 relação" else "$relations relações"
    ).joinToString(" · ")
}

/** Raio mínimo do nó na tela, em dp: cresce com as conexões, para a rede ficar legível já na visão geral. */
internal fun visual086NodeMinDp(degree: Int, anchor: Boolean): Float =
    if (anchor) 6.5f else (2.6f + 1.15f * ln(1f + degree)).coerceAtMost(7f)

/** Vizinhos confirmados de um nó, mais conectados primeiro. */
internal fun visual086Neighbors(layout: AtlasLayout, index: Int, limit: Int = 6): List<Int> =
    layout.neighbors[index].orEmpty().sortedWith(compareByDescending<Int> { layout.nodes[it].degree }
        .thenBy { layout.nodes[it].title.lowercase() }).take(limit)

/** Câmera que enquadra um retângulo do mundo numa tela, com folga. */
internal fun visual086Frame(minX: Float, minY: Float, maxX: Float, maxY: Float, width: Int, height: Int,
    fill: Float = .9f, minScale: Float = .05f, maxScale: Float = 3.5f): AtlasCamera {
    if (width <= 0 || height <= 0) return AtlasCamera(1f, Offset.Zero)
    val w = max(maxX - minX, 1f); val h = max(maxY - minY, 1f)
    val s = (min(width / w, height / h) * fill).coerceIn(minScale, maxScale)
    return AtlasCamera(s, Offset(width / 2f - (minX + w / 2f) * s, height / 2f - (minY + h / 2f) * s))
}

/** Câmera para uma área: o disco inteiro na tela. */
internal fun visual086FrameArea(cluster: AtlasCluster, width: Int, height: Int): AtlasCamera =
    visual086Frame(cluster.x - cluster.r, cluster.y - cluster.r, cluster.x + cluster.r, cluster.y + cluster.r, width, height, .86f, maxScale = 6f)

/** Zoom pelos botões: mantém o ponto central da tela parado. */
internal fun visual086Zoom(camera: AtlasCamera, factor: Float, center: Offset, minScale: Float, maxScale: Float = 6f): AtlasCamera {
    val s = (camera.scale * factor).coerceIn(minScale, maxScale)
    val k = s / camera.scale
    return AtlasCamera(s, (camera.offset - center) * k + center)
}

/** Já está na visão geral? Tolerância pequena para arredondamentos da animação. */
internal fun visual086AtOverview(camera: AtlasCamera, overview: AtlasCamera): Boolean =
    abs(camera.scale - overview.scale) <= overview.scale * .03f &&
        abs(camera.offset.x - overview.offset.x) < 24f && abs(camera.offset.y - overview.offset.y) < 24f

/** Estados da tela do grafo, cada um com mensagem própria. */
internal enum class Visual086GraphState { LOADING, EMPTY, FILTERED, FOCUS_EMPTY, READY }

internal fun visual086GraphState(nodesInGraph: Int, layout: AtlasLayout, computing: Boolean, filtered: Boolean, focused: Boolean): Visual086GraphState = when {
    !layout.empty -> Visual086GraphState.READY
    computing -> Visual086GraphState.LOADING
    nodesInGraph == 0 -> Visual086GraphState.EMPTY
    filtered -> Visual086GraphState.FILTERED
    focused -> Visual086GraphState.FOCUS_EMPTY
    else -> Visual086GraphState.EMPTY
}

/** Nós que acendem: o selecionado e seus vizinhos; sem seleção, a área escolhida inteira. */
internal fun visual086Highlight(layout: AtlasLayout, selected: Int?, area: String?): Set<Int> = when {
    selected != null -> setOf(selected) + layout.neighbors[selected].orEmpty()
    area != null -> layout.clusters.firstOrNull { visual086AreaKey(it) == area }?.let { c ->
        layout.nodes.indices.filter { layout.nodes[it].cluster == c.index }.toSet() } ?: emptySet()
    else -> emptySet()
}

// ---- Biblioteca: estado da memória -----------------------------------------------------------------------------

/** Recortes da Biblioteca pelo estado já gravado de cada item (nada muda ao escolher um recorte). */
internal enum class Visual086MemoryView(val title: String) {
    ALL("Todos"), ACTIVE("Memória ativa"), INACTIVE("Fora da memória ativa"), HIDDEN("Ocultos do grafo")
}

internal fun visual086MemoryMatches(graph: BrainGraph, id: String, view: Visual086MemoryView): Boolean = when (view) {
    Visual086MemoryView.ALL -> true
    Visual086MemoryView.ACTIVE -> id !in graph.inactiveNodes
    Visual086MemoryView.INACTIVE -> id in graph.inactiveNodes
    Visual086MemoryView.HIDDEN -> id in graph.hiddenNodes
}

internal fun visual086MemoryCount(graph: BrainGraph, view: Visual086MemoryView): Int = graph.nodes.count { visual086MemoryMatches(graph, it.id, view) }
