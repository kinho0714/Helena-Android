package br.com.helena

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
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

    fun read(project: ProjectDocument): String = documentFile(project.id).readText().removePrefix("\uFEFF")

    @Synchronized fun createSpace(raw:String,summary:String):ProjectDocument {
        val title=raw.trim()
        val old=list()
        require(old.size<MaxProjectDocuments) { "Limite de projetos atingido." }
        require(validBrainLabel(title,96) && title.isNotBlank() && old.none{normalizedLabel(it.title)==normalizedLabel(title)}){"Use um nome único e curto."}
        require(!containsCredential(title+" "+summary)){"Remova credenciais do resumo."}
        val item=ProjectDocument(UUID.randomUUID().toString(),title)
        val bytes="# $title\n\n$summary".toByteArray()
        inspectBrainMarkdown(bytes)
        val file=documentFile(item.id)
        writeBrainFile(file,bytes)
        try{saveIndex(old+item)}catch(e:Exception){file.delete();throw e}
        return item
    }

    @Synchronized
    fun importMarkdown(uri: Uri): ProjectDocument {
        val existing = list()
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
                require(result.size() + length <= MaxProjectBytes) { "O arquivo Markdown deve ter até 512 KB." }
                result.write(buffer, 0, length)
            }
            result.toByteArray()
        } ?: error("O Android não conseguiu abrir esse arquivo.")
        val source = inspectBrainMarkdown(bytes)
        val duplicate = existing.firstOrNull { project ->
            val old = documentFile(project.id)
            old.isFile && runCatching {
                inspectBrainMarkdown(readBrainBytes(old, MaxProjectBytes)).contentHash == source.contentHash
            }.getOrDefault(false)
        }
        if (duplicate != null) return duplicate
        require(existing.size < MaxProjectDocuments) { "A Helena comporta até 30 documentos de projeto." }

        val baseTitle = name.substringBeforeLast('.').trim().take(96).ifBlank { "Projeto" }
        val titles = existing.map(ProjectDocument::title).toSet()
        val title = if (baseTitle !in titles) baseTitle else (2..existing.size + 1)
            .map { "$baseTitle ($it)" }.first { it !in titles }
        val project = ProjectDocument(UUID.randomUUID().toString(), title)
        check(directory.isDirectory || directory.mkdirs())
        val file = documentFile(project.id)
        file.writeBytes(bytes)
        try {
            saveIndex(existing + project)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
        return project
    }

    @Synchronized
    fun portableProjects(): List<PortableProject> =
        list().map { PortableProject(it.id, it.title, documentFile(it.id)) }

    @Synchronized
    fun mergePortableProjects(incoming: List<PortableProject>): Int {
        val existing = list()
        val seen = existing.mapNotNull { project ->
            documentFile(project.id).takeIf(File::isFile)?.let { sha256File(it) }
        }.toMutableSet()
        val unsaved = incoming.filter { seen.add(sha256File(it.file)) }
        require(existing.size + unsaved.size <= MaxProjectDocuments) {
            "Os projetos importados excederiam o limite de 30."
        }
        if (unsaved.isEmpty()) return 0
        check(directory.isDirectory || directory.mkdirs())
        val merged = existing.toMutableList()
        val written = mutableListOf<File>()
        try {
            for (document in unsaved) {
                val used = merged.map(ProjectDocument::title).toSet()
                val title = if (document.title !in used) document.title else (2..merged.size + 2)
                    .map { "${document.title.take(96)} ($it)" }.first { it !in used }
                val retained = merged.none { it.id == document.id } && !documentFile(document.id).exists()
                val copy = ProjectDocument(if (retained) document.id else UUID.randomUUID().toString(), title)
                val file = documentFile(copy.id)
                written += file
                document.file.copyTo(file)
                merged += copy
            }
            saveIndex(merged)
        } catch (error: Exception) {
            written.forEach(File::delete)
            throw error
        }
        return unsaved.size
    }

    @Synchronized
    fun projectBindings(incoming: List<PortableProject>): Map<String, String> {
        val local = portableProjects().filter { it.file.isFile }.map { it to sha256File(it.file) }
        return incoming.mapNotNull { incomingProject ->
            val digest = sha256File(incomingProject.file)
            val target = local.firstOrNull { (project, hash) -> project.id == incomingProject.id && hash == digest }
                ?: local.firstOrNull { (_, hash) -> hash == digest }
            target?.let { incomingProject.id to it.first.id }
        }.toMap()
    }

    fun originalForMemory(legacyId: String?, digest: String): File {
        require(validBrainHash(digest))
        val existing = legacyId?.let(::documentFile)
        return if (existing?.isFile == true && brainDigest(readBrainBytes(existing, MaxProjectBytes)) == digest) existing
        else File(directory, "brain-originals/$digest.md")
    }

    fun keepMemoryOriginal(digest: String, bytes: ByteArray) {
        require(validBrainHash(digest) && brainDigest(bytes) == digest)
        val file = originalForMemory(null, digest)
        if (!file.isFile || !runCatching { brainDigest(readBrainBytes(file, MaxProjectBytes)) == digest }
                .getOrDefault(false)) writeBrainFile(file, bytes)
    }

    /** R4: remove projetos da lista ativa e apaga seus arquivos. Idempotente. */
    @Synchronized
    fun removeProjects(ids: Set<String>): List<ProjectDocument> {
        val current = list()
        val removed = current.filter { it.id in ids }
        if (removed.isEmpty()) return emptyList()
        saveIndex(current.filterNot { it.id in ids })
        if (activeId in ids) check(index.edit().remove("active").commit()) {
            "Não foi possível desselecionar o projeto ativo."
        }
        for (project in removed) {
            val file = documentFile(project.id)
            check(!file.exists() || file.delete()) { "Não foi possível apagar o arquivo do projeto." }
        }
        return removed
    }

    /** R4: repõe projetos de um backup privado (mescla; não apaga os atuais). */
    @Synchronized
    fun restoreProjects(incoming: List<Pair<ProjectDocument, File>>, active: String?): Int {
        val current = list()
        require(incoming.distinctBy { it.first.id }.size == incoming.size)
        val missing = incoming.filter { (p, source) ->
            val dest = documentFile(p.id)
            check(!dest.exists() || sha256File(dest) == sha256File(source)) { "Conflito com uma versão local. Nada substituído." }
            current.none { it.id == p.id }
        }
        for ((p, source) in missing) writeBrainFile(documentFile(p.id), readBrainBytes(source, MaxProjectBytes))
        val merged = current + missing.map { it.first }
        saveIndex(merged)
        if (activeId == null) merged.find { it.id == active }?.let(::setActive)
        return missing.size
    }

    private fun saveIndex(projects: List<ProjectDocument>) {
        val items = JSONArray(projects.map { JSONObject().put("id", it.id).put("title", it.title) })
        val previous = index.getString("items", null)
        if (!index.edit().putString("items", items.toString()).commit()) {
            index.edit().putString("items", previous).commit()
            error("Não foi possível guardar o índice de projetos.")
        }
    }

    private fun documentFile(id: String) = File(directory, "${UUID.fromString(id)}.md")
}
