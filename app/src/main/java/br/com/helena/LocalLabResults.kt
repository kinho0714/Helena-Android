package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// Cores fixas por modelo na comparação. A ordem segue o catálogo, não um ranking.
internal val LabSeriesColors = listOf(LocalMainColor, ActivityPeriwinkle, ActivityPeach, ActivityMint, ActivityRose)

internal fun labOutcomeColor(outcome: LabOutcome, scheme: androidx.compose.material3.ColorScheme): Color = when (outcome) {
    LabOutcome.OPERATIONAL -> ActivityMint
    LabOutcome.OFF_SCHEMA -> ActivityAmber
    LabOutcome.RESPONSE_LIMIT -> ActivityPeach
    LabOutcome.TIMEOUT -> ActivityRose
    LabOutcome.LOAD_FAILURE, LabOutcome.ERROR -> scheme.error
}

private fun pct(value: Double?): String = value?.let { String.format(Locale.forLanguageTag("pt-BR"), "%.0f%%", it * 100) } ?: "—"
private fun decimal(value: Double?, digits: Int = 1): String =
    value?.let { String.format(Locale.forLanguageTag("pt-BR"), "%.${digits}f", it) } ?: "—"

// Barra horizontal de um valor. A fração é relativa ao maior valor do grupo, ou a 0–100% nas taxas.
@Composable
internal fun LabBar(fraction: Float?, color: Color, label: String) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(50)).background(scheme.surfaceContainerHigh)) {
            if (fraction != null && fraction > 0f) {
                Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50))
                    .background(color))
            }
        }
        Text(label, Modifier.width(118.dp), style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun LabOutcomePill(outcome: LabOutcome) {
    LocalStatePill(outcome.label, labOutcomeColor(outcome, MaterialTheme.colorScheme))
}

// Comparação lado a lado. Mostra valores e direção de cada métrica; não escolhe vencedor.
@Composable
internal fun LabComparison(runs: List<LabRun>) {
    val scheme = MaterialTheme.colorScheme
    if (runs.isEmpty()) {
        LabEmpty("Nenhum benchmark concluída ainda", "Rode um modelo na Bancada. A comparação aparece quando houver resultados salvos.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Legenda das séries.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            runs.forEachIndexed { index, run ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(LabSeriesColors[index % LabSeriesColors.size]))
                    Text(run.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        LabMetricCard("Qualidade", "Taxas sobre os casos executados") {
            runs.forEachIndexed { i, run ->
                LabBar(run.rate(run.semanticHits)?.toFloat(), LabSeriesColors[i % LabSeriesColors.size],
                    "${pct(run.rate(run.semanticHits))} semântica")
            }
            HorizontalDivider(color = scheme.outlineVariant)
            runs.forEachIndexed { i, run ->
                LabBar(run.rate(run.operationalHits)?.toFloat(), LabSeriesColors[i % LabSeriesColors.size],
                    "${pct(run.rate(run.operationalHits))} operacional")
            }
            HorizontalDivider(color = scheme.outlineVariant)
            runs.forEachIndexed { i, run ->
                LabBar(run.rate(run.jsonHits)?.toFloat(), LabSeriesColors[i % LabSeriesColors.size],
                    "${pct(run.rate(run.jsonHits))} JSON")
            }
            HorizontalDivider(color = scheme.outlineVariant)
            runs.forEachIndexed { i, run ->
                LabBar(run.stability?.toFloat(), LabSeriesColors[i % LabSeriesColors.size],
                    "${pct(run.stability)} estável")
            }
        }

        LabMetricCard("Velocidade e custo", "Maior é melhor em tok/s. Menor é melhor nos tempos e na RAM.") {
            LabValueGroup("Tokens por segundo · maior é melhor", "tok/s", runs.map { it.tokensPerSecondAvg }, { decimal(it) })
            LabValueGroup("Tempo até o primeiro token · menor é melhor", "ms", runs.map { it.firstTokenAvgMs }, { "${it.toLong()} ms" })
            LabValueGroup("Tempo total · menor é melhor", "s", runs.map { if (it.rows.isEmpty()) null else it.totalMsSum / 1000.0 },
                { "${decimal(it)} s" })
            LabValueGroup("Consumo de RAM de pico · menor é melhor", "MiB",
                runs.map { it.peakRssKiB?.let { kib -> kib / 1024.0 } }, { "${it.toLong()} MiB" })
        }

        LabMetricCard("Acertos e erros", "Contagem sobre os casos executados") {
            runs.forEachIndexed { i, run ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(LabSeriesColors[i % LabSeriesColors.size]))
                    Spacer(Modifier.width(8.dp))
                    Text(run.title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text("${run.operationalHits} acertos · ${run.executed - run.operationalHits} fora · ${run.errors} erros · ${run.timeouts} tempo",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        LabMetricCard("Áreas dos casos", "Operacional por área · pontos fortes e fracos") {
            val areas = localLabAreas
            areas.forEach { area ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(area, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    runs.forEachIndexed { i, run ->
                        val count = run.area[area]
                        val fraction = count?.takeIf { it.total > 0 }?.let { it.operational.toFloat() / it.total }
                        val tone = LabSeriesColors[i % LabSeriesColors.size]
                        Box(Modifier.size(width = 52.dp, height = 28.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (fraction == null) scheme.surfaceContainerHigh else tone.copy(alpha = .15f + .6f * fraction)),
                            contentAlignment = Alignment.Center) {
                            Text(count?.takeIf { it.total > 0 }?.let { "${it.operational}/${it.total}" } ?: "—",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (fraction != null && fraction > .5f) Night else scheme.onSurface)
                        }
                    }
                }
            }
            HorizontalDivider(color = scheme.outlineVariant)
            runs.forEachIndexed { i, run ->
                val strong = localLabAreas.filter { area -> run.area[area]?.let { it.total > 0 && it.operational == it.total } == true }
                val weak = localLabAreas.filter { area -> run.area[area]?.let { it.total > 0 && it.operational * 2 < it.total } == true }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(run.title, style = MaterialTheme.typography.labelLarge, color = LabSeriesColors[i % LabSeriesColors.size],
                        fontWeight = FontWeight.SemiBold)
                    Text("Fortes: ${strong.joinToString().ifEmpty { "nenhuma área completa" }}",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Text("Fracas: ${weak.joinToString().ifEmpty { "nenhuma área abaixo de metade" }}",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        Text("Valores vêm dos relatórios salvos neste aparelho. Não há ranking nem vencedor automático.",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun LabValueGroup(title: String, unit: String, values: List<Double?>, format: (Double) -> String) {
    val scheme = MaterialTheme.colorScheme
    val max = values.filterNotNull().maxOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        values.forEachIndexed { i, value ->
            LabBar(
                fraction = if (value != null && max != null && max > 0.0) (value / max).toFloat() else null,
                color = LabSeriesColors[i % LabSeriesColors.size],
                label = value?.let(format) ?: "—"
            )
        }
    }
}

@Composable
internal fun LabMetricCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
internal fun LabEmpty(title: String, body: String) = LaCremeEmptyState(title, body, LocalMainColor)

// Casos de um benchmark, com filtro de erros e tempos. Respostas em fonte monoespaçada.
@Composable
internal fun LabCaseList(run: LabRun, filter: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val rows = run.rows.filter { row ->
        when (filter) {
            "Erros" -> row.error != null && row.outcome != LabOutcome.RESPONSE_LIMIT && row.outcome != LabOutcome.TIMEOUT
            "Limite" -> row.outcome == LabOutcome.RESPONSE_LIMIT
            "Tempo" -> row.outcome == LabOutcome.TIMEOUT
            else -> true
        }
    }
    if (rows.isEmpty()) {
        LabEmpty("Nenhum caso nesta visão", "Troque o filtro para ver os demais casos deste benchmark.")
        return
    }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(rows.size) { index ->
            val row = rows[index]
            val color = labOutcomeColor(row.outcome, scheme)
            Surface(shape = RoundedCornerShape(20.dp), color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Caso ${row.case}", style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurfaceVariant)
                        Text(row.area, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        LabOutcomePill(row.outcome)
                    }
                    Text(row.command, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainerLow) {
                        Text(row.error ?: row.output?.take(360)?.ifBlank { "(sem texto)" } ?: "(sem resposta)",
                            Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (row.error != null) color else scheme.onSurface, maxLines = 8, overflow = TextOverflow.Ellipsis)
                    }
                    Text("1º token ${row.firstTokenMs?.let { "$it ms" } ?: "—"} · ${decimal(row.tokensPerSecond)} tok/s · " +
                        "total ${row.totalMs?.let { "$it ms" } ?: "—"} · RAM ${row.rssKiB?.let { "${it / 1024} MiB" } ?: "—"}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

// Histórico das benchmarks e casos individuais salvos. Mostra o que está guardado: um benchmark por modelo.
@Composable
internal fun LabHistory(runs: List<LabRun>) {
    val scheme = MaterialTheme.colorScheme
    if (runs.isEmpty()) {
        LabEmpty("Sem histórico ainda", "Cado benchmark concluída, pausada ou interrompida aparece aqui com data e estado.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        runs.sortedByDescending { it.started }.forEach { run ->
            val whenText = if (run.started > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(Date(run.started)) else "Data não registrada"
            Surface(shape = RoundedCornerShape(20.dp), color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(run.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        LocalStatePill(run.state, if (run.state == "concluído") ActivityMint else ActivityPeriwinkle)
                    }
                    LocalMetricLine("Quando", whenText)
                    LocalMetricLine("Casos", "${run.executed} de ${run.selectionSize}")
                    LocalMetricLine("Versão do benchmark", "v${run.suite}")
                }
            }
        }
    }
}
