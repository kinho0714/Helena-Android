package br.com.helena

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private fun URL.isSafeHttps(): Boolean = protocol == "https" && (port == -1 || port == 443) && userInfo == null

internal fun trustedMediaCdn(url: URL): Boolean = url.isSafeHttps() &&
    (url.host == "oaiusercontent.com" || url.host.endsWith(".oaiusercontent.com"))

internal fun scopedChatGptMedia(url: URL, host: String): Boolean = url.isSafeHttps() &&
    url.host == host && url.host in setOf("chatgpt.com", "www.chatgpt.com", "chat.openai.com") &&
    url.path in setOf("/backend-api/estuary/content", "/backend-api/estuary/public_content")

internal class MediaDownloadSession(val host: String, val cookie: String)

/** A session cookie is only used for the originating ChatGPT media endpoint. CDN requests are anonymous. */
internal suspend fun downloadChatGptMedia(
    address: String,
    formats: Set<String>,
    byteLimit: Long,
    session: MediaDownloadSession?,
    destinationFor: (String) -> File
): String = withContext(Dispatchers.IO) {
    var url = URL(address)
    repeat(4) {
        val useSession = session != null && scopedChatGptMedia(url, session.host)
        if (!useSession && !trustedMediaCdn(url)) throw ApiFailure("O endereço da mídia saiu do servidor permitido.")
        val connection = url.openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15000
        connection.readTimeout = 20000
        if (useSession) connection.setRequestProperty("Cookie", checkNotNull(session).cookie)
        try {
            val status = connection.responseCode
            if (status in setOf(301, 302, 303, 307, 308)) {
                val next = connection.getHeaderField("Location") ?: throw ApiFailure("O servidor não indicou onde está o arquivo.")
                url = URL(url, next)
                return@repeat
            }
            if (status != 200) throw ApiFailure("O servidor de mídia respondeu com HTTP $status. Reabra a conversa e retome.")
            val mime = connection.contentType.orEmpty().substringBefore(';').trim()
            val expectedLength = connection.contentLengthLong
            if (mime !in formats || expectedLength > byteLimit) {
                throw ApiFailure("O servidor retornou uma mídia de formato ou tamanho não suportado.")
            }
            val target = destinationFor(mime)
            target.parentFile?.mkdirs()
            val partial = File(target.parentFile, "${target.name}.partial")
            try {
                connection.inputStream.use { input ->
                    partial.outputStream().buffered().use { output ->
                        val buffer = ByteArray(48 * 1024)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > byteLimit) throw ApiFailure("A mídia ultrapassou o limite de tamanho.")
                            output.write(buffer, 0, count)
                        }
                        if (total == 0L || (expectedLength >= 0 && total != expectedLength)) {
                            throw ApiFailure("A mídia chegou incompleta. Retome para baixar novamente.")
                        }
                    }
                }
                check(partial.renameTo(target))
                return@withContext mime
            } finally {
                partial.delete()
            }
        } finally {
            connection.disconnect()
        }
    }
    throw ApiFailure("O servidor redirecionou a mídia várias vezes. Confira o resultado na aba.")
}
