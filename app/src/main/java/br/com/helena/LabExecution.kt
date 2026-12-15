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

internal fun startLab(context: Context, models: LocalModels, model: LocalModel, selection: Int? = null,
    resume: Boolean = false): String? {
    val app = context.applicationContext
    val tasks = BackgroundTasks.get(app)
    models.refreshInstalled()
    models.checkBenchmarkModel(model)?.let { return it }
    if (models.running || tasks.running(WorkKind.COMPUTE).isNotEmpty()) return "Aguarde a execução local atual ou pause pela Central de Atividades."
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
    if (models.running || tasks.running(WorkKind.COMPUTE).isNotEmpty()) return "Aguarde a execução local atual."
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
        models.verifyBenchmarkModel(model)
        val lab = LocalLab(app)
        val item = selection?.let { "${model.name}:$it" }
        val old = withContext(Dispatchers.IO) {
            val saved = lab.read()
            if (item == null) saved.optJSONObject(model.name) else saved.optJSONObject("individual")?.optJSONObject(item)
        }
        val report = if (resume) old?.takeIf { it.optInt("suite") == LocalLabVersion }
            ?: return WorkOutcome(WorkStatus.MANUAL, "Inicie um novo Benchmark para este modelo.")
        else lab.start(model).put("sequence", sequence)
        val wanted = if (resume) report.optJSONArray("selection")?.let { ids -> List(ids.length()) { ids.getInt(it) } } ?: (1..localLabCases.size).toList()
            else selection?.let(::listOf) ?: (1..localLabCases.size).toList()
        report.put("selection", JSONArray(wanted)).put("state", "em execução")
        val entries = report.getJSONArray("results")
        val done = (0 until entries.length()).map { entries.getJSONObject(it).getInt("case") }.toSet()
        val power = app.getSystemService(PowerManager::class.java)
        val temperature = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeUnless { it == Int.MIN_VALUE }
        report.put("batteryTemperatureC", temperature?.div(10.0) ?: JSONObject.NULL)
        withContext(Dispatchers.IO) { lab.save(model, report, selection) }
        return try {
            reportProgress("Casos verificados", entries.length().toLong(), wanted.size.toLong())
            for (id in wanted.filter { it in 1..localLabCases.size && it !in done }) {
                val thermal = if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus else null
                val free = lab.availableMemory()
                if ((free != null && free < 260L * 1024 * 1024) ||
                    (thermal != null && thermal >= PowerManager.THERMAL_STATUS_SEVERE)) {
                    report.put("state", "pausado pelas condições do aparelho")
                    return WorkOutcome(WorkStatus.PAUSED, "Aguarde o aparelho esfriar ou libere memória para retomar.")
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
                entries.put(labResult(test, id, answer, error, SystemClock.elapsedRealtime() - start)
                    .put("freeDeviceMemoryBytes", free ?: JSONObject.NULL).put("thermalStatus", thermal ?: JSONObject.NULL))
                withContext(NonCancellable + Dispatchers.IO) { lab.save(model, report, selection) }
                reportProgress("Casos verificados", entries.length().toLong(), wanted.size.toLong())
                if (error?.startsWith("Não foi possível carregar") == true) {
                    report.put("state", "falha de carregamento")
                    return WorkOutcome(WorkStatus.FAILED, "O runtime não conseguiu carregar este modelo.")
                }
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
