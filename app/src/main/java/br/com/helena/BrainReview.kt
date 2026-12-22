package br.com.helena

import org.json.JSONArray
import org.json.JSONObject

internal const val BrainRevisionLimit = 100
private const val ProposalLimit = 100

internal data class BrainProposal(
    val id: String,
    val source: String,
    val quote: String,
    val from: BrainNode? = null,
    val to: BrainNode? = null,
    val relation: BrainEdge? = null,
    val reason: String = "",
    val topic:String = "", val targetId:String? = null, val analyzer:String = "",
    val links: List<ProposalLink> = emptyList()
) {
    val conflict get() = from != null && to != null
    val title get() = to?.title ?: from?.title ?: relation?.label.orEmpty()
    val removes get() = from != null && to == null
}

/** Vínculo criado somente quando a proposta é aprovada. outgoing = do novo conhecimento para o destino. */
internal data class ProposalLink(val nodeId: String, val label: String, val outgoing: Boolean = true)

internal data class BrainRevision(
    val proposal: BrainProposal,
    val appliedAt: Long,
    val reversedAt: Long? = null
)

internal fun brainNodeJson(node: BrainNode) = JSONObject().put("id", node.id).put("title", node.title)
    .put("body", node.body).put("kind", node.kind.name).put("origin", node.origin.name)
    .put("source", node.source).put("created", node.created).put("updated", node.updated)

internal fun readBrainNode(it: JSONObject) = BrainNode(it.getString("id"), it.getString("title"), it.getString("body"),
    BrainKind.valueOf(it.getString("kind")), BrainOrigin.valueOf(it.getString("origin")),
    it.getString("source"), it.getLong("created"), it.getLong("updated"))

internal fun brainEdgeJson(edge: BrainEdge) = JSONObject().put("id", edge.id).put("from", edge.from)
    .put("to", edge.to).put("label", edge.label).put("evidence", edge.evidence)
    .put("generated", edge.generated).put("created", edge.created)

internal fun readBrainEdge(it: JSONObject) = BrainEdge(it.getString("id"), it.getString("from"), it.getString("to"),
    it.getString("label"), it.getString("evidence"), it.getBoolean("generated"), it.getLong("created"))

internal fun BrainProposal.encode() = JSONObject().put("id", id).put("source", source).put("quote", quote)
    .put("from", from?.let(::brainNodeJson)).put("to", to?.let(::brainNodeJson))
    .put("relation", relation?.let(::brainEdgeJson)).put("reason", reason).put("topic",topic).put("targetId",targetId).put("analyzer",analyzer)
    .apply { if (links.isNotEmpty()) put("links", JSONArray(links.map { JSONObject().put("node", it.nodeId).put("label", it.label).put("out", it.outgoing) })) }

internal fun readBrainProposal(json: JSONObject) = BrainProposal(json.getString("id"), json.getString("source"),
    json.getString("quote"), json.optJSONObject("from")?.let(::readBrainNode),
    json.optJSONObject("to")?.let(::readBrainNode), json.optJSONObject("relation")?.let(::readBrainEdge),
    json.getString("reason"),json.optString("topic",""),json.optString("targetId","").ifBlank { null },json.optString("analyzer",""),
    json.optJSONArray("links")?.let { array -> List(array.length()) { i -> array.getJSONObject(i).let {
        ProposalLink(it.getString("node"), it.getString("label"), it.optBoolean("out", true)) } } }.orEmpty()).checked()

internal fun BrainProposal.containsSecret() = listOf(source, quote, reason, topic, analyzer, from?.body.orEmpty(), to?.body.orEmpty(),
    from?.title.orEmpty(), to?.title.orEmpty(), relation?.evidence.orEmpty(), relation?.label.orEmpty()).any(::containsCredential)

internal fun BrainProposal.checked(): BrainProposal {
    requireOfficeId(id)
    targetId?.let(::requireOfficeId)
    require(topic.length<=140 && analyzer.length<=64)
    require(validBrainLabel(source, 200) && quote.isNotBlank() && quote.length <= BrainBodyLimit && '\u0000' !in quote)
    require(reason.length <= 240 && reason.none(Char::isISOControl))
    require((relation != null) xor (to != null || from != null))
    require(from == null || ((to == null || from.id == to.id) && from.editableMetadata()))
    listOfNotNull(from, to).forEach {
        requireOfficeId(it.id)
        require(it.editableMetadata() && it.kind != BrainKind.DOCUMENT && validBrainLabel(it.title, 140) &&
            validBrainLabel(it.source, 200) && it.body.length <= BrainBodyLimit && '\u0000' !in it.body &&
            it.created >= 0 && it.updated >= it.created)
    }
    relation?.let {
        listOf(it.id, it.from, it.to).forEach(::requireOfficeId)
        require(it.from != it.to && !it.generated && validBrainLabel(it.label, 64) &&
            validBrainLabel(it.evidence, 240) && it.created >= 0)
    }
    require(links.size <= 6 && (links.isEmpty() || to != null))
    links.forEach { requireOfficeId(it.nodeId); require(validBrainLabel(it.label, 64) && it.nodeId != to?.id) }
    require(!containsSecret()) { "Retire a possível credencial antes de criar a proposta." }
    return this
}

internal fun BrainRevision.encode() = JSONObject().put("proposal", proposal.encode()).put("time", appliedAt)
    .put("reversed", reversedAt)
internal fun readBrainRevision(json: JSONObject) = BrainRevision(readBrainProposal(json.getJSONObject("proposal")),
    json.getLong("time"), if (json.isNull("reversed")) null else json.getLong("reversed"))

internal fun readBrainProposals(json: JSONArray): List<BrainProposal> {
    require(json.length() <= ProposalLimit)
    return List(json.length()) { readBrainProposal(json.getJSONObject(it)) }
}

internal fun decideBrain(graph: BrainGraph, proposal: BrainProposal, now: Long): BrainGraph {
    proposal.checked()
    require(!graph.rejectsProposal(proposal)) { "A proposta usa um conhecimento descartado." }
    require(graph.revisions.none { it.proposal.id == proposal.id })
    val after = proposal.to
    val edge = proposal.relation
    val key = after?.id ?: proposal.from?.id
    val current = key?.let { node -> graph.nodes.find { it.id == node } }
    if (proposal.source.startsWith("Markdown ")) require(graph.documents.any { it.nodeId == proposal.source.removePrefix("Markdown ") }) {
        "O original da proposta foi removido."
    }
    if (edge?.label == "menciona") {
        val referenced = graph.nodes.firstOrNull { it.id == edge.to }
        require(referenced != null && brainSearchText(referenced.title) in brainSearchText(proposal.quote)) {
            "O nó mencionado mudou desde a proposta."
        }
    }
    if (proposal.removes) require(graph.edges.none { it.from == key || it.to == key }) {
        "Este nó tem relações. Revise os vínculos antes de excluir."
    }
    require(current == proposal.from) { "O nó mudou desde a proposta. Revise novamente." }
    if (after != null && current == null) require(graph.nodes.none { sameKnowledge(it, after.title, after.body) }) {
        "Um conhecimento equivalente já existe."
    }
    val applied = proposal.copy(to = after?.copy(updated = maxOf(now, after.created)), relation = edge?.copy(created = now))
    if (proposal.removes) {
        val trashed = graph.moveToTrash(setOf(requireNotNull(key)), now)
        return trashed.copy(revisions = (trashed.revisions + BrainRevision(applied, now)).takeLast(BrainRevisionLimit))
            .event("Proposta aprovada", requireNotNull(proposal.from), now).validated()
    }
    val next = graph.copy(nodes = if (key == null) graph.nodes else graph.nodes.filterNot { it.id == key } + listOfNotNull(applied.to),
        edges = if (edge == null) graph.edges else graph.edges + applied.relation!!,
        revisions = (graph.revisions + BrainRevision(applied, now)).takeLast(BrainRevisionLimit))
    val subject = applied.to ?: applied.from ?: next.nodes.firstOrNull { it.id == edge?.from } ?: error("A origem da relação foi removida.")
    return next.event("Proposta aprovada", subject, now).validated()
}

internal fun reverseBrain(graph: BrainGraph, id: String, now: Long): BrainGraph {
    val revision = graph.revisions.single { it.proposal.id == id }
    require(revision.reversedAt == null)
    val change = revision.proposal
    val after = change.to
    val edge = change.relation
    if (after != null) {
        require(graph.nodes.find { it.id == after.id } == after) { "O nó mudou depois da aprovação." }
        require(change.from != null || graph.edges.none { it.from == after.id || it.to == after.id }) {
            "Desvincule as relações novas antes de desfazer a criação."
        }
    }
    if (edge != null) require(graph.edges.find { it.id == edge.id } == edge) { "A relação já foi alterada." }
    if (change.removes) {
        val root = requireNotNull(change.from)
        val item = graph.trash.firstOrNull { it.id == root.id }
        if (item != null) {
            require(item.root == root) { "O conhecimento mudou desde a proposta." }
            return graph.restoreTrash(setOf(item.id), now).graph.copy(revisions = graph.revisions.map {
                if (it.proposal.id == id) it.copy(reversedAt = maxOf(now, it.appliedAt)) else it
            }).validated()
        }
        require(!graph.isDiscarded(root.id) && graph.nodes.none { it.id == root.id }) { "O nó foi recriado ou descartado." }
    }
    require(!graph.rejectsProposal(change)) { "A revisão envolve conhecimento descartado." }
    val subject = after ?: change.from ?: graph.nodes.first { it.id == edge?.from }
    return graph.copy(
        nodes = if (edge != null) graph.nodes else graph.nodes.filterNot { it.id == after?.id } + listOfNotNull(change.from),
        edges = graph.edges.filterNot { it.id == edge?.id },
        revisions = graph.revisions.map { if (it.proposal.id == id) it.copy(reversedAt = now) else it }
    ).event("Proposta desfeita", subject, now).validated()
}

internal fun sameKnowledge(node: BrainNode, title: String, body: String) =
    brainSearchText(node.title) == brainSearchText(title) && brainSearchText(node.body) == brainSearchText(body)

internal fun relatedBrainNodes(graph: BrainGraph, text: String, project: String? = null): List<BrainNode> {
    val terms = brainSearchText(text).split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }.distinct().take(35)
    val direct = project?.let { id -> graph.edges.filter { it.from == id || it.to == id }
        .flatMap { listOf(it.from, it.to) }.toSet() + id }.orEmpty()
    return graph.nodes.mapNotNull { node ->
        val title = brainSearchText(node.title)
        val words = terms.count { it in title }
        val score = words * 2 + if (node.id in direct) 1 else 0
        if (score > 0) node to score else null
    }.sortedByDescending { it.second }.take(6).map { it.first }
}

private val matchBody = Regex("^(.+?):\\s+(.{8,})$")
internal fun brainDocumentParts(text: String, size: Int = 1300): Sequence<String> = sequence {
    require(size >= 64)
    var start = 0
    while (start < text.length) {
        val bound = (start + size).coerceAtMost(text.length)
        val splitAt = if (bound == text.length) -1 else text.lastIndexOf('\n', bound - 1)
        var end = if (splitAt > start + size / 2) splitAt + 1 else bound
        if (end < text.length && text[end].isLowSurrogate()) end--
        yield(text.substring(start, end))
        start = end
    }
}

internal fun brainFact(graph: BrainGraph, title: String, quote: String, kind: BrainKind, source: String, now: Long): BrainProposal? {
    val cleaned = title.filterNot(Char::isISOControl).trim().take(140)
    if (cleaned.isBlank() || kind == BrainKind.DOCUMENT || containsCredential(quote)) return null
    val old = graph.nodes.filter { brainSearchText(it.title) == brainSearchText(cleaned) }
    if (old.any { sameKnowledge(it, cleaned, quote) }) return null
    if (old.size > 1 || old.any { !it.editableMetadata() || it.kind == BrainKind.DOCUMENT }) return null
    val previous = old.singleOrNull()
    val next = BrainNode(previous?.id ?: brainId("fact:${brainSearchText(cleaned)}"), cleaned,
        quote.trim(), previous?.kind ?: kind, previous?.origin ?: BrainOrigin.USER, source, previous?.created ?: now, maxOf(now, previous?.created ?: now))

    val key = brainId("suggest:${next.id}:${brainDigest(quote.toByteArray())}:$source")
    return BrainProposal(key, source, quote, previous, next,
        reason = if (previous == null) "Trecho encontrado na fonte" else "Mesmo título com conteúdo diferente").checked().takeUnless(graph::rejectsProposal)
}

internal fun documentCandidates(graph: BrainGraph, doc: BrainDocument, chunk: String, now: Long): List<BrainProposal> =
    chunk.lineSequence().mapNotNull { line ->
        val clean = line.trim().removePrefix("- ").trim()
        val match = matchBody.matchEntire(clean) ?: return@mapNotNull null
        val key = match.groupValues[1]
        val actual = key.substringAfter(" — ", "")
        val kind = when (brainSearchText(key.substringBefore(" — "))) {
            "ferramenta" -> BrainKind.TOOL
            "funcionario" -> BrainKind.EMPLOYEE
            "projeto" -> BrainKind.PROJECT
            "entidade", "pessoa" -> BrainKind.PERSON
            "decisao" -> BrainKind.DECISION
            "pendencia", "tarefa" -> BrainKind.TASK
            "objetivo" -> BrainKind.GOAL
            "tecnologia" -> BrainKind.TECHNOLOGY
            "conceito" -> BrainKind.CONCEPT
            "documento", "arquivo", "fonte" -> BrainKind.REFERENCE
            "estado", "situacao", "status" -> BrainKind.STATE
            "resultado" -> semanticKind(clean,BrainKind.STATE)
            "conhecimento" -> BrainKind.KNOWLEDGE
            else -> return@mapNotNull null
        }
        val title = actual.ifBlank { match.groupValues[2].take(100) }
        brainFact(graph, title, clean.take(900), kind, "Markdown ${doc.nodeId}", now)
    }.take(16).toList()

internal fun parseBrainModel(graph: BrainGraph, doc: BrainDocument, chunk: String, candidates: List<BrainNode>,
    raw: String, now: Long): List<BrainProposal> {
    require(raw.length <= 8000)
    val trimmed = raw.trim()
    require(trimmed.startsWith("[") && trimmed.endsWith("]"))
    val items = strictJsonObject("{\"items\":$trimmed}").getJSONArray("items")
    require(items.length() <= 4)
    val source = "Markdown ${doc.nodeId}"
    return List(items.length()) { position ->
        val item = items.getJSONObject(position)
        require(item.keys().asSequence().all { it in setOf("trecho", "titulo", "categoria", "relacionar") })
        val requested = requireNotNull(item.get("trecho") as? String).trim()
        require(requested.length in 12..400) { "A citação precisa ter entre 12 e 400 caracteres." }
        val quote = literalBrainQuote(chunk, requested)
            ?: throw IllegalArgumentException("O trecho citado não existe na fonte da seção atual.")
        val title = requireNotNull(item.get("titulo") as? String).trim()
        val normalizedTitle = brainSearchText(title)
        require(title.length in 3..100 && normalizedTitle.isNotBlank() &&
            (normalizedTitle in brainSearchText(quote.replace("**", "").replace("__", "")) ||
                normalizedTitle in brainSearchText(quote))) { "O título precisa aparecer no trecho citado." }
        val label = requireNotNull(item.get("categoria") as? String).trim()
        val kind = requireNotNull(BrainKind.entries.singleOrNull {
            it.name.equals(label, ignoreCase = true) || brainSearchText(it.title) == brainSearchText(label)
        })
        require(kind in setOf(BrainKind.PROJECT, BrainKind.PERSON, BrainKind.KNOWLEDGE, BrainKind.TECHNOLOGY,
            BrainKind.CONCEPT, BrainKind.DECISION, BrainKind.GOAL, BrainKind.TASK, BrainKind.RESULT, BrainKind.EMPLOYEE, BrainKind.TOOL, BrainKind.STATE, BrainKind.REFERENCE))
        val fact = brainFact(graph, title, quote, kind, source, now)
        val rawReference = item.opt("relacionar")
        val reference = when (rawReference) {
            null, JSONObject.NULL -> null
            is String -> rawReference.trim().takeIf(String::isNotBlank)?.let { requireNotNull(it.toIntOrNull()) }
            is Number -> rawReference.toInt().also { require(it.toDouble() == rawReference.toDouble()) }
            else -> throw IllegalArgumentException("A referência não é um índice do contexto.")
        }
        val target = reference?.let { requireNotNull(candidates.getOrNull(it - 1)) }
        val relation = target?.takeIf {
            brainSearchText(it.title).length >= 3 && brainSearchText(it.title) in brainSearchText(quote)
        }?.let { candidate ->
            val id = brainId("cite:${doc.nodeId}:${candidate.id}")
            val edge = BrainEdge(id, doc.nodeId, candidate.id, "menciona", quote.replace(Regex("\\s+"), " ").take(240), false, now)
            if (graph.edges.any { it.id == edge.id || (it.from == edge.from && it.to == edge.to && it.label == edge.label) }) null
            else BrainProposal(id, source, quote, relation = edge, reason = "O trecho cita o nó existente").checked()
        }
        listOfNotNull(fact, relation)
    }.flatten().distinctBy(BrainProposal::id)
}

internal data class MemoryIntent(val verb: String, val detail: String)
internal fun memoryIntent(text: String): MemoryIntent? {
    val match = Regex("^(?:Helena[,! ]+)?(memorize|guarde|registre|relacione|atualize|marque|esqueça|exclua|remova|encontre|busque|essa informação não é mais válida)\\b\\s*[:;,]?\\s*(.*)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).matchEntire(text.trim()) ?: return null
    val verb = brainSearchText(match.groupValues[1])
    val detail = match.groupValues[2].trim()
    val target = brainSearchText(detail)
    val relevant = when (verb) {
        "encontre", "busque" -> "contradic" in target || "na memoria" in target
        "esqueca", "exclua", "remova" -> target.contains("da memoria")
        "guarde", "registre", "relacione", "atualize", "marque" ->
            listOf("memoria", "decisao", "planejamento", "ideia", "projeto", "conhecimento", "informacao", "invalido").any(target::contains)
        else -> true
    }
    return if (relevant) MemoryIntent(verb, detail) else null
}

internal fun conversationCandidates(graph: BrainGraph, intent: MemoryIntent, previous: String?, now: Long): List<BrainProposal> {
    val source = "Conversa com Helena"
    val detail = intent.detail
    val payload = detail.substringAfter(':', "").trim().ifEmpty { detail }
    val normalized = brainSearchText(payload.trimEnd('.', '!', '?'))
    val exact = graph.nodes.filter { brainSearchText(it.title) == normalized }
    val referred = previous?.trim()?.trimEnd('.', '!', '?')?.let { text ->
        graph.nodes.singleOrNull {
            brainSearchText(it.title) == brainSearchText(text) ||
                brainSearchText(it.body.trimEnd('.', '!', '?')) == brainSearchText(text)
        }
    }
    return when (intent.verb) {
        "encontre", "busque" -> emptyList()
        "relacione" -> {
            val pair = Regex("^(.+?)\\s+(?:ao projeto|à|ao|com)\\s+(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(detail.removePrefix("a ideia ")) ?: return emptyList()
            fun find(title: String) = graph.nodes.singleOrNull { brainSearchText(it.title) == brainSearchText(title.trim(' ', '"', '.', '“', '”')) }
            val from = if (brainSearchText(pair.groupValues[1]) in setOf("essa ideia", "essa informacao", "isso")) referred
                else find(pair.groupValues[1])
            if (from == null) return emptyList()
            val to = find(pair.groupValues[2]) ?: return emptyList()
            if (from.id == to.id || graph.edges.any { it.from == from.id && it.to == to.id && it.label == "relaciona-se a" }) return emptyList()
            val id = brainId("chat-link:${from.id}:${to.id}")
            listOf(BrainProposal(id, source, detail.take(900), relation = BrainEdge(id, from.id, to.id,
                "relaciona-se a", detail.replace(Regex("\\s+"), " ").take(240), false, now),
                reason = "Vínculo solicitado na conversa").checked())
        }
        "esqueca", "exclua", "remova" -> {
            val title = detail.replace(Regex("\\s+da mem[oó]ria[.!?]?$", RegexOption.IGNORE_CASE), "").trim()
            val target = graph.nodes.singleOrNull { brainSearchText(it.title) == brainSearchText(title) }
            if (target == null || target.kind == BrainKind.DOCUMENT || !target.editableMetadata() ||
                graph.edges.any { it.from == target.id || it.to == target.id }) return emptyList()
            val id = brainId("chat-remove:${target.id}:${target.updated}")
            listOf(BrainProposal(id, source, detail.take(900), from = target, reason = "Exclusão solicitada na conversa").checked())
        }
        "atualize", "marque", "essa informacao nao e mais valida" -> {
            val title = detail.substringBefore(':').trim()
            val target = if (intent.verb == "essa informacao nao e mais valida") exact.singleOrNull() ?: referred
                else graph.nodes.singleOrNull { brainSearchText(it.title) == brainSearchText(title) }
            if (target == null || target.kind == BrainKind.DOCUMENT || !target.editableMetadata()) return emptyList()
            val value = if (intent.verb == "atualize") detail.substringAfter(':', "").trim().take(4000)
                else ("Informação marcada como desatualizada.\n\n" + target.body).take(BrainBodyLimit)
            if (value.isBlank() || target.body == value) return emptyList()
            listOf(BrainProposal(brainId("chat-update:${target.id}:$value"), source, detail.take(900),
                target, target.copy(body = value, source = source, updated = maxOf(now, target.created)),
                reason = "Alteração solicitada na conversa").checked())
        }
        else -> {
            val content = if ((detail.isBlank() || normalized in setOf("essa decisao", "isso", "essa ideia", "essa informacao")) &&
                previous != null) previous.trim().take(950) else payload.trim().take(950)
            if (content.length < 8 || brainSearchText(content) in setOf("essa decisao", "isso", "essa ideia", "essa informacao"))
                return emptyList()
            val title = content.substringBefore('\n').substringBefore(". ").take(88)
            listOfNotNull(brainFact(graph, title, content, if ("decisao" in brainSearchText(detail)) BrainKind.DECISION
                else BrainKind.KNOWLEDGE, source, now))
        }
    }
}

internal data class BrainContextPermission(val projectId: String, val employeeId: String, val nodeIds: Set<String>) {
    init {
        requireOfficeId(projectId)
        requireOfficeId(employeeId)
        require(nodeIds.size <= 6)
        nodeIds.forEach(::requireOfficeId)
    }
    fun authorized(graph: BrainGraph, query: String): List<BrainNode> =
        relatedBrainNodes(graph, query, projectId).filter { it.id in nodeIds }
}


internal fun literalBrainQuote(source: String, quote: String): String? {
    if (quote in source) return quote
    val words = quote.split(Regex("""\s+""")).filter(String::isNotBlank)
    if (words.isEmpty()) return null
    val pattern = words.joinToString("""\s+""") { Regex.escape(it) }
    Regex(pattern).find(source)?.value?.takeIf { it.length <= 400 }?.let { return it }
    // Match only paired emphasis in the source. Always retain the original span.
    val delimiters = Regex("""(\*\*|__)([^\n]+?)\1""").findAll(source).flatMap {
        sequenceOf(it.range.first, it.range.first + 1, it.range.last - 1, it.range.last)
    }.toSet()
    val offsets = source.indices.filterNot { it in delimiters }
    val plain = buildString { offsets.forEach { append(source[it]) } }
    val hit = Regex(pattern).find(plain) ?: return null
    return source.substring(offsets[hit.range.first], offsets[hit.range.last] + 1).takeIf { it.length <= 400 }
}

internal data class BrainBatch(val proposals: List<BrainProposal>, val rejected: Int, val duplicates: Int = 0)

internal fun parseBrainBatch(graph: BrainGraph, doc: BrainDocument, source: String,
    candidates: List<BrainNode>, answer: String, now: Long): BrainBatch {
    val clean = answer.trim().removePrefix("\uFEFF").trim()
    val fence = Regex("""^```(?:json)?\s*([\s\S]*?)\s*```$""", RegexOption.IGNORE_CASE)
    val body = fence.matchEntire(clean)?.groupValues?.get(1) ?: clean
    require(body.length <= 12_000) { "A análise retornou JSON acima do limite da seção." }
    val array = try { strictJsonObject("{\"items\":$body}").getJSONArray("items") }
        catch (_: Exception) { throw IllegalArgumentException("A seção retornou JSON inválido. Retome para tentar novamente.") }
    var rejected = (array.length() - 8).coerceAtLeast(0)
    var existing = 0
    val proposals = (0 until minOf(array.length(), 8)).flatMap { index ->
        try { parseBrainModel(graph, doc, source, candidates, "[${array.getJSONObject(index)}]", now).also { if (it.isEmpty()) existing++ } }
        catch (_: IllegalArgumentException) { rejected++; emptyList() }
        catch (_: org.json.JSONException) { rejected++; emptyList() }
    }

    val unique = proposals.distinctBy(BrainProposal::id)
    return BrainBatch(unique, rejected, existing + proposals.size - unique.size)
}
