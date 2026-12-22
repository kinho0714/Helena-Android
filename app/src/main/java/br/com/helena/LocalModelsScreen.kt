package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

// Tela cheia de inteligência local. Usa LocalModels, BackgroundTasks e os mesmos callbacks de antes.
@Composable
internal fun LocalModelsScreen(state: LocalModels, close: () -> Unit) {
    val context = LocalContext.current
    val tasks = remember(context.applicationContext) { BackgroundTasks.get(context) }
    val directory = File(context.filesDir, "local-models")
    val scheme = MaterialTheme.colorScheme
    BackHandler(onBack = close)
    var technical by rememberSaveable { mutableStateOf(false) }
    var remove by remember { mutableStateOf<LocalModel?>(null) }

    val main = LocalModel.catalog.filterNot(LocalModel::experimental)
    val experimental = LocalModel.catalog.filter(LocalModel::experimental)
    val installedBytes = LocalModel.catalog.filter { it in state.installed }.sumOf { it.bytes }
    val partialBytes = LocalModel.entries.sumOf { File(directory, "${it.name}.part").takeIf(File::isFile)?.length() ?: 0L }
    val freeBytes = (if (directory.exists()) directory else context.filesDir).usableSpace
    val lockedByWork = state.running || state.downloading != null

    fun recordOf(model: LocalModel) = tasks.record("model:${model.name}")
    fun partialOf(model: LocalModel): Long = File(directory, "${model.name}.part").takeIf(File::isFile)?.length() ?: 0L
    fun availability(model: LocalModel): LocalAvailability {
        val record = recordOf(model)
        val partial = partialOf(model)
        return when {
            model.retired -> LocalAvailability.LEGACY
            !state.supported -> LocalAvailability.UNSUPPORTED
            state.downloading == model ->
                if (record?.detail == "Verificando SHA-256") LocalAvailability.VERIFYING else LocalAvailability.DOWNLOADING
            model in state.installed ->
                if (state.enabled && state.selected == model) LocalAvailability.IN_USE else LocalAvailability.INSTALLED
            (record != null && record.status in setOf(WorkStatus.PAUSED, WorkStatus.FAILED, WorkStatus.MANUAL)) || partial > 0 ->
                LocalAvailability.PAUSED
            else -> LocalAvailability.NOT_INSTALLED
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = close) { Text("Voltar") }
                Spacer(Modifier.weight(1f))
                LocalStatePill(if (state.supported) "Motor ARM64 pronto" else "Motor indisponível",
                    if (state.supported) ActivityMint else scheme.error)
            }
            Text("Modelos locais", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
                letterSpacing = (-.5).sp)
            Text("Modelos que rodam no aparelho. As respostas locais não precisam de chave de API.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }

        // Estado geral da Helena.
        item {
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LocalMetricLine("Helena", if (state.enabled) "Usando ${state.selected.title}" else "Offline")
                    LocalMetricLine("Modelos instalados", "${state.installed.size} de ${LocalModel.catalog.size}")
                    LocalMetricLine("Execução", if (state.running) "Respondendo agora" else "Ociosa")
                    if (!state.supported) Text("O motor local requer Android ARM64 e não pôde ser carregado neste aparelho.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.error)
                    state.status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
                }
            }
        }

        // Modelo principal.
        item { LocalSectionLabel("Modelo principal da Helena") }
        items(main, key = { "main-${it.name}" }) { model ->
            val availability = availability(model)
            val record = recordOf(model)
            Surface(shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, LocalMainColor.copy(alpha = .55f)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        LocalCore(LocalMainColor, active = state.running || state.downloading == model, size = 64.dp)
                        Column(Modifier.weight(1f)) {
                            Text(model.title, style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${model.sizeLabel} · versão compacta (Q4_K_M)", style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LocalStatePill("Principal", LocalMainColor)
                        LocalStatePill(availability.label, availability.tone)
                    }
                    LocalModelActions(model, availability, state, tasks, record, partialOf(model), lockedByWork,
                        onRemove = { remove = model })
                }
            }
        }

        // Armazenamento.
        item { LocalSectionLabel("Armazenamento", ActivityPeriwinkle) }
        item {
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LocalStorageBar(installedBytes, partialBytes, freeBytes)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LocalLegendDot(LocalMainColor, "Modelos ${formatBytesPt(installedBytes)}")
                        LocalLegendDot(ActivityPeriwinkle, "Parcial ${formatBytesPt(partialBytes)}")
                    }
                    LocalMetricLine("Livre no aparelho", formatBytesPt(freeBytes))
                    Text("Baixar um modelo exige o espaço do arquivo restante mais 80 MB de folga.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }

        // Experimentais: visíveis, mas fora do uso da Helena.
        item { LocalSectionLabel("Modelos experimentais · somente laboratório", LocalExperimentalColor) }
        items(experimental, key = { "exp-${it.name}" }) { model ->
            val availability = availability(model)
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
                border = BorderStroke(1.dp, LocalExperimentalColor.copy(alpha = .4f)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LocalCore(LocalExperimentalColor, active = state.downloading == model, size = 34.dp)
                        Column(Modifier.weight(1f)) {
                            Text(model.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(model.sizeLabel, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        }
                        LocalStatePill(availability.label, availability.tone)
                    }
                    Text("Usado nas benchmarks do laboratório. A Helena não o seleciona.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    LocalModelActions(model, availability, state, tasks, recordOf(model), partialOf(model), lockedByWork,
                        onRemove = { remove = model })
                }
            }
        }

        if (state.legacyFiles.isNotEmpty()) {
            item { LocalSectionLabel("Arquivos antigos", LocalLegacyColor) }
            items(state.legacyFiles.toList(), key = { "legacy-${it.name}" }) { model ->
                Surface(shape = RoundedCornerShape(20.dp), color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(model.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            LocalStatePill("Arquivo antigo", LocalLegacyColor)
                        }
                        Text("Não está mais no catálogo. Pode ser removido sem afetar a Helena.",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        TextButton(enabled = !lockedByWork, onClick = { remove = model }) { Text("Remover arquivo") }
                    }
                }
            }
        }

        // Informações técnicas.
        item { LocalSectionLabel("Informações técnicas", ActivityPeach) }
        item {
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Catálogo e verificação", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { technical = !technical }) { Text(if (technical) "Recolher" else "Mostrar") }
                    }
                    if (technical) {
                        LocalModel.catalog.forEach { model ->
                            HorizontalDivider(color = scheme.outlineVariant)
                            Text(model.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            LocalMetricLine("Origem", model.source.substringBefore("/resolve/").ifEmpty { "Sem origem no catálogo" })
                            LocalMetricLine("Revisão", model.source.substringAfter("/resolve/", "").substringBefore('/')
                                .take(7).ifEmpty { "—" })
                            LocalMetricLine("Tamanho exato", "${formatCountPt(model.bytes)} bytes")
                            LocalMetricLine("SHA-256", model.sha256.take(12).ifEmpty { "—" } + if (model.sha256.isNotEmpty()) "…" else "")
                        }
                    }
                }
            }
        }

        // Configurações de inferência: valores do benchmark, apenas leitura.
        item { LocalSectionLabel("Configurações de inferência", ActivityAmber) }
        item {
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LocalMetricLine("Contexto", "2.048 tokens")
                    LocalMetricLine("Limite de resposta", "256 tokens")
                    LocalMetricLine("Threads", "até 3, conforme os núcleos")
                    LocalMetricLine("LFM3 · temperatura / top-k / repetição", "0,1 · 50 · 1,1")
                    LocalMetricLine("Demais modelos · temperatura / top-k / repetição", "0,2 · 20 · 1,14")
                    Text("Valores do benchmark de testes, fixados no runtime. Os ajustes do chat não são editáveis nesta versão.",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }

    remove?.let { model ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Remover arquivo do modelo?") },
            text = { Text("${model.title} sai do aparelho. Você pode baixar de novo depois.") },
            confirmButton = { TextButton(onClick = { state.delete(model); remove = null }) { Text("Remover") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun LocalLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Ações por estado de disponibilidade. Mesmos métodos de LocalModels e BackgroundTasks de antes.
@Composable
private fun LocalModelActions(model: LocalModel, availability: LocalAvailability, state: LocalModels, tasks: BackgroundTasks,
    record: WorkRecord?, partial: Long, lockedByWork: Boolean, onRemove: () -> Unit) {
    val id = "model:${model.name}"
    val scheme = MaterialTheme.colorScheme
    when (availability) {
        LocalAvailability.DOWNLOADING, LocalAvailability.VERIFYING -> {
            val fraction = if (record != null && record.total > 0) (record.done.toDouble() / record.total).toFloat()
                else state.fraction
            LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
                color = LocalMainColor)
            Text(if (record != null && record.total > 0)
                "${formatBytesPt(record.done)} de ${formatBytesPt(record.total)} · ${(fraction * 100).toInt()}%"
                else "Preparando o download",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = scheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (availability == LocalAvailability.DOWNLOADING) TextButton(onClick = { tasks.stop(id, false) }) { Text("Pausar") }
                TextButton(onClick = { tasks.stop(id, true) }) { Text("Cancelar", color = scheme.error) }
            }
        }
        LocalAvailability.PAUSED -> {
            LocalMetricLine("Parcial salvo", formatBytesPt(partial))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { tasks.stop(id, true) }) { Text("Cancelar", color = scheme.error) }
                Button(enabled = state.supported && !lockedByWork, onClick = { state.download(model) }) { Text("Retomar download") }
            }
        }
        LocalAvailability.NOT_INSTALLED -> Button(enabled = state.supported && !lockedByWork,
            onClick = { state.download(model) }) { Text("Baixar e verificar") }
        LocalAvailability.INSTALLED -> Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(enabled = !model.experimental && state.supported && !state.running, onClick = { state.activate(model) }) {
                Text("Usar")
            }
            TextButton(enabled = !lockedByWork, onClick = onRemove) { Text("Remover arquivo") }
        }
        LocalAvailability.IN_USE -> Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(enabled = !state.running, onClick = { state.deactivate() }) { Text("Desativar") }
            TextButton(enabled = !lockedByWork, onClick = onRemove) { Text("Remover arquivo") }
        }
        LocalAvailability.UNSUPPORTED, LocalAvailability.LEGACY -> Unit
    }
}
