package br.com.helena

import java.security.MessageDigest
import java.util.UUID

internal const val BrainNodeLimit = 1000
internal const val BrainEdgeLimit = 3500
internal const val BrainDocumentLimit = 96
internal const val BrainHistoryLimit = 1500
internal const val BrainBodyLimit = 7000

internal enum class BrainKind(val title: String) {
    PROJECT("Projeto"), PERSON("Pessoa"), KNOWLEDGE("Conhecimento"), TECHNOLOGY("Tecnologia"),
    CONCEPT("Conceito"), DECISION("Decisão"), DOCUMENT("Documento"), GOAL("Objetivo"),
    EMPLOYEE("Funcionário"), TASK("Tarefa"), RESULT("Resultado")
}

internal enum class BrainOrigin(val title: String) {
    USER("Manual"), PROJECT_STORE("Projeto existente"), MARKDOWN("Markdown"), SECTION("Seção Markdown")
}

internal data class BrainNode(val id: String, val title: String, val body: String, val kind: BrainKind,
    val origin: BrainOrigin, val source: String, val created: Long, val updated: Long)

internal data class BrainEdge(val id: String, val from: String, val to: String, val label: String,
    val evidence: String, val generated: Boolean, val created: Long)

internal data class BrainDocument(val nodeId: String, val name: String, val digest: String,
    val contentHash: String, val legacyId: String?, val imported: Long)

internal data class BrainEvent(val id: String, val at: Long, val action: String, val title: String,
    val subject: String)

internal data class BrainGraph(val nodes: List<BrainNode> = emptyList(), val edges: List<BrainEdge> = emptyList(),
    val documents: List<BrainDocument> = emptyList(), val history: List<BrainEvent> = emptyList(),
    val revisions: List<BrainRevision> = emptyList()) {

    fun event(action: String, node: BrainNode, at: Long, eventId: String = newBrainId()) =
        copy(history = (history + BrainEvent(eventId, at, action, node.title, node.id))
            .distinctBy(BrainEvent::id).sortedBy(BrainEvent::at).takeLast(BrainHistoryLimit))

    fun validated(): BrainGraph {
        require(nodes.size <= BrainNodeLimit && edges.size <= BrainEdgeLimit &&
            documents.size <= BrainDocumentLimit && history.size <= BrainHistoryLimit && revisions.size <= BrainRevisionLimit) {
            "A memória excede a capacidade desta versão."
        }
        val byId = nodes.associateBy(BrainNode::id)
        require(byId.size == nodes.size && edges.distinctBy(BrainEdge::id).size == edges.size &&
            edges.distinctBy { Triple(it.from, it.to, normalizedLabel(it.label)) }.size == edges.size &&
            documents.distinctBy(BrainDocument::nodeId).size == documents.size &&
            documents.distinctBy(BrainDocument::contentHash).size == documents.size &&
            history.distinctBy(BrainEvent::id).size == history.size)
        for (node in nodes) {
            requireOfficeId(node.id)
            require(validBrainLabel(node.title, 140) && node.body.length <= BrainBodyLimit && '\u0000' !in node.body &&
                validBrainLabel(node.source, 200) && node.created >= 0 && node.updated >= node.created)
        }
        for (edge in edges) {
            requireOfficeId(edge.id)
            require(edge.from != edge.to && edge.from in byId && edge.to in byId && edge.created >= 0 &&
                validBrainLabel(edge.label, 64) && validBrainLabel(edge.evidence, 240))
        }
        val documentNodes = documents.map(BrainDocument::nodeId).toSet()
        require(documentNodes == nodes.filter { it.kind == BrainKind.DOCUMENT }.map(BrainNode::id).toSet())
        for (doc in documents) {
            require(validBrainLabel(doc.name, 160) && validBrainHash(doc.digest) &&
                validBrainHash(doc.contentHash) && doc.imported >= 0 && doc.nodeId == brainDocumentId(doc.contentHash))
            doc.legacyId?.let(::requireOfficeId)
        }
        for (event in history) {
            requireOfficeId(event.id)
            requireOfficeId(event.subject)
            require(event.at >= 0 && validBrainLabel(event.action, 100) && validBrainLabel(event.title, 140))
        }
        require(revisions.distinctBy { it.proposal.id }.size == revisions.size)
        for (revision in revisions) {
            revision.proposal.checked()
            require(revision.appliedAt >= 0 && (revision.reversedAt == null || revision.reversedAt >= revision.appliedAt))
        }
        return this
    }
}

internal fun newBrainId(): String = UUID.randomUUID().toString()
internal fun brainId(value: String): String = UUID.nameUUIDFromBytes("lacreme-brain:$value".toByteArray()).toString()
internal fun brainProjectId(id: String) = brainId("project:$id")
internal fun brainDocumentId(contentHash: String) = brainId("document:$contentHash")

internal fun validBrainLabel(value: String, max: Int): Boolean =
    value.isNotBlank() && value.length <= max && value.none(Char::isISOControl)

internal fun validBrainHash(value: String): Boolean = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

internal fun brainDigest(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

// These typed edits can later be proposed by a reviewer without giving it an execution API.
internal sealed interface BrainEdit {
    data class Write(val id: String?, val kind: BrainKind, val title: String, val body: String): BrainEdit
    data class Relate(val from: String, val to: String, val label: String, val evidence: String): BrainEdit
    data class Unlink(val id: String): BrainEdit
    data class Remove(val id: String): BrainEdit
}

internal fun BrainGraph.canRemove(node: BrainNode): Boolean = node.editableMetadata() &&
    documents.none { it.nodeId == node.id && it.legacyId != null } &&
    edges.none { it.to == node.id && it.generated && it.evidence == "Documento original no ProjectStore" }

internal fun BrainNode.editableMetadata() = origin == BrainOrigin.USER || origin == BrainOrigin.MARKDOWN

internal fun applyBrainEdit(graph: BrainGraph, edit: BrainEdit, now: Long): BrainGraph = when (edit) {
    is BrainEdit.Write -> {
        val old = edit.id?.let { id -> graph.nodes.first { it.id == id } }
        require(old?.editableMetadata() != false)
        val kind = if (old?.kind == BrainKind.DOCUMENT) BrainKind.DOCUMENT else edit.kind
        require(kind != BrainKind.DOCUMENT || old?.kind == BrainKind.DOCUMENT)
        val next = BrainNode(old?.id ?: newBrainId(), edit.title.trim(), edit.body.trim(), kind,
            old?.origin ?: BrainOrigin.USER, old?.source ?: "Registrado na laCreme", old?.created ?: now,
            maxOf(now, old?.updated ?: now))
        graph.copy(nodes = graph.nodes.filterNot { it.id == next.id } + next)
            .event(if (old == null) "Conhecimento criado" else "Conhecimento editado", next, now)
    }
    is BrainEdit.Relate -> {
        val from = graph.nodes.first { it.id == edit.from }
        val label = edit.label.trim()
        val normalized = normalizedLabel(label)
        require(graph.edges.none { it.from == from.id && it.to == edit.to && normalizedLabel(it.label) == normalized }) {
            "Essa relação já existe."
        }
        graph.copy(edges = graph.edges + BrainEdge(newBrainId(), from.id, edit.to, label,
            edit.evidence.trim(), false, now)).event("Relação criada", from, now)
    }
    is BrainEdit.Unlink -> {
        val edge = graph.edges.first { it.id == edit.id }
        require(!edge.generated)
        graph.copy(edges = graph.edges.filterNot { it.id == edge.id })
            .event("Relação removida", graph.nodes.first { it.id == edge.from }, now)
    }
    is BrainEdit.Remove -> {
        val node = graph.nodes.first { it.id == edit.id }
        require(graph.canRemove(node)) {
            "O item está vinculado a um projeto anterior."
        }
        val removed = setOf(node.id) + graph.nodes.filter {
            it.origin == BrainOrigin.SECTION && it.source == node.id
        }.map(BrainNode::id)
        graph.copy(nodes = graph.nodes.filterNot { it.id in removed },
            edges = graph.edges.filterNot { it.from in removed || it.to in removed },
            documents = graph.documents.filterNot { it.nodeId == node.id })
            .event("Conhecimento removido", node, now)
    }
}.validated()

internal fun brainSearchText(value: String): String = value.lines().joinToString(" ") { normalizedLabel(it) }

internal fun brainMatches(node: BrainNode, query: List<String>): Boolean {
    val text = brainSearchText("${node.title} ${node.body} ${node.kind.title} ${node.source}")
    return query.all(text::contains)
}

internal data class BrainNeighborhood(val nodes: List<BrainNode>, val edges: List<BrainEdge>, val hidden: Int)

internal fun brainNeighborhood(graph: BrainGraph, center: String, filter: BrainKind?, limit: Int = 16, offset: Int = 0): BrainNeighborhood {
    val root = graph.nodes.firstOrNull { it.id == center } ?: return BrainNeighborhood(emptyList(), emptyList(), 0)
    val neighbors = graph.edges.asSequence().filter { it.from == center || it.to == center }
        .map { if (it.from == center) it.to else it.from }.toSet()
    val matching = graph.nodes.filter { it.id in neighbors && (filter == null || it.kind == filter) }.sortedBy { it.title }
    val chosen = listOf(root) + matching.drop(offset).take(limit)
    val ids = chosen.map(BrainNode::id).toSet()
    return BrainNeighborhood(chosen, graph.edges.filter { it.from in ids && it.to in ids }, (matching.size - offset - chosen.size + 1).coerceAtLeast(0))
}
