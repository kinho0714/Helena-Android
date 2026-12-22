package br.com.helena

import org.json.JSONObject

// One atomic ledger per original and engine, separate from the review queue.
internal data class PartLedger(val lines:Map<Int,String> = emptyMap()) {
    fun mark(index:Int,status:String)=copy(lines=lines+(index to status.take(185)))
    fun encode()=JSONObject().also {j->lines.forEach{(i,v)->j.put(i.toString(),v)}}.toString()
    fun missing(total:Int)= (0 until total).filter{lines[it]?.startsWith("OK · ")!=true}
    companion object{
        fun decode(text:String):PartLedger {
            val j=JSONObject(text)
            return PartLedger(j.keys().asSequence().associate{it.toInt() to j.getString(it)})
        }
    }
}
internal fun partFailure(e:Exception)=when((e as? ApiFailure)?.issue){
    ApiIssue.SERVER->"Serviço indisponível · "+e.message.orEmpty().take(80)
    ApiIssue.RATE->"Limite de uso · aguarde o provedor"
    ApiIssue.AUTH->"Confira a autenticação"
    ApiIssue.TIMEOUT->"Tempo esgotado"
    else->"Interrompida · confira antes de retomar"
}

internal fun dossierKind(label:String):BrainKind? {
    val key=normalizedLabel(label)
    return when {
        key.startsWith("referencia") || key.startsWith("nome anterior") || key.startsWith("apelido") -> BrainKind.REFERENCE
        key.startsWith("tecnologia") || key=="motor" || key=="engine" -> BrainKind.TECHNOLOGY
        key.startsWith("proxima versao") || key.startsWith("roadmap") -> BrainKind.GOAL
        key.startsWith("estado") || key=="situacao" || key.startsWith("historico")->BrainKind.STATE
        key.startsWith("decisao em aberto") -> BrainKind.TASK
        key.startsWith("decisao") -> BrainKind.DECISION
        else ->null
    }
}
internal fun sectionFacts(graph:BrainGraph,doc:BrainDocument,chunk:String,now:Long):List<BrainProposal> {
    val src="Markdown ${doc.nodeId}"
    val described=Regex("""(?im)^## +([^\n#]{2,95})\s*\n[ \t]*[-*] +Tipo: +projeto\b[^\n]{1,400}(?:\n[ \t]*[-*] +Nome anterior do mesmo projeto:[^\n]{1,120})?""")
        .findAll(chunk).mapNotNull{ m ->
            val title=m.groupValues[1].trim()
            if(graph.nodes.any{it.kind==BrainKind.PROJECT && normalizedLabel(it.title)==normalizedLabel(title)})null
            else brainFact(graph,title,m.value,BrainKind.PROJECT,src,now)
        }.toList()
    val facts=chunk.lines().mapNotNull{ l ->
        val raw=l.trim().removePrefix("- ").trim()
        if(raw.length !in 12..900 || ':' !in raw || "**" in raw)return@mapNotNull null
        val label=raw.substringBefore(':')
        val kind=dossierKind(label) ?: return@mapNotNull null
        brainFact(graph,raw.take(90),raw,kind,src,now)
    }
    return described+facts
}


// 0.8.6 PRE R4 · Retomada explícita de análise interrompida (ex.: Gemini 503
// na parte 1/9): só as partes faltantes voltam; concluídas nunca são reenviadas
// e o provedor não muda sozinho — a escolha continua na tela de análise.
internal data class R4ResumePlan(val missing: List<Int>, val completed: Int, val interrupted: Boolean)

internal fun r4ResumePlan(ledger: PartLedger, total: Int, cursor: Int, pending: Set<Int>): R4ResumePlan {
    val missing = remainingSections(total, cursor.coerceIn(0, total), pending)
    val completed = (0 until total).count { ledger.lines[it]?.startsWith("OK · ") == true }
    val interrupted = missing.isNotEmpty() && (cursor > 0 || missing.any { index ->
        val line = ledger.lines[index]
        line != null && !line.startsWith("OK · ")
    })
    return R4ResumePlan(missing, completed, interrupted)
}
