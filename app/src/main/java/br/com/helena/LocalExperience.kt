package br.com.helena

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

// Identidade da inteligência local: principal em lavanda sólida, experimental em periwinkle tracejado, arquivos antigos em neutro.
internal val LocalMainColor = Lavender
internal val LocalExperimentalColor = Periwinkle
internal val LocalLegacyColor = Outline
private val LocalMono = FontFamily.Default // 0.8.1 · monoespaçada só no Terminal e em código

internal fun formatBytesPt(bytes: Long): String {
    val locale = Locale.forLanguageTag("pt-BR")
    return when {
        bytes >= 1_000_000_000L -> String.format(locale, "%.2f GB", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(locale, "%.0f MB", bytes / 1_000_000.0)
        else -> String.format(locale, "%.0f KB", bytes / 1_000.0)
    }
}

internal fun formatCountPt(value: Long): String = String.format(Locale.forLanguageTag("pt-BR"), "%,d", value).replace(',', '.')

internal enum class LocalAvailability(val label: String, val tone: Color) {
    UNSUPPORTED("Indisponível neste aparelho", Outline),
    NOT_INSTALLED("Não instalado", Muted),
    DOWNLOADING("Baixando", LocalMainColor),
    VERIFYING("Verificando SHA-256", LocalMainColor),
    PAUSED("Download pausado", ActivityPeriwinkle),
    INSTALLED("Instalado", ActivityMint),
    IN_USE("Em uso", LocalMainColor),
    LEGACY("Arquivo antigo", LocalLegacyColor)
}

@Composable
internal fun LocalStatePill(label: String, color: Color) = LaCremePill(label, color)

@Composable
internal fun LocalSectionLabel(text: String, accent: Color = LocalMainColor) = LaCremeSectionLabel(text, accent)

// Núcleo do modelo: anéis concêntricos. Só pulsa enquanto há inferência ou download ativo.
@Composable
internal fun LocalCore(color: Color, active: Boolean, size: Dp = 56.dp) {
    val pulse = if (active) {
        val transition = rememberInfiniteTransition(label = "núcleo local")
        transition.animateFloat(
            initialValue = .55f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "alfa do núcleo"
        ).value
    } else .8f
    Canvas(Modifier.size(size)) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = this.size.minDimension / 2
        drawCircle(color.copy(alpha = .12f * pulse), radius = r)
        drawCircle(color.copy(alpha = .35f * pulse), radius = r * .72f, style = Stroke(width = 2.dp.toPx()))
        drawCircle(color.copy(alpha = pulse), radius = r * .36f)
        drawCircle(color.copy(alpha = .6f), radius = r, center = c, style = Stroke(width = 1.dp.toPx()))
    }
}

// Armazenamento: barra empilhada com modelos instalados, parciais e espaço livre. Medida pelo sistema de arquivos.
@Composable
internal fun LocalStorageBar(installed: Long, partial: Long, free: Long) {
    val total = (installed + partial + free).coerceAtLeast(1L)
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)).background(scheme.surfaceContainerHigh)) {
        if (installed > 0) Box(Modifier.weight(installed.toFloat() / total).fillMaxHeight().background(LocalMainColor))
        if (partial > 0) Box(Modifier.weight(partial.toFloat() / total).fillMaxHeight().background(ActivityPeriwinkle))
    }
}

@Composable
internal fun LocalMetricLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono), fontWeight = FontWeight.SemiBold)
    }
}

// Cartão compacto para downloads de modelos e benchmarks na Central de Atividades.
// Mostra bytes ou casos reais, e os controles de pausar, cancelar e retomar.
@Composable
internal fun LocalWorkCard(item: WorkRecord, color: Color, pause: () -> Unit, cancel: () -> Unit, resume: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val running = item.status == WorkStatus.RUNNING
    val resumable = item.status in setOf(WorkStatus.PAUSED, WorkStatus.FAILED, WorkStatus.MANUAL)
    val isModel = item.id.startsWith("model:")
    val measured = item.total > 0
    val fraction = if (measured) (item.done.toDouble() / item.total).coerceIn(0.0, 1.0).toFloat() else 0f
    val progressText = when {
        !measured -> "Preparando"
        isModel -> "${formatBytesPt(item.done)} de ${formatBytesPt(item.total)} · ${(fraction * 100).toInt()}%"
        else -> "${item.done} de ${item.total} casos"
    }
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LocalCore(color, active = running, size = 28.dp)
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (isModel) "Download de modelo" else "Benchmark local", style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant)
                }
                LocalStatePill(item.status.label, color)
            }
            if (measured || running) {
                if (measured) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = color)
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = color)
            }
            Text(progressText, style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalMono), color = scheme.onSurfaceVariant)
            Text(item.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (running) {
                    TextButton(onClick = pause) { Text("Pausar") }
                    TextButton(onClick = cancel) { Text("Cancelar", color = scheme.error) }
                } else if (resumable) {
                    TextButton(onClick = cancel) { Text("Cancelar", color = scheme.error) }
                    Button(onClick = resume) { Text(if (isModel) "Retomar download" else "Retomar") }
                }
            }
        }
    }
}
