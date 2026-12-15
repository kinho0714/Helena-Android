package br.com.helena

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Public ZeroGPU demo. Requests are anonymous and use only the demo's free quota. */
internal object WanVideo {
    private const val Host = "zerogpu-aoti-wan2-2-fp8da-aoti-faster.hf.space"
    private const val Endpoint = "/gradio_api/call/generate_video"

    suspend fun submit(image: File, mime: String, prompt: String, beforeGeneration: suspend () -> Unit): String = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()[Job]
        val boundary = UUID.randomUUID().toString()
        val header = "--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"${image.name}\"\r\n" +
            "Content-Type: $mime\r\n\r\n"
        val footer = "\r\n--$boundary--\r\n"
        val uploaded = request(
            "/gradio_api/upload", "multipart/form-data; boundary=$boundary",
            header.toByteArray().size + image.length() + footer.toByteArray().size
        ) { output ->
            output.write(header.toByteArray())
            image.inputStream().use { it.copyTo(output) }
            output.write(footer.toByteArray())
        }.use {
            job?.ensureActive()
            JSONArray(it.text()).getString(0)
        }
        val input = JSONObject().put("path", uploaded)
            .put("meta", JSONObject().put("_type", "gradio.FileData"))
        val body = JSONObject().put("data", JSONArray()
            .put(input).put(prompt).put(4).put("").put(3.5).put(1).put(1).put(42).put(false))
            .toString().toByteArray()
        withContext(Dispatchers.Main.immediate) { beforeGeneration() }
        job?.ensureActive()
        request(Endpoint, "application/json", body.size.toLong()) { it.write(body) }.use {
            JSONObject(it.text()).getString("event_id").also { id ->
                if (!id.matches(Regex("[a-zA-Z0-9_-]{8,100}"))) throw ApiFailure("O Wan retornou um protocolo inválido.")
            }
        }
    }

    suspend fun download(event: String, target: File) = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()[Job]
        if (!event.matches(Regex("[a-zA-Z0-9_-]{8,100}"))) throw ApiFailure("O protocolo do Wan é inválido.")
        val media = request("$Endpoint/$event", timeoutMs = 100_000).use { response ->
            response.connection.inputStream.bufferedReader().useLines { lines ->
                var kind = ""
                for (line in lines) {
                    job?.ensureActive()
                    if (line.startsWith("event:")) kind = line.substringAfter(':').trim()
                    if (!line.startsWith("data:")) continue
                    val payload = line.substringAfter(':').trim()
                    when (kind) {
                        "error" -> throw rejected(payload)
                        "complete" -> {
                            val first = JSONArray(payload).getJSONObject(0)
                            val file = first.optJSONObject("video") ?: first
                            return@useLines file.getString("url")
                        }
                    }
                }
                throw ApiFailure("O Wan ainda não entregou o vídeo. Retome para consultar o mesmo pedido.")
            }
        }
        val url = URL(media)
        if (url.protocol != "https" || url.host != Host || url.userInfo != null ||
            url.port !in listOf(-1, 443) || !url.path.startsWith("/gradio_api/file=")) {
            throw ApiFailure("O Wan retornou um endereço de vídeo inesperado.")
        }
        val partial = File(target.parentFile, "${target.name}.partial")
        try {
            request(url.file).use { response ->
                if (response.connection.contentType.orEmpty().substringBefore(';') !in
                    setOf("video/mp4", "application/octet-stream")) throw ApiFailure("O Wan não retornou um MP4.")
                response.connection.inputStream.use { input ->
                    partial.outputStream().buffered().use { out ->
                        val buffer = ByteArray(48 * 1024)
                        var total = 0L
                        while (true) {
                            job?.ensureActive()
                            val size = input.read(buffer)
                            if (size < 0) break
                            total += size
                            if (total > 48L * 1024 * 1024) throw ApiFailure("O vídeo do Wan excede 48 MB.")
                            out.write(buffer, 0, size)
                        }
                        if (total == 0L) throw ApiFailure("O Wan devolveu um vídeo vazio.")
                    }
                }
            }
            check(partial.renameTo(target))
        } finally {
            partial.delete()
        }
    }

    private fun request(
        path: String,
        contentType: String? = null,
        size: Long = 0,
        timeoutMs: Int = 35000,
        write: ((OutputStream) -> Unit)? = null
    ): Response {
        val connection = URL("https://$Host$path").openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15000
        connection.readTimeout = timeoutMs
        try {
            if (write != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(size)
                connection.outputStream.use(write)
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                if (code == 429) throw WanRejected(true)
                throw ApiFailure("O Wan gratuito respondeu com HTTP $code. Sua imagem continua salva.")
            }
            return Response(connection)
        } catch (error: Exception) {
            connection.disconnect()
            throw error
        }
    }

    private fun rejected(payload: String): WanRejected =
        WanRejected(Regex("quota|rate.?limit|too many|daily.*limit", RegexOption.IGNORE_CASE).containsMatchIn(payload))

    private class Response(val connection: HttpURLConnection) : AutoCloseable {
        fun text(): String = connection.inputStream.bufferedReader().use {
            val buffer = CharArray(65536)
            var size = 0
            while (size < buffer.size) {
                val count = it.read(buffer, size, buffer.size - size)
                if (count < 0) return@use String(buffer, 0, size)
                size += count
            }
            throw ApiFailure("O Wan retornou uma resposta maior que o esperado.")
        }

        override fun close() = connection.disconnect()
    }
}

internal class WanRejected(val quota: Boolean) : Exception()
