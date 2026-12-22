package br.com.helena

// A remote backend is not a capability until a transport and consent policy are provided.
internal interface SupervisorMemory {
    suspend fun references(query:String, projectId:String?, maxChars:Int=900):String
}
// Somente nós aprovados do grafo entram (propostas pendentes ficam na revisão). Cada linha traz natureza e origem.
internal fun approvedContext(graph:BrainGraph,query:String,projectId:String?,maxChars:Int=900):String =
    memoryReferenceBlock(recallBrainNodes(graph,query,projectId?.let(::brainProjectId)),maxChars)

internal fun queryMemory(text:String):String? =
    Regex("""(?i)^(?:helena[, ]+)?(?:consulte|pesquise|busque|procure)(?: na| a)? mem[oó]ria[ :,-]+(.+)$""")
        .matchEntire(text.trim())?.groupValues?.get(1)?.trim()?.takeIf{it.isNotBlank()}

internal fun preferDevice(mode:RouteMode,enabled:Boolean)=
    mode==RouteMode.LOCAL || mode==RouteMode.AUTO && enabled

internal fun modelThreads(eco:Boolean,cores:Int)=cores.coerceIn(1,if(eco) 2 else 3)

internal fun resourceNotice(available:Long?,thermal:Int?,low:Boolean,eco:Boolean):String? =
    labPauseReason(available,thermal,low) ?: if(eco && thermal!=null && thermal>=2)
        "Modo econômico · Android sinaliza aquecimento (nível $thermal). Aguarde antes de retomar." else null

internal fun taskModules(query:String):Set<String> {
    val text=normalizedLabel(query)
    return buildSet {
        if(Regex("decis|prioriz|planej|roadmap|organize|etapas").containsMatchIn(text)) add("planning")
        if(Regex("memoria|markdown|grafo|memorize|historico|projeto").containsMatchIn(text)) add("memory")
        if(Regex("funcionari|deleg|equipe|escritorio|na aba").containsMatchIn(text)) add("delegation")
        if(Regex("erro|falh|baixe|gere |execute|retom|tarefa|ferramenta|timeout").containsMatchIn(text)) add("execution")
        if(Regex("prefiro|meu|minha|perfil|como gosto|preferencias|projeto").containsMatchIn(text)) add("relevant")
    }
}

internal fun teamOrder(prompt:String):String? {
    val command=prompt.trim().replace(Regex("""(?i)^helena[,: ]+"""),"")
    val match=Regex("""(?i)^(?:distribua|delegue|coordene|organize com a equipe|planeje com a equipe|peça à equipe|mande para a equipe)[, :]+(.+)$""",RegexOption.DOT_MATCHES_ALL).matchEntire(command)
    return match?.groupValues?.get(1)?.trim()?.takeIf{it.isNotBlank()}
}

// ---- 0.7.6 · Modo, executor e pausa separados (074-05) ---------------------------------------------

internal enum class PauseKind(val title: String) {
    THERMAL("Pausa térmica do aparelho"), MEMORY("Pausa por memória do aparelho"), PROVIDER("Espera do provedor"), NONE("")
}

internal fun pauseKind(message: String?): PauseKind {
    val text = normalizedLabel(message.orEmpty())
    return when {
        text.isBlank() -> PauseKind.NONE
        Regex("""temperatura|aquecimento|termic""").containsMatchIn(text) -> PauseKind.THERMAL
        Regex("""\bram\b|pouca memoria""").containsMatchIn(text) -> PauseKind.MEMORY
        Regex("""http 503|http 429|pediu uma pausa|limite de uso|indisponivel""").containsMatchIn(text) -> PauseKind.PROVIDER
        else -> PauseKind.NONE
    }
}

/** Três informações distintas: modo escolhido na conversa, quem executa esta etapa e o motivo da pausa. */
internal data class ExecutionStatus(val mode: String, val executor: String?, val pause: String?)

internal fun executionStatus(mode: RouteMode, localEnabled: Boolean, localModel: String, activeEngine: String?,
    localRunning: Boolean, failure: String?): ExecutionStatus {
    val modeLabel = if (mode == RouteMode.AUTO && localEnabled) "Auto · local primeiro ($localModel)" else mode.title
    val executor = when {
        localRunning -> "Helena Local · $localModel"
        activeEngine != null -> activeEngine
        else -> null
    }
    val kind = pauseKind(failure)
    val pause = when (kind) {
        PauseKind.NONE -> null
        PauseKind.THERMAL, PauseKind.MEMORY -> "${kind.title}. A proteção continua ativa e nada foi enviado à nuvem; outro provedor só com sua autorização."
        PauseKind.PROVIDER -> kind.title
    }
    return ExecutionStatus(modeLabel, executor, pause)
}
