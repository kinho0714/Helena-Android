package br.com.helena

import org.json.JSONObject
import java.util.UUID

private val ImageWord = Regex("""\b(?:imagem|imagens|foto|fotos)\b""")
private val VideoWord = Regex("""\b(?:video|videos|clipe|clipes)\b""")
private val TabWord = Regex("""\b(?:aba|abas)\b""")
private val CreateMedia = Regex("""\b(?:ger\w*|crie|criar|faca|fazer|transform\w*|produz\w*)\b""")
private val TransferMedia = Regex("""\b(?:depois|segunda|use|usar|pegue|anexe|transform\w*)\b""")
private val ExplainMedia = Regex("""^(?:como|me explique|da para|e possivel)\b""")

internal fun requestsImageVideo(text: String): Boolean {
    val normalized = normalizedLabel(text)
    return !ExplainMedia.containsMatchIn(normalized) && ImageWord.containsMatchIn(normalized) &&
        VideoWord.containsMatchIn(normalized) && TabWord.containsMatchIn(normalized) &&
        CreateMedia.containsMatchIn(normalized) && TransferMedia.containsMatchIn(normalized)
}

internal fun requestsWan(text: String): Boolean {
    val normalized = normalizedLabel(text)
    return WanName.containsMatchIn(normalized) && !WanOptOut.containsMatchIn(normalized)
}

private val WanName = Regex("""\bwan\b""")
private val WanOptOut = Regex("""\b(?:nao\s+(?:use|utilize|envie|mande|quero)|sem)\b[^.!?\n]{0,36}\bwan\b""")

private val NamedImageRequest = Regex(
    """^\s*(?:Helena\s*[,!:]?\s*)?na\s+aba\s+([^,\n]+),\s*(?:me\s+)?(?:gere|crie|faça|produza)\s+(?:uma\s+)?(?:imagem|foto)\s+""",
    RegexOption.IGNORE_CASE
)
private val WanHandoff = Regex(
    """(?:[.!?]\s*(?:salve|guarde)\s+(?:a\s+)?(?:imagem|foto)(?:\s+no\s+laCreme)?\s+(?:e\s+)?(?:(?:depois|em seguida)\s+)?|[.;,]?\s*\b(?:e\s+depois|depois|em seguida)\s+)(?:use|utilize)\s+(?:(?:essa|esta|a)\s+(?:mesma\s+)?(?:imagem|foto)\s+(?:no|na)\s+|o\s+)?Wan(?:\s+2\.2)?(?:\s+gr[aá]tis)?\s+(?:para\s+)?""",
    RegexOption.IGNORE_CASE
)
private val WorkflowClosing = Regex(
    """[.!?]\s*(?:se\s+o\s+(?:clipe|vídeo)\s+(?:for|sair|ficar)\s+(?:mais curto|com menos)|me\s+avise\s+aqui\s+quando|me\s+entregue\s+o\s+vídeo\s+aqui)""",
    RegexOption.IGNORE_CASE
)

internal fun localWanPlan(prompt: String, tabs: List<AccountTab>): ImageVideoPlan? {
    val opening = NamedImageRequest.find(prompt) ?: return null
    val handoff = WanHandoff.find(prompt, opening.range.last + 1) ?: return null
    val image = prompt.substring(opening.range.last + 1, handoff.range.first).trim().trimEnd('.', ',', ';')
    val closing = WorkflowClosing.find(prompt, handoff.range.last + 1)
    val video = prompt.substring(handoff.range.last + 1, closing?.range?.first ?: prompt.length).trim()
    if (image.length !in 1..4000 || video.length !in 1..4000) return null
    val name = opening.groupValues[1].trim().trim('"', '“', '”', '\'')
    val selected = tabs.filter { normalizedLabel(it.label) == normalizedLabel(name) }
    if (selected.size != 1) {
        throw ApiFailure("Não encontrei uma única aba interna do ChatGPT chamada “$name”. Confira o nome em Abas.")
    }
    return ImageVideoPlan(selected.single().id, "", image, video, wan = true)
}

private val JsonFence = Regex("""\A```(?:json)?\s*\R([\s\S]*?)\R\s*```\z""", RegexOption.IGNORE_CASE)

internal data class ImageVideoPlan(
    val source: String,
    val destination: String,
    val imagePrompt: String,
    val videoPrompt: String,
    val wan: Boolean = false,
    val imageOnly: Boolean = false
) {
    fun promptFor(video: Boolean): String = if (video) {
        "Gere um vídeo usando a imagem anexada como referência. $videoPrompt"
    } else {
        "Gere uma imagem estática em um arquivo de imagem. $imagePrompt " +
            "Mostre apenas a arte, sem interface de aplicativo, botões ou controles de vídeo."
    }
}

internal fun imageVideoPlan(
    raw: String,
    tabIds: List<String>,
    wan: Boolean = false
): ImageVideoPlan {
    val text = raw.trim().trimStart('\uFEFF')
    val json = try {
        val parser = org.json.JSONTokener(JsonFence.matchEntire(text)?.groupValues?.get(1) ?: text)
        val value = parser.nextValue() as? JSONObject ?: throw org.json.JSONException("Expected object")
        if (parser.nextClean() != '\u0000') throw org.json.JSONException("Unexpected text after object")
        value
    } catch (_: org.json.JSONException) {
        val shortcut = if (wan) "Você pode pedir: Na aba [nome], gere uma imagem de [tema] e depois use o Wan para criar um vídeo de [descrição]."
            else "Escolha as duas abas pelo botão Imagem → Vídeo."
        throw ApiFailure("O Gemini devolveu um plano incompleto ou inválido. $shortcut")
    }
    val source = (json.opt("source") as? Int)?.let { tabIds.getOrNull(it - 1) }
    val destination = (json.opt("destination") as? Int)?.let { tabIds.getOrNull(it - 1) }
    val image = (json.opt("image") as? String)?.trim()
    val video = (json.opt("video") as? String)?.trim()
    if (source == null || (!wan && (destination == null || source == destination)) ||
        image.isNullOrBlank() || video.isNullOrBlank() || image.length > 4000 || video.length > 4000
    ) {
        throw ApiFailure(if (wan) "O Gemini não identificou a aba da imagem ou as duas descrições. Confira o nome da aba e descreva a imagem e o vídeo."
            else "O Gemini não identificou duas abas distintas e os dois pedidos. Use Imagem → Vídeo.")
    }
    return ImageVideoPlan(source, if (wan) "" else checkNotNull(destination), image, video, wan)
}

internal data class PlannedMedia(val plan: ImageVideoPlan, val engine: Engine? = null, val model: String? = null)

internal data class PendingMediaRequest(val id: String, val prompt: String) {
    fun toJson(): String = JSONObject().put("id", id).put("prompt", prompt).toString()

    companion object {
        fun read(raw: String): PendingMediaRequest {
            val json = JSONObject(raw)
            return PendingMediaRequest(UUID.fromString(json.getString("id")).toString(), json.getString("prompt"))
        }
    }
}

internal fun containsCredential(text: String): Boolean = CredentialMarker.containsMatchIn(text)
private val CredentialMarker = Regex(
    """(?:\b(?:senha|otp|c[oó]digo\s+de\s+(?:login|verifica[çc][aã]o)|chave\s+(?:de\s+)?api|token)\s*[:=]\s*\S+|\b(?:sk-(?:or-v1-)?[a-zA-Z0-9_-]{12,}|AIza[a-zA-Z0-9_-]{25,}))""",
    RegexOption.IGNORE_CASE
)

internal enum class ImageVideoStep { IMAGE_REQUEST, IMAGE_SUBMIT, IMAGE_WAIT, VIDEO_REQUEST, VIDEO_SUBMIT, VIDEO_WAIT, DONE }

internal data class ImageVideoJob(
    val plan: ImageVideoPlan,
    val id: String = UUID.randomUUID().toString(),
    val step: ImageVideoStep = ImageVideoStep.IMAGE_REQUEST,
    val imageType: String? = null,
    val videoType: String? = null,
    val wanEvent: String? = null,
    val imageConversation: String? = null,
    val videoConversation: String? = null,
    val submittedImagePrompt: String? = null,
    val planner: Engine? = null,
    val plannerModel: String? = null,
    val wanDispatchUnconfirmed: Boolean = false,
    val imageDigest: String? = null,
    val videoDigest: String? = null,
    val destinationWorker: String? = null
) {
    fun maySubmitWan(): Boolean = wanEvent == null && !wanDispatchUnconfirmed

    fun acceptsDownloadedImage(tabId: String, mime: String): Boolean =
        tabId == plan.source && mime in ImageFormats &&
            step in setOf(ImageVideoStep.IMAGE_REQUEST, ImageVideoStep.IMAGE_SUBMIT, ImageVideoStep.IMAGE_WAIT)

    fun toJson(): String = JSONObject()
        .put("id", id).put("step", step.name)
        .put("source", plan.source).put("destination", plan.destination)
        .put("imagePrompt", plan.imagePrompt).put("videoPrompt", plan.videoPrompt)
        .put("imageType", imageType).put("videoType", videoType)
        .put("wan", plan.wan).put("imageOnly", plan.imageOnly).put("wanEvent", wanEvent)
        .put("imageConversation", imageConversation).put("videoConversation", videoConversation)
        .put("submittedImagePrompt", submittedImagePrompt)
        .put("destinationWorker",destinationWorker).put("planner", planner?.name).put("plannerModel", plannerModel)
        .put("wanDispatchUnconfirmed", wanDispatchUnconfirmed)
        .put("imageDigest", imageDigest).put("videoDigest", videoDigest).toString()

    companion object {
        fun read(value: String): ImageVideoJob {
            val json = JSONObject(value)
            return ImageVideoJob(
                ImageVideoPlan(
                    json.getString("source"), json.getString("destination"),
                    json.getString("imagePrompt"), json.getString("videoPrompt"), json.optBoolean("wan"), json.optBoolean("imageOnly")
                ),
                UUID.fromString(json.getString("id")).toString(),
                ImageVideoStep.valueOf(json.getString("step")),
                json.optString("imageType").takeIf { it in ImageFormats },
                json.optString("videoType").takeIf { it in VideoFormats },
                json.optString("wanEvent").takeIf { it.isNotBlank() },
                json.optString("imageConversation").takeIf { it.isNotBlank() },
                json.optString("videoConversation").takeIf { it.isNotBlank() },
                json.optString("submittedImagePrompt").takeIf { it.isNotBlank() },
                Engine.entries.find { it.name == json.optString("planner") },
                json.optString("plannerModel").takeIf { it.isNotBlank() },
                json.optBoolean("wanDispatchUnconfirmed"),
                json.optString("imageDigest").takeIf { it.length == 64 },
                json.optString("videoDigest").takeIf { it.length == 64 },
                json.optString("destinationWorker").takeIf { it.isNotBlank() }
            )
        }
    }
}

internal val ImageFormats = mapOf("image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp", "image/gif" to "gif")
internal val VideoFormats = mapOf("video/mp4" to "mp4", "video/webm" to "webm")

private val SingleImage = Regex(
    """^\s*(?:Helena\s*[,!:]?\s*)?(?:gere|crie|faça|produza|gera|faz)\s+(?:uma\s+)?(?:imagem|foto)\b(.*?)\s+(?:na|pela)\s+aba\s+(.+?)\s*[.!?]*$""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)

internal fun singleImageRequest(prompt: String): Pair<String, String>? {
    if (requestsImageVideo(prompt) || requestsWan(prompt)) return null
    TabFirstImage.matchEntire(prompt)?.let {
        return it.groupValues[1].trim(' ', '"', '“', '”') to it.groupValues[2].trim(' ', ':', ',', '.', '!', '?').take(4000)
    }
    val match = SingleImage.matchEntire(prompt) ?: return null
    return match.groupValues[2].trim().trim('"', '“', '”') to match.groupValues[1].trim().take(4000)
}

internal fun singleImagePlan(prompt: String, tabs: List<AccountTab>, employees: List<Employee> = emptyList()): ImageVideoPlan? {
    val (name, detail) = singleImageRequest(prompt) ?: return null
    if (detail.isBlank()) throw ApiFailure("Diga o que a imagem deve mostrar na aba “$name”.")
    val tab = tabs.singleOrNull { matchesWebTab(name, it, employees) }
        ?: throw ApiFailure("Não encontrei uma única aba interna do ChatGPT chamada “$name”.")
    val owners = employees.filter { it.link.kind == OfficeKind.WEB && it.link.target == tab.id }
    if (owners.any { !it.enabled || OfficePermission.OFFICE_FILES !in it.permissions })
        throw ApiFailure("Ative as atribuições e a permissão de arquivos deste funcionário para gerar a imagem.")
    return ImageVideoPlan(tab.id, "", detail, "", imageOnly = true)
}

private val TabFirstImage = Regex(
    """(?is)^\s*(?:helena[,:! ]+)?(?:na|pela)\s+aba\s+(.+?)[,:\s]+(?:me\s+)?(?:gere|crie|faça|produza|gera|faz)\s+(?:uma?\s+)?(?:imagem|foto)\b(.*)$"""
)

internal fun sameOfficeName(a: String, b: String): Boolean {
    fun words(s: String) = normalizedLabel(s).split(Regex("""[\s·]+""")).sorted()
    return a.isNotBlank() && words(a) == words(b)
}

private fun matchesWebTab(name: String, tab: AccountTab, team: List<Employee>): Boolean {
    fun matches(label: String): Boolean {
        if (sameOfficeName(label, name)) return true
        if (tab.provider != Provider.CHATGPT) return false
        fun canonical(text: String) = normalizedLabel(text).replace(Regex("""\bchatgpt\b"""), "gpt")
        return sameOfficeName(canonical(label), canonical(name)) ||
            sameOfficeName("gpt ${canonical(label)}", canonical(name))
    }
    return matches(tab.label) || normalizedLabel(tab.id) == normalizedLabel(name) ||
        team.any { it.link.kind == OfficeKind.WEB && it.link.target == tab.id &&
            (matches(it.name) || normalizedLabel(it.id) == normalizedLabel(name)) }
}

internal fun directedWebText(prompt: String, team: List<Employee>, tabs: List<AccountTab>): String? {
    val match = Regex("""(?is)^\s*(?:helena[,:! ]+)?(?:na|pela)\s+aba\s+(.+?)[,:\s]+(?:me\s+)?((?:escreva|resuma|analise|explique|traduza|redija|pesquise|envie)\s+.+)$""")
        .matchEntire(prompt) ?: return null
    val target = tabs.singleOrNull { matchesWebTab(match.groupValues[1], it, team) }
    val member = team.singleOrNull { it.link.kind == OfficeKind.WEB && it.link.target == target?.id }
    return "Peça para ${member?.id ?: "aba não identificada"}: ${match.groupValues[2]}"
}
