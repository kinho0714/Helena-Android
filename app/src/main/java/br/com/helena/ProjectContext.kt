package br.com.helena

import java.text.Normalizer
import java.util.Locale

internal fun normalizedLabel(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Diacritics, "").trim().lowercase(Locale.ROOT)

internal fun projectExcerpt(markdown: String, request: String): String {
    val terms = words(normalizedLabel(request)).filterNot { it in CommonWords }.take(20)
    val sections = mutableListOf<Pair<String, String>>()
    var heading = ""
    val body = StringBuilder()
    fun finish() {
        val text = body.toString().trim()
        if (text.isNotEmpty()) text.chunked(2200).forEach { sections.add(heading to it) }
        body.clear()
    }
    for (line in markdown.lineSequence()) {
        if (sensitiveField(line)) {
            if (Heading.matches(line)) { finish(); heading = "" }
            continue
        }
        if (Heading.matches(line)) {
            finish()
            heading = line.take(140)
        } else {
            body.appendLine(line)
        }
    }
    finish()
    val matches = sections.map { (title, text) ->
        val titleWords = words(normalizedLabel(title))
        val textWords = words(normalizedLabel(text))
        terms.associateWith { term ->
            when (term) {
                in titleWords -> 2
                in textWords -> 1
                else -> 0
            }
        }
    }
    val weights = terms.associateWith { term ->
        1000 / (1 + matches.count { it.getValue(term) > 0 })
    }
    val ranked = sections.indices.sortedByDescending { index ->
        terms.sumOf { term -> weights.getValue(term) * matches[index].getValue(term) }
    }
    val relevant = ranked.filter { index -> matches[index].values.any { it > 0 } }
    val chosen = if (relevant.isEmpty()) ranked.take(1) else relevant.take(3)
    return chosen.sorted().joinToString("\n\n") { index ->
        val (title, text) = sections[index]
        listOf(title, text).filter(String::isNotBlank).joinToString("\n")
    }.take(7200)
}

private fun words(text: String): Set<String> =
    Word.findAll(text).map { it.value }.toSet()

private val Diacritics = Regex("\\p{M}+")
private val Word = Regex("[a-z0-9][a-z0-9-]{2,}")
private val Heading = Regex("^#{1,6}\\s+.+")
private val CommonWords = setOf("para", "como", "sobre", "com", "quero", "pode", "uma", "por", "das", "dos", "que", "isso", "essa", "esse", "meu", "minha", "analise")

internal fun requestedTab(message: String): String? {
    val normalized = normalizedLabel(message).trimEnd('.', '!', '?')
    val command = normalized.replace(Regex(""",? por favor$"""), "")
    return TabCommand.matchEntire(command)?.groupValues?.get(1)?.trim()
}

internal fun explicitTabCommand(message: String): Boolean = ExplicitTab.containsMatchIn(normalizedLabel(message))

private val ExplicitTab = Regex("""^(?:por favor,? )?(?:abra|abre|abrir|va para|vai para|mude para|troque para) (?:a )?aba\b""")
private val TabCommand = Regex(
    """(?:por favor,? )?(?:abra|abre|abrir|va para|vai para|mude para|troque para)(?: (?:a|o))?(?: aba(?: (?:do|da|de))?)? ([a-z0-9][a-z0-9 _.-]{0,47})(?:,? por favor)?"""
)

internal sealed interface TabChoice {
    data class Existing(val tab: AccountTab) : TabChoice
    data class New(val provider: Provider) : TabChoice
    data class Guidance(val message: String, val ambiguous: Boolean = false) : TabChoice
}

internal fun chooseTab(target: String, tabs: List<AccountTab>): TabChoice {
    val provider = Provider.entries.firstOrNull {
        it != Provider.CUSTOM && target in when (it) {
            Provider.CHATGPT -> setOf("chatgpt", "gpt", "openai")
            Provider.CLAUDE -> setOf("claude", "anthropic")
            else -> setOf(normalizedLabel(it.title))
        }
    }
    val exact = tabs.filter { normalizedLabel(it.label) == target }
    val candidates = if (provider != null) tabs.filter { it.provider == provider } else exact
    return when {
        candidates.size == 1 -> TabChoice.Existing(candidates.single())
        candidates.size > 1 -> TabChoice.Guidance(
            "Encontrei mais de uma aba: ${candidates.joinToString { it.label }}. Peça pelo nome da aba ou selecione em Abas.",
            ambiguous = true
        )
        provider != null -> TabChoice.New(provider)
        else -> TabChoice.Guidance("Não encontrei uma aba com esse nome. Confira o nome em Abas.")
    }
}
