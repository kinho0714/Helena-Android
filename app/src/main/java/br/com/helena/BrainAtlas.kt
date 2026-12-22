package br.com.helena

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.selected
import kotlin.math.ln
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Câmera do atlas: guardada por modo ("Tudo" / foco) para não perder o zoom ao alternar. */
internal data class AtlasCamera(val scale: Float, val offset: Offset)

internal class AtlasMemory {
    val cameras = mutableStateMapOf<String, AtlasCamera>()
    var previous: AtlasLayout? = null
}

internal fun reducedMotion(context: android.content.Context): Boolean =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

/**
 * Grafo global vivo. Um único Canvas desenha áreas, ligações, nós e rótulos.
 * Nada é simulado continuamente: só uma entrada curta e as transições de câmera.
 *
 * 0.8.6 R2 · Exploração no estilo de um cofre de notas, com identidade laCreme:
 * abre na visão geral de todas as áreas (sem exigir seleção), áreas com halo e cor própria,
 * nós dimensionados pelas conexões, chips de área que enquadram e acendem o conjunto,
 * zoom por pinça e por botões, "Visão geral" para voltar, painel de detalhes recolhível
 * com vizinhos navegáveis e estados distintos de carregamento, vazio e filtro sem resultados.
 */
@Composable
internal fun BrainAtlas(
    graph: BrainGraph, proposals: List<BrainProposal>, focus: String?, filter: Set<BrainKind>, suggestions: Boolean,
    fullscreen: Boolean, memory: AtlasMemory,
    setFocus: (String?) -> Unit, openFilters: () -> Unit, toggleSuggestions: () -> Unit, toggleFullscreen: () -> Unit,
    open: (String) -> Unit, review: () -> Unit, create: () -> Unit, modifier: Modifier = Modifier,
    animate: Boolean = true, initialSelection: String? = null, initialList: Boolean = false,
    manage: (String) -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val density = LocalDensity.current
    val systemStill = remember { reducedMotion(context) }
    // Movimento reduzido: segue o sistema até a pessoa escolher aqui (escolha vale enquanto a tela existir).
    var motionChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val still = !animate || (motionChoice ?: systemStill)
    val scope = AtlasScope(focus, filter, suggestions)
    val key = remember(graph, proposals, scope) { atlasKey(graph, proposals, scope) }
    var layout by remember(key) { mutableStateOf(AtlasCache.get(key) ?: AtlasLayout()) }
    var computing by remember(key) { mutableStateOf(AtlasCache.get(key) == null) }
    var selected by rememberSaveable(focus) { mutableStateOf(initialSelection) }
    var area by rememberSaveable(focus) { mutableStateOf<String?>(null) }
    var listMode by rememberSaveable { mutableStateOf(initialList) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var colorByKind by rememberSaveable { mutableStateOf(false) }
    var legendOpen by rememberSaveable { mutableStateOf(false) }
    var detailOpen by rememberSaveable { mutableStateOf(true) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val mode = focus ?: "tudo"
    val intro = remember { Animatable(if (still) 1f else 0f) }
    var fresh by remember { mutableStateOf<Set<String>>(emptySet()) }
    val coroutines = rememberCoroutineScope()

    LaunchedEffect(key) {
        val cached = AtlasCache.get(key)
        val next = cached ?: run {
            computing = true
            withContext(Dispatchers.Default) { brainAtlas(graph, proposals, scope) }.also { AtlasCache.put(key, it); computing = false }
        }
        val before = memory.previous
        // Só o que mudou anima; na primeira abertura, a entrada curta agrupa tudo.
        fresh = if (before == null || before.empty) next.nodes.map { it.id }.toSet()
            else next.nodes.filter { n -> before.index[n.id]?.let { before.nodes[it].cluster != n.cluster } ?: true }.map { it.id }.toSet()
        layout = next
        computing = false
        memory.previous = next
        if (!still && fresh.isNotEmpty()) { intro.snapTo(0f); intro.animateTo(1f, tween(if (before == null) 900 else 520, easing = FastOutSlowInEasing)) }
        else intro.snapTo(1f)
    }

    fun fit(l: AtlasLayout = layout): AtlasCamera =
        if (l.empty || size.width == 0) AtlasCamera(1f, Offset.Zero) else visual086Frame(l.minX, l.minY, l.maxX, l.maxY, size.width, size.height, .86f)
    val camera = memory.cameras[mode] ?: fit()
    LaunchedEffect(layout, size, mode) { if (memory.cameras[mode] == null && !layout.empty && size.width > 0) memory.cameras[mode] = fit() }

    fun moveTo(target: AtlasCamera) {
        val from = memory.cameras[mode] ?: fit()
        if (still) { memory.cameras[mode] = target; return }
        coroutines.launch {
            AnimationState(0f).animateTo(1f, tween(420, easing = FastOutSlowInEasing)) {
                val t = value
                memory.cameras[mode] = AtlasCamera(from.scale + (target.scale - from.scale) * t, from.offset + (target.offset - from.offset) * t)
            }
        }
    }
    fun focusOn(nodeIndex: Int, scale: Float = max(camera.scale, with(density) { 34.dp.toPx() / AtlasSpacing })) {
        val n = layout.nodes[nodeIndex]
        moveTo(AtlasCamera(scale, Offset(size.width / 2f - n.x * scale, size.height * .42f - n.y * scale)))
    }
    fun chooseArea(key: String?) {
        selected = null
        area = key
        val cluster = key?.let { k -> layout.clusters.firstOrNull { visual086AreaKey(it) == k } }
        moveTo(if (cluster == null) fit() else visual086FrameArea(cluster, size.width, size.height))
    }
    fun overview() { selected = null; area = null; moveTo(fit()) }
    fun select(index: Int) { selected = layout.nodes[index].id; detailOpen = true; focusOn(index) }

    val selectedIndex = selected?.let { layout.index[it] }
    val activeArea = area?.takeIf { k -> layout.clusters.any { visual086AreaKey(it) == k } }
    val highlight = remember(selectedIndex, activeArea, layout) { visual086Highlight(layout, selectedIndex, activeArea) }
    val areaColors = remember(layout) { visual086AreaColors(layout) }
    val focusTitle = focus?.let { f -> graph.nodes.firstOrNull { it.id == f }?.title }
    val clustersCount = layout.clusters.count { !it.orphan }
    val state = visual086GraphState(graph.nodes.size, layout, computing, filter.isNotEmpty(), focus != null)
    val minScale = (fit().scale * .5f).coerceAtLeast(.02f)

    Column(modifier) {
        // Modo (tudo/foco), filtros e ferramentas numa linha compacta.
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = focus == null, onClick = { setFocus(null) }, label = { Text("Tudo") })
                if (focus != null) FilterChip(selected = true, onClick = {}, label = {
                    Text("Foco: ${focusTitle ?: "nó"}", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                })
                FilterChip(selected = filter.isNotEmpty(), onClick = openFilters,
                    leadingIcon = { Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp)) },
                    label = { Text(if (filter.isEmpty()) "Filtros" else "Filtros · ${filter.size}") })
            }
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Outlined.Search, "Buscar no grafo") }
            IconButton(onClick = { listMode = !listMode }) {
                Icon(if (listMode) Icons.Outlined.Hub else Icons.AutoMirrored.Outlined.List, if (listMode) "Ver como grafo" else "Ver como lista acessível")
            }
            IconButton(onClick = toggleFullscreen) {
                Icon(if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, if (fullscreen) "Sair da tela cheia" else "Tela cheia")
            }
        }
        // Áreas: "Todas" e cada área real, com cor e contagem. Tocar enquadra e acende o conjunto.
        if (!listMode && state == Visual086GraphState.READY && layout.clusters.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Visual086AreaChip("Todas as áreas", null, null, activeArea == null) { overview() }
                visual086AreaOrder(layout).forEach { c ->
                    val k = visual086AreaKey(c)
                    Visual086AreaChip(c.title, c.count, areaColors[c.index], activeArea == k) { if (activeArea == k) overview() else chooseArea(k) }
                }
            }
        }
        if (searching) {
            val results = remember(query, layout) {
                if (query.isBlank()) emptyList() else layout.nodes.withIndex()
                    .filter { it.value.title.contains(query.trim(), ignoreCase = true) }
                    .sortedBy { !it.value.title.startsWith(query.trim(), ignoreCase = true) }.take(6)
            }
            OutlinedTextField(query, { query = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Buscar conhecimento") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                shape = RoundedCornerShape(50))
            if (query.isNotBlank() && results.isEmpty()) Text("Nada com esse nome neste recorte.", Modifier.padding(8.dp),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            results.forEach { (i, n) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .clickable { searching = false; query = ""; listMode = false; area = null; select(i) }
                    .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(areaColors[n.cluster] ?: brainKindColor(n.kind)))
                    Spacer(Modifier.width(10.dp))
                    Text(n.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(layout.clusters[n.cluster].title, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 110.dp))
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Night)) {
            when {
                state == Visual086GraphState.LOADING -> AtlasLoading(graph.nodes.size)
                state != Visual086GraphState.READY -> AtlasEmpty(state, create, openFilters, showAll = { setFocus(null) })
                listMode -> AtlasList(layout, manage) { selected = it; open(it) }
                else -> AtlasCanvas(layout, camera, intro.value, fresh, highlight, selectedIndex, areaColors, colorByKind, suggestions,
                    onSize = { size = it },
                    onTransform = { centroid, pan, zoom ->
                        val c = memory.cameras[mode] ?: fit()
                        val s = (c.scale * zoom).coerceIn(minScale, 6f)
                        val k = s / c.scale
                        memory.cameras[mode] = AtlasCamera(s, (c.offset - centroid) * k + centroid + pan)
                    },
                    onTap = { point ->
                        val c = memory.cameras[mode] ?: fit()
                        val hit = atlasHit(layout, c, point, with(density) { 22.dp.toPx() })
                        when {
                            hit != null -> { selected = layout.nodes[hit].id; detailOpen = true; focusOn(hit, c.scale) }
                            else -> {
                                val wx = (point.x - c.offset.x) / c.scale; val wy = (point.y - c.offset.y) / c.scale
                                val cl = layout.clusters.firstOrNull { cl -> (wx - cl.x) * (wx - cl.x) + (wy - cl.y) * (wy - cl.y) < cl.r * cl.r }
                                when {
                                    cl != null && visual086AreaKey(cl) != activeArea -> chooseArea(visual086AreaKey(cl))
                                    selected != null -> selected = null
                                    cl == null -> overview()
                                }
                            }
                        }
                    },
                    onLongPress = { point ->
                        val c = memory.cameras[mode] ?: fit()
                        atlasHit(layout, c, point, with(density) { 22.dp.toPx() })?.let { hit ->
                            selected = layout.nodes[hit].id
                            manage(layout.nodes[hit].id)
                        }
                    },
                    onDoubleTap = { overview() },
                    description = "Grafo com ${layout.nodes.size} conhecimentos em $clustersCount ${if (clustersCount == 1) "área" else "áreas"}" +
                        (layout.clusters.firstOrNull { it.orphan }?.let { ", ${it.count} sem conexões" } ?: "") + ". Use o botão de lista para navegar item a item.")
            }
            if (computing && state == Visual086GraphState.READY) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            if (!listMode && state == Visual086GraphState.READY) {
                // Resumo real no topo; "Visão geral" aparece quando você saiu dela.
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.Top) {
                    Text(visual086GraphStats(layout), Modifier.weight(1f, fill = false).clip(RoundedCornerShape(50)).background(Raised.copy(alpha = .86f))
                        .padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 2)
                    Spacer(Modifier.weight(.01f))
                    if (selected != null || activeArea != null || !visual086AtOverview(camera, fit())) {
                        Spacer(Modifier.width(8.dp))
                        Surface(onClick = { overview() }, shape = RoundedCornerShape(50), color = Violet.copy(alpha = .9f),
                            modifier = Modifier.heightIn(min = 36.dp)) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.ZoomOutMap, null, Modifier.size(16.dp), tint = Night)
                                Spacer(Modifier.width(6.dp))
                                Text("Visão geral", style = MaterialTheme.typography.labelMedium, color = Night, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomEnd).padding(10.dp), horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    AtlasRoundButton(Icons.Outlined.Add, "Aproximar") { moveTo(visual086Zoom(camera, 1.6f, center, minScale)) }
                    AtlasRoundButton(Icons.Outlined.Remove, "Afastar") { moveTo(visual086Zoom(camera, 1 / 1.6f, center, minScale)) }
                    AtlasRoundButton(Icons.Outlined.CenterFocusStrong, "Centralizar e mostrar tudo") { overview() }
                }
                AtlasLegend(layout, areaColors, colorByKind, { colorByKind = it }, suggestions, toggleSuggestions, review, still,
                    { motionChoice = it }, legendOpen, { legendOpen = it }, Modifier.align(Alignment.BottomStart).padding(10.dp))
            }
        }
        val node = selectedIndex?.let { layout.nodes[it] }
        if (node != null && !listMode) AtlasDetail(node, layout, graph, focus, areaColors[node.cluster] ?: brainKindColor(node.kind), detailOpen,
            toggle = { detailOpen = !detailOpen }, close = { selected = null }, open = { open(node.id) }, focusHere = { setFocus(node.id) },
            manage = { manage(node.id) }, jump = { select(it) })
        else if (!fullscreen && state == Visual086GraphState.READY && !listMode) Text(
            if (focus != null) "Foco local. Toque em Tudo para ver o conhecimento inteiro."
            else if (activeArea != null) "Toque num ponto para ver o conteúdo e suas ligações. Toque duas vezes para voltar à visão geral."
            else "Pince para ampliar. Toque numa área para enquadrá-la, num ponto para ver suas ligações.",
            Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

internal fun atlasHit(layout: AtlasLayout, camera: AtlasCamera, point: Offset, slop: Float): Int? {
    var best: Int? = null; var bestD = Float.MAX_VALUE
    layout.nodes.forEachIndexed { i, n ->
        val sx = n.x * camera.scale + camera.offset.x; val sy = n.y * camera.scale + camera.offset.y
        val d = (sx - point.x) * (sx - point.x) + (sy - point.y) * (sy - point.y)
        val r = max(slop, n.r * camera.scale)
        if (d < r * r && d < bestD) { best = i; bestD = d }
    }
    return best
}

@Composable
private fun Visual086AreaChip(title: String, count: Int?, color: Color?, selected: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = if (selected) (color ?: Lavender).copy(alpha = .22f) else Raised,
        border = BorderStroke(1.dp, if (selected) (color ?: Lavender) else Line), modifier = Modifier.heightIn(min = 40.dp)
            .semantics { this.selected = selected; contentDescription = title + (count?.let { ", $it itens" } ?: "") }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            if (color != null) { Box(Modifier.size(9.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(7.dp)) }
            Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp), color = if (selected) Ink else Muted)
            if (count != null) { Spacer(Modifier.width(6.dp)); Text("$count", style = MaterialTheme.typography.labelMedium, color = color ?: Muted) }
        }
    }
}

@Composable
private fun AtlasRoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = Raised.copy(alpha = .94f), border = BorderStroke(1.dp, Line),
        modifier = Modifier.size(44.dp).semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = Ink, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun AtlasCanvas(
    layout: AtlasLayout, camera: AtlasCamera, progress: Float, fresh: Set<String>, highlight: Set<Int>, primary: Int?,
    areaColors: Map<Int, Color>, colorByKind: Boolean, suggestions: Boolean,
    onSize: (IntSize) -> Unit, onTransform: (Offset, Offset, Float) -> Unit, onTap: (Offset) -> Unit,
    onDoubleTap: () -> Unit, onLongPress: (Offset) -> Unit, description: String
) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer(cacheSize = 260)
    val density = LocalDensity.current
    val clusterStyle = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    val countStyle = TextStyle(fontSize = 10.sp, color = Muted)
    val subStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Muted)
    val nodeStyle = TextStyle(fontSize = 11.sp, color = Ink)
    val currentTap by rememberUpdatedState(onTap)
    val currentLongPress by rememberUpdatedState(onLongPress)
    val currentDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentTransform by rememberUpdatedState(onTransform)
    Canvas(
        Modifier.fillMaxSize().onSizeChanged(onSize)
            .semantics { contentDescription = description }
            .pointerInput(layout) { detectTransformGestures { centroid, pan, zoom, _ -> currentTransform(centroid, pan, zoom) } }
            .pointerInput(layout) { detectTapGestures(onTap = { currentTap(it) }, onLongPress = { currentLongPress(it) }, onDoubleTap = { currentDoubleTap() }) }
    ) {
        val s = camera.scale; val o = camera.offset
        val view = Rect(-40f, -40f, size.width + 40f, size.height + 40f)
        val ease = progress
        val dp = density.density
        // Fundo: céu escuro com brilho violeta discreto no centro (desenho estático, sem animação).
        drawRect(Brush.radialGradient(listOf(Violet.copy(alpha = .13f), Night), Offset(size.width * .5f, size.height * .42f),
            max(size.width, size.height) * .75f))
        fun pos(i: Int): Offset {
            val n = layout.nodes[i]
            val target = Offset(n.x * s + o.x, n.y * s + o.y)
            if (ease >= 1f || n.id !in fresh) return target
            val c = layout.clusters[n.cluster]
            val from = Offset(c.x * s + o.x, c.y * s + o.y)
            return from + (target - from) * ease
        }
        fun nodeColor(n: AtlasNode) = if (colorByKind) brainKindColor(n.kind) else areaColors[n.cluster] ?: brainKindColor(n.kind)
        fun radius(n: AtlasNode): Float {
            val anchor = layout.clusters[n.cluster].anchorId == n.id && !layout.clusters[n.cluster].orphan
            return max(n.r * s, visual086NodeMinDp(n.degree, anchor) * dp).coerceAtMost(18f * dp)
        }
        val spacingPx = AtlasSpacing * s
        val dim = highlight.isNotEmpty()
        // Áreas: halo suave na cor da área; "Sem conexões" com contorno tracejado.
        layout.clusters.forEach { c ->
            val center = Offset(c.x * s + o.x, c.y * s + o.y); val r = c.r * s
            if (!view.inflate(r * 1.2f).contains(center)) return@forEach
            val tint = areaColors[c.index] ?: Muted
            val lit = !dim || highlight.any { layout.nodes[it].cluster == c.index }
            if (c.orphan) drawCircle(Muted.copy(alpha = .45f), r, center,
                style = Stroke(1.2f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dp, 6 * dp))))
            else {
                val a = (if (lit) .26f else .07f) * (.4f + .6f * ease)
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = a), tint.copy(alpha = a * .35f), Color.Transparent), center, r * 1.15f),
                    r * 1.15f, center)
                drawCircle(tint.copy(alpha = (if (lit) .28f else .08f) * ease), r, center, style = Stroke(1f * dp))
            }
        }
        // Pontes entre áreas na visão geral: arcos leves, mais grossos quanto mais relações unem as áreas.
        val detailed = spacingPx > 9 * dp
        if (!detailed) layout.bridges.forEach { b ->
            val a = layout.clusters[b.a]; val c = layout.clusters[b.b]
            val p1 = Offset(a.x * s + o.x, a.y * s + o.y); val p2 = Offset(c.x * s + o.x, c.y * s + o.y)
            val mid = (p1 + p2) / 2f; val d = p2 - p1
            val ctrl = mid + Offset(-d.y, d.x) * .12f
            val path = Path().apply { moveTo(p1.x, p1.y); quadraticTo(ctrl.x, ctrl.y, p2.x, p2.y) }
            drawPath(path, Lavender.copy(alpha = (if (dim) .1f else .3f) * ease), style = Stroke((1f + ln(1f + b.count)) * dp))
        }
        // Relações: na cor da área quando internas; acendem com a seleção.
        val edgeAlpha = (if (detailed) .5f else .3f) * ease
        layout.edges.forEach { e ->
            if (e.suggestion && !suggestions) return@forEach
            val a = pos(e.from); val b = pos(e.to)
            if (!view.contains(a) && !view.contains(b)) return@forEach
            val on = e.from in highlight && e.to in highlight
            val alpha = when { on -> .95f; dim -> .05f; else -> edgeAlpha }
            if (e.suggestion) drawLine(scheme.tertiary.copy(alpha = max(alpha, .45f * ease)), a, b, 1.3f * dp,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * dp, 4 * dp)))
            else {
                val na = layout.nodes[e.from]; val nb = layout.nodes[e.to]
                val tint = if (on) Lavender else if (na.cluster == nb.cluster) nodeColor(na) else Periwinkle
                drawLine(tint.copy(alpha = alpha), a, b, if (on) 2f * dp else .9f * dp)
            }
        }
        // Nós: tamanho pelas conexões, brilho nos mais conectados, culling fora da tela.
        layout.nodes.indices.forEach { i ->
            val p = pos(i); if (!view.contains(p)) return@forEach
            val n = layout.nodes[i]
            val r = radius(n)
            val color = nodeColor(n)
            val faded = dim && i !in highlight
            val alpha = (if (faded) .2f else 1f) * (.35f + .65f * ease)
            val anchor = layout.clusters[n.cluster].anchorId == n.id && !layout.clusters[n.cluster].orphan
            if (!faded && (anchor || n.degree >= 5 || i == primary))
                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .38f * alpha), Color.Transparent), p, r * 3f), r * 3f, p)
            drawCircle(color.copy(alpha = alpha), r, p)
            if (anchor) drawCircle(Night.copy(alpha = alpha), r * .42f, p)
            if (i == primary) drawCircle(Ink, r + 3 * dp, p, style = Stroke(2f * dp))
        }
        // Rótulos com prevenção de colisão: seleção, áreas, subtemas e títulos conforme o zoom.
        val taken = ArrayList<Rect>()
        fun place(text: String, style: TextStyle, at: Offset, maxWidth: Float, background: Color? = null, dot: Color? = null): Boolean {
            val m = measurer.measure(text, style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)))
            val extra = if (dot != null) 12 * dp else 0f
            var rect = Rect(Offset(at.x - (m.size.width + extra) / 2f, at.y), Size(m.size.width + extra, m.size.height.toFloat())).inflate(3 * dp)
            if (!view.contains(rect.center)) return false
            // Rótulo perto da borda desliza para dentro da tela em vez de ser cortado.
            val edge = 4 * dp
            if (rect.left < edge) rect = rect.translate(edge - rect.left, 0f)
            else if (rect.right > size.width - edge) rect = rect.translate(size.width - edge - rect.right, 0f)
            if (taken.any { it.overlaps(rect) }) return false
            taken += rect
            if (background != null) drawRoundRect(background, rect.topLeft, rect.size, CornerRadius(10 * dp))
            if (dot != null) drawCircle(dot, 4 * dp, Offset(rect.left + 3 * dp + 5 * dp, rect.center.y))
            drawText(m, topLeft = Offset(rect.left + 3 * dp + extra, rect.top + 3 * dp))
            return true
        }
        val pill = Raised.copy(alpha = .9f)
        if (highlight.isNotEmpty() && primary != null) (listOf(primary) + highlight.filter { it != primary }
            .sortedByDescending { layout.nodes[it].degree }).take(24).forEach { i ->
            val p = pos(i); val n = layout.nodes[i]
            place(n.title, nodeStyle.copy(fontWeight = if (i == primary) FontWeight.Bold else FontWeight.Normal),
                p + Offset(0f, radius(n) + 4 * dp), 170 * dp, background = pill)
        }
        visual086AreaOrder(layout).forEach { c ->
            val r = c.r * s
            val anchor = c.anchorId?.let { layout.index[it] }
            val center = Offset(c.x * s + o.x, c.y * s + o.y)
            val labelAt = if (spacingPx > 26 * dp && anchor != null) center + Offset(0f, radius(layout.nodes[anchor]) + 5 * dp)
                // Nome da área abaixo dos pontos centrais, nunca por cima deles.
                else if (r > 30 * dp) center + Offset(0f, max(14 * dp, r * .34f)) else center + Offset(0f, r + 2 * dp)
            if (place(c.title, clusterStyle, labelAt, max(120 * dp, r * 1.6f), background = pill, dot = areaColors[c.index]) && (r > 22 * dp || c.orphan))
                place(if (c.count == 1) "1 item" else "${c.count} itens", countStyle, labelAt + Offset(0f, 25 * dp), 120 * dp)
        }
        if (spacingPx > 12 * dp && spacingPx <= 34 * dp) layout.clusters.forEach { c ->
            if (c.subs.size < 2 && spacingPx < 26 * dp) return@forEach
            c.subs.forEach { sub -> place("${sub.kind.title} · ${sub.count}", subStyle, Offset(sub.x * s + o.x, sub.y * s + o.y), 130 * dp) }
        }
        // Títulos: os mais conectados aparecem primeiro; com mais zoom, mais títulos cabem.
        val budget = when { spacingPx > 40 * dp -> 160; spacingPx > 24 * dp -> 90; spacingPx > 14 * dp -> 24; else -> 0 }
        if (budget > 0) layout.nodes.indices.sortedByDescending { layout.nodes[it].degree }.take(budget).forEach { i ->
            val p = pos(i); if (!view.contains(p)) return@forEach
            val n = layout.nodes[i]
            if (dim && i !in highlight) return@forEach
            place(n.title, nodeStyle, p + Offset(0f, radius(n) + 3 * dp), max(spacingPx * 2.4f, 90 * dp))
        }
    }
}

@Composable
private fun AtlasLegend(layout: AtlasLayout, areaColors: Map<Int, Color>, colorByKind: Boolean, setColorByKind: (Boolean) -> Unit,
    suggestions: Boolean, toggle: () -> Unit, review: () -> Unit, still: Boolean, setStill: (Boolean) -> Unit,
    open: Boolean, setOpen: (Boolean) -> Unit, modifier: Modifier) {
    val pending = layout.edges.count { it.suggestion }
    Surface(modifier.widthIn(max = 250.dp), shape = RoundedCornerShape(16.dp), color = Raised.copy(alpha = .94f), border = BorderStroke(1.dp, Line)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.heightIn(min = 36.dp).clickable { setOpen(!open) }, verticalAlignment = Alignment.CenterVertically) {
                Text("Legenda", style = MaterialTheme.typography.labelLarge, color = Ink)
                Spacer(Modifier.width(6.dp))
                Icon(if (open) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, if (open) "Recolher legenda" else "Abrir legenda",
                    tint = Muted, modifier = Modifier.size(18.dp))
            }
            if (!open) return@Column
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(!colorByKind, { setColorByKind(false) }, label = { Text("Cor por área") })
                FilterChip(colorByKind, { setColorByKind(true) }, label = { Text("Por tipo") })
            }
            if (colorByKind) layout.nodes.groupingBy { it.kind }.eachCount().entries.sortedByDescending { it.value }.take(6).forEach { (k, n) ->
                LegendLine(brainKindColor(k), "${k.title} · $n")
            } else visual086AreaOrder(layout).take(5).forEach { c -> LegendLine(areaColors[c.index] ?: Muted, "${c.title} · ${c.count}") }
            LegendLine(Lavender, "Ponto maior: mais ligações")
            if (pending > 0) Text("┄ $pending sugestões a revisar", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.heightIn(min = 32.dp).clickable(onClick = review).padding(top = 6.dp))
            if (pending > 0 || !suggestions) Text(if (suggestions) "Ocultar sugestões" else "Mostrar sugestões",
                style = MaterialTheme.typography.labelMedium, color = Lavender,
                modifier = Modifier.heightIn(min = 32.dp).clickable(onClick = toggle).padding(top = 6.dp))
            Row(Modifier.heightIn(min = 40.dp).clickable { setStill(!still) }, verticalAlignment = Alignment.CenterVertically) {
                Text("Movimento reduzido", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Ink)
                Switch(still, { setStill(it) }, Modifier.scale(.75f))
            }
        }
    }
}

@Composable
private fun LegendLine(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(7.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Painel do item selecionado: recolhível, com origem, vizinhos navegáveis e as ações que já existiam. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AtlasDetail(node: AtlasNode, layout: AtlasLayout, graph: BrainGraph, focus: String?, color: Color, expanded: Boolean,
    toggle: () -> Unit, close: () -> Unit, open: () -> Unit, focusHere: () -> Unit, manage: () -> Unit, jump: (Int) -> Unit) {
    val i = layout.index[node.id]
    val links = i?.let { layout.neighbors[it]?.size } ?: 0
    val doc = graph.documents.firstOrNull { it.nodeId == node.id }
    val cluster = layout.clusters[node.cluster]
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(22.dp), color = Raised, border = BorderStroke(1.dp, color.copy(alpha = .45f))) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = if (expanded) 12.dp else 4.dp)) {
            Row(Modifier.heightIn(min = 52.dp).clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(node.title, style = MaterialTheme.typography.titleMedium, maxLines = if (expanded) 3 else 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(node.kind.title, cluster.title.takeIf { cluster.anchorId != node.id },
                        if (links == 1) "1 relação" else if (links > 1) "$links relações" else "sem relações").joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, if (expanded) "Recolher detalhes" else "Mostrar detalhes",
                    tint = Muted, modifier = Modifier.padding(horizontal = 8.dp))
                IconButton(onClick = close) { Icon(Icons.Outlined.Close, "Fechar painel") }
            }
            if (!expanded) return@Column
            Text("Origem: " + (doc?.name ?: node.origin.title), style = MaterialTheme.typography.bodySmall, color = Muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 12.dp))
            val near = i?.let { visual086Neighbors(layout, it, 4) }.orEmpty()
            if (near.isNotEmpty()) {
                Text("Ligado a", style = MaterialTheme.typography.labelMedium, color = Lavender, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 12.dp)) {
                    near.forEach { j ->
                        val n = layout.nodes[j]
                        Surface(onClick = { jump(j) }, shape = RoundedCornerShape(50), color = Selected, modifier = Modifier.heightIn(min = 36.dp)) {
                            Text(n.title, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 160.dp), style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink)
                        }
                    }
                    if (links > near.size) Text("+${links - near.size}", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium, color = Muted)
                }
            }
            Row(Modifier.padding(top = 10.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = open, modifier = Modifier.heightIn(min = 48.dp)) { Text("Abrir conteúdo") }
                if (focus != node.id) OutlinedButton(onClick = focusHere, modifier = Modifier.heightIn(min = 48.dp)) { Text("Focar aqui") }
                Spacer(Modifier.weight(1f))
                BrainMore("Ações de ${node.title}", action = manage)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AtlasList(layout: AtlasLayout, manage: (String) -> Unit, open: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        layout.clusters.sortedWith(compareBy<AtlasCluster> { it.orphan }.thenByDescending { it.count }).forEach { c ->
            item(key = "c${c.index}") {
                Text("${c.title} · ${if (c.count == 1) "1 item" else "${c.count} itens"}", Modifier.padding(top = 14.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleSmall, color = scheme.primary)
            }
            val nodes = layout.nodes.filter { it.cluster == c.index }.sortedWith(compareBy<AtlasNode> { it.id != c.anchorId }.thenBy { it.title.lowercase() })
            items(nodes, key = { it.id }) { n ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = { open(n.id) }, onLongClick = { manage(n.id) })
                    .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(brainKindColor(n.kind)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(n.kind.title + if (n.degree > 0) " · ${n.degree} ${if (n.degree == 1) "relação" else "relações"}" else "",
                            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    }
                    BrainMore("Ações de ${n.title}", action = { manage(n.id) })
                }
            }
        }
    }
}

/** Organizando o grafo fora da tela principal: diz quanto há e que nada foi perdido. */
@Composable
private fun AtlasLoading(count: Int) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Violet.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Hub, null, tint = Lavender)
        }
        Spacer(Modifier.height(14.dp))
        Text("Organizando o grafo", style = MaterialTheme.typography.titleMedium, color = Ink)
        Text(if (count == 1) "Agrupando 1 conhecimento por área." else "Agrupando $count conhecimentos por área e relação.",
            style = MaterialTheme.typography.bodyMedium, color = Muted, modifier = Modifier.padding(top = 6.dp))
        LinearProgressIndicator(Modifier.padding(top = 16.dp).widthIn(max = 220.dp).fillMaxWidth().clip(RoundedCornerShape(50)), color = Lavender, trackColor = Line)
    }
}

/** Vazio, filtro sem resultados e foco sem vizinhos são situações diferentes, cada uma com sua saída. */
@Composable
private fun AtlasEmpty(state: Visual086GraphState, create: () -> Unit, filters: () -> Unit, showAll: () -> Unit) {
    val (title, body) = when (state) {
        Visual086GraphState.FILTERED -> "Nenhum item com esses filtros" to "Os filtros de categoria escondem tudo o que existe neste recorte. Nada foi apagado."
        Visual086GraphState.FOCUS_EMPTY -> "Nada ao redor deste item" to "O foco não encontrou itens visíveis. Volte para ver o conhecimento inteiro."
        else -> "O grafo nasce com o primeiro conhecimento" to "Crie uma nota ou importe Markdown. Projetos viram áreas e as relações aprovadas as ligam. Itens ocultos continuam na Biblioteca."
    }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Violet.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            Icon(if (state == Visual086GraphState.FILTERED) Icons.Outlined.FilterList else Icons.Outlined.Hub, null, tint = Lavender)
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Muted, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(14.dp))
        when (state) {
            Visual086GraphState.FILTERED -> OutlinedButton(onClick = filters) { Text("Ajustar filtros") }
            Visual086GraphState.FOCUS_EMPTY -> OutlinedButton(onClick = showAll) { Text("Ver tudo") }
            else -> Button(onClick = create) { Text("Criar conhecimento") }
        }
    }
}
