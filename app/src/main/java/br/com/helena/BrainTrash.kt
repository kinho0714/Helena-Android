package br.com.helena

/** Only active nodes/edges live in BrainGraph.nodes/edges. Snapshots are never recall sources. */
internal data class BrainTrashEntry(
    val id: String, val deletedAt: Long, val nodes: List<BrainNode>,
    val edges: List<BrainEdge>, val documents: List<BrainDocument>,
    val blockedKeys: Set<String> = emptySet(), val lostLinks: Int = 0
) {
    val root get() = nodes.first { it.id == id }
}

internal data class BrainRemovalImpact(
    val eligible: Set<String>, val blocked: Map<String, String>,
    val dependents: Int, val relations: Int
)

internal data class BrainRestoreResult(val graph: BrainGraph, val restored: Int, val skippedLinks: Int, val deferredLinks: Int = 0, val missingSources: Int = 0)

internal fun BrainGraph.removalReason(node: BrainNode, spaceProtected: Set<String> = emptySet()): String? = when {
    (node.id in spaceProtected || nodes.any { it.origin == BrainOrigin.SECTION && it.source == node.id && it.id in spaceProtected }) -> "Vinculado a um projeto: desvincule no projeto antes."
    !node.editableMetadata() -> "Conteúdo do projeto ou do Markdown importado."
    documents.any { it.nodeId == node.id && it.legacyId != null } ||
        edges.any { it.to == node.id && it.generated && it.evidence == "Documento original no ProjectStore" } ->
        "Arquivo original do projeto: altere pelo próprio projeto."
    edges.filter { it.from == node.id || it.to == node.id }.mapNotNull { edge ->
        nodes.find { it.id == (if (edge.from == node.id) edge.to else edge.from) && it.kind == BrainKind.PROJECT }?.id
    }.distinct().size > 1 -> "Compartilhado entre projetos: revise os vínculos primeiro."
    nodes.any { it.source == "Markdown ${node.id}" && it.id != node.id } ->
        "Há conhecimentos aprovados que usam este documento como origem. Revise-os primeiro."
    else -> null
}

private fun BrainGraph.removalNodes(id: String) = nodes.filter {
    it.id == id || (it.origin == BrainOrigin.SECTION && it.source == id)
}

internal fun BrainGraph.removalImpact(ids: Set<String>, spaceProtected: Set<String> = emptySet()): BrainRemovalImpact {
    val blocked = linkedMapOf<String, String>()
    val eligible = linkedSetOf<String>()
    for (id in ids) {
        val node = nodes.find { it.id == id }
        val reason = if (node == null) "Item não está mais ativo." else removalReason(node, spaceProtected)
        if (reason == null) eligible += id else blocked[id] = reason
    }
    val affected = eligible.flatMap { removalNodes(it) }.map { it.id }.toSet()
    return BrainRemovalImpact(eligible, blocked, affected.size - eligible.size,
        edges.count { it.from in affected || it.to in affected })
}

internal fun BrainGraph.moveToTrash(ids: Set<String>, now: Long): BrainGraph {
    require(ids.isNotEmpty())
    val impact = removalImpact(ids)
    require(impact.blocked.isEmpty()) { impact.blocked.values.first() }
    val entries = ids.map { id ->
        val group = removalNodes(id)
        val keys = group.map { it.id }.toSet()
        BrainTrashEntry(id, now, group, (edges + trash.flatMap { it.edges })
            .filter { it.from in keys || it.to in keys }.distinctBy { it.id },
            documents.filter { it.nodeId in keys },
            group.map(::brainDiscardKey).toSet() + group.mapNotNull { node ->
                node.source.takeIf { it.startsWith("Markdown ") }?.let { brainQuoteKey(it, node.body) }
            } + revisions.filter { it.proposal.to?.id?.let { id -> id in keys } == true }.flatMap { revision ->
                val p = revision.proposal
                listOfNotNull(p.from?.let(::brainDiscardKey), p.to?.let(::brainDiscardKey),
                    p.source.takeIf { it.startsWith("Markdown ") }?.let { brainQuoteKey(it, p.quote) })
            })
    }
    val removed = entries.flatMap { it.nodes }.map { it.id }.toSet()
    var next = copy(nodes = nodes.filterNot { it.id in removed }, edges = edges.filterNot {
        it.from in removed || it.to in removed
    }, documents = documents.filterNot { it.nodeId in removed }, trash = trash + entries)
    for (entry in entries) next = next.event("Enviado à lixeira", entry.root, now)
    return next.validated()
}

internal fun BrainGraph.discardedIds(): Set<String> = purgedIds + trash.flatMap { it.nodes }.map { it.id }
internal fun BrainGraph.isDiscarded(id: String) = id in purgedIds || trash.any { entry -> entry.nodes.any { it.id == id } }
internal fun brainDiscardKey(node: BrainNode) = brainDigest(
    (brainSearchText(node.title) + "\u0000" + brainSearchText(node.body)).toByteArray())

internal fun brainRelationKey(from: String, to: String, label: String) =
    brainDigest(("relation:" + from + ":" + to + ":" + normalizedLabel(label)).toByteArray())

internal fun brainQuoteKey(source: String, quote: String) =
    brainDigest(("quote:" + source + "\u0000" + brainSearchText(quote)).toByteArray())

internal fun BrainGraph.referencesDiscarded(p: BrainProposal, ids: Set<String>): Boolean =
    (p.source.startsWith("Markdown ") && p.source.removePrefix("Markdown ") in ids) ||
        (listOfNotNull(p.from?.id, p.to?.id, p.relation?.from, p.relation?.to, p.targetId) + p.links.map { it.nodeId }).any { it in ids }

internal fun BrainGraph.rejectsProposal(p: BrainProposal): Boolean {
    val ids = discardedIds()
    if (referencesDiscarded(p, ids)) return true
    if (p.relation?.let { brainRelationKey(it.from, it.to, it.label) in suppressedRelations } == true) return true
    val target = p.to?.id
    if (target != null && (p.links.any { link ->
        val (from, dest) = if (link.outgoing) target to link.nodeId else link.nodeId to target
        brainRelationKey(from, dest, link.label) in suppressedRelations
    } || p.targetId?.let { brainRelationKey(it, target, "relaciona-se a") in suppressedRelations } == true)) return true
    val keys = listOfNotNull(p.to?.let(::brainDiscardKey),
        p.source.takeIf { it.startsWith("Markdown ") && p.to != null }?.let { brainQuoteKey(it, p.quote) })
    return keys.any { key -> key in purgedKeys || trash.any { item ->
        key in item.blockedKeys || (item.blockedKeys.isEmpty() && item.nodes.any { brainDiscardKey(it) == key })
    } }
}

internal fun BrainGraph.restoreTrash(ids: Set<String>, now: Long): BrainRestoreResult {
    require(ids.isNotEmpty() && trash.count { it.id in ids } == ids.size) { "A lixeira mudou. Confira a seleção." }
    val chosen = trash.filter { it.id in ids }
    val restored = chosen.flatMap { it.nodes }
    val active = nodes.map { it.id }.toSet()
    require(restored.none { it.id in active || it.id in purgedIds }) { "Conflito de ID: nenhum item foi restaurado." }
    require(restored.none { incoming -> incoming.editableMetadata() && incoming.kind != BrainKind.DOCUMENT &&
        nodes.any { sameKnowledge(it, incoming.title, incoming.body) } }) {
        "Já existe um conhecimento equivalente ativo. Revise o item existente antes de restaurar."
    }
    val allNodes = nodes + restored
    val allIds = allNodes.map { it.id }.toSet()
    val remaining = trash.filterNot { it.id in ids }
    val pendingIds = remaining.flatMap { it.nodes }.map { it.id }.toSet()
    val sourceIds = restored.mapNotNull { it.source.takeIf { source -> source.startsWith("Markdown ") }?.removePrefix("Markdown ") }
    require(sourceIds.none { it in pendingIds }) { "Restaure também o documento de origem que está na lixeira." }
    val missingSources = sourceIds.count { it !in allIds }
    val links = edges.toMutableList()
    var skipped = chosen.sumOf { it.lostLinks }
    var deferred = 0
    for (edge in chosen.flatMap { it.edges }.distinctBy { it.id }) {
        if (!edge.generated && brainRelationKey(edge.from, edge.to, edge.label) in suppressedRelations) {
            skipped++
            continue
        }
        if (edge.from !in allIds || edge.to !in allIds) {
            // The other trash entry owns a copy, so restoring it later can reconnect.
            if (listOf(edge.from, edge.to).any { it !in allIds && it !in pendingIds }) skipped++ else deferred++
            continue
        }
        if (links.any { it.id == edge.id || (it.from == edge.from && it.to == edge.to &&
                    normalizedLabel(it.label) == normalizedLabel(edge.label)) }) {
            if (links.none { it == edge }) skipped++
        } else links += edge
    }
    var next = copy(nodes = allNodes, edges = links, documents = documents + chosen.flatMap { it.documents }, trash = remaining,
        revisions = revisions.map { revision ->
            if (revision.reversedAt == null && revision.proposal.removes && chosen.any {
                it.root == revision.proposal.from && it.deletedAt == revision.appliedAt
            }) revision.copy(reversedAt = maxOf(now, revision.appliedAt)) else revision
        })
    for (entry in chosen) next = next.event("Restaurado da lixeira", entry.root, now)
    return BrainRestoreResult(next.validated(), chosen.size, skipped, deferred, missingSources)
}

internal fun BrainGraph.purgeTrash(ids: Set<String>, now: Long): BrainGraph {
    require(ids.isNotEmpty() && trash.count { it.id in ids } == ids.size) { "A lixeira mudou. Confira a seleção." }
    val chosen = trash.filter { it.id in ids }
    val erased = chosen.flatMap { it.nodes }
    val removed = erased.map { it.id }.toSet()
    var next = copy(trash = trash.filterNot { it.id in ids }.map { entry ->
        val remainingLinks = entry.edges.filterNot { it.from in removed || it.to in removed }
        entry.copy(edges = remainingLinks, lostLinks = entry.lostLinks + entry.edges.size - remainingLinks.size)
    }, purgedIds = purgedIds + removed, purgedKeys = purgedKeys + erased.map(::brainDiscardKey) + chosen.flatMap { it.blockedKeys },
        purgedDigests = purgedDigests + chosen.flatMap { it.documents }.map { it.digest },
        purgedContentHashes = purgedContentHashes + chosen.flatMap { it.documents }.map { it.contentHash },
        hiddenNodes = hiddenNodes - removed, inactiveNodes = inactiveNodes - removed,
        hiddenEdges = hiddenEdges - chosen.flatMap { it.edges }.map { it.id }.filterNot { id -> edges.any { it.id == id } }.toSet(),
        history = history.filterNot { it.subject in removed },
        revisions = revisions.filterNot { revision ->
            val p = revision.proposal
            p.source.removePrefix("Markdown ") in removed ||
                listOfNotNull(p.from?.id, p.to?.id, p.relation?.from, p.relation?.to, p.targetId).any { it in removed } ||
                p.links.any { it.nodeId in removed }
        })
    for (entry in chosen) next = next.event("Excluído definitivamente", entry.root.copy(title = "Item da lixeira"), now)
    return next.validated()
}

internal fun BrainGraph.graphView(): BrainGraph {
    val visible = nodes.filterNot { it.id in hiddenNodes }
    val ids = visible.map { it.id }.toSet()
    return copy(nodes = visible, edges = edges.filter { it.id !in hiddenEdges && it.from in ids && it.to in ids },
        documents = documents.filter { it.nodeId in ids }, trash = emptyList())
}

internal fun BrainGraph.withNodeVisibility(id: String, hidden: Boolean): BrainGraph {
    require(nodes.any { it.id == id })
    return copy(hiddenNodes = if (hidden) hiddenNodes + id else hiddenNodes - id).validated()
}

internal fun BrainGraph.withEdgeVisibility(id: String, hidden: Boolean): BrainGraph {
    require(edges.any { it.id == id })
    return copy(hiddenEdges = if (hidden) hiddenEdges + id else hiddenEdges - id).validated()
}

internal fun BrainGraph.validateTrash() {
    val deleted = trash.flatMap { it.nodes }
    val deletedIds = deleted.map { it.id }.toSet()
    require(deletedIds.size == deleted.size && nodes.none { it.id in deletedIds || it.id in purgedIds })
    require(deletedIds.none { it in purgedIds } && trash.distinctBy { it.id }.size == trash.size)
    require(trash.size <= BrainNodeLimit && deleted.size + nodes.size <= BrainNodeLimit) {
        "Capacidade da memória e lixeira atingida. Libere espaço na lixeira."
    }
    require(documents.size + trash.sumOf { it.documents.size } <= BrainDocumentLimit)
    require((edges + trash.flatMap { it.edges }).distinctBy { it.id }.size <= BrainEdgeLimit)
    for (entry in trash) {
        require(entry.deletedAt >= 0 && entry.lostLinks >= 0 && entry.nodes.any { it.id == entry.id && it.editableMetadata() })
        val keys = entry.nodes.map { it.id }.toSet()
        require(entry.nodes.all { it.id == entry.id || (it.origin == BrainOrigin.SECTION && it.source == entry.id) })
        require(entry.documents.all { it.legacyId == null })
        require(entry.edges.distinctBy { it.id }.size == entry.edges.size &&
            entry.edges.distinctBy { Triple(it.from, it.to, normalizedLabel(it.label)) }.size == entry.edges.size)
        // Validate saved nodes, documents and all links whose endpoints are in the snapshot.
        BrainGraph(entry.nodes, entry.edges.filter { it.from in keys && it.to in keys }, entry.documents).validated()
        for (edge in entry.edges) {
            requireOfficeId(edge.id); requireOfficeId(edge.from); requireOfficeId(edge.to)
            require(edge.from != edge.to && (edge.from in keys || edge.to in keys) && edge.created >= 0 &&
                validBrainLabel(edge.label, 64) && validBrainLabel(edge.evidence, 240))
        }
    }
    (hiddenNodes + hiddenEdges + purgedIds + inactiveNodes).forEach(::requireOfficeId)
    require((purgedKeys + purgedDigests + purgedContentHashes + suppressedRelations + trash.flatMap { it.blockedKeys }).all(::validBrainHash))
}

// ---- 0.8.4.1 · Exclusão lógica da memória ativa (reversível, persistida; nunca apaga origem) ----
internal fun BrainGraph.withActivity(id: String, active: Boolean): BrainGraph {
    require(nodes.any { it.id == id }) { "Item não encontrado." }
    return copy(inactiveNodes = if (active) inactiveNodes - id else inactiveNodes + id).validated()
}

internal fun BrainGraph.withoutInactive(): BrainGraph {
    if (inactiveNodes.isEmpty()) return this
    val kept = nodes.filterNot { it.id in inactiveNodes }
    val ids = kept.map(BrainNode::id).toSet()
    return copy(nodes = kept, edges = edges.filter { it.from in ids && it.to in ids },
        documents = documents.filter { it.nodeId in ids })
}

internal fun removalSummary(eligible: Int, dependents: Int, relations: Int): String = buildList {
    add(if (eligible == 0) "Nenhum item pode ir à lixeira" else plural(eligible, "item vai", "itens vão") + " à lixeira")
    if (dependents > 0) add(plural(dependents, "seção dependente", "seções dependentes"))
    if (relations > 0) add(plural(relations, "relação", "relações"))
}.joinToString(" · ") + "."
