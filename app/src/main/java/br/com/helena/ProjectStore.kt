package br.com.helena

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

internal data class ProjectDocument(val id: String, val title: String)

internal class ProjectStore(private val context: Context) {
    private val index = context.getSharedPreferences("helena_projects", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "project-documents")
    val activeId: String? get() = index.getString("active", null)

    fun list(): List<ProjectDocument> {
        val items = JSONArray(index.getString("items", "[]") ?: "[]")
        return List(items.length()) { row ->
            val item = items.getJSONObject(row)
            ProjectDocument(item.getString("id"), item.getString("title"))
        }
    }

    fun setActive(project: ProjectDocument?) {
        index.edit().putString("active", project?.id).apply()
    }

    fun read(project: ProjectDocument): String = documentFile(project.id).readText()

    fun importMarkdown(uri: Uri): ProjectDocument {
        val existing = list()
        require(existing.size < 30) { "A Helena comporta até 30 documentos de projeto." }
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { result ->
            if (result.moveToFirst()) result.getString(0) else null
        }.orEmpty()
        require(name.endsWith(".md", true) || name.endsWith(".markdown", true)) {
            "Escolha um arquivo Markdown (.md ou .markdown)."
        }
        val bytes = resolver.openInputStream(uri)?.use { source ->
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val length = source.read(buffer)
                if (length < 0) break
                require(result.size() + length <= 512 * 1024) { "O arquivo Markdown deve ter até 512 KB." }
                result.write(buffer, 0, length)
            }
            result.toByteArray()
        } ?: error("O Android não conseguiu abrir esse arquivo.")
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        require(text.isNotBlank() && '\u0000' !in text) { "O arquivo precisa conter texto Markdown." }

        val baseTitle = name.substringBeforeLast('.').trim().take(96).ifBlank { "Projeto" }
        val titles = existing.map(ProjectDocument::title).toSet()
        val title = if (baseTitle !in titles) baseTitle else (2..existing.size + 1)
            .map { "$baseTitle ($it)" }.first { it !in titles }
        val project = ProjectDocument(UUID.randomUUID().toString(), title)
        check(directory.isDirectory || directory.mkdirs())
        val file = documentFile(project.id)
        file.writeText(text)
        val items = JSONArray()
        (existing + project).forEach { item ->
            items.put(JSONObject().put("id", item.id).put("title", item.title))
        }
        if (!index.edit().putString("items", items.toString()).commit()) {
            file.delete()
            error("Não foi possível guardar o projeto.")
        }
        return project
    }

    private fun documentFile(id: String) = File(directory, "${UUID.fromString(id)}.md")
}
