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

internal fun matchesConversation(thread: HelenaThread, query: String, read: () -> String?): Boolean {
    val term = normalizedLabel(query)
    if (term.isBlank() || term in normalizedLabel(thread.title)) return true
    val items = read()?.let { runCatching { JSONObject(it).getJSONArray("entries") }.getOrNull() } ?: return false
    return (0 until items.length()).any { term in normalizedLabel(items.optJSONObject(it)?.optString("text").orEmpty()) }
}

/**
 * 0.7.7 · Conversa que recebe o plano e os retornos do escritório.
 * 1. A conversa de origem pedida (skill, Terminal), se existir no projeto da tarefa.
 * 2. A conversa ativa, quando a tarefa é do projeto aberto (regra anterior).
 * 3. A conversa original do projeto, ou a primeira existente. Antes, uma tarefa de outro projeto sem a conversa
 *    original perdia o retorno em silêncio.
 */
internal fun officeThreadTarget(projectId: String?, activeProject: String?, activeThread: String, requested: String?,
    known: List<HelenaThread>): String {
    requested?.takeIf { r -> known.any { it.id == r } }?.let { return it }
    if (projectId == activeProject) return activeThread
    return known.firstOrNull { it.id == LegacyHelenaThread }?.id ?: known.firstOrNull()?.id ?: LegacyHelenaThread
}
