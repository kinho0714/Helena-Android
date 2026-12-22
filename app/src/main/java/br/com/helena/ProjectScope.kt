package br.com.helena

import org.json.JSONObject

// Only IDs and display metadata. ProjectStore, BrainStore and the queue own the records.
internal data class SpaceLinks(
    val summary:String="", val next:String="", val linked:Set<String> = emptySet(),
    val excluded:Set<String> = emptySet()
) {
    fun change(id:String,include:Boolean) = if(include) copy(linked=linked+id,excluded=excluded-id)
        else copy(linked=linked-id,excluded=excluded+id)
    fun encode()=JSONObject().put("summary",summary).put("next",next)
        .put("linked",org.json.JSONArray(linked.toList())).put("excluded",org.json.JSONArray(excluded.toList())).toString()
    companion object {
        fun read(raw:String?):SpaceLinks {
            if(raw==null)return SpaceLinks()
            val j=JSONObject(raw)
            fun ids(key:String)=j.getJSONArray(key).let { a -> List(a.length()){a.getString(it)}.toSet() }
            return SpaceLinks(j.getString("summary"),j.getString("next"),ids("linked"),ids("excluded"))
        }
    }
}
internal fun BrainGraph.forSpace(id:String?,links:SpaceLinks):BrainGraph {
    if(id==null)return this
    val root=brainProjectId(id)
    val direct=edges.mapNotNull { when(root){ it.from->it.to;it.to->it.from;else->null } }.toSet()
    val keys=(direct+links.linked-links.excluded)+root
    val visible=nodes.filter { it.id in keys && (it.id==root || it.kind!=BrainKind.PROJECT || it.id in links.linked) }
    val allowed=visible.map { it.id }.toSet()
    // 0.8.5 AUD-BRN-01: inativos/ocultos sobrevivem ao escopo; sem isso withoutInactive() era no-op no projeto.
    return BrainGraph(nodes=visible,edges=edges.filter { it.from in allowed && it.to in allowed },
        documents=documents.filter { it.nodeId in allowed },
        hiddenNodes=hiddenNodes.intersect(allowed), inactiveNodes=inactiveNodes.intersect(allowed),
        hiddenEdges=hiddenEdges.intersect(edges.filter { it.from in allowed && it.to in allowed }.map { it.id }.toSet()))
}
internal fun tasksInSpace(tasks:List<DelegationTask>,id:String?)=tasks.filter{it.projectId==id}

internal val semver=Regex("""(?<![\d.])\d+\.\d+\.\d+(?:\.\d+)*(?!\.\d|\d)""")
internal fun versionRequest(q:String)=semver.containsMatchIn(q) &&
    Regex("""\b(versao|marco|roadmap|planejad\w*|objetivo|lancamento|entrega)\b""").containsMatchIn(normalizedLabel(q))

internal fun versionRecall(graph:BrainGraph,q:String):MemoryRecall {
    val version=semver.find(q)!!.value
    val target=graph.nodes.filter { it.kind==BrainKind.PROJECT && aliasIn(normalizedLabel(q),normalizedLabel(it.title))>=0 }
        .maxByOrNull{it.title.length}
    val topic=normalizedLabel(q).substringAfterLast(" do ","").substringBefore("?").trim()
    val near=graph.edges.filter { it.from==target?.id || it.to==target?.id }.flatMap { listOf(it.from,it.to) }.toSet()
    val matches=graph.nodes.mapNotNull { node ->
        if(node.kind==BrainKind.DOCUMENT || node.origin==BrainOrigin.SECTION ||
            containsCredential(node.title+node.body))return@mapNotNull null
        val status=knowledgeStatus(graph,node)
        if(status!=KnowledgeStatus.FACT)return@mapNotNull null
        val context=normalizedLabel(node.title+" "+node.source+" "+node.body)
        if(target!=null && node.id !in near && target.id!=node.id && aliasIn(context,normalizedLabel(target.title))<0) return@mapNotNull null
        if(target==null && topic.isNotBlank() && !semver.containsMatchIn(topic) && aliasIn(context,topic)<0)return@mapNotNull null
        val line=node.body.lines().firstOrNull { l -> semver.findAll(l).any{it.value==version} }
            ?: if(semver.findAll(node.title).any{it.value==version} && !semver.containsMatchIn(node.body)) node.title+" · "+node.body else return@mapNotNull null
        val start=semver.findAll(line).first{it.value==version}
        val end=semver.find(line,start.range.last+1)?.range?.first ?: line.length
        val clip=line.substring(if(semver.find(line)==null || semver.find(line)?.value==version) 0 else start.range.first,end).trim()
        RecalledKnowledge(node.copy(body=clip),status,readableSource(graph,node))
    }.sortedByDescending { it.node.updated }
    return MemoryRecall(q,matches.take(3))
}

internal fun toolEnvelope(text:String):Boolean =
    Regex("""(?i)\{\s*["']?(?:ferram\w*|argument\w*|tool_ca\w*)["']?\s*$""").containsMatchIn(text) ||
    Regex("""(?i)(?:\{|,)\s*["']?(ferramenta|argumentos|tool_calls?|function_call)["']?\s*:""").containsMatchIn(text)
internal fun wantsJson(prompt:String)=Regex("""(?i)\b(?:em|no formato|formato|retorne|gere|mostre|exiba|quero|devolva|escreva|produza|como)\s+(?:um\s+)?json\b""").containsMatchIn(prompt)
internal fun safeAnswer(prompt:String,answer:String):String =
    if(!wantsJson(prompt) && toolEnvelope(answer)) "A chamada interna não pôde ser confirmada. Confira Tarefas antes de tentar novamente." else answer


internal fun allowRemoteRecall(mode:RouteMode,localEnabled:Boolean,useMemory:Boolean,consent:Boolean)=
    !preferDevice(mode,localEnabled) && useMemory && consent
