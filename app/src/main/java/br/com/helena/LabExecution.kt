package br.com.helena

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal fun labPauseReason(free: Long?, thermal: Int?, low: Boolean): String? {
    val reasons = mutableListOf<String>()
    if (low) reasons += "Android sinalizou pouca RAM"
    if (free != null && free < 260L * 1024 * 1024) reasons += "RAM disponível: ${free / 1048576} MiB (mínimo 260)"
    if (thermal != null && thermal >= PowerManager.THERMAL_STATUS_SEVERE) reasons += "temperatura elevada (nível Android $thermal)"
    return reasons.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** Motivo legível quando o benchmark não pode iniciar: diz qual atividade ocupa o processamento local. */
internal fun labBlockedBy(inferenceRunning: Boolean, computeTitles: List<String>): String? = when {
    computeTitles.isNotEmpty() -> "Aguarde ${computeTitles.first()} terminar ou pause em Atividade."
    inferenceRunning -> "A Helena Local está respondendo no chat. Aguarde a resposta ou cancele a geração."
    else -> null
}

internal fun completedLabCases(entries: JSONArray): Set<Int> =
    (0 until entries.length()).mapNotNull { i ->
        val row = entries.getJSONObject(i)
        row.getInt("case").takeUnless { row.optString("error").startsWith("Não foi possível carregar") }
    }.toSet()

internal fun startLab(context: Context, models: LocalModels, model: LocalModel, selection: Int? = null,
    resume: Boolean = false): String? {
    val app = context.applicationContext
    val tasks = BackgroundTasks.get(app)
    models.refreshInstalled()
    models.checkBenchmarkModel(model)?.let { return it }
    tasks.reconcile()
    labBlockedBy(models.running, tasks.running(WorkKind.COMPUTE).map { it.title })?.let { return it }
    require(selection == null || selection in 1..localLabCases.size)
    val item = selection?.let { "${model.name}:$it" }
    val id = "lab:${item ?: model.name}"
    val job = tasks.start(id, "Laboratório · ${model.title}", WorkKind.COMPUTE) { progress ->
        runLabModel(app, models, model, selection, resume, null) { detail, done, total ->
            progress.update(detail, done, total)
        }
    }
    return if (job == null) tasks.record(id)?.detail ?: "O Android não iniciou o Benchmark." else null
}

internal fun startLabSequence(context: Context, models: LocalModels, previous: String? = null): String? {
    val app = context.applicationContext
    val tasks = BackgroundTasks.get(app)
    models.refreshInstalled()
    tasks.reconcile()
    labBlockedBy(models.running, tasks.running(WorkKind.COMPUTE).map { it.title })?.let { return it }
    val selected = if (previous == null) LocalModel.catalog.filter { it in models.installed }
        else previous.substringAfterLast(':').split(',').mapNotNull { name -> LocalModel.catalog.find { it.name == name } }
    if (selected.isEmpty()) return "Nenhum modelo instalado para testar."
    val id = previous ?: "lab:sequence:${System.currentTimeMillis()}:${selected.joinToString(",") { it.name }}"
    val lab = LocalLab(app)
    val job = tasks.start(id, "Laboratório · Benchmark sequencial", WorkKind.COMPUTE) { progress ->
        for ((index, model) in selected.withIndex()) {
            models.checkBenchmarkModel(model)?.let { return@start WorkOutcome(WorkStatus.FAILED, "${model.title}: $it") }
            val saved = withContext(Dispatchers.IO) { lab.read().optJSONObject(model.name) }
            val same = saved?.optString("sequence") == id
            if (same && saved?.optString("state") == "concluído") continue
            val result = runLabModel(app, models, model, null, same, id) { detail, done, total ->
                progress.update("${index + 1}/${selected.size} · ${model.title} · $detail",
                    index.toLong() * localLabCases.size + done, total * selected.size)
            }
            if (result.status != WorkStatus.DONE) return@start result
        }
        WorkOutcome(detail = "${selected.size} modelos testados em sequência.")
    }
    return if (job == null) tasks.record(id)?.detail ?: "O Android não iniciou o Benchmark." else null
}

private suspend fun runLabModel(app: Context, models: LocalModels, model: LocalModel, selection: Int?,
    resume: Boolean, sequence: String?, reportProgress: (String, Long, Long) -> Unit): WorkOutcome {
        reportProgress("Conferindo arquivo GGUF", 0, 0)
        models.verifyBenchmarkModel(model) { done, total -> reportProgress("Conferindo SHA-256 do GGUF", done, total) }
        val lab = LocalLab(app)
        val item = selection?.let { "${model.name}:$it" }
        val old = withContext(Dispatchers.IO) {
            val saved = lab.read()
            if (item == null) saved.optJSONObject(model.name) else saved.optJSONObject("individual")?.optJSONObject(item)
        }
        val report = if (resume && old!=null && (sequence==null || old.optString("sequence")==sequence)) old.takeIf { it.optInt("suite") == LocalLabVersion }
            ?: return WorkOutcome(WorkStatus.MANUAL, "Formato anterior. Inicie um novo Benchmark no Laboratório.")
        else lab.start(model).put("sequence", sequence)
        val wanted = if (selection!=null) listOf(selection) else if (resume) report.optJSONArray("selection")?.let { ids -> List(ids.length()) { ids.getInt(it) } } ?: (1..localLabCases.size).toList()
            else (1..localLabCases.size).toList()
        report.put("maxThreads",modelThreads(models.economy,Runtime.getRuntime().availableProcessors(),models.thermalStatus()))
        report.put("selection", JSONArray(wanted)).put("state", "em execução")
        val entries = report.getJSONArray("results")
        val done = completedLabCases(entries)
        for (i in entries.length() - 1 downTo 0) {
            if (entries.getJSONObject(i).getInt("case") !in done) report.appendFailure(entries.remove(i))
        }
        val power = app.getSystemService(PowerManager::class.java)
        val temperature = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeUnless { it == Int.MIN_VALUE }
        report.put("batteryTemperatureC", temperature?.div(10.0) ?: JSONObject.NULL)
        withContext(Dispatchers.IO) { lab.save(model, report, selection) }
        return try {
            reportProgress("Casos verificados", entries.length().toLong(), wanted.size.toLong())
            for (id in wanted.filter { it in 1..localLabCases.size && it !in done }) {
                val thermal = if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus else null
                val snapshot = lab.memorySnapshot()
                val free = snapshot?.availMem
                val reason = resourceNotice(free, thermal, snapshot?.lowMemory == true,models.economy)
                if (reason != null) {
                    report.put("state", "pausado").put("lastPause", JSONObject()
                        .put("beforeCase", id).put("at", System.currentTimeMillis()).put("reason", reason)
                        .put("thermalStatus", thermal ?: JSONObject.NULL).put("lowMemory", snapshot?.lowMemory ?: JSONObject.NULL)
                        .put("threshold", snapshot?.threshold ?: JSONObject.NULL).put("freeDeviceMemoryBytes", free ?: JSONObject.NULL))
                    return WorkOutcome(WorkStatus.PAUSED, "Antes do caso $id · $reason")
                }
                val test = localLabCases[id - 1]
                val start = SystemClock.elapsedRealtime()
                var error: String? = null
                val answer = try {
                    models.measured(model, "Teste simulado. Retorne apenas um objeto JSON com o campo ${test.field}. Nenhuma ação real está disponível.", test.command)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Falha de inferência."
                    null
                }
                if(error!=null && listOf("Modo econômico","Android sinalizou","RAM disponível","temperatura elevada").any { error?.startsWith(it)==true }) {
                    report.put("state","pausado").put("pauseDetail",error)
                    return WorkOutcome(WorkStatus.PAUSED,"Caso $id · $error")
                }
                if (error?.startsWith("Runtime ocupado") == true) {
                    report.put("state", "runtime ocupado")
                    return WorkOutcome(WorkStatus.PAUSED, "Runtime ocupado antes do caso $id. Retome após a outra tarefa.")
                }
                val row = labResult(test, id, answer, error, SystemClock.elapsedRealtime() - start)
                    .put("freeDeviceMemoryBytes", free ?: JSONObject.NULL).put("thermalStatus", thermal ?: JSONObject.NULL)
                if (error?.startsWith("Não foi possível carregar") == true) {
                    report.appendFailure(row)
                    report.put("state", "falha de carregamento")
                    return WorkOutcome(WorkStatus.FAILED, "Falha ao carregar o modelo no caso $id. Verifique RAM e compatibilidade.")
                }
                row.put("maxThreads",modelThreads(models.economy,Runtime.getRuntime().availableProcessors(),thermal))
                    .put("economic",models.economy).put("lowMemory",snapshot?.lowMemory ?: JSONObject.NULL)
                entries.put(row)
                withContext(NonCancellable + Dispatchers.IO) { lab.save(model, report, selection) }
                reportProgress("Casos verificados", entries.length().toLong(), wanted.size.toLong())

            }
            report.put("state", "concluído")
            WorkOutcome(detail = "${entries.length()} casos registrados.")
        } catch (cancelled: CancellationException) {
            report.put("state", "interrompido")
            throw cancelled
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { lab.save(model, report, selection) }
        }
}

private fun JSONObject.appendFailure(row: Any?) {
    val list = optJSONArray("loadFailures") ?: JSONArray()
    if (list.length() >= 16) list.remove(0)
    put("loadFailures", list.put(row))
}
