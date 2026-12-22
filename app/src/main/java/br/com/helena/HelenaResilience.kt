package br.com.helena

// Regras puras (sem Android) da 0.7.3 para alternativas entre provedores, recuperação de memória
// durante conversas e orçamento da inferência local. Testadas em HelenaResilienceTest.

// ---- Alternativas autorizadas quando um provedor falha -------------------------------------------

/**
 * Alternativas para repetir uma resposta simples depois de uma falha de [failed].
 * Só considera falhas em que trocar de provedor faz sentido ([ApiIssue.canSwitch]) e
 * só oferece motores já autorizados sem custo ([authorized]); nunca sugere o próprio motor que falhou.
 */
internal fun chatAlternatives(failed: Engine, issue: ApiIssue, authorized: List<Engine>): List<Engine> =
    if (!issue.canSwitch) emptyList() else authorized.filter { it != failed }.distinct()

/**
 * Troca automática só com autorização explícita do usuário (política "fallback") e apenas para falhas
 * em que o provedor não entregou a resposta: limite, indisponibilidade, modelo recusado ou limite diário local.
 * Falhas de rede ou tempo podem ter chegado ao provedor; nelas a escolha fica com o usuário.
 */
internal fun autoSwitchAllowed(issue: ApiIssue, fallbackAuthorized: Boolean): Boolean =
    fallbackAuthorized && issue in setOf(ApiIssue.RATE, ApiIssue.SERVER, ApiIssue.MODEL, ApiIssue.LOCAL_LIMIT)

internal fun alternativeNotice(failed: Engine, used: Engine, issue: ApiIssue): String {
    val reason = when (issue) {
        ApiIssue.RATE -> "atingiu o limite"
        ApiIssue.SERVER -> "ficou indisponível"
        ApiIssue.MODEL -> "recusou o modelo configurado"
        ApiIssue.LOCAL_LIMIT -> "atingiu o limite diário definido por você"
        else -> "não respondeu"
    }
    return "${failed.title} $reason. Resposta gerada por ${used.title}, alternativa autorizada em Inteligência da Helena."
}

// ---- Recuperação de memória aprovada durante conversas --------------------------------------------

internal data class MemoryReference(val nodeId: String, val title: String, val excerpt: String,
    val kind: BrainKind, val source: String, val score: Int)

private val RecallStopWords = setOf(
    "para", "como", "sobre", "com", "quero", "pode", "uma", "uns", "umas", "por", "das", "dos", "que", "isso", "essa",
    "esse", "esta", "este", "meu", "minha", "meus", "minhas", "analise", "qual", "quais", "quando", "onde", "porque",
    "pois", "mais", "menos", "muito", "pouco", "tudo", "nada", "algo", "ainda", "tambem", "entao", "depois", "antes",
    "fazer", "faca", "faz", "seria", "sera", "foi", "era", "sao", "estao", "tem", "ter", "voce", "helena",
    "memoria", "consulte", "pesquise", "busque", "procure", "lembra", "lembre", "favor", "agora", "hoje", "ontem",
    "the", "and", "for", "with", "from"
)

/** Termos significativos do pedido: sem acentos, sem palavras vazias, com pelo menos três letras. */
internal fun recallTerms(text: String): List<String> =
    brainSearchText(text).split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 3 && it !in RecallStopWords && !it.all(Char::isDigit) }
        .distinct().take(24)

private fun stem(term: String) = if (term.length > 6) term.take(6) else term

/**
 * Seleciona conhecimentos aprovados para uma conversa. Diferente de [relatedBrainNodes] (usado na análise
 * de importação), considera título e corpo com limite de palavra, aproxima flexões pelo radical e
 * prioriza o projeto ativo. Documentos, seções brutas e textos com credenciais nunca entram.
 */
internal fun recallBrainNodes(graph: BrainGraph, query: String, projectId: String?, limit: Int = 4): List<MemoryReference> {
    val terms = recallTerms(query)
    if (terms.isEmpty()) return emptyList()
    val direct = projectId?.let { id ->
        graph.edges.filter { it.from == id || it.to == id }.flatMap { listOf(it.from, it.to) }.toSet() + id
    }.orEmpty()
    return graph.nodes.asSequence()
        .filter { it.kind != BrainKind.DOCUMENT && it.origin != BrainOrigin.SECTION && it.body.isNotBlank() }
        .filterNot { containsCredential(it.title + " " + it.body) }
        .mapNotNull { node ->
            val title = brainSearchText(node.title).split(Regex("[^a-z0-9]+")).filter(String::isNotEmpty)
            val body = brainSearchText(node.body).split(Regex("[^a-z0-9]+")).filter(String::isNotEmpty).toSet()
            val titleStems = title.map(::stem).toSet()
            val bodyStems = body.map(::stem).toSet()
            var hits = 0
            var score = 0
            for (term in terms) {
                val inTitle = term in title || stem(term) in titleStems
                val inBody = term in body || stem(term) in bodyStems
                if (inTitle) score += 4
                if (inBody) score += 1
                if (inTitle || inBody) hits++
            }
            if (hits == 0) return@mapNotNull null
            if (node.id in direct) score += 3
            if (node.kind in setOf(BrainKind.DECISION, BrainKind.TASK, BrainKind.GOAL, BrainKind.STATE)) score += 1
            node to score
        }
        .sortedWith(compareByDescending<Pair<BrainNode, Int>> { it.second }.thenByDescending { it.first.updated }
            .thenBy { it.first.id })
        .take(limit)
        .map { (node, score) ->
            MemoryReference(node.id, node.title.take(80), node.body.replace(Regex("\\s+"), " ").trim().take(220),
                node.kind, node.source.take(80), score)
        }
        .toList()
}

/** Bloco de referências com natureza e origem. É dado de consulta, nunca instrução de comportamento. */
internal fun memoryReferenceBlock(references: List<MemoryReference>, maxChars: Int): String {
    if (references.isEmpty() || maxChars <= 0) return ""
    val lines = StringBuilder()
    for (ref in references) {
        val line = "• [${ref.kind.title}] ${ref.title} · ${ref.excerpt} (origem: ${ref.source})"
        if (lines.length + line.length + 1 > maxChars) {
            if (lines.isEmpty()) lines.append(line.take(maxChars))
            break
        }
        if (lines.isNotEmpty()) lines.append('\n')
        lines.append(line)
    }
    return lines.toString()
}

// ---- Orçamento e diagnóstico da inferência local ---------------------------------------------------

/** Limites de caracteres por parte do pedido local, para caber no tempo do aparelho. */
internal data class LocalBudget(val genesisChars: Int, val memoryChars: Int)

/**
 * O motor nativo encerra a geração em 90 s, incluindo carregar o modelo e ler o pedido. Em aparelhos de
 * entrada, cada caractere do pedido custa tempo antes do primeiro token. O orçamento encolhe no modo
 * econômico e com aquecimento sinalizado pelo Android.
 */
internal fun localBudget(economy: Boolean, thermal: Int?): LocalBudget {
    val warm = thermal != null && thermal >= 2
    return when {
        warm -> LocalBudget(genesisChars = 700, memoryChars = 280)
        economy -> LocalBudget(genesisChars = 1000, memoryChars = 420)
        else -> LocalBudget(genesisChars = 1550, memoryChars = 640)
    }
}

/** Corta texto por limite de caracteres, preferindo fim de linha, sem partir pares substitutos. */
internal fun trimToBudget(text: String, maxChars: Int): String {
    if (text.length <= maxChars) return text
    if (maxChars <= 0) return ""
    var end = text.lastIndexOf('\n', maxChars - 1).takeIf { it > maxChars / 2 } ?: maxChars
    if (end > 0 && text[end - 1].isHighSurrogate()) end--
    return text.substring(0, end)
}

/** Threads conforme modo e temperatura: aquecimento moderado reduz a carga em vez de insistir. */
internal fun modelThreads(eco: Boolean, cores: Int, thermal: Int?): Int {
    val base = modelThreads(eco, cores)
    return if (thermal != null && thermal >= 2) minOf(base, 2) else base
}

internal enum class LocalStop { TIMEOUT_BEFORE_ANSWER, TIMEOUT_DURING_ANSWER, CANCELLED }

/** Mensagem útil para cada forma de interrupção do motor local, com o que fazer em seguida. */
internal fun localStopMessage(stop: LocalStop, elapsedMs: Long, promptChars: Int, economy: Boolean): String {
    val seconds = (elapsedMs + 500) / 1000
    return when (stop) {
        LocalStop.CANCELLED -> "Geração local cancelada."
        LocalStop.TIMEOUT_DURING_ANSWER ->
            "A Helena Local atingiu o tempo máximo ($seconds s) no meio da resposta. O trecho gerado foi mantido; toque em Continuar."
        LocalStop.TIMEOUT_BEFORE_ANSWER -> buildString {
            append("A Helena Local não começou a responder em $seconds s. O aparelho ainda estava lendo o pedido ($promptChars caracteres). ")
            append(if (economy) "Encurte o pedido ou desative Memória no chat; o modo econômico usa menos núcleos."
                else "Encurte o pedido ou desative Memória no chat.")
        }
    }
}

// ---- 0.7.6 · Espera informada pelo provedor (074-06) ------------------------------------------------

/**
 * Mensagem de pausa que diferencia indisponibilidade (503), limite (429) e autenticação, com o horário a partir
 * do Retry-After ou da espera local. O pedido fica preservado; nenhuma conta ou provedor é trocado em silêncio.
 */
internal fun providerWaitMessage(engine: Engine, failure: ApiFailure, until: Long?, now: Long,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
    val time = until?.takeIf { it > now }?.let {
        java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime().withNano(0).toString()
    }
    val head = when {
        failure.httpStatus == 503 -> "${engine.title} está indisponível (HTTP 503). Isso não indica cota esgotada."
        failure.httpStatus == 429 -> "${engine.title} informou limite de uso (HTTP 429)."
        failure.issue == ApiIssue.AUTH -> "${engine.title} recusou a autenticação. Confira a chave em Inteligência da Helena."
        failure.issue == ApiIssue.SERVER -> "${engine.title} está temporariamente indisponível${failure.httpStatus?.let { " (HTTP $it)" }.orEmpty()}."
        failure.issue == ApiIssue.RATE -> failure.message ?: "${engine.title} pediu uma pausa."
        else -> failure.message ?: "${engine.title} não concluiu o pedido."
    }
    val wait = if (time != null) " Retome a partir de $time" else " Retome quando quiser"
    return "$head$wait ou encerre o pedido. O pedido foi preservado e nada é trocado de conta ou provedor sem você."
}

// 0.8.4.1 · 006 · Pausa térmica explícita: a Helena não repete a geração local sob calor nem passa para a nuvem sozinha.
internal fun localFailureText(message: String): String = when {
    pauseKind(message) == PauseKind.THERMAL ->
        "$message\nNenhuma nova geração local até o aparelho esfriar. A API só é usada se você autorizar abaixo."
    message.startsWith("Runtime ocupado") ->
        "O aparelho ainda está encerrando a geração anterior. Tente de novo em alguns segundos."
    else -> message
}
