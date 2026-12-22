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

internal fun brainDocJson(doc: BrainDocument) = JSONObject().put("nodeId", doc.nodeId).put("name", doc.name)
    .put("digest", doc.digest).put("contentHash", doc.contentHash).put("legacyId", doc.legacyId).put("imported", doc.imported)
    .put("generation", doc.generation)

internal fun readBrainDoc(it: JSONObject) = BrainDocument(it.getString("nodeId"), it.getString("name"), it.getString("digest"),
    it.getString("contentHash"), if (it.isNull("legacyId")) null else it.getString("legacyId"), it.getLong("imported"),
    if (it.has("generation")) it.getInt("generation") else 0)

internal fun BrainGraph.allBrainDocuments() = documents + trash.flatMap { it.documents }

internal fun BrainGraph.encodeBrain(): ByteArray {
    validated()
    val json = JSONObject().put("format", "lacreme-brain").put("version", 3)
        .put("nodes", JSONArray(nodes.map(::brainNodeJson)))
        .put("edges", JSONArray(edges.map(::brainEdgeJson)))
        .put("documents", JSONArray(documents.map(::brainDocJson)))
        .put("history", JSONArray(history.map {
            JSONObject().put("id", it.id).put("time", it.at).put("action", it.action).put("title", it.title)
                .put("subject", it.subject)
        }))
        .put("revisions", JSONArray(revisions.map(BrainRevision::encode)))
        .put("trash", JSONArray(trash.map { entry ->
            JSONObject().put("id", entry.id).put("deletedAt", entry.deletedAt)
                .put("nodes", JSONArray(entry.nodes.map(::brainNodeJson)))
                .put("edges", JSONArray(entry.edges.map(::brainEdgeJson)))
                .put("documents", JSONArray(entry.documents.map(::brainDocJson)))
                .put("blockedKeys", JSONArray(entry.blockedKeys.sorted())).put("lostLinks", entry.lostLinks)
        }))
        .put("hiddenNodes", JSONArray(hiddenNodes.sorted())).put("inactiveNodes", JSONArray(inactiveNodes.sorted())).put("hiddenEdges", JSONArray(hiddenEdges.sorted()))
        .put("purgedIds", JSONArray(purgedIds.sorted())).put("purgedKeys", JSONArray(purgedKeys.sorted()))
        .put("purgedDigests", JSONArray(purgedDigests.sorted()))
        .put("purgedContentHashes", JSONArray(purgedContentHashes.sorted()))
        .put("suppressedRelations", JSONArray(suppressedRelations.sorted()))
    return json.toString().toByteArray().also { require(it.size <= BrainSnapshotLimit) }
}

internal fun decodeBrain(bytes: ByteArray): BrainGraph {
    require(bytes.size <= BrainSnapshotLimit)
    val data = JSONObject(bytes.toString(Charsets.UTF_8))
    require(data.getString("format") == "lacreme-brain" && data.getInt("version") in 1..3) {
        "A versão da memória é incompatível."
    }
    fun <T> read(name: String, limit: Int, map: (JSONObject) -> T): List<T> {
        val items = data.getJSONArray(name)
        require(items.length() <= limit)
        return List(items.length()) { map(items.getJSONObject(it)) }
    }
    val revisions = if (data.getInt("version") == 1) emptyList()
        else read("revisions", BrainRevisionLimit, ::readBrainRevision)
    val trash = if (data.getInt("version") < 3) emptyList() else read("trash", BrainNodeLimit) { item ->
        fun <T> records(key: String, limit: Int, mapper: (JSONObject) -> T): List<T> {
            val array = item.getJSONArray(key)
            require(array.length() <= limit)
            return List(array.length()) { mapper(array.getJSONObject(it)) }
        }
        BrainTrashEntry(item.getString("id"), item.getLong("deletedAt"), records("nodes", BrainNodeLimit, ::readBrainNode),
            records("edges", BrainEdgeLimit, ::readBrainEdge), records("documents", BrainDocumentLimit, ::readBrainDoc),
            item.getJSONArray("blockedKeys").let { a -> List(a.length(), a::getString).toSet() }, item.getInt("lostLinks"))
    }
    fun keys(name: String): Set<String> = if (data.getInt("version") < 3) emptySet() else
        data.getJSONArray(name).let { array -> List(array.length(), array::getString).toSet() }
    return BrainGraph(read("nodes", BrainNodeLimit, ::readBrainNode),
        read("edges", BrainEdgeLimit, ::readBrainEdge), read("documents", BrainDocumentLimit, ::readBrainDoc),
        read("history", BrainHistoryLimit) {
            BrainEvent(it.getString("id"), it.getLong("time"), it.getString("action"), it.getString("title"), it.getString("subject"))
        }, revisions, trash, keys("hiddenNodes"), keys("hiddenEdges"), keys("purgedIds"), keys("purgedKeys"), keys("purgedDigests"), keys("purgedContentHashes"), keys("suppressedRelations"),
            // 0.8.4.1 · Campo novo e opcional: arquivos da 0.8.4 (sem ele) continuam abrindo.
            if (data.has("inactiveNodes")) keys("inactiveNodes") else emptySet()).validated()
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
        val projectKnown = next.nodes.any { it.id == projectId }
        if (!projectKnown) {
            val node = BrainNode(projectId, project.title.filterNot(Char::isISOControl).take(140).ifBlank { "Projeto" },
                "", BrainKind.PROJECT, BrainOrigin.PROJECT_STORE, project.id, at, at)
            next = next.copy(nodes = next.nodes + node)
                .event("Projeto existente indexado", node, at, brainId("indexed:$projectId"))
        }
        // Projeto novo na memória (reimportação explícita) indexa conteúdo
        // expurgado como nova geração. Projeto já conhecido com documento
        // expurgado não recria nada sozinho após reinício.
        val existingDoc = next.documents.find { it.contentHash == original.contentHash }
        if (projectKnown && existingDoc == null &&
            (original.contentHash in next.purgedContentHashes || next.isDiscarded(brainDocumentId(original.contentHash)))) {
            continue
        }
        val generation = existingDoc?.generation ?: r4NextGeneration(next, original.contentHash)
        next = next.addBrainDocument(original, "${project.title.take(150)}.md", project.id, null, at,
            generation = generation)
        val to = existingDoc?.nodeId ?: brainDocumentId(original.contentHash, generation)
        if (next.nodes.none { it.id == to }) continue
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
    val localDiscarded = current.discardedIds()
    val localActive = current.nodes.map { it.id }.toSet()
    val localKnown = localDiscarded + localActive
    val importedTrash = incoming.trash.filter { item -> item.nodes.none { id(it.id) in localKnown } }.map { item ->
        val mapped = item.edges.map { it.copy(from = id(it.from), to = id(it.to)) }.filter { it.from != it.to }
            .distinctBy { Triple(it.from, it.to, normalizedLabel(it.label)) }
        item.copy(edges = mapped, lostLinks = item.lostLinks + item.edges.size - mapped.size)
    }
    val mergedTrash = current.trash + importedTrash
    val trashedIds = mergedTrash.flatMap { it.nodes }.map { it.id }.toSet()
    val purged = current.purgedIds + incoming.purgedIds.map(::id).filterNot { it in localKnown || it in trashedIds }
    val excluded = purged + trashedIds
    val blockedKeys = current.purgedKeys + current.trash.flatMap { entry -> entry.blockedKeys + entry.nodes.map(::brainDiscardKey) }
    val nodes = (current.nodes + incoming.nodes.map { node ->
        val from = projectBindings[node.source]
        if (node.origin == BrainOrigin.PROJECT_STORE && from != null) node.copy(id = id(node.id), source = from) else node
    }).filterNot { it.id in excluded || (it.id !in localActive && (
        (it.origin == BrainOrigin.SECTION && it.source in excluded) ||
        (it.source.startsWith("Markdown ") && it.source.removePrefix("Markdown ") in excluded) ||
        (it.origin == BrainOrigin.USER && brainDiscardKey(it) in blockedKeys))) }.distinctBy(BrainNode::id)
    val allowed = nodes.map { it.id }.toSet()
    val edges = (current.edges + incoming.edges.map { it.copy(from = id(it.from), to = id(it.to)) })
        .filter { it.from != it.to && it.from in allowed && it.to in allowed &&
            (current.edges.any { local -> local.id == it.id } || it.generated ||
                brainRelationKey(it.from, it.to, it.label) !in current.suppressedRelations) }.distinctBy(BrainEdge::id)
        .distinctBy { Triple(it.from, it.to, normalizedLabel(it.label)) }
    val documents = (current.documents + incoming.documents.map {
        it.copy(legacyId = it.legacyId?.let { old -> projectBindings[old] })
    }).filter { it.nodeId in allowed }.distinctBy(BrainDocument::nodeId)
    val history = (current.history + incoming.history.map { it.copy(subject = id(it.subject)) })
        .filterNot { it.subject in purged && it.action != "Excluído definitivamente" }.distinctBy(BrainEvent::id).sortedBy(BrainEvent::at).takeLast(BrainHistoryLimit)
    val incomingRevisions = incoming.revisions.mapNotNull { revision ->
        val edge = revision.proposal.relation
        if (edge == null) revision else {
            val mapped = edge.copy(from = id(edge.from), to = id(edge.to))
            if (mapped.from == mapped.to) null else revision.copy(proposal = revision.proposal.copy(relation = mapped))
        }
    }
    val revisions = (current.revisions + incomingRevisions).filterNot { current.referencesDiscarded(it.proposal, purged) }.distinctBy { it.proposal.id }
        .sortedBy(BrainRevision::appliedAt).takeLast(BrainRevisionLimit)
    return current.copy(nodes = nodes, edges = edges, documents = documents, history = history, revisions = revisions,
        trash = mergedTrash, hiddenNodes = current.hiddenNodes + incoming.hiddenNodes.map(::id),
        inactiveNodes = current.inactiveNodes + incoming.inactiveNodes.map(::id),
        hiddenEdges = current.hiddenEdges + incoming.hiddenEdges, purgedIds = purged,
        purgedKeys = current.purgedKeys + incoming.purgedKeys, purgedDigests = current.purgedDigests + incoming.purgedDigests,
        purgedContentHashes = current.purgedContentHashes + incoming.purgedContentHashes,
        suppressedRelations = (current.suppressedRelations + incoming.suppressedRelations) -
            edges.filterNot { it.generated }.map { brainRelationKey(it.from, it.to, it.label) }.toSet()).validated()
}

internal fun restoredBrain(current: BrainGraph, incoming: BrainGraph, mappings: Map<String, String>,
    projects: List<PortableProject>): BrainGraph =
    indexBrainProjects(mergeBrain(current, incoming, mappings), projects)
