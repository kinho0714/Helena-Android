package br.com.helena

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

/** Serifa da laCreme para títulos do Segundo Cérebro. */
internal val BrainSerif = FontFamily.Serif

/** Cor estável por projeto, tirada da mesma paleta de categorias usada no grafo. */
internal fun brainIdentityColor(id: String): Color {
    val palette = BrainKind.entries.map(::brainKindColor)
    return palette[(id.hashCode() and Int.MAX_VALUE) % palette.size]
}

/** Tipo de alteração proposta pela Helena. Deriva apenas dos campos já existentes da proposta. */
internal enum class BrainChange(val title: String, val color: Color) {
    ADDITION("Adição", Color(0xFF9EDCC4)),
    CHANGE("Alteração", Color(0xFFC7A2F0)),
    CONFLICT("Divergência", Color(0xFFF59AAA)),
    LINK("Vínculo", Color(0xFF8CC8F2)),
    REMOVAL("Remoção", Color(0xFFF2C872))
}

internal fun brainChangeOf(proposal: BrainProposal): BrainChange = when {
    proposal.conflict -> BrainChange.CONFLICT
    proposal.removes -> BrainChange.REMOVAL
    proposal.relation != null -> BrainChange.LINK
    proposal.from != null -> BrainChange.CHANGE
    else -> BrainChange.ADDITION
}

/** Tom da linha do histórico: aprovações e importações em menta, desfazer e remoções em âmbar ou rosa. */
internal fun brainEventColor(action: String): Color = when {
    action.startsWith("Markdown") || action.contains("prov", ignoreCase = true) -> ActivityMint
    action.contains("desfe", ignoreCase = true) -> ActivityAmber
    action.contains("remov", ignoreCase = true) || action.contains("excl", ignoreCase = true) -> ActivityRose
    else -> ActivityPeriwinkle
}

@Composable
internal fun BrainKindPill(kind: BrainKind, modifier: Modifier = Modifier) {
    val color = brainKindColor(kind)
    Surface(modifier = modifier, shape = RoundedCornerShape(50), color = color.copy(alpha = .16f)) {
        Row(Modifier.padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Text(kind.title, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
        }
    }
}

@Composable
internal fun BrainChangeTag(change: BrainChange) {
    Surface(shape = RoundedCornerShape(50), color = change.color.copy(alpha = .18f)) {
        Text(change.title, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = change.color, maxLines = 1)
    }
}

/** Kind tile for the overview constellation: real counts only. */
@Composable
internal fun BrainKindTile(kind: BrainKind, count: Int) {
    val color = brainKindColor(kind)
    Surface(shape = RoundedCornerShape(18.dp), color = color.copy(alpha = .14f)) {
        Column(Modifier.width(104.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text("$count", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = BrainSerif), color = color)
            Text(kind.title, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BrainPulseRing(color: Color) {
    val transition = rememberInfiniteTransition(label = "brain-pulse")
    val scale by transition.animateFloat(1f, 2.2f,
        infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "brain-pulse-scale")
    Box(Modifier.size(7.dp).graphicsLayer {
        scaleX = scale
        scaleY = scale
        alpha = (1f - (scale - 1f) / 1.2f).coerceIn(0f, 1f)
    }.clip(CircleShape).background(color))
}

/** Ponto de estado. O pulso existe apenas enquanto a atividade real está em execução. */
@Composable
internal fun BrainLiveDot(color: Color, active: Boolean) {
    Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
        if (active) BrainPulseRing(color)
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
    }
}

/** Shimmer usado somente enquanto a memória está sendo carregada. */
@Composable
internal fun BrainSkeleton(rows: Int = 3) {
    val transition = rememberInfiniteTransition(label = "brain-skeleton")
    val shift by transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "brain-skeleton-shift")
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val glow = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(rows) {
            Box(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(18.dp))
                .background(Brush.horizontalGradient(listOf(base, glow, base), startX = shift * 600f - 300f, endX = shift * 600f)))
        }
    }
}

@Composable
internal fun BrainEmptyState(title: String, body: String, accent: Color = ActivityLavender,
    action: (@Composable () -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 26.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(84.dp).clip(CircleShape)
            .background(Brush.radialGradient(listOf(accent.copy(alpha = .45f), accent.copy(alpha = .05f)))),
            contentAlignment = Alignment.Center) {
            Text("✦", style = MaterialTheme.typography.headlineMedium, color = accent)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

/** Progresso real da análise: quem analisa, partes concluídas e contagens vindas do estado. */
@Composable
internal fun BrainAnalysisCard(engine: String, state: BrainAnalysisState?, onCancel: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val parts = state?.parts ?: 0
    val done = state?.completed ?: 0
    Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BrainLiveDot(ActivityLavender, active = true)
                Column(Modifier.weight(1f)) {
                    Text("Análise em andamento", style = MaterialTheme.typography.titleSmall)
                    Text("Quem analisa: $engine", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                TextButton(onClick = onCancel) { Text("Interromper") }
            }
            if (parts > 0) LinearProgressIndicator(progress = { done.toFloat() / parts }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(if (parts > 0) "$done de $parts partes concluídas" else "Preparando as partes do original…",
                style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun BrainAnalysisProgress(state: BrainAnalysisState) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.parts > 0) LinearProgressIndicator(progress = { state.completed.toFloat() / state.parts }, modifier = Modifier.fillMaxWidth())
        Text("${state.completed}/${state.parts} partes · ${state.analyzedTotal}/${state.parts} processadas na análise semântica · ${state.consideredByModel} respostas válidas nesta rodada",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

@Composable
internal fun BrainTimelineItem(action: String, title: String, at: Long) {
    val scheme = MaterialTheme.colorScheme
    val tone = brainEventColor(action)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(18.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(tone))
            Box(Modifier.width(1.dp).weight(1f).background(scheme.outlineVariant))
        }
        Column(Modifier.weight(1f).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(action, style = MaterialTheme.typography.titleSmall, color = tone)
            Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(DateFormat.getDateTimeInstance().format(Date(at)), style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant)
        }
    }
}

/** Cartão de motor de análise: mostra o que cada um faz, sem prometer o que não é verificado. */
@Composable
internal fun BrainEngineCard(engine: MemoryEngine, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val border by animateColorAsState(if (selected) ActivityLavender else scheme.outlineVariant, label = "brain-engine-border")
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp),
        color = if (selected) scheme.surfaceContainerHigh else scheme.surface,
        border = BorderStroke(1.dp, border), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(ActivityPeriwinkle.copy(alpha = .2f)),
                contentAlignment = Alignment.Center) {
                Text(engine.title.take(1), style = MaterialTheme.typography.labelLarge, color = ActivityPeriwinkle)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(engine.title, style = MaterialTheme.typography.titleSmall)
                Text(engineDescription(engine), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            RadioButton(selected = selected, onClick = onClick)
        }
    }
}

internal fun engineDescription(engine: MemoryEngine): String = when (engine) {
    MemoryEngine.NATIVE -> "Importador offline, neste aparelho."
    MemoryEngine.LOCAL -> "Helena Local, neste aparelho."
    MemoryEngine.GEMINI -> "API externa. Trechos só são enviados com sua autorização."
    MemoryEngine.OPENROUTER -> "API externa. Trechos só são enviados com sua autorização."
    MemoryEngine.AUTO -> "Usa a LFM3 instalada ou o importador offline."
}
