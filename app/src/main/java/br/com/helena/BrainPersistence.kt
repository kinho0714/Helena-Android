package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val BrainSnapshotLimit = 24 * 1024 * 1024

internal fun writeBrainFile(file: File, bytes: ByteArray) {
    val parent = checkNotNull(file.parentFile)
    check(parent.isDirectory || parent.mkdirs())
    val pending = File.createTempFile("brain-", ".pending", parent)
    try {
        FileOutputStream(pending).use { stream ->
            stream.write(bytes)
            stream.fd.sync()
        }
        Files.move(pending.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        pending.delete()
    }
}

internal fun readBrainBytes(source: InputStream, limit: Int): ByteArray {
    val buffer = java.io.ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val count = source.read(chunk)
        if (count < 0) return buffer.toByteArray()
        require(buffer.size() + count <= limit) { "O arquivo ultrapassa o limite desta versão." }
        buffer.write(chunk, 0, count)
    }
}

internal fun readBrainBytes(file: File, limit: Int): ByteArray = file.inputStream().use { readBrainBytes(it, limit) }

internal fun BrainGraph.encodeBrain(): ByteArray {
    validated()
    val json = JSONObject().put("format", "lacreme-brain").put("version", 2)
        .put("nodes", JSONArray(nodes.map(::brainNodeJson)))
        .put("edges", JSONArray(edges.map(::brainEdgeJson)))
        .put("documents", JSONArray(documents.map {
            JSONObject().put("nodeId", it.nodeId).put("name", it.name).put("digest", it.digest)
                .put("contentHash", it.contentHash).put("legacyId", it.legacyId).put("imported", it.imported)
        })).put("history", JSONArray(history.map {
            JSONObject().put("id", it.id).put("time", it.at).put("action", it.action).put("title", it.title)
                .put("subject", it.subject)
        }))
        .put("revisions", JSONArray(revisions.map(BrainRevision::encode)))
    return json.toString().toByteArray().also { require(it.size <= BrainSnapshotLimit) }
}

internal fun decodeBrain(bytes: ByteArray): BrainGraph {
    require(bytes.size <= BrainSnapshotLimit)
    val data = JSONObject(bytes.toString(Charsets.UTF_8))
    require(data.getString("format") == "lacreme-brain" && data.getInt("version") in 1..2) {
        "A versão da memória é incompatível."
    }
    fun <T> read(name: String, limit: Int, map: (JSONObject) -> T): List<T> {
        val items = data.getJSONArray(name)
        require(items.length() <= limit)
        return List(items.length()) { map(items.getJSONObject(it)) }
    }
    val revisions = if (data.getInt("version") == 1) emptyList()
        else read("revisions", BrainRevisionLimit, ::readBrainRevision)
    return BrainGraph(read("nodes", BrainNodeLimit, ::readBrainNode),
        read("edges", BrainEdgeLimit, ::readBrainEdge), read("documents", BrainDocumentLimit) {
        BrainDocument(it.getString("nodeId"), it.getString("name"), it.getString("digest"), it.getString("contentHash"),
            if (it.isNull("legacyId")) null else it.getString("legacyId"), it.getLong("imported"))
    }, read("history", BrainHistoryLimit) {
        BrainEvent(it.getString("id"), it.getLong("time"), it.getString("action"), it.getString("title"), it.getString("subject"))
    }, revisions).validated()
}

internal class BrainJournal(private val file: File) {
    fun load(): BrainGraph = if (file.exists()) decodeBrain(readBrainBytes(file, BrainSnapshotLimit)) else BrainGraph()
    fun save(graph: BrainGraph) = writeBrainFile(file, graph.encodeBrain())
}

internal fun indexBrainProjects(graph: BrainGraph, projects: List<PortableProject>): BrainGraph {
    var next = graph
    for (project in projects) {
        if (!project.file.isFile) continue
        val at = project.file.lastModified().coerceAtLeast(0)
        val projectId = brainProjectId(project.id)
        val attachmentExists = next.edges.any { it.from == projectId && it.generated &&
            it.evidence == "Documento original no ProjectStore" }
        if (attachmentExists) continue
        val original = inspectBrainMarkdown(readBrainBytes(project.file, MaxProjectBytes))
        if (next.nodes.none { it.id == projectId }) {
            val node = BrainNode(projectId, project.title.filterNot(Char::isISOControl).take(140).ifBlank { "Projeto" },
                "", BrainKind.PROJECT, BrainOrigin.PROJECT_STORE, project.id, at, at)
            next = next.copy(nodes = next.nodes + node)
                .event("Projeto existente indexado", node, at, brainId("indexed:$projectId"))
        }
        next = next.addBrainDocument(original, "${project.title.take(150)}.md", project.id, null, at)
        val to = brainDocumentId(original.contentHash)
        val edge = BrainEdge(brainId("legacy:$projectId:$to"), projectId, to, "documento original",
            "Documento original no ProjectStore", true, at)
        next = next.copy(edges = next.edges + edge)
    }
    return next.validated()
}

internal fun mergeBrain(current: BrainGraph, incoming: BrainGraph, projectBindings: Map<String, String>): BrainGraph {
    val remap = incoming.nodes.filter { it.origin == BrainOrigin.PROJECT_STORE }.mapNotNull { node ->
        projectBindings[node.source]?.let { node.id to brainProjectId(it) }
    }.toMap()
    fun id(value: String) = remap[value] ?: value
    val nodes = (current.nodes + incoming.nodes.map { node ->
        val from = projectBindings[node.source]
        if (node.origin == BrainOrigin.PROJECT_STORE && from != null) node.copy(id = id(node.id), source = from) else node
    }).distinctBy(BrainNode::id)
    val edges = (current.edges + incoming.edges.map { it.copy(from = id(it.from), to = id(it.to)) })
        .filter { it.from != it.to }.distinctBy(BrainEdge::id)
        .distinctBy { Triple(it.from, it.to, normalizedLabel(it.label)) }
    val documents = (current.documents + incoming.documents.map {
        it.copy(legacyId = it.legacyId?.let { old -> projectBindings[old] })
    }).distinctBy(BrainDocument::nodeId)
    val history = (current.history + incoming.history.map { it.copy(subject = id(it.subject)) })
        .distinctBy(BrainEvent::id).sortedBy(BrainEvent::at).takeLast(BrainHistoryLimit)
    val incomingRevisions = incoming.revisions.mapNotNull { revision ->
        val edge = revision.proposal.relation
        if (edge == null) revision else {
            val mapped = edge.copy(from = id(edge.from), to = id(edge.to))
            if (mapped.from == mapped.to) null else revision.copy(proposal = revision.proposal.copy(relation = mapped))
        }
    }
    val revisions = (current.revisions + incomingRevisions).distinctBy { it.proposal.id }
        .sortedBy(BrainRevision::appliedAt).takeLast(BrainRevisionLimit)
    return BrainGraph(nodes, edges, documents, history, revisions).validated()
}

internal fun restoredBrain(current: BrainGraph, incoming: BrainGraph, mappings: Map<String, String>,
    projects: List<PortableProject>): BrainGraph =
    indexBrainProjects(mergeBrain(current, incoming, mappings), projects)
