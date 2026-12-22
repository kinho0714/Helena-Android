package br.com.helena

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 0.8.1 · Atlas do Segundo Cérebro.
 *
 * Layout determinístico e barato, calculado fora da thread principal:
 *  - núcleos (clusters) por projeto: cada nó vai para o projeto mais próximo pelas relações confirmadas;
 *  - componentes sem projeto viram núcleos com o título do nó mais conectado;
 *  - nós sem relação ficam numa região própria ("Sem conexões");
 *  - dentro do núcleo, setores por categoria (subtemas) e preenchimento por área;
 *  - núcleos empacotados numa espiral com raio proporcional ao conteúdo.
 * Sem simulação contínua nem força quadrática: só passos lineares sobre as arestas.
 * Propostas não aprovadas entram apenas como arestas de sugestão (pontilhadas), nunca como fato.
 */

internal const val AtlasSpacing = 22f

internal data class AtlasNode(
    val id: String, val title: String, val kind: BrainKind, val cluster: Int,
    val x: Float, val y: Float, val r: Float, val degree: Int, val source: String, val origin: BrainOrigin
)

internal data class AtlasSub(val kind: BrainKind, val x: Float, val y: Float, val count: Int)

internal data class AtlasCluster(
    val index: Int, val title: String, val anchorId: String?, val x: Float, val y: Float, val r: Float,
    val count: Int, val orphan: Boolean, val subs: List<AtlasSub>, val kind: BrainKind?
)

internal data class AtlasEdge(val from: Int, val to: Int, val suggestion: Boolean, val label: String, val proposalId: String? = null)

/** Ligação agregada entre núcleos (vista geral): quantas relações confirmadas os unem. */
internal data class AtlasBridge(val a: Int, val b: Int, val count: Int)

internal data class AtlasLayout(
    val nodes: List<AtlasNode> = emptyList(),
    val clusters: List<AtlasCluster> = emptyList(),
    val edges: List<AtlasEdge> = emptyList(),
    val bridges: List<AtlasBridge> = emptyList(),
    val minX: Float = 0f, val minY: Float = 0f, val maxX: Float = 0f, val maxY: Float = 0f,
    val hiddenByFilter: Int = 0
) {
    val index: Map<String, Int> by lazy { nodes.withIndex().associate { it.value.id to it.index } }
    val neighbors: Map<Int, Set<Int>> by lazy {
        val map = HashMap<Int, MutableSet<Int>>()
        edges.filter { !it.suggestion }.forEach {
            map.getOrPut(it.from) { HashSet() }.add(it.to); map.getOrPut(it.to) { HashSet() }.add(it.from)
        }
        map
    }
    val empty get() = nodes.isEmpty()
    val width get() = maxX - minX
    val height get() = maxY - minY
}

/** Escopo do atlas: tudo ou foco local em torno de um nó (até dois saltos). */
internal data class AtlasScope(val focus: String? = null, val filter: Set<BrainKind> = emptySet(), val suggestions: Boolean = true)

internal fun atlasKey(graph: BrainGraph, proposals: List<BrainProposal>, scope: AtlasScope): Int {
    var h = scope.hashCode()
    graph.nodes.forEach { h = h * 31 + it.id.hashCode(); h = h * 31 + it.title.hashCode(); h = h * 31 + it.kind.ordinal }
    graph.edges.forEach { h = h * 31 + it.id.hashCode() }
    if (scope.suggestions) proposals.forEach { h = h * 31 + it.id.hashCode() }
    return h
}

/** Cache pequeno por dados e escopo: trocar entre "Tudo" e "Foco" não recalcula. */
internal object AtlasCache {
    private val entries = object : LinkedHashMap<Int, AtlasLayout>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, AtlasLayout>?) = size > 6
    }
    @Synchronized fun get(key: Int) = entries[key]
    @Synchronized fun put(key: Int, value: AtlasLayout) { entries[key] = value }
}

internal fun brainAtlas(graph: BrainGraph, proposals: List<BrainProposal>, scope: AtlasScope): AtlasLayout {
    val byId = graph.nodes.associateBy(BrainNode::id)
    // 1. Conjunto visível.
    var visible: Set<String> = byId.keys
    scope.focus?.takeIf { it in byId }?.let { focus ->
        val adjacency = HashMap<String, MutableSet<String>>()
        graph.edges.forEach {
            adjacency.getOrPut(it.from) { HashSet() }.add(it.to); adjacency.getOrPut(it.to) { HashSet() }.add(it.from)
        }
        val first = adjacency[focus].orEmpty()
        val second = first.flatMap { adjacency[it].orEmpty() }
        visible = (setOf(focus) + first + second.take(400)).filter { it in byId }.toSet()
    }
    val beforeFilter = visible.size
    if (scope.filter.isNotEmpty()) visible = visible.filter { byId.getValue(it).kind in scope.filter || it == scope.focus }.toSet()
    val ids = graph.nodes.map(BrainNode::id).filter { it in visible }
    if (ids.isEmpty()) return AtlasLayout(hiddenByFilter = beforeFilter)
    val position = ids.withIndex().associate { it.value to it.index }
    val confirmed = graph.edges.filter { it.from in position && it.to in position && it.from != it.to }
    val adjacency = Array(ids.size) { ArrayList<Int>() }
    confirmed.forEach { val a = position.getValue(it.from); val b = position.getValue(it.to); adjacency[a].add(b); adjacency[b].add(a) }
    val degree = IntArray(ids.size) { adjacency[it].size }

    // 2. Núcleos: BFS multi-fonte a partir dos projetos.
    val cluster = IntArray(ids.size) { -1 }
    val anchors = ids.indices.filter { byId.getValue(ids[it]).kind == BrainKind.PROJECT && degree[it] > 0 }
        .sortedWith(compareByDescending<Int> { degree[it] }.thenBy { byId.getValue(ids[it]).title.lowercase() })
    val titles = ArrayList<String>(); val anchorIds = ArrayList<String?>(); val clusterKinds = ArrayList<BrainKind?>()
    val queue = ArrayDeque<Int>()
    anchors.forEach { a -> cluster[a] = titles.size; titles += byId.getValue(ids[a]).title; anchorIds += ids[a]; clusterKinds += BrainKind.PROJECT; queue.add(a) }
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        adjacency[current].forEach { next -> if (cluster[next] < 0) { cluster[next] = cluster[current]; queue.add(next) } }
    }
    // Componentes restantes com relação: núcleo nomeado pelo nó mais conectado.
    ids.indices.sortedByDescending { degree[it] }.forEach { start ->
        if (cluster[start] >= 0 || degree[start] == 0) return@forEach
        val id = titles.size
        titles += byId.getValue(ids[start]).title; anchorIds += ids[start]; clusterKinds += byId.getValue(ids[start]).kind
        cluster[start] = id; queue.add(start)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            adjacency[current].forEach { next -> if (cluster[next] < 0) { cluster[next] = id; queue.add(next) } }
        }
    }
    val orphans = ids.indices.filter { cluster[it] < 0 }
    val orphanCluster = if (orphans.isEmpty()) -1 else titles.size.also {
        titles += "Sem conexões"; anchorIds += null; clusterKinds += null
        orphans.forEach { o -> cluster[o] = it }
    }

    // 3. Layout interno de cada núcleo (coordenadas locais).
    val members = Array(titles.size) { ArrayList<Int>() }
    ids.indices.forEach { members[cluster[it]].add(it) }
    val localX = FloatArray(ids.size); val localY = FloatArray(ids.size)
    val radius = FloatArray(titles.size)
    val subs = Array(titles.size) { emptyList<AtlasSub>() }
    members.forEachIndexed { c, list ->
        val anchor = anchorIds[c]?.let { position[it] }
        val rest = list.filter { it != anchor }
        val n = rest.size
        val outer = AtlasSpacing * (sqrt(n.toFloat()) * .62f + if (anchor != null) 1.1f else .6f)
        radius[c] = outer + AtlasSpacing * .9f
        if (anchor != null) { localX[anchor] = 0f; localY[anchor] = 0f }
        if (n == 0) return@forEachIndexed
        val groups = rest.groupBy { byId.getValue(ids[it]).kind }.toSortedMap(compareBy { it.ordinal })
        var start = -PI.toFloat() / 2f
        val inner = if (anchor != null) AtlasSpacing * 1.1f else 0f
        val subList = ArrayList<AtlasSub>()
        groups.forEach { (kind, group) ->
            val span = 2f * PI.toFloat() * group.size / n
            val sorted = group.sortedWith(compareByDescending<Int> { degree[it] }.thenBy { byId.getValue(ids[it]).title.lowercase() })
            var sx = 0f; var sy = 0f
            sorted.forEachIndexed { j, node ->
                val fraction = (j + .5f) / sorted.size
                val rr = sqrt(inner * inner + fraction * (outer * outer - inner * inner))
                val golden = ((j * .618034f) % 1f)
                val angle = start + span * (if (sorted.size == 1) .5f else .08f + .84f * golden)
                localX[node] = cos(angle) * rr; localY[node] = sin(angle) * rr
                sx += localX[node]; sy += localY[node]
            }
            subList += AtlasSub(kind, sx / sorted.size, sy / sorted.size, sorted.size)
            start += span
        }
        subs[c] = subList
    }
    // Relaxamento curto e linear: vizinhos (e sugestões) se aproximam dentro do mesmo núcleo.
    val suggestionPairs = if (!scope.suggestions) emptyList() else proposals.mapNotNull { p ->
        val r = p.relation ?: return@mapNotNull null
        val a = position[r.from] ?: return@mapNotNull null
        val b = position[r.to] ?: return@mapNotNull null
        if (a == b || confirmed.any { (it.from == r.from && it.to == r.to) || (it.from == r.to && it.to == r.from) }) null
        else Triple(a, b, p)
    }
    repeat(6) {
        val pull = .08f
        fun attract(a: Int, b: Int, weight: Float) {
            if (cluster[a] != cluster[b] || cluster[a] == orphanCluster) return
            val dx = localX[b] - localX[a]; val dy = localY[b] - localY[a]
            val anchorA = anchorIds[cluster[a]]?.let { position[it] } == a
            val anchorB = anchorIds[cluster[b]]?.let { position[it] } == b
            if (!anchorA) { localX[a] += dx * pull * weight; localY[a] += dy * pull * weight }
            if (!anchorB) { localX[b] -= dx * pull * weight; localY[b] -= dy * pull * weight }
        }
        confirmed.forEach { attract(position.getValue(it.from), position.getValue(it.to), 1f) }
        suggestionPairs.forEach { attract(it.first, it.second, .5f) }
        // Mantém dentro do núcleo.
        ids.indices.forEach { i ->
            val limit = radius[cluster[i]] - AtlasSpacing * .6f
            val d = sqrt(localX[i] * localX[i] + localY[i] * localY[i])
            if (d > limit && d > 0f) { localX[i] *= limit / d; localY[i] *= limit / d }
        }
    }
    // Separação local barata: grade espacial, só pares na mesma célula/vizinhas.
    separate(ids.size, localX, localY, cluster, AtlasSpacing * .78f)

    // 4. Empacotamento dos núcleos numa espiral (maiores no centro, região sem conexões por último).
    val order = titles.indices.sortedWith(compareBy<Int> { it == orphanCluster }.thenByDescending { radius[it] })
    val cx = FloatArray(titles.size); val cy = FloatArray(titles.size)
    val placed = ArrayList<Int>()
    order.forEach { c ->
        if (placed.isEmpty()) { placed += c; return@forEach }
        var t = 0f
        val gap = AtlasSpacing * 1.4f
        while (true) {
            val rr = AtlasSpacing * 1.6f * t
            val x = cos(t) * rr * .8f; val y = sin(t) * rr * 1.25f
            if (placed.none { p -> val dx = cx[p] - x; val dy = cy[p] - y; dx * dx + dy * dy < (radius[p] + radius[c] + gap).let { it * it } }) {
                cx[c] = x; cy[c] = y; break
            }
            t += max(.08f, min(.6f, radius[c] / max(rr, 1f) * .5f))
        }
        placed += c
    }

    val nodes = ids.indices.map { i ->
        val node = byId.getValue(ids[i])
        val anchor = anchorIds[cluster[i]] == node.id && cluster[i] != orphanCluster
        AtlasNode(node.id, node.title, node.kind, cluster[i], cx[cluster[i]] + localX[i], cy[cluster[i]] + localY[i],
            if (anchor) 9f else 3.6f + 2.2f * ln(1f + degree[i]), degree[i], node.source, node.origin)
    }
    val clusters = titles.indices.map { c ->
        AtlasCluster(c, titles[c], anchorIds[c], cx[c], cy[c], radius[c], members[c].size, c == orphanCluster,
            subs[c].map { it.copy(x = it.x + cx[c], y = it.y + cy[c]) }, clusterKinds[c])
    }
    val edges = confirmed.map { AtlasEdge(position.getValue(it.from), position.getValue(it.to), false, it.label) } +
        suggestionPairs.map { AtlasEdge(it.first, it.second, true, it.third.relation?.label ?: "Sugestão", it.third.id) }
    val bridgeCount = HashMap<Long, Int>()
    confirmed.forEach {
        val a = cluster[position.getValue(it.from)]; val b = cluster[position.getValue(it.to)]
        if (a != b) bridgeCount.merge(min(a, b).toLong() shl 32 or max(a, b).toLong(), 1, Int::plus)
    }
    val bridges = bridgeCount.map { (k, v) -> AtlasBridge((k shr 32).toInt(), (k and 0xffffffffL).toInt(), v) }
    var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
    clusters.forEach { minX = min(minX, it.x - it.r); minY = min(minY, it.y - it.r); maxX = max(maxX, it.x + it.r); maxY = max(maxY, it.y + it.r) }
    return AtlasLayout(nodes, clusters, edges, bridges, minX, minY, maxX, maxY, beforeFilter - ids.size)
}

/** Afasta nós sobrepostos do mesmo núcleo usando uma grade; custo ~O(n). */
private fun separate(n: Int, x: FloatArray, y: FloatArray, cluster: IntArray, minimum: Float) {
    if (n < 2) return
    repeat(3) {
        val grid = HashMap<Long, MutableList<Int>>()
        fun cell(v: Float) = kotlin.math.floor(v / minimum).toLong()
        for (i in 0 until n) grid.getOrPut((cell(x[i]) shl 20) xor (cell(y[i]) and 0xfffff) xor (cluster[i].toLong() shl 44)) { ArrayList() }.add(i)
        for (i in 0 until n) {
            val gx = cell(x[i]); val gy = cell(y[i])
            for (ox in -1..1) for (oy in -1..1) {
                val bucket = grid[((gx + ox) shl 20) xor ((gy + oy) and 0xfffff) xor (cluster[i].toLong() shl 44)] ?: continue
                for (j in bucket) {
                    if (j <= i) continue
                    val dx = x[j] - x[i]; val dy = y[j] - y[i]
                    val d2 = dx * dx + dy * dy
                    if (d2 >= minimum * minimum) continue
                    val d = sqrt(d2).coerceAtLeast(.01f)
                    val push = (minimum - d) / 2f
                    val ux = if (d2 < .0001f) cos(i.toFloat()) else dx / d
                    val uy = if (d2 < .0001f) sin(i.toFloat()) else dy / d
                    x[i] -= ux * push; y[i] -= uy * push; x[j] += ux * push; y[j] += uy * push
                }
            }
        }
    }
}

/** Ângulo útil para posicionar rótulos de núcleo fora do disco quando houver espaço. */
internal fun atlasAngle(x: Float, y: Float) = atan2(y, x)

/** Grafo fictício para demonstrações e testes (nunca gravado na instalação do usuário). */
internal fun demoBrainGraph(count: Int, seed: Int = 7): BrainGraph {
    if (count <= 0) return BrainGraph()
    val random = java.util.Random(seed.toLong())
    val projects = listOf("Cyberfield", "Casa Aurora", "Estúdio Lume", "Pesquisa Maré", "Livro Hélio", "Rota Norte", "Ateliê Vinha", "Clube Órbita")
    val words = listOf("Roteiro", "Paleta", "Contrato", "Entrevista", "Mapa", "Orçamento", "Protótipo", "Ensaio", "Glossário", "Checklist",
        "Cronograma", "Personagem", "Arquivo", "Briefing", "Resumo", "Pauta", "Medição", "Hipótese", "Decisão", "Lista")
    val kinds = listOf(BrainKind.KNOWLEDGE, BrainKind.CONCEPT, BrainKind.DOCUMENT, BrainKind.TASK, BrainKind.DECISION, BrainKind.PERSON, BrainKind.TECHNOLOGY, BrainKind.GOAL)
    val nodes = ArrayList<BrainNode>(); val edges = ArrayList<BrainEdge>()
    val projectCount = when { count < 3 -> 0; count < 120 -> 4; else -> projects.size }
    repeat(min(projectCount, count)) { nodes += BrainNode("p$it", projects[it], "", BrainKind.PROJECT, BrainOrigin.USER, "Demonstração", 0, 0) }
    while (nodes.size < count) {
        val i = nodes.size
        val kind = kinds[random.nextInt(kinds.size)]
        nodes += BrainNode("n$i", "${words[random.nextInt(words.size)]} ${i}", "", kind, BrainOrigin.USER, "Demonstração", 0, 0)
    }
    val orphanStart = (count * .93).toInt().coerceAtLeast(min(count, 2))
    for (i in projectCount until orphanStart) {
        // Pesos desiguais: alguns projetos ficam bem maiores.
        val target = if (projectCount == 0) "n${(i - 1).coerceAtLeast(0)}" else {
            val roll = random.nextFloat()
            "p${(roll * roll * projectCount).toInt().coerceAtMost(projectCount - 1)}"
        }
        val attach = if (random.nextFloat() < .55f || i < projectCount + 4) target else "n${projectCount + random.nextInt(max(1, i - projectCount))}"
        if (attach != "n$i") edges += BrainEdge("e$i", attach, "n$i", "relacionado", "demo", false, 0)
    }
    return BrainGraph(nodes, edges)
}
