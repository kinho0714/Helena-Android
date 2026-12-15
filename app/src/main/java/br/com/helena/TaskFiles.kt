package br.com.helena

import java.io.File
import java.io.IOException

internal fun matchesTaskMime(header: ByteArray, mime: String): Boolean {
    fun bytesAt(offset: Int, vararg bytes: Int): Boolean =
        header.size >= offset + bytes.size && bytes.indices.all { header[offset + it].toInt() and 255 == bytes[it] }
    fun asciiAt(offset: Int, text: String) = bytesAt(offset, *text.map(Char::code).toIntArray())
    return when (mime) {
        "image/png" -> bytesAt(0, 137, 80, 78, 71, 13, 10, 26, 10)
        "image/jpeg" -> bytesAt(0, 255, 216, 255)
        "image/gif" -> asciiAt(0, "GIF87a") || asciiAt(0, "GIF89a")
        "image/webp" -> asciiAt(0, "RIFF") && asciiAt(8, "WEBP")
        "video/mp4" -> asciiAt(4, "ftyp")
        "video/webm" -> bytesAt(0, 26, 69, 223, 163)
        else -> false
    }
}

internal fun checkTaskFile(file: File, mime: String, limit: Long) {
    if (!file.isFile || file.length() !in 12..limit) throw ApiFailure("O arquivo desta etapa sumiu, está vazio ou excede o tamanho permitido.")
    val valid = try {
        file.inputStream().use { input ->
            val header = ByteArray(12)
            var offset = 0
            while (offset < header.size) {
                val read = input.read(header, offset, header.size - offset)
                if (read < 1) break
                offset += read
            }
            matchesTaskMime(header.copyOf(offset), mime)
        }
    } catch (_: IOException) { false }
    if (!valid) throw ApiFailure("O arquivo desta etapa não corresponde ao formato informado.")
}

internal fun taskSha256(file: File): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(48 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun verifyTaskFile(file: File, mime: String, limit: Long, expected: String? = null): String {
    checkTaskFile(file, mime, limit)
    val digest = taskSha256(file)
    if (expected != null && expected != digest) {
        throw ApiFailure("O arquivo desta etapa mudou depois de ser salvo. Escolha a mídia correta para continuar.")
    }
    return digest
}
