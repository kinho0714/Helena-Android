package br.com.helena

import org.commonmark.node.Heading
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser
import org.commonmark.renderer.text.TextContentRenderer
import java.nio.ByteBuffer

internal data class BrainMarkdown(val text: String, val digest: String, val contentHash: String)
internal data class BrainSection(val heading: String, val body: String, val line: Int)

internal fun inspectBrainMarkdown(bytes: ByteArray): BrainMarkdown {
    require(bytes.size in 1..MaxProjectBytes) { "O documento deve ter até 512 KB e conter texto." }
    val original = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        throw IllegalArgumentException("O Markdown precisa estar em UTF-8.")
    }
    val text = original.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    require(text.isNotBlank() && '\u0000' !in text) { "O documento não contém Markdown de texto válido." }
    return BrainMarkdown(text, brainDigest(bytes), brainDigest(text.toByteArray()))
}

internal fun brainSections(text: String): List<BrainSection> {
    val parsed = Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS).build().parse(text)
    val renderer = TextContentRenderer.builder().build()
    val lines = text.lines()
    val headings = generateSequence(parsed.firstChild) { it.next }.filterIsInstance<Heading>()
        .mapNotNull { node -> node.sourceSpans.firstOrNull()?.lineIndex?.let { index ->
            Triple(index, node.sourceSpans.last().lineIndex, renderer.render(node).trim().take(140))
        } }.toList()
    return headings.mapIndexed { index, (start, end, title) ->
        val next = headings.getOrNull(index + 1)?.first ?: lines.size
        val snippet = StringBuilder()
        for (line in end + 1 until next) {
            if (snippet.length >= BrainBodyLimit) break
            snippet.appendLine(lines[line].take(BrainBodyLimit - snippet.length))
        }
        BrainSection(title.ifBlank { "Seção na linha ${start + 1}" }, snippet.toString().take(BrainBodyLimit).trim(), start + 1)
    }
}

internal fun BrainGraph.attachBrainDocument(doc: BrainDocument, projectId: String?, now: Long): BrainGraph {
    if (projectId == null) return this
    val project = nodes.firstOrNull { it.id == projectId && it.kind == BrainKind.PROJECT }
    require(project != null) { "Escolha um projeto existente." }
    val id = brainId("attached:$projectId:${doc.nodeId}")
    if (edges.any { it.id == id }) return this
    return copy(edges = edges + BrainEdge(id, projectId, doc.nodeId, "contém documento",
        "Associação explícita ao projeto", false, now))
        .event("Documento associado", nodes.first { it.id == doc.nodeId }, now)
}

internal fun BrainGraph.addBrainDocument(
    original: BrainMarkdown, name: String, legacyId: String?, projectId: String?, now: Long, extract:Boolean = true,
    generation: Int = 0
): BrainGraph {
    val existing = documents.find { it.contentHash == original.contentHash }
    if (existing != null) return attachBrainDocument(existing, projectId, now).validated()
    val id = brainDocumentId(original.contentHash, generation)
    if (isDiscarded(id)) return this // Never revive a discarded document by reimporting it.
    val fileName = name.filterNot(Char::isISOControl).take(160).ifBlank { "Documento.md" }
    val sections = if(extract) brainSections(original.text).take(8) else emptyList()
    val header=original.text.lineSequence().take(12).firstOrNull { it.startsWith("# ") }
        ?.removePrefix("# ")?.filterNot(Char::isISOControl)?.trim()?.takeIf { it.isNotEmpty() }
    val title = (sections.firstOrNull()?.heading ?: header ?: fileName.substringBeforeLast('.')).ifBlank { fileName }.take(140)
    val document = BrainDocument(id, fileName, original.digest, original.contentHash, legacyId, now, generation)
    val root = BrainNode(id, title, original.text.take(BrainBodyLimit), BrainKind.DOCUMENT,
        BrainOrigin.MARKDOWN, fileName, now, now)
    val extracts = sections.map {
        BrainNode(brainId("section:$id:${it.line}"), it.heading, it.body, BrainKind.KNOWLEDGE,
            BrainOrigin.SECTION, id, now, now)
    }
    val structuralEdges = extracts.zip(sections).map { (node, section) ->
        BrainEdge(brainId("contains:$id:${node.id}"), id, node.id, "contém seção",
            "Título Markdown na linha ${section.line}", true, now)
    }
    return copy(nodes = nodes + root + extracts, documents = documents + document, edges = edges + structuralEdges)
        .event(if (legacyId == null) "Markdown importado" else "Markdown de projeto indexado", root, now,
            brainId("import:$id:$now"))
        .attachBrainDocument(document, projectId, now).validated()
}

internal data class NativeMarkdownBlock(val kind: String, val text: String, val line: Int)

internal fun markdownStructure(source: String): List<NativeMarkdownBlock> {
    val extension = org.commonmark.ext.gfm.tables.TablesExtension.create()
    val parser = Parser.builder().extensions(listOf(extension)).includeSourceSpans(IncludeSourceSpans.BLOCKS).build()
    val renderer = TextContentRenderer.builder().extensions(listOf(extension)).build()
    val lines = source.lines()
    val result = mutableListOf<NativeMarkdownBlock>()
    fun visit(node: org.commonmark.node.Node) {
        val kind = when (node) {
            is Heading -> "Título"
            is org.commonmark.node.ListItem -> "Lista"
            is org.commonmark.ext.gfm.tables.TableRow -> "Tabela"
            else -> null
        }
        val row = node.sourceSpans.firstOrNull()?.lineIndex
        if (row != null && kind != null) {
            val raw = lines.getOrNull(row).orEmpty().trim()
            val value = if (node is Heading) renderer.render(node).trim() else raw
            if (value.isNotBlank()) result += NativeMarkdownBlock(kind, value.take(900), row + 1)
        }
        generateSequence(node.firstChild) { it.next }.forEach(::visit)
    }
    visit(parser.parse(source))
    return result
}

private val explicitProject = Regex("""^Projeto\s*(?::|—|–|-)\s*(\S.{1,119})$""", RegexOption.IGNORE_CASE)

internal fun nativeDocumentCandidates(graph: BrainGraph, doc: BrainDocument, chunk: String,
    structure: List<NativeMarkdownBlock>, now: Long): List<BrainProposal> {
    val explicit = documentCandidates(graph, doc, chunk, now)
    val rawLines = chunk.lineSequence().map(String::trim).toSet()
    val found = structure.asSequence().filter { block ->
        block.text in rawLines || (block.kind == "Título" && rawLines.any { it.trimStart('#').trim() == block.text })
    }.mapNotNull { block ->
        val project = explicitProject.matchEntire(block.text)?.groupValues?.get(1)?.trim()
        if (project == null) return@mapNotNull null
        val target = graph.nodes.singleOrNull { it.kind == BrainKind.PROJECT && brainSearchText(it.title) == brainSearchText(project) }
        if (target == null) return@mapNotNull brainFact(graph, project, block.text, BrainKind.PROJECT, "Markdown ${doc.nodeId}", now)
        val edgeId = brainId("cite:${doc.nodeId}:${target.id}")
        if (graph.edges.any { it.id == edgeId || (it.from == doc.nodeId && it.to == target.id) }) return@mapNotNull null
        val edge = BrainEdge(edgeId, doc.nodeId, target.id, "menciona", block.text.take(240), false, now)
        BrainProposal(brainId("link:$edgeId"), "Markdown ${doc.nodeId}", block.text, relation = edge,
            reason = "Projeto nomeado explicitamente no título").checked()
    }.take(16).toList()
    val label = Regex("""^(?:[-*+]\s+)?\*\*([^*:\n]{2,70}):\*\*\s+(.+)$""")
    val facts = rawLines.mapNotNull { line ->
        val match = label.matchEntire(line) ?: return@mapNotNull null
        if (line.length !in 12..900 || containsCredential(line)) return@mapNotNull null
        val key = match.groupValues[1].trim()
        val value = match.groupValues[2].trim()
        val kind = when (brainSearchText(key)) {
            "fontes", "atualizacao", "finalidade" -> return@mapNotNull null
            "projeto" -> BrainKind.PROJECT
            "funcionario" -> BrainKind.EMPLOYEE
            "ferramenta" -> BrainKind.TOOL
            "pessoa" -> BrainKind.PERSON
            "decisao", "decisoes" -> BrainKind.DECISION
            "pendencia", "pendencias", "tarefa", "proximo passo" -> BrainKind.TASK
            "objetivo", "meta", "direcao futura" -> BrainKind.GOAL
            "tecnologia" -> BrainKind.TECHNOLOGY
            else -> semanticKind(line)
        }
        val title = if (kind == BrainKind.PROJECT || kind == BrainKind.PERSON) value.substringBefore(" — ")
            else "$key: ${value.take(64)}"
        brainFact(graph, title, line, kind, "Markdown ${doc.nodeId}", now)
    }
    // Exigir evidência descritiva na mesma seção, sem promover todo título a projeto.
    val described=Regex("""(?m)^#{2,5} +(?:\d+[.)] +)?([^\n#]{2,80}) *\n(?:[ \t]*\n)*(?:- )?\*\*Identidade:\*\* +([^\n]{8,500})""",RegexOption.IGNORE_CASE)
        .findAll(chunk).mapNotNull { m ->
            val name=m.groupValues[1].trim()
            if(!Regex("""\b(jogo|roguelike|sandbox|projeto|aplicativo|sistema|plataforma|software|app)\b""").containsMatchIn(brainSearchText(m.groupValues[2])) ||
                graph.nodes.any{brainSearchText(it.title)==brainSearchText(name)} || name.startsWith("Projeto:",true)) null
            else brainFact(graph,name,m.value,BrainKind.PROJECT,"Markdown ${doc.nodeId}",now)
        }.toList()
    return (explicit + found + facts + described).distinctBy(BrainProposal::id)
}
