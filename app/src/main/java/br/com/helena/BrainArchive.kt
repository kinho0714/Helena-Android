package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class BrainBundle(val graph: BrainGraph, val originals: Map<String, File>)

internal object BrainArchive {
    private data class Entry(val path: String, val size: Int, val digest: String)

    fun write(output: OutputStream, bundle: BrainBundle) =
        ZipOutputStream(output.buffered()).use { writeEntries(it, "", bundle) }

    fun writeEntries(zip: ZipOutputStream, prefix: String, bundle: BrainBundle) {
        val graph = bundle.graph
        require((graph.nodes + graph.trash.flatMap { it.nodes }).none { containsCredential("${it.title}\n${it.body}\n${it.source}") } &&
            (graph.edges + graph.trash.flatMap { it.edges }).none { containsCredential("${it.label}\n${it.evidence}") } &&
            graph.history.none { containsCredential("${it.title}\n${it.action}") } &&
            graph.allBrainDocuments().none { containsCredential(it.name) } && graph.revisions.none { it.proposal.containsSecret() }) { "Remova credenciais da memória antes de exportar." }
        val memory = graph.encodeBrain()
        val notes = exportBrainMarkdown(graph).toByteArray()
        val originals = graph.allBrainDocuments().distinctBy { it.digest }.map { doc ->
            val file = checkNotNull(bundle.originals[doc.digest])
            val bytes = readBrainBytes(file, MaxProjectBytes)
            val parsed = inspectBrainMarkdown(bytes)
            require(parsed.digest == doc.digest && parsed.contentHash == doc.contentHash) {
                "O original ${doc.name} mudou ou está indisponível."
            }
            require(!containsCredential(parsed.text)) { "O documento ${doc.name} tem um possível segredo. Retire-o antes de exportar." }
            Entry("originals/${doc.digest}.md", bytes.size, doc.digest) to file
        }
        val entries = listOf(Entry("knowledge.json", memory.size, brainDigest(memory)),
            Entry("knowledge.md", notes.size, brainDigest(notes))) + originals.map { it.first }
        val manifest = JSONObject().put("format", "lacreme-brain-archive").put("version", 1)
            .put("entries", JSONArray(entries.map {
                JSONObject().put("path", it.path).put("size", it.size).put("sha256", it.digest)
            })).toString().toByteArray()
        fun put(name: String, bytes: ByteArray) {
            zip.putNextEntry(ZipEntry(prefix + name))
            zip.write(bytes)
            zip.closeEntry()
        }
        put("manifest.json", manifest)
        put("knowledge.json", memory)
        put("knowledge.md", notes)
        for ((entry, file) in originals) {
            val bytes = readBrainBytes(file, MaxProjectBytes)
            require(brainDigest(bytes) == entry.digest)
            put(entry.path, bytes)
        }
    }

    fun read(input: InputStream, staging: File): BrainBundle =
        ZipInputStream(input.buffered()).use { readEntries(it, "", it.nextEntry?.name, staging) }

    fun readEntries(zip: ZipInputStream, prefix: String, first: String?, staging: File): BrainBundle {
        require(first == prefix + "manifest.json") { "Escolha um ZIP da Memória da laCreme." }
        require(staging.isDirectory && staging.list().orEmpty().isEmpty())
        val manifest = JSONObject(readBrainBytes(zip, 64 * 1024).toString(Charsets.UTF_8))
        require(manifest.getString("format") == "lacreme-brain-archive" && manifest.getInt("version") == 1)
        zip.closeEntry()
        val listed = manifest.getJSONArray("entries")
        require(listed.length() in 2..(BrainDocumentLimit + 2))
        val expected = LinkedHashMap<String, Entry>()
        for (index in 0 until listed.length()) {
            val item = listed.getJSONObject(index)
            val name = item.getString("path")
            val size = item.getInt("size")
            val digest = item.getString("sha256")
            val original = Regex("originals/([0-9a-f]{64})\\.md").matchEntire(name)
            val limit = when (name) {
                "knowledge.json", "knowledge.md" -> BrainSnapshotLimit
                else -> {
                    require(original?.groupValues?.get(1) == digest)
                    MaxProjectBytes
                }
            }
            require(size in 1..limit && validBrainHash(digest) && name !in expected)
            expected[name] = Entry(name, size, digest)
        }
        require("knowledge.json" in expected && "knowledge.md" in expected)
        val files = mutableMapOf<String, File>()
        var graph: BrainGraph? = null
        while (true) {
            val actual = zip.nextEntry ?: break
            require(actual.name.startsWith(prefix))
            val entry = expected.remove(actual.name.removePrefix(prefix))
                ?: throw IllegalArgumentException("Entrada inesperada no ZIP da memória.")
            val bytes = readBrainBytes(zip, entry.size)
            require(bytes.size == entry.size && brainDigest(bytes) == entry.digest) {
                "A verificação de integridade da memória falhou."
            }
            when (entry.path) {
                "knowledge.json" -> graph = decodeBrain(bytes)
                "knowledge.md" -> Unit
                else -> files[entry.digest] = File(staging, "${entry.digest}.md").apply { writeBytes(bytes) }
            }
            zip.closeEntry()
        }
        val checked = requireNotNull(graph)
        require(expected.isEmpty() && checked.allBrainDocuments().map(BrainDocument::digest).toSet() == files.keys) {
            "O backup da memória está incompleto."
        }
        for (doc in checked.allBrainDocuments()) {
            val actual = inspectBrainMarkdown(readBrainBytes(files.getValue(doc.digest), MaxProjectBytes))
            require(actual.digest == doc.digest && actual.contentHash == doc.contentHash)
        }
        return BrainBundle(checked, files)
    }
}

internal fun exportBrainMarkdown(graph: BrainGraph): String = buildString {
    appendLine("# Memória da laCreme")
    appendLine()
    val names = graph.nodes.associate { it.id to it.title }
    for (node in graph.nodes.sortedBy { it.title }) {
        appendLine("## ${node.title}")
        appendLine()
        appendLine("${node.kind.title} · ${node.origin.title} · ${node.id}")
        appendLine()
        if (node.body.isNotBlank()) {
            appendLine(node.body)
            appendLine()
        }
    }
    appendLine("## Relações")
    appendLine()
    for (edge in graph.edges) {
        appendLine("- ${names[edge.from]} → ${edge.label} → ${names[edge.to]} (${edge.evidence})")
    }
}
