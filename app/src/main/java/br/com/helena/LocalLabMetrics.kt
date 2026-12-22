package br.com.helena

import org.json.JSONArray
import org.json.JSONObject

// Leitura pura dos relatórios salvos pelo laboratório. Não calcula nada que não esteja no relatório:
// médias e contagens saem apenas das linhas já gravadas. Sem lógica de vencedor.

internal enum class LabOutcome(val label: String) {
    OPERATIONAL("Operacional"),
    OFF_SCHEMA("Fora do esquema"),
    RESPONSE_LIMIT("Limite de resposta"),
    TIMEOUT("Tempo esgotado"),
    LOAD_FAILURE("Falha ao carregar"),
    ERROR("Erro de execução")
}

internal data class LabRow(
    val case: Int,
    val area: String,
    val command: String,
    val output: String?,
    val error: String?,
    val semantic: Boolean,
    val json: Boolean,
    val operational: Boolean,
    val executionFailed: Boolean,
    val firstTokenMs: Long?,
    val tokensPerSecond: Double?,
    val totalMs: Long?,
    val rssKiB: Long?
) {
    val outcome: LabOutcome get() = when {
        error == null && operational -> LabOutcome.OPERATIONAL
        error == null && !executionFailed -> LabOutcome.OFF_SCHEMA
        error == "limite de resposta" -> LabOutcome.RESPONSE_LIMIT
        error != null && (error.contains("demorou") || error.startsWith("Timeout") || error.contains("tempo máximo")) -> LabOutcome.TIMEOUT
        error?.startsWith("Não foi possível carregar") == true -> LabOutcome.LOAD_FAILURE
        else -> LabOutcome.ERROR
    }
}

internal data class LabAreaCount(val operational: Int, val total: Int)

internal data class LabRun(
    val key: String,
    val title: String,
    val state: String,
    val suite: Int,
    val started: Long,
    val selectionSize: Int,
    val rows: List<LabRow>,
    val area: Map<String, LabAreaCount>
) {
    val executed: Int get() = rows.size
    val semanticHits: Int get() = rows.count { it.semantic }
    val jsonHits: Int get() = rows.count { it.json }
    val operationalHits: Int get() = rows.count { it.operational }
    val timeouts: Int get() = rows.count { it.outcome == LabOutcome.TIMEOUT }
    val errors: Int get() = rows.count { it.error != null }
    val firstTokenAvgMs: Double? get() = rows.mapNotNull { it.firstTokenMs }.takeIf { it.isNotEmpty() }?.average()
    val tokensPerSecondAvg: Double? get() = rows.mapNotNull { it.tokensPerSecond }.takeIf { it.isNotEmpty() }?.average()
    val totalMsSum: Long get() = rows.sumOf { it.totalMs ?: 0L }
    val peakRssKiB: Long? get() = rows.mapNotNull { it.rssKiB }.maxOrNull()
    // Estabilidade: fração dos casos executados que terminaram sem falha de execução.
    val stability: Double? get() = if (rows.isEmpty()) null else rows.count { !it.executionFailed }.toDouble() / rows.size
    fun rate(hits: Int): Double? = if (executed == 0) null else hits.toDouble() / executed
}

internal fun parseLabRun(key: String, title: String, report: JSONObject): LabRun {
    val cases = report.optJSONArray("results") ?: JSONArray()
    val rows = List(cases.length()) { index ->
        val row = cases.getJSONObject(index)
        val number = row.optInt("case", index + 1)
        val test = localLabCases.getOrNull(number - 1)
        val output = if (row.isNull("output")) null else row.optString("output")
        val error = if (row.isNull("error")) null else row.optString("error")
        val assessed = test?.let { assessLab(it, output.orEmpty()) }
        LabRow(
            case = number,
            area = row.optString("area", test?.group.orEmpty()),
            command = row.optString("command", test?.command.orEmpty()),
            output = output,
            error = error,
            semantic = assessed?.semantic == true,
            json = assessed?.json == true,
            operational = row.optBoolean("operational", row.optBoolean("correct")),
            executionFailed = row.optBoolean("executionFailed", error != null),
            firstTokenMs = if (row.isNull("firstTokenMs")) null else row.optLong("firstTokenMs"),
            tokensPerSecond = if (row.isNull("tokensPerSecond")) null else row.optDouble("tokensPerSecond"),
            totalMs = if (row.isNull("totalMs")) null else row.optLong("totalMs"),
            rssKiB = if (row.isNull("sampledProcessPeakRssKiB")) null else row.optLong("sampledProcessPeakRssKiB")
        )
    }
    val area = rows.groupBy { it.area }.mapValues { (_, items) ->
        LabAreaCount(items.count { it.operational }, items.size)
    }
    return LabRun(
        key = key, title = title,
        state = report.optString("state", "—"),
        suite = report.optInt("suite"),
        started = report.optLong("started"),
        selectionSize = report.optJSONArray("selection")?.length() ?: localLabCases.size,
        rows = rows,
        area = area
    )
}

// Áreas na ordem de apresentação do catálogo de casos.
internal val localLabAreas: List<String> get() = localLabCases.map { it.group }.distinct()
