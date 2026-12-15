package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal enum class ApiIssue {
    UNKNOWN, AUTH, BILLING, MODEL, RATE, OFFLINE, TIMEOUT, SERVER, INVALID_RESPONSE, CONFIGURATION, LOCAL_LIMIT, MANUAL;
    val canSwitch: Boolean get() = this in setOf(MODEL, RATE, OFFLINE, TIMEOUT, SERVER, INVALID_RESPONSE, LOCAL_LIMIT)
}

internal val PlanningEngines = listOf(Engine.GEMINI, Engine.OPENROUTER)

internal data class IntelligencePolicy(
    val order: List<Engine> = Engine.entries.toList().let { PlanningEngines + it.filterNot(PlanningEngines::contains) },
    val disabled: Set<Engine> = emptySet(),
    val fallback: Boolean = false,
    val allowPaid: Boolean = false,
    val geminiFreeConfirmed: Boolean = false,
    val dailyLimits: Map<Engine, Int> = emptyMap()
) {
    fun planners(connected: Set<Engine>): List<Engine> =
        order.filter { it in PlanningEngines && it in connected && it !in disabled }
            .take(if (fallback) order.size else 1)

    fun allowing(engine: Engine, model: String): Boolean =
        engine !in disabled && validModel(engine, model) && when (engine) {
            Engine.OPENROUTER -> allowPaid || isOpenRouterFreeId(model)
            Engine.GEMINI -> geminiModelReview(model) == null && (allowPaid || geminiFreeConfirmed && geminiFreeTextModel(model))
            else -> allowPaid
        }

    fun toJson(): String = JSONObject()
        .put("order", JSONArray(order.map(Engine::name)))
        .put("disabled", JSONArray(disabled.map(Engine::name)))
        .put("fallback", fallback).put("paid", allowPaid).put("geminiFree", geminiFreeConfirmed)
        .put("limits", JSONObject(dailyLimits.mapKeys { it.key.name })).toString()

    companion object {
        fun read(value: String?): IntelligencePolicy {
            val obj = value?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return IntelligencePolicy()
            fun engines(key: String): List<Engine> = obj.optJSONArray(key)?.let { arr ->
                (0 until arr.length()).mapNotNull { index -> Engine.entries.find { it.name == arr.optString(index) } }
            }.orEmpty()
            val order = (engines("order") + IntelligencePolicy().order).distinct()
            val limits = Engine.entries.mapNotNull { engine ->
                obj.optJSONObject("limits")?.optInt(engine.name)?.takeIf { it in 1..10000 }?.let { engine to it }
            }.toMap()
            return IntelligencePolicy(order, engines("disabled").toSet(), obj.optBoolean("fallback"),
                obj.optBoolean("paid"), obj.optBoolean("geminiFree"), limits)
        }
    }
}

internal fun validModel(engine: Engine, model: String): Boolean =
    if (engine == Engine.OPENROUTER) OpenRouterModelId.matches(model) else HelenaApi.ModelId.matches(model)

private val OpenRouterModelId = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}/[a-zA-Z0-9][a-zA-Z0-9._-]{0,100}(?::[a-zA-Z0-9_-]{1,24})?")

internal fun isOpenRouterFreeId(model: String): Boolean = model == "openrouter/free" || model.endsWith(":free")

internal fun retryAt(value: String?, now: Long): Long? {
    val text = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val seconds = text.toLongOrNull()
    val result = if (seconds != null && seconds in 0..31_536_000) now + seconds * 1000
        else runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
    return result?.takeIf { it >= now }
}

internal enum class RateWindow { MINUTE, DAY, UNKNOWN }

internal fun rateWindow(body: JSONObject?): RateWindow {
    val details = body?.optJSONObject("error")?.optJSONArray("details") ?: return RateWindow.UNKNOWN
    for (index in 0 until details.length()) {
        val detail = details.optJSONObject(index) ?: continue
        if (!detail.optString("@type").endsWith("/google.rpc.QuotaFailure")) continue
        val violations = detail.optJSONArray("violations") ?: continue
        for (violation in 0 until violations.length()) {
            val quota = violations.optJSONObject(violation) ?: continue
            val marker = (quota.optString("quotaId") + " " + quota.optString("quotaMetric"))
                .lowercase().replace(Regex("[^a-z0-9]"), "")
            if ("perday" in marker || "daily" in marker) return RateWindow.DAY
            if ("perminute" in marker) return RateWindow.MINUTE
        }
    }
    return RateWindow.UNKNOWN
}

internal fun geminiDailyReset(now: Long): Long {
    val pacific = java.time.ZoneId.of("America/Los_Angeles")
    return Instant.ofEpochMilli(now).atZone(pacific).toLocalDate().plusDays(1)
        .atStartOfDay(pacific).toInstant().toEpochMilli()
}

internal fun utcLocalBudgetDay(now: Long): String = Instant.ofEpochMilli(now).toString().substringBefore('T')

internal suspend fun <T> withAuthorizedAlternatives(
    engines: List<Engine>,
    attempt: suspend (Engine) -> T
): T {
    for ((index, engine) in engines.withIndex()) {
        try {
            return attempt(engine)
        } catch (failure: ApiFailure) {
            if (index == engines.lastIndex || failure.modelReview || !failure.issue.canSwitch) throw failure
        }
    }
    throw ApiFailure("Ative e configure Gemini ou OpenRouter em Inteligência da Helena.", ApiIssue.CONFIGURATION)
}

internal fun authorizedMediaTabs(
    prompt: String, tabs: List<Pair<String, String>>, wan: Boolean
): List<String> {
    val text = normalizedLabel(prompt)
    val named = tabs.groupBy { normalizedLabel(it.second) }
    val found = named.flatMap { (label, candidates) ->
        if (label.isBlank() || candidates.size != 1) emptyList()
        else Regex("""\baba\s+["“']?""" + Regex.escape(label) + """(?=\s|[,.:!?"”']|$)""")
            .findAll(text).map { it.range to candidates.single().first }.toList()
    }.toMutableList()
    val resolved = Regex("""\b(primeira|segunda|terceira|quarta|quinta)\s+aba\b|\baba\s+(\d{1,2})\b""")
    val ordinals = listOf("primeira", "segunda", "terceira", "quarta", "quinta")
    for (match in resolved.findAll(text)) {
        val index = if (match.groupValues[1].isNotEmpty()) ordinals.indexOf(match.groupValues[1])
            else match.groupValues[2].toInt() - 1
        tabs.getOrNull(index)?.let { found += match.range to it.first }
    }
    val ids = found.sortedWith(compareBy<Pair<IntRange, String>> { it.first.first }.thenByDescending { it.first.last })
        .fold(mutableListOf<Pair<IntRange, String>>()) { selected, item ->
            if (selected.lastOrNull()?.first?.contains(item.first.first) != true) selected += item
            selected
        }.map { it.second }.distinct()
    if (wan && ids.isEmpty() && tabs.size == 1 && !Regex("""\baba\s+\S""").containsMatchIn(text)) {
        return listOf(tabs.single().first)
    }
    if (ids.size != if (wan) 1 else 2) throw ApiFailure(
        "Indique o nome da aba da imagem e o destino do vídeo. Em Imagem → Vídeo você também pode escolher manualmente.",
        ApiIssue.MANUAL
    )
    return ids
}

internal fun mediaActionSchema(): JSONObject {
    fun property(type: String) = JSONObject().put("type", type)
    val fields = JSONObject()
        .put("action", property("string").put("enum", JSONArray(listOf("image_to_video", "manual"))))
        .put("source", property("integer")).put("destination", property("integer"))
        .put("image", property("string")).put("video", property("string"))
        .put("reason", property("string"))
    return JSONObject().put("type", "object").put("properties", fields)
        .put("required", JSONArray(fields.keys().asSequence().toList())).put("additionalProperties", false)
}

internal fun validateMediaAction(raw: String, tabIds: List<String>, wan: Boolean): ImageVideoPlan {
    val invalid = ApiFailure("O provedor devolveu um plano inválido ou incompleto.", ApiIssue.INVALID_RESPONSE)
    val parser = JSONTokener(raw.trim())
    val obj = try {
        val value = parser.nextValue() as? JSONObject ?: throw invalid
        if (parser.nextClean() != '\u0000') throw invalid
        value
    } catch (_: org.json.JSONException) { throw invalid }
    if (obj.keys().asSequence().toSet() != setOf("action", "source", "destination", "image", "video", "reason")) throw invalid
    val source = obj.opt("source") as? Int ?: throw invalid
    val destination = obj.opt("destination") as? Int ?: throw invalid
    val image = (obj.opt("image") as? String)?.trim() ?: throw invalid
    val video = (obj.opt("video") as? String)?.trim() ?: throw invalid
    if (obj.opt("reason") !is String) throw invalid
    when (obj.optString("action")) {
        "manual" -> throw ApiFailure("Preciso que você confirme as abas ou a ferramenta. Use Imagem → Vídeo para configurar a tarefa.", ApiIssue.MANUAL)
        "image_to_video" -> Unit
        else -> throw invalid
    }
    val from = tabIds.getOrNull(source - 1) ?: throw invalid
    val to = if (wan && destination == 0) "" else if (!wan && destination != source)
        tabIds.getOrNull(destination - 1) ?: throw invalid else throw invalid
    if (image.length !in 1..4000 || video.length !in 1..4000 ||
        containsCredential(image) || containsCredential(video)) throw invalid
    return ImageVideoPlan(from, to, image, video, wan)
}

private val LocalPlanLink = Regex("""(?i)\b(?:https?://|file:|content:|javascript:|www\.)""")

private val LocalPlanFilename = Regex("""(?i)^[^\r\n]+\.(?:jpg|jpeg|png|webp|mp4|webm|mov)$""")

internal fun validateLocalMediaAction(raw: String, tabIds: List<String>, wan: Boolean): ImageVideoPlan {
    val plan = validateMediaAction(raw, tabIds, wan)
    val references = listOf(plan.imagePrompt, plan.videoPrompt).any {
        LocalPlanLink.containsMatchIn(it) || LocalPlanFilename.matches(it)
    }
    if (references) {
        throw ApiFailure("A Helena Local incluiu um link ou nome de arquivo no plano. Tente um pedido mais direto ou use Imagem → Vídeo.",
            ApiIssue.INVALID_RESPONSE)
    }
    return plan
}
