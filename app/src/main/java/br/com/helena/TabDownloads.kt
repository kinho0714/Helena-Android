package br.com.helena

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder

internal data class TabDownload(val file: File, val name: String, val mime: String)
internal data class PublishedTabDownload(val uri: Uri, val name: String, val mime: String)

internal fun downloadAddress(value: String): URI? = runCatching { URI(value) }.getOrNull()?.takeIf {
    it.scheme == "https" && it.host != null && it.userInfo == null && it.port in setOf(-1, 443)
}

internal fun downloadOrigin(uri: URI): String = "https://${uri.host.lowercase()}"

internal fun chatGptDownloadLink(address: URI, page: URI): Boolean {
    val host = address.host.lowercase()
    return host == "oaiusercontent.com" || host.endsWith(".oaiusercontent.com") ||
        (downloadOrigin(address) == downloadOrigin(page) && address.path in setOf(
            "/backend-api/estuary/content", "/backend-api/estuary/public_content"
        ))
}

internal fun attachmentFilename(disposition: String?): String? {
    if (disposition.isNullOrEmpty()) return null
    val extended = Regex("""(?:^|;)\s*filename\*\s*=\s*UTF-8'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
        .find(disposition)?.groupValues?.get(1)?.trim()
    extended?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
        ?.let { return it }
    val regular = Regex("""(?:^|;)\s*filename\s*=\s*(?:"([^"]*)"|([^;]+))""", RegexOption.IGNORE_CASE)
        .find(disposition) ?: return null
    return (regular.groups[1]?.value ?: regular.groups[2]?.value)?.trim()
}

internal fun safeDownloadName(value: String?, extension: String?): String {
    val clean = value.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
        .replace(Regex("""[:*?"<>|]"""), "_").trim().trim('.')
    val fallback = "arquivo" + extension?.let { ".$it" }.orEmpty()
    if (clean.isBlank()) return fallback
    val suffix = clean.substringAfterLast('.', "").takeIf { it.length in 1..12 && it.all(Char::isLetterOrDigit) }
    if (suffix != null) return clean.substringBeforeLast('.').take(120) + ".$suffix"
    return clean.take(120) + extension?.let { ".$it" }.orEmpty()
}

internal fun tabDownloadMetadata(name: String?, mime: String?): Pair<String, String> {
    val types = MimeTypeMap.getSingleton()
    val normalized = mime?.substringBefore(';')?.trim()?.lowercase()
        ?.takeIf { Regex("[a-z0-9!#&^_.+-]+/[a-z0-9!#&^_.+-]+").matches(it) }
    val explicit = normalized?.takeUnless { it == "application/octet-stream" }
    val fromName = types.getMimeTypeFromExtension(name.orEmpty().substringAfterLast('.', "").lowercase())
    val resultType = explicit ?: fromName ?: "application/octet-stream"
    return safeDownloadName(name, types.getExtensionFromMimeType(resultType)) to resultType
}

internal suspend fun fetchTabDownload(
    cache: File, start: URI, page: URI, cookie: String?, userAgent: String,
    suggestedName: String?, contentDisposition: String?, mediaOnly: Boolean, resumeKey: String? = null, progress: suspend (Long, Long) -> Unit
): TabDownload = withContext(Dispatchers.IO) {
    val part = resumeKey?.let { File(cache, "web-$it.part") }
    val validator = resumeKey?.let { File(cache, "web-$it.etag") }
    val saved = validator?.takeIf { it.isFile && it.length() in 1..1024 }?.readText()?.split('\n', limit = 2)
    var address = start
    var authenticated = downloadOrigin(start) == downloadOrigin(page)
    repeat(6) {
        val connection = address.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept-Encoding", "identity")
            val addressed = brainDigest(address.toString().toByteArray())
            val offset = if (saved?.firstOrNull() == addressed && saved.size == 2)
                part?.length()?.takeIf { it in 1..MaxTabDownloadBytes } ?: 0L else 0L
            if (offset > 0) {
                connection.setRequestProperty("Range", "bytes=$offset-")
                connection.setRequestProperty("If-Range", saved?.get(1))
            }
            if (authenticated && cookie != null) connection.setRequestProperty("Cookie", cookie)
            val code = connection.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location") ?: error("Missing redirect")
                address = downloadAddress(address.resolve(location).toString()) ?: error("Invalid redirect")
                authenticated = authenticated && downloadOrigin(address) == downloadOrigin(start)
                return@repeat
            }
            if (code == 416 && offset > 0) { part?.delete(); validator?.delete() }
            check(code == HttpURLConnection.HTTP_OK || (code == HttpURLConnection.HTTP_PARTIAL && offset > 0))
            val rawType = connection.contentType
            val disposition = connection.getHeaderField("Content-Disposition") ?: contentDisposition
            val type = rawType?.substringBefore(';')?.trim()?.lowercase()
            val name = attachmentFilename(disposition) ?: suggestedName
                ?: address.path.substringAfterLast('/').takeIf { it.contains('.') }
            // An expired sign-in page or an API error must not be saved as the requested file.
            check(type !in setOf("text/html", "application/xhtml+xml", "application/problem+json") ||
                disposition?.startsWith("attachment", ignoreCase = true) == true)
            if (mediaOnly) check(type?.startsWith("image/") == true || type?.startsWith("video/") == true)
            val (filename, mime) = tabDownloadMetadata(name, type)
            val length = connection.contentLengthLong
            val partial = code == HttpURLConnection.HTTP_PARTIAL
            val etag = connection.getHeaderField("ETag")?.takeIf { it.length in 2..500 && it.startsWith('"') && it.endsWith('"') }
            val startOffset = if (partial) offset else 0L
            val expectedLength = if (partial) {
                val range = connection.getHeaderField("Content-Range")?.let { resumeRange(it, offset) }
                check(range != null && etag == saved?.get(1))
                check(length < 0 || length == range - offset)
                range
            } else length
            check(expectedLength != 0L && expectedLength <= MaxTabDownloadBytes)
            val temp = part ?: File.createTempFile("aba-", ".part", cache)
            var keep = false
            try {
                if (!partial && temp.isFile) check(temp.delete())
                if (validator != null && etag != null && expectedLength > 0) {
                    writeBrainFile(validator, "$addressed\n$etag".toByteArray())
                    keep = true
                } else validator?.delete()
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(temp, partial).buffered().use { output ->
                        input.copyDownloadTo(output, if (expectedLength < 0) -1 else expectedLength - startOffset) { done, _ ->
                            progress(done + startOffset, expectedLength)
                        }
                    }
                }
                validator?.delete()
                return@withContext TabDownload(temp, filename, mime)
            } catch (failure: Throwable) {
                if (!keep) temp.delete()
                throw failure
            }
        } finally {
            connection.disconnect()
        }
    }
    error("Too many redirects")
}

internal fun resumeRange(header: String, offset: Long): Long? {
    val groups = Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(header)?.groupValues ?: return null
    val (start, end, total) = groups.drop(1).map { it.toLongOrNull() ?: return null }
    return total.takeIf { start == offset && offset > 0 && offset <= end && end == total - 1 && total <= MaxTabDownloadBytes }
}

internal const val MaxTabDownloadBytes = 512L * 1024 * 1024
internal const val MaxWebBlobBytes = 128L * 1024 * 1024

internal fun tabDownloadPercent(received: Long, total: Long): Int? =
    if (total <= 0) null else (received.coerceIn(0, total).toDouble() * 100 / total).toInt()

internal suspend fun InputStream.copyDownloadTo(
    output: java.io.OutputStream, length: Long, progress: suspend (Long, Long) -> Unit
): Long {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = read(buffer)
        if (count == -1) {
            check(total > 0 && (length < 0 || total == length))
            return total
        }
        total += count
        check(total <= MaxTabDownloadBytes)
        output.write(buffer, 0, count)
        progress(total, length)
    }
}

@androidx.annotation.RequiresApi(29)
internal suspend fun TabDownload.publish(context: Context) = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/laCreme")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }))
    var complete = false
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { output ->
            file.inputStream().use { input -> input.copyDownloadTo(output, file.length()) { _, _ -> } }
        }
        check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1)
        complete = true
        val actualName = runCatching {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: name
        PublishedTabDownload(uri, actualName, mime)
    } finally {
        if (!complete) resolver.delete(uri, null, null)
    }
}
