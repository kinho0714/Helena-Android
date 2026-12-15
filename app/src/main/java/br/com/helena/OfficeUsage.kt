package br.com.helena

import android.content.Context
import org.json.JSONObject

internal data class ReportedTokens(val input: Long?, val output: Long?)

internal fun reportedTokens(engine: Engine, response: JSONObject): ReportedTokens {
    val usage = response.optJSONObject(if (engine == Engine.GEMINI) "usageMetadata" else "usage")
    fun count(key: String): Long? = (usage?.opt(key) as? Number)?.let {
        it.toString().toLongOrNull()?.takeIf { count -> count in 0..1_000_000_000_000L }
    }
    return when (engine) {
        Engine.GEMINI -> ReportedTokens(count("promptTokenCount"), count("candidatesTokenCount"))
        Engine.OPENROUTER -> ReportedTokens(count("prompt_tokens"), count("completion_tokens"))
        Engine.OPENAI, Engine.CLAUDE -> ReportedTokens(count("input_tokens"), count("output_tokens"))
    }
}

internal data class EmployeeApiUsage(
    val attempts: Long = 0, val responses: Long = 0, val limits: Long = 0,
    val inputTokens: Long? = null, val outputTokens: Long? = null
) {
    fun response(tokens: ReportedTokens) = copy(
        responses = responses + 1,
        inputTokens = tokens.input?.plus(inputTokens ?: 0) ?: inputTokens,
        outputTokens = tokens.output?.plus(outputTokens ?: 0) ?: outputTokens
    )

    fun encode(): String = JSONObject()
        .put("attempts", attempts).put("responses", responses).put("limits", limits)
        .put("input", inputTokens).put("output", outputTokens).toString()

    companion object {
        fun decode(raw: String?): EmployeeApiUsage {
            if (raw == null) return EmployeeApiUsage()
            val json = JSONObject(raw)
            return EmployeeApiUsage(json.getLong("attempts"), json.getLong("responses"), json.getLong("limits"),
                json.optLong("input").takeUnless { json.isNull("input") },
                json.optLong("output").takeUnless { json.isNull("output") })
        }
    }
}

internal class OfficeUsageBook(context: Context) {
    private val store = context.getSharedPreferences("office-usage-v1", Context.MODE_PRIVATE)

    fun apiUsage(employeeId: String): EmployeeApiUsage =
        EmployeeApiUsage.decode(store.getString(employeeId, null))

    @Synchronized
    fun update(employeeId: String, change: (EmployeeApiUsage) -> EmployeeApiUsage) {
        check(store.edit().putString(employeeId, change(apiUsage(employeeId)).encode()).commit()) {
            "Não foi possível registrar a atividade da API no aparelho."
        }
    }
}

internal fun employeeUsageLines(member: Employee, api: EmployeeApiUsage, tasks: List<DelegationTask>): List<String> =
    when (member.link.kind) {
        OfficeKind.API -> buildList {
            add("${api.attempts} tentativas iniciadas · ${api.responses} respostas observadas · ${api.limits} avisos 429")
            if (api.inputTokens != null || api.outputTokens != null) {
                add("Tokens informados nas respostas · entrada ${api.inputTokens ?: "—"} · saída ${api.outputTokens ?: "—"}")
            }
            val scope = when (Engine.valueOf(member.link.target)) {
                Engine.GEMINI -> "projeto Google"
                Engine.OPENAI -> "projeto ou organização"
                Engine.CLAUDE -> "organização ou workspace"
                Engine.OPENROUTER -> "conta ou organização"
            }
            add("A cota pode ser compartilhada pelo $scope. Atividade registrada neste aparelho, sem saldo fornecido.")
        }
        OfficeKind.WEB, OfficeKind.LOCAL -> {
            val count = tasks.sumOf { task ->
                task.stages.count { it.route?.employeeId == member.id && it.attempt == Attempt.DONE }
            }
            listOf(if (member.link.kind == OfficeKind.WEB)
                "$count resultados Web registrados no histórico. O consumo da sessão é informado na plataforma."
            else "$count resultados registrados no histórico para o modelo no aparelho.")
        }
    }

internal fun routeExecutionLabel(route: WorkerRoute): String = when (route.link.kind) {
    OfficeKind.API -> "API · chamada pela laCreme"
    OfficeKind.WEB -> "Web assistida · sessão e operação na aba"
    OfficeKind.LOCAL -> "Local · execução no aparelho"
}
