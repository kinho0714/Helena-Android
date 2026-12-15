package br.com.helena

import org.json.JSONArray
import org.json.JSONObject

internal const val LegacyHelenaThread = "original"

internal data class HelenaThread(val id: String, val title: String, val archived: Boolean = false) {
    fun encode() = JSONObject().put("id", id).put("title", title).put("archived", archived)
}

internal fun readHelenaThreads(raw: String?): List<HelenaThread> {
    if (raw == null) return listOf(HelenaThread(LegacyHelenaThread, "Conversa anterior"))
    return runCatching {
        val items = JSONArray(raw)
        (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            HelenaThread(item.getString("id"), item.getString("title"), item.optBoolean("archived"))
        }.distinctBy(HelenaThread::id)
    }.getOrDefault(listOf(HelenaThread(LegacyHelenaThread, "Conversa anterior")))
}

internal fun helenaThreadKey(key: String, projectId: String?, thread: String): String {
    val parent = if (projectId == null) key else "$key-$projectId"
    return if (thread == LegacyHelenaThread) parent else "$parent:thread:$thread"
}

internal fun helenaThreadTitle(text: String): String =
    text.trim().replace(Regex("\\s+"), " ").take(62)
