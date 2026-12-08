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

internal data class ImageVideoPlan(
    val source: String,
    val destination: String,
    val imagePrompt: String,
    val videoPrompt: String
) {
    fun promptFor(video: Boolean): String = if (video) {
        "Gere um vídeo usando a imagem anexada como referência. $videoPrompt"
    } else {
        "Gere uma imagem. $imagePrompt"
    }
}

internal fun imageVideoPlan(
    raw: String,
    tabIds: List<String>
): ImageVideoPlan {
    val json = try {
        JSONObject(raw)
    } catch (_: org.json.JSONException) {
        throw ApiFailure("O Gemini não devolveu um fluxo válido. Use o botão Imagem → Vídeo.")
    }
    val source = (json.opt("source") as? Int)?.let { tabIds.getOrNull(it - 1) }
    val destination = (json.opt("destination") as? Int)?.let { tabIds.getOrNull(it - 1) }
    val image = (json.opt("image") as? String)?.trim()
    val video = (json.opt("video") as? String)?.trim()
    if (source == null || destination == null || source == destination ||
        image.isNullOrBlank() || video.isNullOrBlank() || image.length > 4000 || video.length > 4000
    ) {
        throw ApiFailure("O Gemini não identificou duas abas distintas e os dois pedidos. Use Imagem → Vídeo.")
    }
    return ImageVideoPlan(source, destination, image, video)
}

internal enum class ImageVideoStep { IMAGE_REQUEST, IMAGE_WAIT, VIDEO_REQUEST, VIDEO_WAIT, DONE }

internal data class ImageVideoJob(
    val plan: ImageVideoPlan,
    val id: String = UUID.randomUUID().toString(),
    val step: ImageVideoStep = ImageVideoStep.IMAGE_REQUEST,
    val imageType: String? = null,
    val videoType: String? = null
) {
    fun toJson(): String = JSONObject()
        .put("id", id).put("step", step.name)
        .put("source", plan.source).put("destination", plan.destination)
        .put("imagePrompt", plan.imagePrompt).put("videoPrompt", plan.videoPrompt)
        .put("imageType", imageType).put("videoType", videoType).toString()

    companion object {
        fun read(value: String): ImageVideoJob {
            val json = JSONObject(value)
            return ImageVideoJob(
                ImageVideoPlan(
                    json.getString("source"), json.getString("destination"),
                    json.getString("imagePrompt"), json.getString("videoPrompt")
                ),
                UUID.fromString(json.getString("id")).toString(),
                ImageVideoStep.valueOf(json.getString("step")),
                json.optString("imageType").takeIf { it in ImageFormats },
                json.optString("videoType").takeIf { it in VideoFormats }
            )
        }
    }
}

internal val ImageFormats = mapOf("image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp", "image/gif" to "gif")
internal val VideoFormats = mapOf("video/mp4" to "mp4", "video/webm" to "webm")
