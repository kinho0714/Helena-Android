package br.com.helena

import org.json.JSONObject

internal enum class ImportPurpose(val title:String) {
    LEARN("Aprender"), EXTEND("Complementar"), REVIEW("Revisar"), ARCHIVE("Só guardar a fonte")
}
internal data class ImportGuide(val nature:BrainKind?=null,val destination:String?=null,
    val purpose:ImportPurpose=ImportPurpose.LEARN,val global:Boolean=false) {
    fun encode()=JSONObject().put("nature",nature?.name).put("target",destination).put("purpose",purpose.name).put("global",global)
    fun instructions()="Natureza sugerida: ${nature?.title ?: "automática"}. Finalidade: ${purpose.title}. "+
        "Use como pistas. Respeite cada projeto e tipo explícito. Não deduza vínculos sem citação."
    companion object {
        fun read(j:JSONObject)=ImportGuide(if(j.isNull("nature")) null else BrainKind.valueOf(j.getString("nature")),
            if(j.isNull("target")) null else j.getString("target"),ImportPurpose.valueOf(j.getString("purpose")),j.optBoolean("global"))
    }
}

internal fun guideFacts(graph:BrainGraph,doc:BrainDocument,chunk:String,guide:ImportGuide,now:Long):List<BrainProposal> {
    if(guide.purpose==ImportPurpose.ARCHIVE) return emptyList()
    val explicit=nativeDocumentCandidates(graph,doc,chunk,markdownStructure(chunk),now)+sectionFacts(graph,doc,chunk,now)
    val extra=chunk.lineSequence().map { it.trim() }.filter { it.length in 12..500 && !it.startsWith('#') &&
        !it.startsWith('|') && !it.startsWith("---") && !it.contains("**") && !containsCredential(it) &&
        explicit.none { p -> p.quote in it } }.mapNotNull { line ->
        val clean=line.removePrefix("- ").trim()
        val category=when {
            clean.startsWith("[ ]") || clean.startsWith("TODO:",true) -> BrainKind.TASK
            ':' in clean -> semanticKind(clean).takeUnless {it==BrainKind.KNOWLEDGE}
            else -> semanticKind(clean,guide.nature?.takeUnless { it==BrainKind.DOCUMENT } ?: BrainKind.KNOWLEDGE)
        } ?: return@mapNotNull null
        brainFact(graph,clean.take(75),line,category,"Markdown ${doc.nodeId}",now)
    }.take(10).toList()
    return (explicit+extra).distinctBy { it.id }
}

internal fun placeProposal(p:BrainProposal,graph:BrainGraph,guide:ImportGuide,section:String,engine:String):BrainProposal {
    val node=p.to
    val heading=section.replace(Regex("""^\d+[.)]\s*"""),"").replace(Regex("""(?i)^projeto\s*[:—-]\s*"""),"").trim()
    val matched=graph.nodes.singleOrNull { it.kind==BrainKind.PROJECT && normalizedLabel(it.title)==normalizedLabel(heading) }
    val dest=if(guide.global || node==null) null else (matched ?: graph.nodes.find { it.id==guide.destination &&
        (heading.isBlank() || it.kind!=BrainKind.PROJECT || !section.startsWith("Projeto",true)) })?.takeUnless { it.id==node.id }
    val similar=node!=null && graph.nodes.any { it.id!=node.id && it.kind!=BrainKind.DOCUMENT &&
        (brainSearchText(it.body)==brainSearchText(node.body) || brainSearchText(it.title)==brainSearchText(node.title)) }
    val extend=guide.purpose==ImportPurpose.EXTEND && p.from!=null && node!=null &&
        p.from.body.length+node.body.length+2<=BrainBodyLimit && node.body !in p.from.body
    val reason=when {
        extend -> "Complemento proposto · mantém o texto anterior"
        similar -> "Possível duplicata · compare com a memória"
        guide.purpose==ImportPurpose.REVIEW && p.conflict -> "Revisar divergência com o registro atual"
        else -> p.reason
    }
    return p.copy(to=if(extend) node!!.copy(body=p.from!!.body+"\n\n"+node.body) else node,
        topic=section.takeUnless(::containsCredential).orEmpty().filterNot(Char::isISOControl).take(140),targetId=dest?.id, analyzer=engine,reason=reason).checked()
}

internal fun reviseSuggestion(p:BrainProposal,title:String,body:String,kind:BrainKind,target:String?):BrainProposal {
    val node=requireNotNull(p.to)
    require(kind!=BrainKind.DOCUMENT && !containsCredential(title) && !containsCredential(body) && target!=node.id)
    return p.copy(to=node.copy(title=title.trim(),body=body.trim(),kind=kind),targetId=target,
        reason="Editado na revisão · citação original preservada").checked()
}

// Build the entire change in memory first. A stale proposal leaves the journal untouched.
internal fun approveSelection(graph:BrainGraph,items:List<BrainProposal>,now:Long):BrainGraph {
    require(items.isNotEmpty())
    return items.fold(graph) { before,p ->
        var next=decideBrain(before,p,now)
        // Vínculos declarados na proposta (entidades citadas, projeto ativo, decisão substituída).
        p.links.forEach { link ->
            val node=requireNotNull(p.to)
            if(next.nodes.none { it.id==link.nodeId }) return@forEach
            val (from,to)=if(link.outgoing) node.id to link.nodeId else link.nodeId to node.id
            if(next.edges.any { (it.from==from && it.to==to) || (it.from==to && it.to==from && normalizedLabel(it.label)==normalizedLabel(link.label)) }) return@forEach
            val id=brainId("approved-link:${p.id}:${link.nodeId}:${normalizedLabel(link.label)}")
            next=decideBrain(next,BrainProposal(id,p.source,p.quote,relation=BrainEdge(id,from,to,link.label,
                ("Aprovado com a proposta · "+p.reason).take(240),false,now),reason="Vínculo aprovado com a proposta",topic=p.topic,analyzer=p.analyzer),now)
        }
        val dest=p.targetId ?: return@fold next
        val node=requireNotNull(p.to)
        require(next.nodes.any { it.id==dest } && dest!=node.id) { "O destino mudou. Edite a proposta." }
        if(next.edges.any { it.from==dest && it.to==node.id && it.label=="relaciona-se a" }) return@fold next
        val id=brainId("approved-target:${p.id}:$dest")
        decideBrain(next,BrainProposal(id,p.source,p.quote,relation=BrainEdge(id,dest,node.id,
            "relaciona-se a","Destino confirmado na revisão",false,now),reason="Destino confirmado",topic=p.topic,analyzer=p.analyzer),now)
    }
}


// Keep the parent project under level-three headings. Resolve only named projects,
// without deriving a project from a free-form mention in an unrelated paragraph.
internal fun memoryHeadings(original:String,graph:BrainGraph): List<NativeMarkdownBlock> {
    val lines=original.lines()
    var parent=""
    var depth=0
    return markdownStructure(original).filter{it.kind=="Título"}.map { h ->
        val raw=lines.getOrNull(h.line-1).orEmpty().trimStart()
        val level=raw.takeWhile{it=='#'}.length.takeIf{it>0} ?: 2
        val explicit=h.text.replace(Regex("""^\d+[.)]\s*"""),"").trim()
        if(level<=depth) parent=""
        if(explicit.startsWith("Projeto:",true) || graph.nodes.any{
                it.kind==BrainKind.PROJECT && normalizedLabel(it.title)==normalizedLabel(explicit) }) {
            parent=explicit
            depth=level
        }
        if(parent.isEmpty()) h else h.copy(text=parent)
    }
}

internal fun semanticKind(line:String, fallback:BrainKind=BrainKind.KNOWLEDGE):BrainKind {
    val t=brainSearchText(line).replace("*","").trimStart('-',' ','+')
    val value=t.substringAfter(": ",t).replace(Regex("""^\d+[.)]\s+"""),"")
    if(Regex("""^(a conferir|ideia a conferir|decisao em aberto|validacao esperada|pendentes?|retomada|proxima etapa|acoes pendentes)\b""").containsMatchIn(t)) return BrainKind.TASK
    if(Regex("""^(vincular|registrar|levantar|revisar|retomar|verificar|comparar|conferir|migrar|compare|organizar|definir|testar|criar|investigar|atualizar|corrigir|documentar|validar|trazer para)\b""").containsMatchIn(value)) return BrainKind.TASK
    if(Regex("""^(rotina futura|relatorio desejado|intencao|plano futuro|ideia futura)\b""").containsMatchIn(t)) return BrainKind.GOAL
    if(Regex("""^(base oficial|documento base|fonte original)\b""").containsMatchIn(t)) return BrainKind.REFERENCE
    if(Regex("""^(ultimo teste|nome historico|versao em uso|situacao atual|estado atual)\b""").containsMatchIn(t)) return BrainKind.STATE
    if(Regex("""^uso confirmado\b""").containsMatchIn(t)) return BrainKind.RESULT
    if(Regex("""\b(esta instalada|esta instalado|em desenvolvimento|foi pausado|continua ativo)\b""").containsMatchIn(value)) return BrainKind.STATE
    if(Regex("""^(identidade|papel):""").containsMatchIn(t)) return BrainKind.CONCEPT
    return when {
        Regex("""^(funcionario|assistente|agente)\s*[:—]|\bcomo funcionario\b""").containsMatchIn(t) -> BrainKind.EMPLOYEE
        Regex("""^(documento|arquivo|fonte|referencia)\s*[:—]""").containsMatchIn(t) -> BrainKind.REFERENCE
        Regex("""^projeto\s*[:—]""").containsMatchIn(t) -> BrainKind.PROJECT
        Regex("""^(decisao|decidimos|decidi|ficou decidido|escolha|diretriz)\b""").containsMatchIn(t) -> BrainKind.DECISION
        Regex("""^(?:\[ \]|todo|tarefa|pendencia|falta |preciso |proxim[oa] |a fazer|retomar |revisar |confirmar )""").containsMatchIn(t) -> BrainKind.TASK
        Regex("""\b(pretendo|planejado|planejamos|objetivo|meta|proposta|futur[oa]|planejamento|sera|queremos|quero|a implementar|implementar|ainda nao)\b""").containsMatchIn(t) -> BrainKind.GOAL
        Regex("""^(estado|status|situacao|versao|historico|fase)\b|\b(pausad[oa]|em andamento|em pausa)\b""").containsMatchIn(t) -> BrainKind.STATE
        Regex("""^(?:\[x\]|resultado:)|\b(implementad[oa]s?|concluid[oa]s?|testad[oa]s?|entregue)\b""").containsMatchIn(t) &&
            !Regex("""\b(nao|se|talvez|deve|precisa|pode|possivel|ser)\b""").containsMatchIn(t) && '?' !in t -> BrainKind.RESULT
        else -> fallback
    }
}

internal fun sourcePaths(original:String):Map<Int,String> {
    val path=sortedMapOf<Int,String>()
    val rows=original.lines()
    return markdownStructure(original).filter { it.kind=="Título" }.associate { h ->
        val level=rows[h.line-1].trimStart().takeWhile{it=='#'}.length.takeIf{it>0} ?: 2
        path.keys.removeAll{it>=level}
        path[level]=h.text
        h.line to path.values.joinToString(" › ").takeLast(140)
    }
}

internal fun mergeReview(old:List<BrainProposal>,incoming:List<BrainProposal>,history:Set<String>):List<BrainProposal> {
    val queue=old.associateByTo(linkedMapOf()){it.id}
    for(item in incoming) {
        if(item.id in history) continue
        val previous=queue[item.id]
        if(previous==null || (previous.analyzer.substringBefore(" · ")==item.analyzer.substringBefore(" · ") && previous.source==item.source && previous.quote==item.quote &&
            previous.from==item.from && previous.to?.id==item.to?.id && !previous.reason.startsWith("Editado") &&
            previous.source.startsWith("Markdown ") && previous.relation==null && item.relation==null))
            queue[item.id]=item.checked()
    }
    require(queue.size<=100){"Revise propostas disponíveis antes de adicionar mais."}
    return queue.values.toList()
}
