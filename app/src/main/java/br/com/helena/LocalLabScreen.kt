package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Central de avaliação. Abas: Bancada (rodar e configurar), Comparação, Casos e Histórico.
// As ações chamam startLab, BackgroundTasks e LocalLab como antes. Nenhum resultado é inventado.
@Composable
internal fun LocalLabScreen(models: LocalModels, backgroundBusy: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context.applicationContext) { context.applicationContext }
    val lab = remember(app) { LocalLab(app) }
    val scope = rememberCoroutineScope()
    val tasks = remember(app) { BackgroundTasks.get(app) }
    val scheme = MaterialTheme.colorScheme
    val work = tasks.records.firstOrNull { it.id.startsWith("lab:") && it.status == WorkStatus.RUNNING }
    var reports by remember { mutableStateOf(JSONObject()) }
    var archivedRuns by remember { mutableStateOf(emptyList<LabRun>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var resultModel by rememberSaveable { mutableStateOf(LocalModel.LFM.name) }
    var resultFilter by rememberSaveable { mutableStateOf("Todos") }
    var chooseCase by remember { mutableStateOf<LocalModel?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val value = JSONObject().put("format", "lacreme-local-lab").put("version", LocalLabVersion).put("runs", lab.read()).put("archive", org.json.JSONArray(lab.archiveRuns()))
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(value.toString(2).toByteArray()) }
                }
            }.onSuccess { message = "Relatório exportado." }.onFailure { message = "O Android não salvou o relatório." }
        }
    }
    LaunchedEffect(lab, tasks.records.filter { it.id.startsWith("lab:") }) {
        try {
            val (current, archive) = withContext(Dispatchers.IO) { lab.read() to lab.archiveRuns() }
            reports = current
            archivedRuns = archive.mapIndexed { i, report -> parseLabRun("archive-$i", report.optString("model", "Benchmark anterior"), report) }
        }
        catch (_: Exception) { message = "Não foi possível ler os resultados anteriores." }
    }
    LaunchedEffect(models) { models.refreshInstalled() }
    BackHandler { close() }

    val runs = LocalModel.catalog.mapNotNull { model ->
        reports.optJSONObject(model.name)?.let { parseLabRun(model.name, model.title, it) }
    }
    val individualRuns = reports.optJSONObject("individual")?.let { separate ->
        separate.keys().asSequence().mapNotNull { key ->
            val model = LocalModel.catalog.find { it.name == key.substringBefore(':') } ?: return@mapNotNull null
            val number = key.substringAfter(':').toIntOrNull() ?: return@mapNotNull null
            parseLabRun(key, "Caso $number · ${model.title}", separate.getJSONObject(key))
        }.toList()
    }.orEmpty()
    val chosen = runs.firstOrNull { it.key == resultModel } ?: runs.firstOrNull()

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = close) { Text("Voltar") }
            Spacer(Modifier.weight(1f))
            TextButton(enabled = reports.length() > 0 && work == null,
                onClick = { export.launch("laCreme-laboratorio.json") }) { Text("Exportar JSON") }
        }
        Text("Laboratório", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
            letterSpacing = (-.5).sp)
        Text("${localLabCases.size} casos em ${localLabAreas.size} áreas · simulação, nenhuma ação real · versão $LocalLabVersion",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = scheme.onSurfaceVariant)
        message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = scheme.secondary) }
        if (!models.supported) Text("O motor local exige Android ARM64.", style = MaterialTheme.typography.bodySmall,
            color = scheme.error)

        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Bancada", "Comparação", "Casos", "Histórico").forEachIndexed { index, label ->
                FilterChip(selected = tab == index, onClick = { tab = index }, label = { Text(label) })
            }
        }

        when (tab) {
            0 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LabActiveRun(work, tasks)
                Row(verticalAlignment=Alignment.CenterVertically){
                    androidx.compose.material3.Checkbox(models.economy,{models.setEconomical(it)},enabled=work==null)
                    Text("Modo econômico · até duas threads")
                }
                models.diagnostic?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
                tasks.records.filter{it.id.startsWith("lab:sequence:") && it.status in setOf(WorkStatus.FAILED,WorkStatus.PAUSED,WorkStatus.MANUAL)}.take(1).forEach { row ->
                    Text(row.detail,style=MaterialTheme.typography.bodySmall)
                    TextButton(enabled=work==null,onClick={message=startLabSequence(context,models,row.id)}){Text("Retomar sequência")}
                }
                TextButton(onClick = { message = startLabSequence(context, models) }) { Text("Testar modelos instalados em sequência") }
                LocalLabModelBenches(models, backgroundBusy, work, tasks, reports, context, onCases = { chooseCase = it },
                    onError = { message = it })
                LabConfigurationCard()
                Spacer(Modifier.height(24.dp))
            }
            1 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                LabComparison(runs)
                Spacer(Modifier.height(24.dp))
            }
            2 -> Column(Modifier.fillMaxSize()) {
                if (runs.isEmpty()) LabEmpty("Nenhum caso executado", "Rode um benchmark na Bancada para ver as respostas aqui.")
                else {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        runs.forEach { run ->
                            FilterChip(selected = chosen?.key == run.key, onClick = { resultModel = run.key },
                                label = { Text(run.title) })
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Todos", "Erros", "Limite", "Tempo").forEach { filter ->
                            AssistChip(onClick = { resultFilter = filter }, label = { Text(filter) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (resultFilter == filter) scheme.primaryContainer else scheme.surface))
                        }
                    }
                    chosen?.let { run ->
                        Text("${run.operationalHits} operacionais de ${run.executed} · ${run.errors} erros · " +
                            "${run.timeouts} tempos esgotados · ${run.state}",
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        LabCaseList(run, resultFilter, Modifier.weight(1f))
                    }
                }
            }
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LabHistory(runs + individualRuns + archivedRuns)
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    chooseCase?.let { model ->
        AlertDialog(onDismissRequest = { chooseCase = null }, title = { Text("Selecionar caso") },
            text = { LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(localLabCases.size) { index ->
                    val test = localLabCases[index]
                    TextButton(onClick = { chooseCase = null; message = startLab(context, models, model, index + 1) }) {
                        Text("${index + 1} · ${test.group} · ${test.command}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            } }, confirmButton = { TextButton(onClick = { chooseCase = null }) { Text("Voltar") } })
    }
}

// Execução ativa: progresso real (casos verificados sobre o total) e controles de pausa e cancelamento.
@Composable
private fun LabActiveRun(work: WorkRecord?, tasks: BackgroundTasks) {
    if (work == null) return
    val scheme = MaterialTheme.colorScheme
    val measured = work.total > 0
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, LocalMainColor.copy(alpha = .5f)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LocalCore(LocalMainColor, active = true, size = 30.dp)
                Column(Modifier.weight(1f)) {
                    Text(work.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(work.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                LocalStatePill(work.status.label, LocalMainColor)
            }
            if (measured) LinearProgressIndicator(progress = { (work.done.toFloat() / work.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(), color = LocalMainColor)
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = LocalMainColor)
            Text(if (measured) "${work.done} de ${work.total} casos verificados" else "Preparando os casos",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = scheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { tasks.stop(work.id, false) }) { Text("Pausar") }
                TextButton(onClick = { tasks.stop(work.id, true) }) { Text("Cancelar", color = scheme.error) }
            }
            Text("Você pode sair desta tela. A benchmark continua em segundo plano e aparece em Atividade.",
                style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LocalLabModelBenches(models: LocalModels, backgroundBusy: Boolean, work: WorkRecord?, tasks: BackgroundTasks,
    reports: JSONObject, context: android.content.Context, onCases: (LocalModel) -> Unit, onError: (String?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val idle = models.supported && work == null
    LocalSectionLabel("Modelos para teste")
    LocalModel.catalog.forEachIndexed { index, model ->
        val report = reports.optJSONObject(model.name)
        val saved = tasks.record("lab:${model.name}")
        val installed = model in models.installed
        val resumable = report?.optInt("suite") == LocalLabVersion &&
            (saved?.status in setOf(WorkStatus.PAUSED, WorkStatus.FAILED,WorkStatus.MANUAL) ||
             report.optString("state") in setOf("em execução","pausado","interrompido","runtime ocupado","falha de carregamento"))
        val accent = LabSeriesColors[index % LabSeriesColors.size]
        Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LocalCore(accent, active = models.downloading == model, size = 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text(model.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${model.sizeLabel} · ${if (model.experimental) "Experimental" else "Modelo principal"}",
                            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    }
                    LocalStatePill(
                        when {
                            models.downloading == model -> "Baixando ${(models.fraction * 100).toInt()}%"
                            installed -> "Instalado"
                            else -> "Não instalado"
                        },
                        if (installed) ActivityMint else scheme.onSurfaceVariant
                    )
                }
                report?.let {
                    val run = parseLabRun(model.name, model.title, it)
                    Text("Último benchmark · ${run.operationalHits} de ${run.executed} operacionais · ${run.state}",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                when {
                    models.downloading == model -> {
                        LinearProgressIndicator(progress = { models.fraction }, modifier = Modifier.fillMaxWidth(), color = accent)
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = models::cancelDownload) { Text("Pausar download") }
                        }
                    }
                    installed -> Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth()) {
                        saved?.takeIf { it.status in setOf(WorkStatus.FAILED, WorkStatus.PAUSED, WorkStatus.MANUAL) }?.let {
                            Text(it.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        if (resumable) TextButton(enabled = idle, onClick = { onError(startLab(context, models, model, resume = true)) }) {
                            Text("Retomar casos pendentes")
                        }
                        TextButton(enabled = idle, onClick = { onCases(model) }) { Text("Selecionar caso") }
                        Button(enabled = idle, onClick = { onError(startLab(context, models, model)) }) {
                            Text("Rodar os ${localLabCases.size} casos")
                        }
                    }
                    else -> Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(enabled = models.supported && work == null && !models.running && models.downloading == null &&
                            !backgroundBusy, onClick = { models.download(model) }) { Text("Baixar e verificar") }
                    }
                }
            }
        }
    }
    models.status?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant) }
}

@Composable
private fun LabConfigurationCard() {
    val scheme = MaterialTheme.colorScheme
    LocalSectionLabel("Configuração do benchmark", ActivityPeriwinkle)
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LocalMetricLine("Casos", "${localLabCases.size} em ${localLabAreas.size} áreas")
            LocalMetricLine("Contexto e resposta", "2.048 / 256 tokens")
            LocalMetricLine("Semente", "1234")
            LocalMetricLine("Threads", "até 3")
            LocalMetricLine("LFM3 · temperatura / top-k / repetição", "0,1 · 50 · 1,1")
            LocalMetricLine("Demais · temperatura / top-k / repetição", "0,2 · 20 · 1,14")
            Text("O teste usa um esquema simulado: nenhuma ação real é executada. Casos podem ser retomados se o benchmark for pausada.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
