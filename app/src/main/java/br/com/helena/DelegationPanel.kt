package br.com.helena

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private val DelegationSerif = FontFamily.Serif

private enum class QueueGroup(val title: String, val accent: Color) {
    ACTIVE("Em andamento", ActivityLavender),
    WAITING("Aguardam você", ActivityAmber),
    QUEUED("Na fila", ActivityPeriwinkle),
    DONE("Concluídas", ActivityMint),
    CANCELLED("Canceladas", ActivityRose)
}

private fun queueGroup(task: DelegationTask): QueueGroup = when (task.state) {
    DelegationState.RUNNING -> QueueGroup.ACTIVE
    DelegationState.MANUAL, DelegationState.FAILED, DelegationState.PAUSED -> QueueGroup.WAITING
    DelegationState.PLANNING, DelegationState.QUEUED, DelegationState.DEPENDENCY -> QueueGroup.QUEUED
    DelegationState.DONE -> QueueGroup.DONE
    DelegationState.CANCELLED -> QueueGroup.CANCELLED
}

@Composable
internal fun DelegationPanel(
    queue: HelenaOrchestrator,
    projectId: String?,
    initialRequest: String,
    startNew: Boolean,
    initialTask: String?,
    blocked: Boolean,
    candidates: () -> List<WorkerCandidate>,
    openWorker: (WorkerRoute) -> Unit,
    media: ImageVideoWorkflow,
    onCreated: () -> Unit,
    dismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var selectedId by rememberSaveable { mutableStateOf(initialTask) }
    var composing by rememberSaveable { mutableStateOf(startNew) }
    var request by rememberSaveable { mutableStateOf(initialRequest) }
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    var paid by rememberSaveable { mutableStateOf(false) }
    var manualText by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    var importToken by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = queue.tasks.firstOrNull { it.id == selectedId }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val token = importToken?.split("/")
        importToken = null
        if (uri != null && token?.size == 2) scope.launch { queue.submitFile(token[0], token[1], uri) }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = exportId
        exportId = null
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && id != null && uri != null) scope.launch {
            queue.exportArtifact(id, uri) { Toast.makeText(context, "Arquivo salvo.", Toast.LENGTH_SHORT).show() }
        }
    }
    val export: (DelegationArtifact) -> Unit = { artifact ->
        exportId = artifact.id
        saveFile.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(artifact.mime).putExtra(Intent.EXTRA_TITLE, artifact.displayName()))
    }
    val back: () -> Unit = {
        if (!queue.busy) {
            when {
                choosing != null -> choosing = null
                composing -> { composing = false; if (startNew && selected == null) dismiss() }
                selectedId != null -> { selectedId = null; paid = false; manualText = "" }
                else -> dismiss()
            }
        }
    }
    val stageChoice = selected?.stages?.firstOrNull { it.id == choosing }

    when {
        selected != null && stageChoice != null -> ChooseWorkerPanel(
            queue = queue, task = selected, stage = stageChoice, candidates = candidates, close = back,
            assign = { route ->
                scope.launch { queue.assign(selected.id, stageChoice.id, route); choosing = null; paid = false }
            }
        )
        composing -> ComposePanel(
            queue = queue, request = request, close = back,
            onRequest = { request = it.take(MaxDelegationRequest) },
            plan = {
                scope.launch {
                    queue.add(request, projectId, candidates()) { id ->
                        composing = false
                        selectedId = id
                        request = ""
                        onCreated()
                    }
                }
            }
        )
        selected != null -> TaskDetailPanel(
            queue = queue, task = selected, blocked = blocked, close = back,
            choosePeer = { stageId -> choosing = stageId },
            openWorker = openWorker, media = media, export = export,
            manualText = manualText, onManualText = { manualText = it.take(MaxDelegationText) },
            paid = paid, onPaid = { paid = it },
            submitManualText = {
                scope.launch {
                    queue.submitText(selected.id, it.id, manualText)
                    if (queue.error == null) manualText = ""
                }
            },
            pickResultFile = { current ->
                importToken = "${selected.id}/${current.id}"
                pickFile.launch(arrayOf(if (current.kind == Deliverable.IMAGE) "image/*" else "video/*"))
            },
            takeOver = { stage -> scope.launch { queue.takeOver(selected.id, stage.id) } },
            togglePause = {
                scope.launch { queue.control(selected.id, if (selected.paused) DelegationState.QUEUED else DelegationState.PAUSED) }
            },
            askCancel = { confirm = "cancel" },
            askErase = { confirm = "erase" },
            approve = { scope.launch { queue.approve(selected.id, paid) } },
            start = { queue.start(selected.id, candidates) },
            useFlowFile = { current, file, mime, digest, imageDigest ->
                scope.launch { queue.useFlowFile(selected.id, current.id, file, mime, digest, imageDigest) }
            }
        )
        else -> QueuePanel(
            queue = queue, close = back,
            openTask = { id -> selectedId = id; paid = false; manualText = "" },
            create = { composing = true }
        )
    }

    if (confirm != null && selected != null) {
        val erase = confirm == "erase"
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (erase) "Apagar a tarefa?" else "Cancelar a tarefa?") },
            text = { Text(if (erase) "Os resultados privados desta tarefa serão apagados."
                else "A fila vai parar aqui. Uma operação já enviada à plataforma pode continuar por lá.") },
            confirmButton = { TextButton(onClick = {
                confirm = null
                scope.launch {
                    if (erase) { queue.erase(selected.id); if (queue.error == null) selectedId = null }
                    else queue.control(selected.id, DelegationState.CANCELLED)
                }
            }) { Text(if (erase) "Apagar" else "Cancelar tarefa") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Voltar") } }
        )
    }
}

@Composable
private fun DelegationScreen(
    closeIcon: androidx.compose.ui.graphics.vector.ImageVector,
    closeLabel: String,
    busy: Boolean,
    close: () -> Unit,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Dialog(onDismissRequest = { if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = scheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close, enabled = !busy) { Icon(closeIcon, contentDescription = closeLabel) }
                    Text("Equipe da Helena", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant)
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                content()
                bottom?.let { bar ->
                    Surface(color = scheme.surface, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), content = bar)
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(queue: HelenaOrchestrator, close: () -> Unit, openTask: (String) -> Unit, create: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val groups = queue.tasks.groupBy(::queueGroup)
    val running = queue.tasks.count { it.state == DelegationState.RUNNING }
    DelegationScreen(
        closeIcon = Icons.Default.Close, closeLabel = "Fechar", busy = queue.busy, close = close,
        bottom = {
            Button(onClick = create, enabled = queue.ready && !queue.busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Nova tarefa")
            }
        }
    ) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Tarefas da Helena", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = DelegationSerif),
                        letterSpacing = (-.6).sp)
                    Text(
                        if (queue.tasks.isEmpty()) "Delegue um pedido à equipe e acompanhe cada etapa."
                        else "${queue.tasks.size} tarefas · $running em execução",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant
                    )
                }
            }
            queue.error?.let { error -> item { DelegationNotice(error) } }
            if (queue.tasks.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(96.dp).clip(CircleShape).background(scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        Text("·", style = MaterialTheme.typography.displaySmall.copy(fontFamily = DelegationSerif), color = ActivityLavender)
                    }
                    Text(if (queue.ready) "A fila está vazia" else "Preparando a fila…", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text("A Helena monta o plano neste aparelho. Você revisa cada etapa antes de qualquer envio.",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            QueueGroup.entries.forEach { group ->
                val list = groups[group].orEmpty()
                if (list.isNotEmpty()) {
                    item(key = "queue-${group.name}") {
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(width = 18.dp, height = 2.dp).background(group.accent))
                            Text(group.title.uppercase(), style = MaterialTheme.typography.labelSmall, color = group.accent,
                                fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            Text("${list.size}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        }
                    }
                    items(list, key = { "queue-task-${it.id}" }) { task ->
                        DelegationTaskCard(task) { openTask(task.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DelegationNotice(text: String) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = scheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = scheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ComposePanel(
    queue: HelenaOrchestrator, request: String, close: () -> Unit,
    onRequest: (String) -> Unit, plan: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    DelegationScreen(
        closeIcon = Icons.AutoMirrored.Filled.ArrowBack, closeLabel = "Voltar", busy = queue.busy, close = close,
        bottom = {
            Button(onClick = plan, enabled = queue.ready && !queue.busy && request.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("Planejar com a equipe")
            }
        }
    ) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Delegar à equipe", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = DelegationSerif),
                letterSpacing = (-.6).sp)
            queue.error?.let { DelegationNotice(it) }
            Text("A Helena monta o plano neste aparelho. Você revisa o conteúdo de cada etapa antes do envio.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            OutlinedTextField(request, onRequest, label = { Text("Pedido para a equipe") },
                modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 10)
            Surface(shape = RoundedCornerShape(18.dp), color = scheme.surface, border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()) {
                Text("Para separar as etapas, escreva uma por linha com Imagem:, Legenda: ou Vídeo:.",
                    Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ChooseWorkerPanel(
    queue: HelenaOrchestrator, task: DelegationTask, stage: DelegationStage,
    candidates: () -> List<WorkerCandidate>, close: () -> Unit, assign: (WorkerRoute) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val routes = routesFor(stage, candidates(), System.currentTimeMillis())
    DelegationScreen(
        closeIcon = Icons.AutoMirrored.Filled.ArrowBack, closeLabel = "Voltar", busy = queue.busy, close = close
    ) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Escolher funcionário", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = DelegationSerif))
                    Text("Etapa ${stage.kind.title.lowercase()} · ${task.request.take(60)}",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2)
                }
            }
            queue.error?.let { item { DelegationNotice(it) } }
            if (routes.isEmpty()) item {
                Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                    Text("Ative um funcionário com permissão para esta etapa em Equipe da Helena.",
                        Modifier.padding(18.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            items(routes, key = { "${it.employeeId}:${it.link.target}" }) { route ->
                Surface(onClick = { assign(route) }, enabled = !queue.busy, shape = RoundedCornerShape(24.dp),
                    color = scheme.surface, border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center) {
                            Text(route.name.take(2).uppercase(), color = scheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelLarge)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(route.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(route.reason, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskDetailPanel(
    queue: HelenaOrchestrator,
    task: DelegationTask,
    blocked: Boolean,
    close: () -> Unit,
    choosePeer: (String) -> Unit,
    openWorker: (WorkerRoute) -> Unit,
    media: ImageVideoWorkflow,
    export: (DelegationArtifact) -> Unit,
    manualText: String,
    onManualText: (String) -> Unit,
    paid: Boolean,
    onPaid: (Boolean) -> Unit,
    submitManualText: (DelegationStage) -> Unit,
    pickResultFile: (DelegationStage) -> Unit,
    takeOver: (DelegationStage) -> Unit,
    togglePause: () -> Unit,
    askCancel: () -> Unit,
    askErase: () -> Unit,
    approve: () -> Unit,
    start: () -> Unit,
    useFlowFile: (DelegationStage, java.io.File, String, String, String?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val current = task.current
    val stateColor = delegationStateColor(task.state, scheme)
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    DelegationScreen(
        closeIcon = Icons.AutoMirrored.Filled.ArrowBack, closeLabel = "Voltar", busy = queue.busy, close = close,
        bottom = { DelegationActions(queue, task, paid, blocked, approve, start, togglePause, askCancel, askErase) }
    ) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(50), color = stateColor.copy(alpha = .14f)) {
                        Text(task.state.title, Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = stateColor)
                    }
                    SelectionContainer {
                        Text(task.request, style = MaterialTheme.typography.titleMedium)
                    }
                    if (task.stages.isNotEmpty()) {
                        val done = task.stages.count { it.attempt == Attempt.DONE }
                        Text("$done de ${task.stages.size} etapas concluídas", style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant)
                        LinearProgressIndicator(
                            progress = { done.toFloat() / task.stages.size },
                            modifier = Modifier.fillMaxWidth(), color = stateColor
                        )
                    }
                }
            }
            if (!task.approved && !task.cancelled) item {
                Text("Revise os funcionários e o texto de cada etapa. Os arquivos passam entre abas com sua intervenção.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            queue.error?.let { error -> item { DelegationNotice(error) } }

            items(task.stages, key = { it.id }) { stage ->
                val index = task.stages.indexOf(stage)
                StageCard(
                    index = index, stage = stage, task = task, queue = queue, blocked = blocked,
                    isCurrent = stage == current,
                    openWorker = openWorker, export = export, choosePeer = choosePeer,
                    takeOver = takeOver
                )
            }

            if (!task.approved && !task.cancelled && task.stages.any { it.attempt != Attempt.DONE && it.route?.possiblyPaid == true }) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = paid, onCheckedChange = onPaid)
                        Text("Autorizo possíveis custos deste plano.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (!task.cancelled && task.approved && !task.paused && current != null &&
                current.attempt in setOf(Attempt.MANUAL, Attempt.UNCERTAIN)) {
                item {
                    ManualIntervention(
                        task = task, current = current, queue = queue, media = media, manualText = manualText,
                        onManualText = onManualText, submitManualText = submitManualText,
                        pickResultFile = pickResultFile, export = export, useFlowFile = useFlowFile
                    )
                }
            }

            if (task.history.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("HISTÓRICO", style = MaterialTheme.typography.labelSmall, color = scheme.primary, fontWeight = FontWeight.SemiBold)
                    task.history.takeLast(12).asReversed().forEach { event ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.padding(top = 6.dp).size(7.dp).clip(CircleShape).background(ActivityPeriwinkle))
                            Column {
                                Text(event.description, style = MaterialTheme.typography.bodySmall)
                                Text(format.format(Date(event.at)), style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StageCard(
    index: Int, stage: DelegationStage, task: DelegationTask, queue: HelenaOrchestrator, blocked: Boolean,
    isCurrent: Boolean, openWorker: (WorkerRoute) -> Unit, export: (DelegationArtifact) -> Unit,
    choosePeer: (String) -> Unit, takeOver: (DelegationStage) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val state = task.stageState(stage)
    val color = delegationStateColor(state, scheme)
    val route = stage.route
    val done = stage.attempt == Attempt.DONE
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(30.dp)) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(color.copy(alpha = if (done) .9f else .18f)),
                contentAlignment = Alignment.Center
            ) {
                Text(if (done) "✓" else "${index + 1}", style = MaterialTheme.typography.labelMedium,
                    color = if (done) scheme.background else color, fontWeight = FontWeight.Bold)
            }
            if (index < task.stages.size - 1) Box(Modifier.fillMaxHeight().width(1.dp).background(scheme.outlineVariant))
        }
        Surface(shape = RoundedCornerShape(22.dp), color = if (isCurrent) scheme.surfaceContainerHigh else scheme.surface,
            border = BorderStroke(1.dp, if (isCurrent) color.copy(alpha = .6f) else scheme.outlineVariant),
            modifier = Modifier.weight(1f).padding(bottom = 10.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stage.kind.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = .14f)) {
                        Text(state.title, Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
                    }
                }
                Text(stage.instruction, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                if (stage.dependsOn.isNotEmpty()) {
                    val positions = stage.dependsOn.map { id -> task.stages.indexOfFirst { it.id == id } + 1 }
                    Text("Depende da etapa ${positions.joinToString()}", style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant)
                }
                if (route != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(ActivityPeriwinkle),
                            contentAlignment = Alignment.Center) {
                            Text(route.name.take(2).uppercase(), color = scheme.background, style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(route.name, style = MaterialTheme.typography.labelLarge, color = scheme.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(routeExecutionLabel(route), style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant)
                        }
                    }
                    Text(route.reason, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    if (task.approved && !task.cancelled) {
                        TextButton(enabled = !queue.busy && !blocked, onClick = { openWorker(route) }) {
                            Text(if (route.assisted) "Abrir aba vinculada" else "Abrir conversa do funcionário")
                        }
                    }
                }
                if (!task.cancelled && stage.attempt in setOf(Attempt.READY, Attempt.FAILED)) {
                    TextButton(enabled = !queue.busy, onClick = { choosePeer(stage.id) }) {
                        Text(if (route == null) "Escolher funcionário" else "Trocar funcionário")
                    }
                }
                stage.issue?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
                stage.retryAt?.takeIf { stage.attempt == Attempt.RETRY }?.let {
                    Text("Retomar após ${DateFormat.getDateTimeInstance().format(Date(it))}.",
                        style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
                stage.text?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) } }
                stage.artifact?.let {
                    TextButton(enabled = !queue.busy, onClick = { export(it) }) { Text("Salvar ${stage.kind.title.lowercase()}") }
                }
                if (task.approved && !task.cancelled && !task.paused && isCurrent && stage.attempt == Attempt.RETRY) {
                    TextButton(enabled = !queue.busy, onClick = { takeOver(stage) }) { Text("Assumir manualmente") }
                }
            }
        }
    }
}

@Composable
private fun ManualIntervention(
    task: DelegationTask, current: DelegationStage, queue: HelenaOrchestrator, media: ImageVideoWorkflow,
    manualText: String, onManualText: (String) -> Unit, submitManualText: (DelegationStage) -> Unit,
    pickResultFile: (DelegationStage) -> Unit, export: (DelegationArtifact) -> Unit,
    useFlowFile: (DelegationStage, java.io.File, String, String, String?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val responsible = current.route
    val dependencyFiles = task.stages.filter { it.id in current.dependsOn }.mapNotNull { it.artifact }
    Surface(shape = RoundedCornerShape(22.dp), color = ActivityAmber.copy(alpha = .12f),
        border = BorderStroke(1.dp, ActivityAmber.copy(alpha = .55f)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ação necessária", style = MaterialTheme.typography.titleSmall, color = ActivityAmber)
            Text("Conclua esta etapa manualmente e registre o resultado.", style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant)
            dependencyFiles.forEach { artifact ->
                TextButton(enabled = !queue.busy, onClick = { export(artifact) }) { Text("Salvar imagem da etapa anterior") }
            }
            if (dependencyFiles.isNotEmpty()) Text("Na aba de destino, anexe a imagem salva antes de pedir o vídeo.",
                style = MaterialTheme.typography.bodySmall)
            if (current.kind == Deliverable.TEXT) {
                OutlinedTextField(manualText, onManualText, label = { Text("Resultado conferido") },
                    modifier = Modifier.fillMaxWidth(), maxLines = 5)
                TextButton(enabled = manualText.isNotBlank() && !queue.busy, onClick = { submitManualText(current) }) {
                    Text("Registrar resultado")
                }
            } else {
                TextButton(enabled = !queue.busy, onClick = { pickResultFile(current) }) { Text("Selecionar arquivo de resultado") }
                val job = media.job
                val image = current.kind == Deliverable.IMAGE
                val sameTab = responsible?.link?.target == if (image) job?.plan?.source else job?.plan?.destination
                val mime = if (image) job?.imageType else job?.videoType
                val digest = if (image) job?.imageDigest else job?.videoDigest
                val file = if (image) media.savedImage() else media.savedVideo()
                if (sameTab && mime != null && digest != null && file != null && !media.working &&
                    dependencyFiles.all { it.digest == job?.imageDigest }) {
                    TextButton(enabled = !queue.busy, onClick = { useFlowFile(current, file, mime, digest, job?.imageDigest) }) {
                        Text("Usar arquivo do fluxo Imagem → Vídeo")
                    }
                }
            }
        }
    }
}

@Composable
private fun DelegationActions(
    queue: HelenaOrchestrator, task: DelegationTask, paid: Boolean, blocked: Boolean,
    approve: () -> Unit, start: () -> Unit, togglePause: () -> Unit, askCancel: () -> Unit, askErase: () -> Unit
) {
    val current = task.current
    val canApprove = task.stages.all { it.route != null || it.attempt == Attempt.DONE } &&
        (paid || task.stages.none { it.route?.possiblyPaid == true && it.attempt != Attempt.DONE })
    if (!task.cancelled && current != null) {
        if (!task.approved) {
            Button(onClick = approve, enabled = canApprove && !queue.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Aprovar plano")
            }
        } else if (!task.paused && current.attempt in setOf(Attempt.READY, Attempt.RETRY)) {
            Button(onClick = start, enabled = !queue.busy && !blocked, modifier = Modifier.fillMaxWidth()) {
                Text(if (current.attempt == Attempt.RETRY) "Retomar etapa" else "Executar etapa")
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!task.cancelled && current != null) {
            OutlinedButton(onClick = togglePause, enabled = !queue.busy, modifier = Modifier.weight(1f)) {
                Text(if (task.paused) "Despausar" else "Pausar")
            }
            OutlinedButton(onClick = askCancel, enabled = !queue.busy, modifier = Modifier.weight(1f)) {
                Text("Cancelar", color = MaterialTheme.colorScheme.error)
            }
        } else {
            OutlinedButton(onClick = askErase, enabled = !queue.busy, modifier = Modifier.fillMaxWidth()) {
                Text("Apagar registro e arquivos", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
