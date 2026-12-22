package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Calendar
import kotlin.math.abs

/**
 * 0.8.1 · Estado compartilhado entre o gesto na conversa e a gaveta de histórico.
 * O gesto escreve a fração enquanto o dedo está na tela; ao soltar, a gaveta anima a partir dali.
 */
@Stable
internal class DrawerGesture {
    var fraction by mutableFloatStateOf(0f)
    var dragging by mutableStateOf(false)
    var width by mutableFloatStateOf(1f)
    var released by mutableIntStateOf(0)
}

/**
 * Arrastar da esquerda para a direita na área da conversa abre o histórico, seguindo o dedo.
 * Fica no passe Main do pai: rolagem vertical, seleção de texto, carrosséis e campos que consomem o movimento
 * vencem. Só assume depois do touch slop com intenção claramente horizontal; toque longo (seleção) desiste.
 */
internal fun Modifier.historySwipe(gesture: DrawerGesture, enabled: Boolean, open: (Boolean) -> Unit): Modifier =
    if (!enabled) this else this.pointerInput(gesture) {
        val slop = viewConfiguration.touchSlop
        val longPress = viewConfiguration.longPressTimeoutMillis
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dx = 0f; var dy = 0f
            var horizontal = false
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.size > 1) break
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val delta = change.positionChange()
                if (!horizontal) {
                    if (change.isConsumed) break
                    if (change.uptimeMillis - down.uptimeMillis > longPress && abs(dx) < slop) break
                    dx += delta.x; dy += delta.y
                    if (abs(dy) > slop && abs(dy) >= abs(dx)) break
                    if (dx < -slop) break
                    if (dx > slop && abs(dx) > abs(dy) * 1.4f) {
                        horizontal = true
                        dx = 0f
                        gesture.dragging = true
                        gesture.fraction = 0f
                        change.consume()
                    }
                } else {
                    change.consume()
                    dx += delta.x
                    tracker.addPosition(change.uptimeMillis, change.position)
                    gesture.fraction = (dx / gesture.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                }
            }
            if (horizontal) {
                val velocity = tracker.calculateVelocity().x
                val decide = velocity > 900f || (velocity > -400f && gesture.fraction > .38f)
                gesture.dragging = false
                gesture.released++
                open(decide)
            }
        }
    }

/**
 * Gaveta de histórico (única). Reservada a nova conversa, busca, espaço e conversas salvas;
 * os destinos principais ficam só na barra inferior. Abre pelo ☰, pelo gesto, fecha arrastando de volta,
 * tocando fora ou com Voltar.
 */
@Composable
internal fun ConversationDrawer(
    visible: Boolean,
    chat: HelenaChat,
    gesture: DrawerGesture,
    setVisible: (Boolean) -> Unit,
    openHelena: () -> Unit,
    openProjects: () -> Unit,
    manage: () -> Unit,
    newChat: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val still = remember { reducedMotion(context) }
    val progress = remember { Animatable(0f) }
    var seen by remember { mutableIntStateOf(gesture.released) }
    LaunchedEffect(visible, gesture.dragging, gesture.released) {
        if (gesture.dragging) return@LaunchedEffect
        if (gesture.released != seen) { seen = gesture.released; progress.snapTo(gesture.fraction) }
        val target = if (visible) 1f else 0f
        if (still) progress.snapTo(target) else progress.animateTo(target, tween(220, easing = FastOutSlowInEasing))
    }
    val fraction = if (gesture.dragging) gesture.fraction else progress.value
    if (visible) BackHandler { setVisible(false) }
    if (fraction <= 0f && !visible) return
    val close = { setVisible(false) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f * fraction))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close)
            .semantics { contentDescription = "Fechar histórico" })
        Surface(
            Modifier.fillMaxHeight().fillMaxWidth(.86f)
                .onSizeChanged { gesture.width = it.width.toFloat() }
                .graphicsLayer { translationX = -size.width * (1f - fraction) }
                .pointerInput(Unit) {
                    var start = 1f
                    detectHorizontalDragGestures(
                        onDragStart = { start = 1f; gesture.fraction = 1f; gesture.dragging = true },
                        onDragEnd = {
                            gesture.dragging = false; gesture.released++
                            setVisible(gesture.fraction > .6f)
                        },
                        onDragCancel = { gesture.dragging = false; gesture.released++; setVisible(true) }
                    ) { change, amount ->
                        change.consume()
                        start = (start + amount / gesture.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        gesture.fraction = start
                    }
                },
            color = scheme.surfaceContainerLow, shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
        ) {
            HistoryContent(chat, close, openHelena, openProjects, manage, newChat)
        }
    }
}

private fun dayBucket(at: Long?, now: Long = System.currentTimeMillis()): String {
    if (at == null) return "Sem data"
    val today = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val day = 86_400_000L
    return when {
        at >= today -> "Hoje"
        at >= today - day -> "Ontem"
        at >= today - 7 * day -> "Últimos 7 dias"
        at >= today - 30 * day -> "Últimos 30 dias"
        else -> "Mais antigas"
    }
}

@Composable
private fun HistoryContent(chat: HelenaChat, close: () -> Unit, openHelena: () -> Unit, openProjects: () -> Unit,
    manage: () -> Unit, newChat: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    val idle = !chat.busy && !chat.importing && !chat.routing
    val spaceId = chat.project?.id
    val everything = remember(chat.threads, chat.projects, chat.activeThread) { runCatching { chat.personalThreads() }.getOrDefault(emptyList()) }
    val updatedHere = everything.filter { it.projectId == spaceId }.associate { it.id to it.updated }
    val here = chat.threads.filter { !it.archived && chat.threadMatches(it, query.trim()) }
        .sortedByDescending { updatedHere[it.id] ?: 0L }
    val duplicates = here.groupingBy { it.title }.eachCount().filterValues { it > 1 }.keys
    val others = everything.filter { it.projectId != spaceId && !it.archived }.groupBy { it.projectId }
    val format = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Conversas", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            FilledTonalIconButton(onClick = { newChat(); close() }, enabled = idle, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.EditNote, "Nova conversa")
            }
        }
        // Espaço ativo: tocar troca de projeto.
        Surface(onClick = { openProjects(); close() }, enabled = idle, shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.FolderOpen, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Espaço", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    Text(chat.project?.title ?: "Geral", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("Trocar", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            }
        }
        LaCremeSearchField(query, { query = it.take(60) }, "Buscar conversas", Modifier.padding(vertical = 10.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (here.isEmpty()) item {
                Text(if (query.isBlank()) "Nenhuma conversa salva neste espaço. Ela aparece aqui depois da primeira mensagem."
                    else "Nada encontrado para “${query.trim()}”.",
                    Modifier.padding(12.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            var lastBucket: String? = null
            here.forEach { item ->
                val updated = updatedHere[item.id]
                val bucket = dayBucket(updated)
                if (bucket != lastBucket) {
                    lastBucket = bucket
                    item(key = "b-$bucket") {
                        Text(bucket, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    }
                }
                item(key = item.id) {
                    val active = item.id == chat.activeThread
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (active) scheme.primary.copy(alpha = .14f) else Color.Transparent)
                        .clickable(enabled = idle) { chat.selectThread(item.id); openHelena(); close() }
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
                        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                            color = if (active) scheme.primary else scheme.onSurface)
                        if (item.title in duplicates) Text(updated?.let { "Atualizada em " + format.format(java.util.Date(it)) } ?: "Sem data registrada",
                            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
            if (query.isBlank() && others.isNotEmpty()) {
                item(key = "others") {
                    Text("Outros espaços", Modifier.padding(start = 12.dp, top = 18.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                }
                items(others.entries.toList(), key = { "space-" + (it.key ?: "geral") }) { (pid, list) ->
                    val title = pid?.let { id -> chat.projects.firstOrNull { it.id == id }?.title } ?: "Geral"
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled = idle) {
                        if (chat.switchSpace(pid) == null) { openHelena() }
                    }.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(scheme.secondary))
                        Spacer(Modifier.width(12.dp))
                        Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (list.size == 1) "1 conversa" else "${list.size} conversas", style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 6.dp).size(16.dp), tint = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        TextButton(onClick = { manage(); close() }, enabled = idle, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Renomear, arquivar ou excluir conversas")
        }
    }
}
