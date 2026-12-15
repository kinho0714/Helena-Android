package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

// Paleta de atividades: a mesma família de acentos usada no grafo e no escritório.
internal val ActivityLavender = Color(0xFFC7A2F0)
internal val ActivityPeriwinkle = Color(0xFFB4BFFA)
internal val ActivityMint = Color(0xFF9EDCC4)
internal val ActivityPeach = Color(0xFFFFB48F)
internal val ActivityRose = Color(0xFFF59AAA)
internal val ActivityAmber = Color(0xFFF2C872)
private val ActivitySerif = FontFamily.Serif

internal enum class ActivityGroup(val title: String, val accent: Color) {
    DOWNLOADS("Downloads e modelos", ActivityMint),
    MEMORY("Memória", ActivityLavender),
    BENCHMARKS("Benchmarks", ActivityPeach),
    OFFICE("Escritório", ActivityPeriwinkle),
    OTHER("Outras", ActivityRose)
}

internal fun activityGroup(record: WorkRecord): ActivityGroup = when {
    record.id.startsWith("download:") || record.id.startsWith("model:") -> ActivityGroup.DOWNLOADS
    record.id.startsWith("lab:") -> ActivityGroup.BENCHMARKS
    record.id.startsWith("brain") -> ActivityGroup.MEMORY
    record.id.startsWith("office:") -> ActivityGroup.OFFICE
    else -> ActivityGroup.OTHER
}

internal fun workStatusColor(status: WorkStatus, scheme: ColorScheme): Color = when (status) {
    WorkStatus.RUNNING -> ActivityLavender
    WorkStatus.PAUSED -> ActivityPeriwinkle
    WorkStatus.MANUAL -> ActivityAmber
    WorkStatus.DONE -> ActivityMint
    WorkStatus.FAILED -> scheme.error
    WorkStatus.CANCELLED -> scheme.outline
}

internal fun delegationStateColor(state: DelegationState, scheme: ColorScheme): Color = when (state) {
    DelegationState.RUNNING -> ActivityLavender
    DelegationState.PLANNING, DelegationState.QUEUED, DelegationState.DEPENDENCY -> ActivityPeriwinkle
    DelegationState.MANUAL -> ActivityAmber
    DelegationState.PAUSED -> ActivityPeach
    DelegationState.FAILED -> scheme.error
    DelegationState.DONE -> ActivityMint
    DelegationState.CANCELLED -> scheme.outline
}

// Só anima enquanto há trabalho em execução. Em repouso não há animação alguma.
@Composable
internal fun ActivityPulse(color: Color, active: Boolean, size: Dp = 10.dp) {
    if (active) {
        val transition = rememberInfiniteTransition(label = "pulso da atividade")
        val alpha by transition.animateFloat(
            initialValue = .35f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "alfa da atividade"
        )
        Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = alpha)))
    } else {
        Box(Modifier.size(size).clip(CircleShape).background(color))
    }
}

@Composable
internal fun ActivityStatePill(label: String, color: Color) = LaCremePill(label, color)

@Composable
internal fun ActivityCenter(tasks: BackgroundTasks, allOffice: List<DelegationTask>,
    close: () -> Unit, resume: (WorkRecord) -> Unit, openOffice: (String) -> Unit) {
    BackHandler(onBack = close)
    val scheme = MaterialTheme.colorScheme
    val records = tasks.records
    val office = allOffice.filter { tasks.officeVisible(it.id) }
    val doneIds = records.filter { it.status == WorkStatus.DONE }.map { it.id } +
        office.filter { it.state == DelegationState.DONE }.map { "office-task:${it.id}" }
    val failedIds = records.filter { it.status in setOf(WorkStatus.FAILED, WorkStatus.CANCELLED) }.map { it.id } +
        office.filter { it.state == DelegationState.CANCELLED }.map { "office-task:${it.id}" }
    var choosing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirmation by remember { mutableStateOf(emptySet<String>()) }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    if (confirmation.isNotEmpty()) AlertDialog(
        onDismissRequest = { confirmation = emptySet() },
        title = { Text("Limpar ${confirmation.size} registros?") },
        text = { Text("A limpeza é só do histórico da Central. Arquivos, tarefas e resultados ficam armazenados.") },
        confirmButton = { TextButton(onClick = {
            tasks.removeHistory(confirmation, allOffice)
            confirmation = emptySet(); selected = emptySet(); choosing = false
        }) { Text("Limpar") } },
        dismissButton = { TextButton(onClick = { confirmation = emptySet() }) { Text("Voltar") } })
    val running = records.count { it.status == WorkStatus.RUNNING } +
        office.count { it.state == DelegationState.RUNNING }
    val waiting = records.count { it.status in setOf(WorkStatus.MANUAL, WorkStatus.PAUSED, WorkStatus.FAILED) } +
        office.count { it.state in setOf(DelegationState.MANUAL, DelegationState.PAUSED, DelegationState.FAILED) }
    val finished = records.count { it.status == WorkStatus.DONE } + office.count { it.state == DelegationState.DONE }
    val byGroup = records.groupBy(::activityGroup)
    val noWork = records.isEmpty() && office.isEmpty()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
            Text("Central de atividades", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("O escritório", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = ActivitySerif),
                        letterSpacing = (-.6).sp)
                    Text(
                        if (noWork) "Nada foi iniciado ainda."
                        else "$running em andamento · $waiting aguardando você · $finished concluídas",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant
                    )
                }
            }
            if (doneIds.isNotEmpty() || failedIds.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = { choosing = !choosing; selected = emptySet() }) {
                        Text(if (choosing) "Cancelar seleção" else "Selecionar")
                    }
                    if (choosing) TextButton(enabled = selected.isNotEmpty(), onClick = { confirmation = selected }) {
                        Text("Excluir selecionadas (${selected.size})")
                    }
                    else {
                        TextButton(onClick = { confirmation = (doneIds + failedIds).toSet() }) { Text("Limpar histórico") }
                        TextButton(enabled = doneIds.isNotEmpty(), onClick = { confirmation = doneIds.toSet() }) { Text("Concluídas") }
                        TextButton(enabled = failedIds.isNotEmpty(), onClick = { confirmation = failedIds.toSet() }) { Text("Falhas e canceladas") }
                    }
                }
            }
            if (!noWork) item { ActivityTiles(running, waiting, finished) }
            if (noWork) item { ActivityEmpty() }
            ActivityGroup.entries.forEach { group ->
                val groupRecords = byGroup[group].orEmpty()
                val groupOffice = if (group == ActivityGroup.OFFICE) office.take(30) else emptyList()
                if (groupRecords.isNotEmpty() || groupOffice.isNotEmpty()) {
                    item(key = "header-${group.name}") {
                        ActivityGroupHeader(group, groupRecords.size + groupOffice.size)
                    }
                    items(groupRecords, key = { "work-${it.id}" }) { record ->
                        if (workHistoryRemovable(record.status)) {
                            if (choosing) Checkbox(record.id in selected, { toggle(record.id) })
                            else TextButton(onClick = { confirmation = setOf(record.id) }) { Text("Excluir registro") }
                        }
                        if (record.id.startsWith("model:") || record.id.startsWith("lab:")) {
                            // Downloads de modelo e benchmarks locais usam o cartão com bytes ou casos reais.
                            LocalWorkCard(record, group.accent, pause = { tasks.stop(record.id, false) },
                                cancel = { tasks.stop(record.id, true) }, resume = { resume(record) })
                        } else ActivityCard(record, group, onPause = { tasks.stop(record.id, false) },
                            onCancel = { tasks.stop(record.id, true) }, onResume = { resume(record) })
                    }
                    items(groupOffice, key = { "office-task-${it.id}" }) { task ->
                        if (task.state in setOf(DelegationState.DONE, DelegationState.CANCELLED)) {
                            val key = "office-task:${task.id}"
                            if (choosing) Checkbox(key in selected, { toggle(key) })
                            else TextButton(onClick = { confirmation = setOf(key) }) { Text("Excluir registro") }
                        }
                        DelegationTaskCard(task) { openOffice(task.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityTiles(running: Int, waiting: Int, finished: Int) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface, border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            ActivityTile("Em andamento", running, ActivityLavender, Modifier.weight(1f))
            ActivityTile("Aguardam você", waiting, ActivityAmber, Modifier.weight(1f))
            ActivityTile("Concluídas", finished, ActivityMint, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ActivityTile(label: String, value: Int, color: Color, modifier: Modifier) {
    Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$value", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = ActivitySerif),
            color = if (value > 0) color else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ActivityGroupHeader(group: ActivityGroup, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(width = 18.dp, height = 2.dp).background(group.accent))
        Text(group.title.uppercase(), style = MaterialTheme.typography.labelSmall, color = group.accent,
            fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text("$count", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ActivityCard(
    item: WorkRecord, group: ActivityGroup,
    onPause: () -> Unit, onCancel: () -> Unit, onResume: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val color = workStatusColor(item.status, scheme)
    val running = item.status == WorkStatus.RUNNING
    val resumable = item.status in setOf(WorkStatus.FAILED, WorkStatus.MANUAL, WorkStatus.PAUSED)
    val time = remember(item.updated) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.updated)) }
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface, border = BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActivityPulse(group.accent, active = running, size = 12.dp)
                Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                ActivityStatePill(item.status.label, color)
            }
            Text(item.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Progresso real quando há total informado. Sem total, a barra é indeterminada e só aparece em execução.
            when {
                running && item.total > 0 -> ActivityBar(item.done, item.total, color)
                running -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = color)
                item.total > 0 -> ActivityBar(item.done, item.total, color)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Atualizado às $time", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant)
                if (running) {
                    TextButton(onClick = onPause) { Text("Pausar") }
                    TextButton(onClick = onCancel) { Text("Cancelar", color = scheme.error) }
                } else if (resumable) {
                    TextButton(onClick = onResume) {
                        Text(if (item.id.startsWith("download:") || item.id.startsWith("office:")) "Abrir origem" else "Retomar")
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityBar(done: Long, total: Long, color: Color) {
    val fraction = (done.toDouble() / total).coerceIn(0.0, 1.0).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = color)
        Text("$done de $total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun DelegationTaskCard(task: DelegationTask, showDetails: Boolean = false, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = delegationStateColor(task.state, scheme)
    val done = task.stages.count { it.attempt == Attempt.DONE }
    val total = task.stages.size
    val responsible = task.stages.mapNotNull { it.route?.name }.distinct()
    val running = task.state == DelegationState.RUNNING
    Surface(onClick = open, shape = RoundedCornerShape(24.dp), color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActivityPulse(color, active = running, size = 12.dp)
                Text(task.request.take(120), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                ActivityStatePill(task.state.title, color)
            }
            if (total > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    task.stages.forEachIndexed { index, stage ->
                        val stageColor = when {
                            stage.attempt == Attempt.DONE -> ActivityMint
                            stage == task.current -> color
                            else -> scheme.outlineVariant
                        }
                        if (index > 0) Box(Modifier.weight(1f).height(1.dp).background(scheme.outlineVariant))
                        Box(Modifier.size(10.dp).clip(CircleShape).background(stageColor))
                    }
                }
                ActivityBar(done.toLong(), total.toLong(), color)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(listOfNotNull(task.current?.kind?.title, responsible.firstOrNull()).joinToString(" · ").ifEmpty { "Sem etapa atual" },
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    responsible.take(4).forEach { name -> ActivityStatePill(name.take(12), ActivityPeriwinkle) }
                }
            }
            if (showDetails) {
                val current = task.current
                if (current != null && !task.cancelled) {
                    current.route?.let { route ->
                        Text(routeExecutionLabel(route), style = MaterialTheme.typography.labelSmall)
                    }
                    current.issue?.let { issue -> Text(issue, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                task.stages.filter { it.attempt == Attempt.DONE }.forEach { stage ->
                    val answer = stage.text ?: "${stage.kind.title} recebida · toque para salvar"
                    Text(answer, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ActivityEmpty() {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Text("·", style = MaterialTheme.typography.displaySmall.copy(fontFamily = ActivitySerif), color = ActivityLavender)
        }
        Text("Nada em andamento", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Downloads, benchmarks, análises de Markdown e tarefas da Helena aparecem aqui assim que começarem.",
            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center
        )
    }
}
