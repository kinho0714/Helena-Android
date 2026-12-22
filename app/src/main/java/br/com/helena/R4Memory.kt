package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// 0.8.6 PRE R4 · Limpeza do Segundo Cérebro (frente Muse).
// Transformações puras do grafo + backup privado verificável. A orquestração
// com disco/preferências fica em BrainStore/ProjectStore; a interface congelada
// r4Preview/r4Apply é declarada no fim deste arquivo.

internal data class R4Removal(
    val graph: BrainGraph,
    val removedNodeIds: Set<String>,
    val removedDocuments: List<BrainDocument>,
    val preservedShared: Int
)

/**
 * Remove os projetos indicados do grafo: nó do projeto, documento original
 * exclusivo, seções e arestas tocadas. Conhecimento compartilhado ou manual
 * permanece; relações órfãs saem. IDs/chaves removidos viram tombstones para
 * sincronização e propostas atrasadas não ressuscitarem o conteúdo.
 */
internal fun r4RemoveProjects(graph: BrainGraph, projectIds: Set<String>): R4Removal {
    val projectNodes = projectIds.map(::brainProjectId).toSet()
    val ownDocuments = graph.documents.filter { doc ->
        doc.legacyId in projectIds || graph.edges.any {
            it.from in projectNodes && it.to == doc.nodeId && it.generated &&
                it.evidence == "Documento original no ProjectStore"
        }
    }
    // Documento só é exclusivo se nenhum outro projeto o referencia.
    val exclusiveDocuments = ownDocuments.filter { doc ->
        graph.edges.none { it.to == doc.nodeId && it.from !in projectNodes &&
            graph.nodes.any { node -> node.id == it.from && node.kind == BrainKind.PROJECT } }
    }
    val exclusiveIds = exclusiveDocuments.map { it.nodeId }.toSet()
    val sections = graph.nodes.filter { it.origin == BrainOrigin.SECTION && it.source in exclusiveIds }
    // Conhecimento derivado só do documento exclusivo, sem vínculo com o resto.
    val derived = graph.nodes.filter { node ->
        node.source.removePrefix("Markdown ") in exclusiveIds && node.source.startsWith("Markdown ") &&
            graph.edges.filter { it.from == node.id || it.to == node.id }.all { edge ->
                val other = if (edge.from == node.id) edge.to else edge.from
                other in projectNodes + exclusiveIds || other == node.id
            }
    }
    val removed = projectNodes + exclusiveIds + sections.map { it.id } + derived.map { it.id }
    val removedNodes = graph.nodes.filter { it.id in removed }
    val retainedDocuments = graph.documents.filterNot { it.nodeId in exclusiveIds }
    val retainedDigests = retainedDocuments.map { it.digest }.toSet() +
        graph.trash.flatMap { it.documents }.map { it.digest }
    val retainedHashes = retainedDocuments.map { it.contentHash }.toSet() +
        graph.trash.flatMap { it.documents }.map { it.contentHash }
    val trashRemoved = graph.trash.filter { entry ->
        entry.id in removed || entry.documents.any { it.legacyId in projectIds || it.nodeId in exclusiveIds }
    }
    val trash = graph.trash.filterNot { it in trashRemoved }.map { entry ->
        val keptEdges = entry.edges.filterNot { it.from in removed || it.to in removed }
        entry.copy(edges = keptEdges, lostLinks = entry.lostLinks + entry.edges.size - keptEdges.size)
    }
    val trashRemovedIds = trashRemoved.flatMap { it.nodes }.map { it.id }.toSet()
    val next = graph.copy(
        nodes = graph.nodes.filterNot { it.id in removed },
        edges = graph.edges.filterNot { it.from in removed || it.to in removed },
        documents = retainedDocuments,
        history = graph.history.filterNot { it.subject in removed },
        revisions = graph.revisions.filterNot { revision ->
            val p = revision.proposal
            p.source.removePrefix("Markdown ") in removed ||
                listOfNotNull(p.from?.id, p.to?.id, p.relation?.from, p.relation?.to, p.targetId)
                    .any { it in removed } || p.links.any { it.nodeId in removed }
        },
        trash = trash,
        hiddenNodes = graph.hiddenNodes - removed,
        inactiveNodes = graph.inactiveNodes - removed,
        hiddenEdges = graph.hiddenEdges.filter { id -> graph.edges.any { it.id == id && it.from !in removed && it.to !in removed } }.toSet(),
        purgedIds = graph.purgedIds + removed + trashRemovedIds,
        purgedKeys = graph.purgedKeys + removedNodes.map(::brainDiscardKey) +
            trashRemoved.flatMap { it.blockedKeys + it.nodes.map(::brainDiscardKey) },
        purgedDigests = graph.purgedDigests + exclusiveDocuments.map { it.digest }.filterNot { it in retainedDigests },
        purgedContentHashes = graph.purgedContentHashes +
            exclusiveDocuments.map { it.contentHash }.filterNot { it in retainedHashes }
    ).validated()
    val shared = ownDocuments.size - exclusiveDocuments.size
    return R4Removal(next, removed, exclusiveDocuments, shared)
}

/**
 * Zera a memória sem destruir projetos: conhecimentos, relações, revisão,
 * lixeira e histórico saem; projetos e seus documentos são reindexados do
 * zero a partir dos arquivos. Tombstones do conteúdo apagado permanecem para
 * sincronização/propostas antigas não ressuscitarem o que foi zerado.
 */
internal fun r4ResetMemory(graph: BrainGraph, projects: List<PortableProject>): BrainGraph {
    val fresh = indexBrainProjects(BrainGraph(), projects)
    val keptIds = fresh.nodes.map { it.id }.toSet()
    val erased = graph.nodes.filterNot { it.id in keptIds }
    val erasedIds = erased.map { it.id }.toSet()
    val keptHashes = fresh.documents.map { it.contentHash }.toSet()
    val keptDigests = fresh.documents.map { it.digest }.toSet()
    return fresh.copy(
        purgedIds = graph.purgedIds + erasedIds + graph.trash.flatMap { it.nodes }.map { it.id },
        purgedKeys = graph.purgedKeys + erased.map(::brainDiscardKey) +
            graph.trash.flatMap { it.blockedKeys + it.nodes.map(::brainDiscardKey) },
        purgedDigests = graph.purgedDigests + graph.allBrainDocuments().map { it.digest }
            .filterNot { it in keptDigests },
        purgedContentHashes = graph.purgedContentHashes + graph.allBrainDocuments().map { it.contentHash }
            .filterNot { it in keptHashes },
        suppressedRelations = graph.suppressedRelations
    ).validated()
}

/** Próxima geração livre para reimportação explícita de conteúdo expurgado. */
internal fun r4NextGeneration(graph: BrainGraph, contentHash: String): Int {
    var generation = 0
    while (generation <= 1000) {
        val id = brainDocumentId(contentHash, generation)
        if (!graph.isDiscarded(id) && graph.nodes.none { it.id == id }) return generation
        generation++
    }
    error("Limite de gerações de reimportação atingido.")
}

internal enum class R4ImportDecision { NEW, DUPLICATE_ACTIVE, IN_TRASH, REIMPORT_PURGED }

internal fun r4ImportDecision(graph: BrainGraph, contentHash: String): Pair<R4ImportDecision, Int> {
    if (graph.documents.any { it.contentHash == contentHash }) return R4ImportDecision.DUPLICATE_ACTIVE to 0
    val generation = r4NextGeneration(graph, contentHash)
    val inTrash = graph.trash.any { entry -> entry.documents.any { it.contentHash == contentHash } }
    return when {
        inTrash -> R4ImportDecision.IN_TRASH to generation
        generation > 0 || contentHash in graph.purgedContentHashes -> R4ImportDecision.REIMPORT_PURGED to generation
        else -> R4ImportDecision.NEW to 0
    }
}

// ---- Backup privado pré-limpeza (verificável por manifesto SHA-256) ----

internal data class R4BackupContents(
    val graph: BrainGraph,
    val projects: List<ProjectDocument>,
    val activeId: String?,
    val projectFiles: Map<String, File>,
    val spaces: Map<String, SpaceLinks>,
    val originalFiles: Map<String, File> = emptyMap(),
    val review: ByteArray? = null,
    val dismissed: ByteArray? = null
)

internal fun r4WriteBackup(
    dir: File,
    graph: BrainGraph,
    projects: List<Pair<ProjectDocument, File>>,
    activeId: String?,
    spaces: Map<String, SpaceLinks>,
    review: ByteArray?,
    dismissed: ByteArray?,
    createdAt: Long,
    originals: List<Pair<String, File>> = emptyList()
) {
    check(!dir.exists() || dir.list().isNullOrEmpty()) { "Destino de backup ocupado." }
    check(dir.mkdirs() || dir.isDirectory) { "Não foi possível criar o backup privado." }
    val entries = mutableListOf<Pair<String, ByteArray>>()
    entries += "knowledge.json" to graph.encodeBrain()
    entries += "projects.json" to JSONObject()
        .put("active", activeId)
        .put("items", JSONArray(projects.map {
            JSONObject().put("id", it.first.id).put("title", it.first.title)
        })).toString().toByteArray()
    for ((project, file) in projects) {
        entries += "projects/${project.id}.md" to readBrainBytes(file, MaxProjectBytes)
    }
    entries += "spaces.json" to JSONObject().also { json ->
        spaces.forEach { (id, links) -> json.put(id, JSONObject(links.encode())) }
    }.toString().toByteArray()
    for ((digest, file) in originals.distinctBy { it.first }) {
        // Original ausente bloqueia: backup incompleto não autoriza limpeza.
        require(file.isFile) { "Original indisponível para backup privado." }
        entries += "originals/$digest.md" to readBrainBytes(file, MaxProjectBytes)
    }
    if (review != null) entries += "review.json" to review
    if (dismissed != null) entries += "dismissed.json" to dismissed
    for ((path, bytes) in entries) writeBrainFile(File(dir, path), bytes)
    val manifest = JSONObject().put("format", "lacreme-r4-backup").put("version", 1)
        .put("createdAt", createdAt)
        .put("entries", JSONArray(entries.map { (path, bytes) ->
            JSONObject().put("path", path).put("size", bytes.size).put("sha256", brainDigest(bytes))
        })).toString().toByteArray()
    writeBrainFile(File(dir, "manifest.json"), manifest)
    // Relê e confere tudo antes de autorizar a limpeza.
    r4ReadBackup(dir)
}

internal fun r4ReadBackup(dir: File): R4BackupContents {
    val manifestFile = File(dir, "manifest.json")
    require(manifestFile.isFile) { "Backup privado incompleto." }
    val manifest = JSONObject(readBrainBytes(manifestFile, 256 * 1024).toString(Charsets.UTF_8))
    require(manifest.getString("format") == "lacreme-r4-backup" && manifest.getInt("version") == 1) {
        "Formato de backup privado incompatível."
    }
    val listed = manifest.getJSONArray("entries")
    val verified = mutableMapOf<String, ByteArray>()
    for (index in 0 until listed.length()) {
        val item = listed.getJSONObject(index)
        val path = item.getString("path")
        require(!path.contains("..") && !path.startsWith("/")) { "Backup privado inválido." }
        val bytes = readBrainBytes(File(dir, path), BrainSnapshotLimit)
        require(bytes.size == item.getInt("size") && brainDigest(bytes) == item.getString("sha256")) {
            "A verificação de integridade do backup privado falhou."
        }
        verified[path] = bytes
    }
    val graph = decodeBrain(requireNotNull(verified["knowledge.json"]) { "Backup sem memória." })
    val projectsJson = JSONObject(requireNotNull(verified["projects.json"]).toString(Charsets.UTF_8))
    val items = projectsJson.getJSONArray("items")
    val projects = List(items.length()) { index ->
        val item = items.getJSONObject(index)
        ProjectDocument(item.getString("id"), item.getString("title"))
    }
    val projectFiles = projects.associate { project ->
        require("projects/${project.id}.md" in verified) { "Backup sem arquivo de projeto." }
        project.id to File(dir, "projects/${project.id}.md")
    }
    val spacesJson = JSONObject(verified["spaces.json"]?.toString(Charsets.UTF_8) ?: "{}")
    val spaces = spacesJson.keys().asSequence().associateWith { id ->
        SpaceLinks.read(spacesJson.getJSONObject(id).toString())
    }
    val originalFiles = verified.keys.filter { it.startsWith("originals/") }
        .associate { path -> path.removePrefix("originals/").removeSuffix(".md") to File(dir, path) }
    return R4BackupContents(graph, projects,
        if (projectsJson.isNull("active")) null else projectsJson.getString("active"),
        projectFiles, spaces, originalFiles, verified["review.json"], verified["dismissed.json"])
}

// ---- Interface congelada R4 (consumida pela frente visual em IO) ----

internal fun BrainStore.r4Preview(projectIds: Set<String>, resetMemory: Boolean): String =
    r4PreviewInternal(projectIds, resetMemory)

internal fun BrainStore.r4Apply(projectIds: Set<String>, resetMemory: Boolean, preview: String): String =
    r4ApplyInternal(projectIds, resetMemory, preview)

internal fun BrainGraph.preserveShared086(ids: Set<String>, find: (String?, String) -> File,
    keep: (String, ByteArray) -> Unit) {
    allBrainDocuments().filter { it.legacyId in ids }.distinctBy { it.digest }.forEach { doc ->
        val bytes = readBrainBytes(find(doc.legacyId, doc.digest), MaxProjectBytes)
        require(brainDigest(bytes) == doc.digest)
        keep(doc.digest, bytes)
        check(brainDigest(readBrainBytes(find(null, doc.digest), MaxProjectBytes)) == doc.digest)
    }
}

internal fun R4BackupContents.checkOriginals086() {
    graph.allBrainDocuments().distinctBy { it.digest }.forEach { doc ->
        val source = originalFiles[doc.digest] ?: projectFiles[doc.legacyId]
        require(source != null && brainDigest(readBrainBytes(source, MaxProjectBytes)) == doc.digest) {
            "Backup sem o original íntegro de um documento."
        }
    }
}
