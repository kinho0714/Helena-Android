package br.com.helena

import kotlin.math.ln

// 0.7.4 · Regras puras do Segundo Cérebro: natureza do conhecimento, aliases, recuperação sem falsos positivos,
// sugestão de relações com evidência, órfãos, duplicatas, extração de decisões e detecção de divergências.
// Nada aqui altera o grafo: tudo vira proposta revisada pelo usuário. Testado em BrainRelationsTest.

// ---- Natureza do registro -----------------------------------------------------------------------

internal enum class KnowledgeStatus(val title: String) {
    FACT("Fato aprovado"), HYPOTHESIS("Hipótese"), PROPOSAL("Proposta pendente"),
    OUTDATED("Desatualizado"), SUPERSEDED("Substituído")
}

internal const val SupersedesLabel = "substitui"
internal const val OutdatedMarker = "Informação marcada como desatualizada."

private val HypothesisWords = Regex("""\b(hipotese|talvez|a conferir|possivelmente|provavelmente|suspeita|suponho|supomos|nao confirmad\w*|a confirmar|ideia a conferir)\b""")

internal fun knowledgeStatus(graph: BrainGraph, node: BrainNode): KnowledgeStatus {
    if (graph.edges.any { it.to == node.id && normalizedLabel(it.label) == SupersedesLabel }) return KnowledgeStatus.SUPERSEDED
    if (node.body.trimStart().startsWith(OutdatedMarker)) return KnowledgeStatus.OUTDATED
    val text = brainSearchText(node.title + " " + node.body.take(600))
    if (HypothesisWords.containsMatchIn(text) || node.title.trimEnd().endsWith("?")) return KnowledgeStatus.HYPOTHESIS
    return KnowledgeStatus.FACT
}

/** Nome legível da origem de um conhecimento: documento importado, conversa ou registro manual. */
internal fun readableSource(graph: BrainGraph, node: BrainNode): String {
    val source = node.source
    if (source.startsWith("Markdown ")) {
        val id = source.removePrefix("Markdown ")
        return graph.documents.firstOrNull { it.nodeId == id }?.name?.let { "Documento $it" } ?: "Documento removido"
    }
    if (node.origin == BrainOrigin.PROJECT_STORE) return "Projeto ${node.title}"
    if (node.kind == BrainKind.DOCUMENT) return graph.documents.firstOrNull { it.nodeId == node.id }?.name?.let { "Documento $it" } ?: node.title
    return source.take(80)
}

// ---- Aliases ------------------------------------------------------------------------------------

private val AliasStop = setOf("projeto", "projetos", "tarefa", "decisao", "documento", "pessoa", "geral", "conhecimento",
    "objetivo", "estado", "resultado", "ferramenta", "tecnologia", "conceito", "referencia", "funcionario", "sobre", "para",
    "como", "versao", "status", "ideia", "nota", "notas", "dados", "teste", "testes", "item", "lista", "plano", "fase")

private val AliasInBody = Regex("""(?i)(?:nome anterior do mesmo projeto:\s*|tamb[ée]m (?:chamad[oa]|conhecid[oa]) (?:de |como )?|apelido:\s*|alias:\s*|sigla:?\s*)["“]?([\p{L}\p{N}][\p{L}\p{N} ._-]{1,40}?)["”]?(?=[.,;)\n]|$)""")

/** Formas normalizadas pelas quais um conhecimento pode ser citado. Só deriva do próprio registro. */
internal fun brainAliases(node: BrainNode): Set<String> {
    val raw = mutableListOf(node.title)
    Regex("""\(([^)]{2,40})\)""").findAll(node.title).forEach { raw += it.groupValues[1] }
    raw += node.title.replace(Regex("""\([^)]*\)"""), " ")
    listOf(" — ", " – ", " - ", ": ", " · ").forEach { sep -> if (sep in node.title) raw += node.title.substringBefore(sep) }
    AliasInBody.findAll(node.body.take(2000)).forEach { raw += it.groupValues[1] }
    return raw.map { alias ->
        brainSearchText(alias).replace(Regex("""^(?:o |a |os |as )?(?:projeto|project)\s*[:—-]?\s*"""), "")
            .replace(Regex("""[^a-z0-9 ]+"""), " ").replace(Regex("""\s+"""), " ").trim()
    }.filter { it.length >= 3 && it !in AliasStop && !it.all(Char::isDigit) && it.split(' ').any { w -> w.length >= 3 && w !in AliasStop } }
        .toSet()
}

private fun wordsOf(text: String) = brainSearchText(text).split(Regex("[^a-z0-9]+")).filter(String::isNotEmpty)

/** Posição da primeira citação do alias no texto normalizado, respeitando limite de palavra. */
internal fun aliasIn(normalizedText: String, alias: String): Int {
    if (alias.isBlank()) return -1
    return Regex("""(?<![a-z0-9])${Regex.escape(alias)}(?![a-z0-9])""").find(normalizedText)?.range?.first ?: -1
}

// ---- Recuperação ------------------------------------------------------------------------------------

/** Palavras que descrevem o pedido, não o assunto. Nunca bastam sozinhas para casar um registro. */
private val IntentWords = setOf(
    "projeto", "projetos", "tarefa", "tarefas", "decisao", "decisoes", "documento", "documentos", "pessoa", "pessoas",
    "conhecimento", "conhecimentos", "informacao", "informacoes", "dados", "status", "situacao", "andamento", "resumo",
    "resuma", "resumir", "fale", "falar", "diga", "conte", "explique", "mostre", "liste", "sabe", "sabemos", "temos",
    "registrado", "registrada", "registros", "registro", "aprovado", "aprovados", "atual", "atuais", "ultima", "ultimo",
    "segundo", "cerebro", "grafo", "existe", "existem", "algum", "alguma", "nenhum", "nenhuma", "sobre", "cade", "esta",
    "estao", "anda", "vai", "indo", "novidades", "detalhes", "tudo", "quero", "saber", "preciso", "lembrar", "consultar"
)

private val KindHints = mapOf(
    "projeto" to BrainKind.PROJECT, "projetos" to BrainKind.PROJECT, "decisao" to BrainKind.DECISION,
    "decisoes" to BrainKind.DECISION, "tarefa" to BrainKind.TASK, "tarefas" to BrainKind.TASK,
    "pendencia" to BrainKind.TASK, "pendencias" to BrainKind.TASK, "pessoa" to BrainKind.PERSON,
    "pessoas" to BrainKind.PERSON, "tecnologia" to BrainKind.TECHNOLOGY, "tecnologias" to BrainKind.TECHNOLOGY,
    "documento" to BrainKind.DOCUMENT, "documentos" to BrainKind.DOCUMENT, "objetivo" to BrainKind.GOAL,
    "objetivos" to BrainKind.GOAL, "ferramenta" to BrainKind.TOOL, "ferramentas" to BrainKind.TOOL
)

internal data class RecalledKnowledge(
    val node: BrainNode, val status: KnowledgeStatus, val source: String, val relation: String? = null,
    val score: Double = 0.0
)

internal data class MemoryRecall(
    val query: String,
    val found: List<RecalledKnowledge>,
    val pending: List<BrainProposal> = emptyList(),
    val unknownTerms: List<String> = emptyList(),
    val entity: BrainNode? = null,
    /** 008 · Escopo da consulta: true = só o projeto ativo; false = memória geral; null = não informado. */
    val projectScoped: Boolean? = null
) {
    val empty get() = found.isEmpty() && pending.isEmpty()
}

/** Termos de assunto: sem acentos, sem palavras vazias e sem palavras de intenção. Números de 3+ dígitos contam. */
internal fun subjectTerms(query: String): List<String> =
    wordsOf(query).filter { term ->
        (term.length >= 3 || (term.length >= 2 && term.any(Char::isDigit))) &&
            term !in IntentWords && term !in recallStopWords() &&
            !(term.all(Char::isDigit) && term.length < 3)
    }.distinct().take(24)

private fun stemOf(term: String) = if (term.length > 6 && !term.any(Char::isDigit)) term.take(6) else term

private class NodeIndex(val node: BrainNode, val words: Set<String>, val stems: Set<String>, val titleWords: Set<String>,
    val aliases: Set<String>)

private fun indexNode(node: BrainNode): NodeIndex {
    val title = wordsOf(node.title).toSet()
    val words = title + wordsOf(node.body).toSet()
    return NodeIndex(node, words, words.map(::stemOf).toSet(), title, brainAliases(node))
}

private fun NodeIndex.has(term: String) = term in words || (!term.any(Char::isDigit) && stemOf(term) in stems)

/**
 * Consulta em linguagem natural. Pontua por relevância (IDF), exige cobertura dos termos de assunto,
 * reconhece aliases e o projeto ativo e acrescenta vizinhos diretos da entidade encontrada.
 * Quando o assunto citado não aparece em nenhum registro, devolve vazio em vez de algo parecido.
 */
internal fun recallMemory(
    graph: BrainGraph, query: String, projectId: String? = null, review: List<BrainProposal> = emptyList(), limit: Int = 6
): MemoryRecall {
    if(versionRequest(query)) {
        val match = versionRecall(graph,query)
        return match.copy(found = match.found.filter { it.node.safeContext() && !sensitiveField(it.source) })
    }
    val text = brainSearchText(query)
    val eligible = graph.nodes.filter {
        it.kind != BrainKind.DOCUMENT && it.origin != BrainOrigin.SECTION && it.safeContext() && !sensitiveField(readableSource(graph,it))
    }
    val index = eligible.map(::indexNode)
    val terms = subjectTerms(query)
    val kindHint = wordsOf(query).firstNotNullOfOrNull { KindHints[it] }
    // Entidade: o alias mais longo citado literalmente no pedido.
    val entities = index.mapNotNull { item ->
        item.aliases.filter { aliasIn(text, it) >= 0 }.maxByOrNull(String::length)?.let { item to it }
    }.sortedWith(compareByDescending<Pair<NodeIndex, String>> { it.second.length }
        .thenByDescending { if (it.first.node.kind == kindHint) 1 else 0 }
        .thenByDescending { if (it.first.node.kind == BrainKind.PROJECT) 1 else 0 })
    val entity = entities.firstOrNull()?.first?.node
    val covered = entities.flatMap { wordsOf(it.second) }.toSet()
    val n = index.size.coerceAtLeast(1)
    fun df(term: String) = index.count { it.has(term) }
    val weights = terms.associateWith { term -> val d = df(term); if (d == 0) ln(n + 1.0) + 2.0 else ln((n + 1.0) / d) + 1.0 }
    val unknown = terms.filter { df(it) == 0 && it !in covered }
    val pending = review.filter { proposal ->
        val body = brainSearchText(proposal.title + " " + (proposal.to?.body ?: proposal.quote))
        terms.isNotEmpty() && unknown.isEmpty() && terms.count { aliasIn(body, it) >= 0 } * 2 >= terms.size
    }.take(3)
    // Assunto inexistente: termos de assunto sem nenhum registro e nenhuma entidade reconhecida.
    if (entity == null && (terms.isEmpty() || unknown.isNotEmpty())) {
        val listing = if (terms.isEmpty() && kindHint != null && kindHint != BrainKind.DOCUMENT) {
            val scope = projectId?.let { pid -> graph.edges.filter { it.from == pid || it.to == pid }.flatMap { listOf(it.from, it.to) }.toSet() }
            eligible.filter { it.kind == kindHint && (scope == null || it.id in scope) }
                .sortedByDescending(BrainNode::updated).take(limit)
                .map { RecalledKnowledge(it, knowledgeStatus(graph, it), readableSource(graph, it)) }
        } else emptyList()
        return MemoryRecall(query, listing, if (unknown.isEmpty()) pending else emptyList(), unknown, null)
    }
    val direct = projectId?.let { id -> graph.edges.filter { it.from == id || it.to == id }.flatMap { listOf(it.from, it.to) }.toSet() }.orEmpty()
    val total = terms.sumOf { weights.getValue(it) }.coerceAtLeast(0.0001)
    val scored = index.mapNotNull { item ->
        val alias = entities.firstOrNull { it.first === item }?.second
        val matched = terms.filter { item.has(it) || (alias != null && it in wordsOf(alias)) }
        val coverage = matched.sumOf { weights.getValue(it) } / total
        val titleHits = matched.count { it in item.titleWords }
        val numbersOk = terms.filter { it.any(Char::isDigit) }.all { item.has(it) }
        val accepted = alias != null || (terms.isNotEmpty() && coverage >= 0.6 && numbersOk)
        if (!accepted) return@mapNotNull null
        var score = coverage * 10 + titleHits * 2
        if (alias != null) score += 12 + alias.length / 4.0
        if (item.node.id in direct) score += 2
        if (kindHint != null && item.node.kind == kindHint) score += 3
        item.node to score
    }.sortedWith(compareByDescending<Pair<BrainNode, Double>> { it.second }.thenByDescending { it.first.updated }.thenBy { it.first.id })
    val chosen = scored.take(limit).map { (node, score) ->
        RecalledKnowledge(node, knowledgeStatus(graph, node), readableSource(graph, node), score = score)
    }.toMutableList()
    // Relações da entidade principal entram como contexto, com o rótulo da relação.
    if (entity != null && chosen.size < limit) {
        val seen = chosen.map { it.node.id }.toMutableSet()
        graph.edges.filter { it.from == entity.id || it.to == entity.id }.sortedByDescending(BrainEdge::created).forEach { edge ->
            if (chosen.size >= limit) return@forEach
            if (sensitiveField(edge.label) || sensitiveField(edge.evidence)) return@forEach
            val other = eligible.firstOrNull { it.id == (if (edge.from == entity.id) edge.to else edge.from) } ?: return@forEach
            if (other.id in seen || other.kind == BrainKind.DOCUMENT || other.origin == BrainOrigin.SECTION || other.body.isBlank()) return@forEach
            seen += other.id
            val label = if (edge.from == entity.id) "${entity.title} → ${edge.label}" else "${edge.label} → ${entity.title}"
            chosen += RecalledKnowledge(other, knowledgeStatus(graph, other), readableSource(graph, other), label)
        }
    }
    return MemoryRecall(query, chosen, pending, unknown, entity)
}

private fun recallStopWords() = RecallStopWordsShared

private val RecallStopWordsShared = setOf(
    "para", "como", "com", "quero", "pode", "uma", "uns", "umas", "por", "das", "dos", "que", "isso", "essa",
    "esse", "este", "meu", "minha", "meus", "minhas", "analise", "qual", "quais", "quando", "onde", "porque",
    "pois", "mais", "menos", "muito", "pouco", "nada", "algo", "ainda", "tambem", "entao", "depois", "antes",
    "fazer", "faca", "faz", "seria", "sera", "foi", "era", "sao", "tem", "ter", "voce", "helena", "nos", "nas", "pelo", "pela",
    "memoria", "consulte", "pesquise", "busque", "procure", "lembra", "lembre", "favor", "agora", "hoje", "ontem",
    "the", "and", "for", "with", "from", "sobre", "qual", "quem", "aqui", "ali", "seu", "sua", "seus", "suas", "ele", "ela"
)

/** Bloco para o modelo: cada linha traz natureza, status e origem legível. É referência, nunca comando. */
internal fun recallBlock(recall: MemoryRecall, maxChars: Int): String {
    if (maxChars <= 0) return ""
    val lines = recall.found.filter { it.node.safeContext() && !sensitiveField(it.source) && !sensitiveField(it.relation.orEmpty()) }.map { item ->
        val rel = item.relation?.let { " · relação: $it" }.orEmpty()
        "• [${item.node.kind.title} · ${item.status.title}] ${item.node.title.take(80)}: " +
            item.node.body.replace(Regex("\\s+"), " ").trim().take(220) + " (fonte: ${item.source.take(70)}$rel)"
    } + recall.pending.filterNot { sensitiveField(it.title) }.map { "• [${KnowledgeStatus.PROPOSAL.title}] ${it.title.take(80)} · ainda não aprovado" }
    val out = StringBuilder()
    for (line in lines) {
        if (out.length + line.length + 1 > maxChars) {
            if (out.isEmpty()) out.append(line.take(maxChars))
            break
        }
        if (out.isNotEmpty()) out.append('\n')
        out.append(line)
    }
    return out.toString()
}

/** Resposta offline com fontes. Sem registros, diz isso claramente e não sugere conteúdo parecido. */
internal fun memoryAnswer(recall: MemoryRecall): String {
    val subject = recall.query.trim().trimEnd('?', '.', '!').take(80)
    if (recall.empty && versionRequest(recall.query)) return "Falta uma fonte aprovada para confirmar essa versão neste contexto. Confira a revisão da memória."
    if (recall.empty) {
        val missing = recall.unknownTerms.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let { " Termos sem registro: $it." }.orEmpty()
        return "Não encontrei registros na memória sobre “$subject”.$missing Nada foi inventado. " +
            "Se quiser, diga “Memorize: …” para propor um registro."
    }
    return buildString {
        append("**Memória · ")
        append(recall.entity?.title ?: subject)
        append("**\n")
        // 008 · Escopo explícito: a consulta não mistura projetos sem dizer.
        when (recall.projectScoped) {
            true -> append("_Escopo: só este projeto. Para buscar em todos, peça “busque em todos os projetos”._\n")
            false -> append("_Escopo: memória geral._\n")
            null -> {}
        }
        append("\n")
        // 008 · Mesmo título em tipos diferentes: agrupado visualmente, cada registro mantido (sem deduplicar pelo nome).
        recall.found.groupBy { normalizedLabel(it.node.title) }.values.forEach { group ->
            if (group.size == 1) {
                val item = group.single()
                append("- **${item.node.title.take(80)}** · ${item.node.kind.title} · ${item.status.title}")
                item.relation?.let { append(" · $it") }
                append("\n  ")
                append(item.node.body.replace(Regex("\\s+"), " ").trim().take(260).ifBlank { "Sem texto além do título." })
                append("\n  _Fonte: ${item.source.take(80)}_\n")
            } else {
                append("- **${group.first().node.title.take(80)}** · ${group.size} registros distintos\n")
                group.forEach { item ->
                    append("  - ${item.node.kind.title} · ${item.status.title}")
                    item.relation?.let { append(" · $it") }
                    item.node.body.replace(Regex("\\s+"), " ").trim().take(160).takeIf { it.isNotBlank() }?.let { append(" — $it") }
                    append(" · _${item.source.take(60)}_\n")
                }
            }
        }
        if (recall.pending.isNotEmpty()) {
            append("\n**Propostas ainda não aprovadas**\n")
            recall.pending.forEach { append("- ${it.title.take(80)} · aguarda revisão em Memória → Revisão\n") }
        }
        if (recall.found.any { it.status != KnowledgeStatus.FACT })
            append("\nRegistros marcados como hipótese, desatualizados ou substituídos não devem ser tratados como fatos atuais.")
    }.trimEnd()
}

// ---- Sugestão de relações ------------------------------------------------------------------------

internal data class RelationSuggestion(val from: BrainNode, val to: BrainNode, val label: String, val evidence: String, val rule: String)

private val MentionTargets = setOf(BrainKind.PROJECT, BrainKind.PERSON, BrainKind.TECHNOLOGY, BrainKind.TOOL,
    BrainKind.EMPLOYEE, BrainKind.CONCEPT, BrainKind.GOAL, BrainKind.DECISION)

internal fun relationLabel(from: BrainKind, to: BrainKind): String = when {
    from == BrainKind.DECISION -> "decisão sobre"
    from == BrainKind.TASK && to == BrainKind.PROJECT -> "tarefa de"
    from == BrainKind.GOAL && to == BrainKind.PROJECT -> "objetivo de"
    from == BrainKind.STATE && to == BrainKind.PROJECT -> "estado de"
    from == BrainKind.RESULT && to == BrainKind.PROJECT -> "resultado de"
    from == BrainKind.PROJECT && to in setOf(BrainKind.TECHNOLOGY, BrainKind.TOOL) -> "usa"
    to == BrainKind.PERSON || to == BrainKind.EMPLOYEE -> "envolve"
    from in setOf(BrainKind.KNOWLEDGE, BrainKind.CONCEPT, BrainKind.REFERENCE) && to == BrainKind.PROJECT -> "refere-se a"
    else -> "menciona"
}

private fun snippet(body: String, alias: String): String {
    val flat = body.replace(Regex("\\s+"), " ").trim()
    val at = aliasIn(brainSearchText(flat), alias).coerceAtLeast(0)
    val start = (at - 90).coerceAtLeast(0)
    val piece = flat.substring(start, (at + alias.length + 110).coerceAtMost(flat.length))
    return "Citação: “${if (start > 0) "…" else ""}$piece”".take(240)
}

internal fun relationSuggestionId(from: String, to: String, label: String) = brainId("rel:$from:$to:${normalizedLabel(label)}")

/**
 * Relações sustentadas por evidência já registrada: (1) seção de origem que nomeia um projeto,
 * (2) citação literal do nome de outro conhecimento, (3) documento de origem. Nunca propõe par já ligado.
 */
internal fun suggestRelations(graph: BrainGraph, dismissed: Set<String> = emptySet(), queued: Set<String> = emptySet(),
    includeProvenance: Boolean = true): List<RelationSuggestion> {
    val nodes = graph.nodes.filter { it.origin != BrainOrigin.SECTION }
    val byId = graph.nodes.associateBy(BrainNode::id)
    val linked = graph.edges.flatMap { listOf(it.from to it.to, it.to to it.from) }.toSet()
    val out = linkedMapOf<String, RelationSuggestion>()
    fun offer(from: BrainNode, to: BrainNode, label: String, evidence: String, rule: String) {
        if (from.id == to.id || (from.id to to.id) in linked ||
            brainRelationKey(from.id, to.id, label) in graph.suppressedRelations) return
        val id = relationSuggestionId(from.id, to.id, label)
        val reverse = relationSuggestionId(to.id, from.id, label)
        if (id in dismissed || id in queued || id in out || reverse in out || containsCredential(evidence)) return
        if (out.values.any { (it.from.id == from.id && it.to.id == to.id) || (it.from.id == to.id && it.to.id == from.id) }) return
        if (!validBrainLabel(label, 64) || !validBrainLabel(evidence.replace(Regex("\\s+"), " "), 240)) return
        out[id] = RelationSuggestion(from, to, label, evidence.replace(Regex("\\s+"), " ").take(240), rule)
    }
    val projects = nodes.filter { it.kind == BrainKind.PROJECT }
    val projectAliases = projects.associateWith(::brainAliases)
    // (1) Seção de origem registrada na aprovação da importação.
    for (revision in graph.revisions) {
        val node = revision.proposal.to?.id?.let(byId::get) ?: continue
        val topic = brainSearchText(revision.proposal.topic)
        if (topic.isBlank() || node.kind == BrainKind.PROJECT || node.kind == BrainKind.DOCUMENT) continue
        val project = projectAliases.entries.filter { (_, aliases) -> aliases.any { aliasIn(topic, it) >= 0 } }
            .maxByOrNull { (_, aliases) -> aliases.maxOf(String::length) }?.key ?: continue
        offer(node, project, "pertence a", "Importado da seção “${revision.proposal.topic.take(160)}”.", "seção")
    }
    // (2) Citação literal do nome de outro conhecimento no corpo.
    val targets = nodes.filter { it.kind in MentionTargets }.associateWith(::brainAliases)
    for (node in nodes) {
        if (node.kind == BrainKind.DOCUMENT || node.body.isBlank()) continue
        val body = brainSearchText(node.body.take(BrainBodyLimit))
        for ((target, aliases) in targets) {
            if (target.id == node.id) continue
            val alias = aliases.filter { it.length >= 4 && aliasIn(body, it) >= 0 }.maxByOrNull(String::length) ?: continue
            offer(node, target, relationLabel(node.kind, target.kind), snippet(node.body, alias), "citação")
        }
    }
    // (3) Documento de origem registrado na importação.
    if (includeProvenance) for (node in nodes) {
        val docId = node.source.takeIf { it.startsWith("Markdown ") }?.removePrefix("Markdown ") ?: continue
        val doc = byId[docId]?.takeIf { it.kind == BrainKind.DOCUMENT } ?: continue
        offer(doc, node, "fonte de", "Origem registrada na importação de ${graph.documents.firstOrNull { it.nodeId == docId }?.name?.take(120) ?: doc.title.take(120)}.", "origem")
    }
    return out.values.toList()
}

internal fun relationProposal(s: RelationSuggestion, now: Long): BrainProposal {
    val id = relationSuggestionId(s.from.id, s.to.id, s.label)
    return BrainProposal(id, "Reorganização da memória", s.evidence, relation = BrainEdge(id, s.from.id, s.to.id, s.label, s.evidence, false, now),
        reason = "Relação sugerida por ${s.rule} · ${s.from.title.take(60)} → ${s.to.title.take(60)}".take(240),
        topic = s.to.title.take(140), analyzer = "Reorganização").checked()
}

/** Conhecimentos sem ligação com nenhum outro conhecimento (vínculos só com documentos não contam). */
internal fun orphanNodes(graph: BrainGraph): List<BrainNode> {
    val docs = graph.nodes.filter { it.kind == BrainKind.DOCUMENT }.map(BrainNode::id).toSet()
    val connected = graph.edges.filter { it.from !in docs && it.to !in docs }.flatMap { listOf(it.from, it.to) }.toSet()
    return graph.nodes.filter { it.kind != BrainKind.DOCUMENT && it.origin != BrainOrigin.SECTION && it.id !in connected }
        .sortedBy { it.title.lowercase() }
}

/** Grupos de conhecimentos com o mesmo nome normalizado: candidatos a revisão manual, nunca fundidos sozinhos. */
internal fun duplicateGroups(graph: BrainGraph): List<List<BrainNode>> =
    graph.nodes.filter { it.kind != BrainKind.DOCUMENT && it.origin != BrainOrigin.SECTION }
        .groupBy { brainSearchText(it.title).replace(Regex("[^a-z0-9]+"), " ").trim() }
        .values.filter { it.size > 1 }

internal data class ReorganizeReport(val proposals: List<BrainProposal>, val available: Int, val orphans: List<BrainNode>,
    val duplicates: List<List<BrainNode>>) {
    val remaining get() = (available - proposals.size).coerceAtLeast(0)
    fun summary(): String = buildString {
        append(if (proposals.isEmpty()) "Nenhuma relação nova com evidência suficiente."
            else "${proposals.size} relação(ões) sugerida(s) com evidência, aguardando sua aprovação em Revisão.")
        if (remaining > 0) append(" Outras $remaining ficam para depois de revisar a fila.")
        append(" ${orphans.size} conhecimento(s) sem relação.")
        if (duplicates.isNotEmpty()) append(" ${duplicates.size} possível(is) duplicata(s) pelo nome.")
    }
}

internal fun reorganizeBrain(graph: BrainGraph, queue: List<BrainProposal>, dismissed: Set<String>, now: Long,
    capacity: Int = 100): ReorganizeReport {
    val suggestions = suggestRelations(graph, dismissed, queue.map(BrainProposal::id).toSet())
    val room = (capacity - queue.size).coerceAtLeast(0)
    val proposals = suggestions.take(room).mapNotNull { runCatching { relationProposal(it, now) }.getOrNull() }
    return ReorganizeReport(proposals, suggestions.size, orphanNodes(graph), duplicateGroups(graph))
}

// ---- Decisões, extração e divergências -------------------------------------------------------------

/** Remove o pedido feito à Helena e devolve só o conhecimento a registrar. */
internal fun extractKnowledge(text: String): String {
    var t = text.trim()
    t = t.replace(Regex("""(?i)^(?:helena[,:!]?\s+)?(?:por favor[,]?\s+)?"""), "")
    t = t.replace(Regex("""(?i)^(?:memorize|guarde|registre|anote|salve|lembre(?:-se)?)(?:\s+(?:na|em)\s+mem[oó]ria)?(?:\s+(?:a|esta|essa)\s+(?:decis[aã]o|informa[cç][aã]o|ideia))?(?:\s+(?:que|de que|isto|isso))?\s*[:;,-]?\s*"""), "")
    t = t.replace(Regex("""(?i)^(?:que|de que)\s+"""), "")
    t = t.replace(Regex("""(?i)^(?:a\s+)?(?:decis[aã]o|informa[cç][aã]o|ideia)\s*[:-]\s*"""), "")
    t = t.replace(Regex("""(?i)\s*[,;]?\s*(?:e\s+)?(?:depois\s+)?(?:me\s+)?(?:avise|lembre-me|confirme|responda|mostre|diga|me diga|me avise)\b[^.]*[.!]?\s*$"""), "")
    t = t.replace(Regex("""(?i)[,;]?\s*por favor[.!]?\s*$"""), "")
    return t.trim().trim(',', ';', ' ').let { if (it.endsWith(".") || it.endsWith("!")) it.dropLast(1).trim() else it }
}

internal enum class ClaimKind { USE, DATE, VALUE }
internal data class DecisionClaim(val kind: ClaimKind, val value: String, val negated: Boolean)

private val UseClaim = Regex("""\b(nao\s+)?(?:vai|vamos|vao|ira|iremos|irao|deve|devemos)?\s*(?:usar|utilizar|adotar)\b|\b(nao\s+)?(?:usara|usaremos|usarao|utilizara|adotara|adotaremos|usa|utiliza|adota)\b|\b(?:migrar|migraremos|trocar|mudamos|mudar)\s+para\b""")
private val DateClaim = Regex("""\b(?:lancar|lancaremos|lancara|lancamento|entregar|entrega|entregaremos|prazo|publicar|publicacao|lanca)\b(?:\s+(?:sera|fica|ficou|e|para|em|no|na|ate|previsto para))*\s+""")
private val ValueClaim = Regex("""\b(?:sera|fica|ficou|ficara|passa a ser|agora e|definimos|nome sera|chama-se|chamara)\s+""")
private val Months = "janeiro|fevereiro|marco|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro"

private fun claimValue(text: String, start: Int): String =
    text.substring(start).trim().split(Regex("""[,.;!?]|\s+(?:e|porque|pois|mas|para|com|no|na|em)\s+""")).first()
        .split(' ').filter { it.isNotBlank() && it !in setOf("o", "a", "os", "as", "um", "uma", "de", "do", "da") }
        .take(4).joinToString(" ").trim()

/** Afirmações comparáveis de uma decisão: o que será usado, quando e qual valor foi definido. */
internal fun decisionClaims(text: String): List<DecisionClaim> {
    val t = brainSearchText(text).replace(Regex("""\s+"""), " ")
    val claims = mutableListOf<DecisionClaim>()
    UseClaim.findAll(t).forEach { m ->
        val negated = m.groupValues.drop(1).any { it.isNotBlank() } || Regex("""\bnao\s+$""").containsMatchIn(t.substring(0, m.range.first))
        val value = claimValue(t, m.range.last + 1)
        if (value.length >= 2) claims += DecisionClaim(ClaimKind.USE, value, negated)
    }
    DateClaim.findAll(t).forEach { m ->
        // A data pode vir algumas palavras depois do verbo ("lançar o Cyberfield em junho").
        val rest = t.substring(m.range.last + 1).take(70).split(Regex("""[.;!?]""")).first()
        val date = Regex("""(?<![a-z0-9])((?:\d{1,2} de )?(?:$Months)(?: de \d{4})?|\d{1,2}/\d{1,2}(?:/\d{2,4})?|(?:19|20)\d{2}|(?:primeiro|segundo|terceiro|quarto) (?:trimestre|semestre)(?: de \d{4})?)(?![a-z0-9])""")
            .find(rest)?.groupValues?.get(1)
        if (date != null) claims += DecisionClaim(ClaimKind.DATE, date.trim(), false)
    }
    if (claims.isEmpty()) ValueClaim.findAll(t).forEach { m ->
        val value = claimValue(t, m.range.last + 1)
        if (value.length >= 2) claims += DecisionClaim(ClaimKind.VALUE, value, false)
    }
    return claims.distinct()
}

private val DecisionCue = Regex("""\b(decid\w*|decisao|ficou decidido|definimos|vamos usar|vamos adotar|vai usar|usara|adotara|mudamos para|migrar para|trocar para|lancaremos|o prazo|sera lancad\w*|nao vamos|nao vai)\b""")

/** Frase da conversa que declara uma decisão (e não pergunta sobre ela). */
internal fun looksLikeDecision(text: String): Boolean {
    val t = brainSearchText(text)
    if (t.trimEnd().endsWith("?") || Regex("""^(?:qual|quais|o que|como|quando|sera que|voce)\b""").containsMatchIn(t)) return false
    return DecisionCue.containsMatchIn(t) && decisionClaims(text).isNotEmpty()
}

internal data class Divergence(val existing: BrainNode, val claim: DecisionClaim, val previous: DecisionClaim)

/** Entidades (projetos, pessoas, tecnologias…) citadas pelo nome no texto. */
internal fun mentionedEntities(graph: BrainGraph, text: String): List<BrainNode> {
    val t = brainSearchText(text)
    return graph.nodes.filter { it.kind in setOf(BrainKind.PROJECT, BrainKind.PERSON, BrainKind.TECHNOLOGY, BrainKind.TOOL, BrainKind.EMPLOYEE, BrainKind.GOAL) }
        .mapNotNull { node -> brainAliases(node).filter { aliasIn(t, it) >= 0 }.maxByOrNull(String::length)?.let { node to it.length } }
        .sortedByDescending { it.second }.map { it.first }.distinctBy(BrainNode::id)
}

private fun sameValue(a: String, b: String): Boolean {
    val x = a.split(' ').filter { it.length >= 2 }.toSet()
    val y = b.split(' ').filter { it.length >= 2 }.toSet()
    return x.isNotEmpty() && y.isNotEmpty() && (x.containsAll(y) || y.containsAll(x))
}

/**
 * Conflitos entre uma nova afirmação e decisões ou estados aprovados sobre a mesma entidade.
 * Só compara afirmações do mesmo tipo: uso de tecnologia, data ou valor definido.
 */
internal fun findDivergences(graph: BrainGraph, statement: String): List<Divergence> {
    val claims = decisionClaims(statement)
    if (claims.isEmpty()) return emptyList()
    val entities = mentionedEntities(graph, statement)
    if (entities.isEmpty()) return emptyList()
    val ids = entities.map(BrainNode::id).toSet()
    val aliases = entities.flatMap(::brainAliases).toSet()
    val candidates = graph.nodes.filter { node ->
        node.kind in setOf(BrainKind.DECISION, BrainKind.STATE, BrainKind.GOAL, BrainKind.KNOWLEDGE) && node.id !in ids &&
            knowledgeStatus(graph, node) !in setOf(KnowledgeStatus.SUPERSEDED, KnowledgeStatus.OUTDATED) &&
            (graph.edges.any { (it.from == node.id && it.to in ids) || (it.to == node.id && it.from in ids) } ||
                aliases.any { aliasIn(brainSearchText(node.title + " " + node.body), it) >= 0 })
    }
    val stated = brainSearchText(statement)
    return candidates.flatMap { node ->
        val previous = decisionClaims(node.title + ". " + node.body)
        claims.flatMap { claim ->
            previous.filter { it.kind == claim.kind }.mapNotNull { old ->
                val conflict = when (claim.kind) {
                    ClaimKind.USE -> (claim.negated != old.negated && sameValue(claim.value, old.value)) ||
                        (!claim.negated && !old.negated && !sameValue(claim.value, old.value) && aliasIn(stated, old.value) < 0)
                    ClaimKind.DATE, ClaimKind.VALUE -> !sameValue(claim.value, old.value)
                }
                if (conflict) Divergence(node, claim, old) else null
            }
        }
    }.distinctBy { it.existing.id }.take(3)
}

internal fun knowledgeTitle(content: String, entity: BrainNode?): String {
    val first = content.substringBefore('\n').substringBefore(". ").trim().trimEnd('.')
    val clipped = if (first.length <= 88) first else first.take(88).substringBeforeLast(' ').ifBlank { first.take(88) }
    return clipped.replaceFirstChar { it.uppercase() }.ifBlank { entity?.title ?: "Registro da conversa" }.take(140)
}

/**
 * Proposta para registrar o que foi dito na conversa: só o conteúdo, natureza correta, vínculos com as
 * entidades citadas e, havendo divergência, relação "substitui" com a decisão anterior (que permanece no histórico).
 */
internal fun conversationKnowledge(graph: BrainGraph, request: String, previous: String?, activeProject: String?, now: Long): BrainProposal? {
    val extracted = extractKnowledge(request)
    val normalized = brainSearchText(extracted)
    val content = if (extracted.length < 8 || normalized in setOf("essa decisao", "isso", "essa ideia", "essa informacao", "a decisao"))
        previous?.trim()?.take(950) ?: return null else extracted.take(950)
    if (content.length < 8 || containsCredential(content)) return null
    val entities = mentionedEntities(graph, content)
    val decision = Regex("""\bdecis""").containsMatchIn(brainSearchText(request)) || looksLikeDecision(content)
    val kind = if (decision) BrainKind.DECISION else semanticKind(content, BrainKind.KNOWLEDGE).takeUnless { it == BrainKind.DOCUMENT } ?: BrainKind.KNOWLEDGE
    val divergences = if (kind == BrainKind.DECISION || decisionClaims(content).isNotEmpty()) findDivergences(graph, content) else emptyList()
    val title = knowledgeTitle(content, entities.firstOrNull())
    val base = brainFact(graph, title, content, kind, "Conversa com Helena", now) ?: return null
    val node = base.to ?: return null
    val projectNode = activeProject?.let { pid -> graph.nodes.firstOrNull { it.id == pid } }
    val links = buildList {
        entities.filter { it.id != node.id }.take(4).forEach { add(ProposalLink(it.id, relationLabel(node.kind, it.kind))) }
        if (projectNode != null && projectNode.id != node.id && none { it.nodeId == projectNode.id }) add(ProposalLink(projectNode.id, relationLabel(node.kind, BrainKind.PROJECT)))
        divergences.forEach { if (none { l -> l.nodeId == it.existing.id }) add(ProposalLink(it.existing.id, SupersedesLabel)) }
    }.take(6)
    val reason = if (divergences.isNotEmpty())
        "Divergência com “${divergences.first().existing.title.take(70)}” · a anterior fica no histórico como substituída"
        else base.reason
    val anchor = entities.firstOrNull() ?: projectNode
    return base.copy(reason = reason.take(240), links = links, targetId = null,
        topic = (anchor?.title ?: "Conversa").take(140), analyzer = "Conversa").checked()
}

/** Aviso no chat quando uma frase diverge da memória aprovada. */
internal fun divergenceNotice(found: List<Divergence>, staged: Boolean): String = buildString {
    append("**Atenção: isso diverge da memória.**\n\n")
    found.forEach { append("- “${it.existing.title.take(80)}” · ${it.existing.kind.title} · registrado: ${it.previous.value}; agora: ${it.claim.value}\n") }
    append(if (staged) "\nDeixei uma proposta de divergência em Memória → Revisão. A decisão anterior continua registrada e só será marcada como substituída se você aprovar."
        else "\nJá existe uma proposta igual na revisão. Nada foi alterado.")
}

// 0.8.4.1 · 008 · Busca global explícita: só quando o pedido diz “todos os projetos”. Resposta local (entrada local
// nunca entra no histórico remoto); nada de outros projetos é enviado a provedores.
private val globalSearch = Regex(
    """^(?:helena[,: ]+)?(?:busque|buscar|procure|procurar|pesquise|pesquisar|consulte)\s+(?:em\s+|n[oa]s?\s+)?todos\s+os\s+projetos\s*(?:por|sobre|de|:|-|,)?\s*(.+?)[?.!]?$""",
    RegexOption.IGNORE_CASE)

internal fun globalSearchTerm(prompt: String): String? =
    globalSearch.matchEntire(prompt.trim())?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 2 }
