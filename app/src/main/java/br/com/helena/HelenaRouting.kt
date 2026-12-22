package br.com.helena

internal enum class Engine(
    val title: String,
    val defaultModel: String,
    val keyPage: String,
    val aliases: Regex
) {
    OPENAI("OpenAI", "gpt-5.4-mini", "https://platform.openai.com/api-keys",
        Regex("""\b(?:chatgpt|openai|gpt(?:-[\w.]+)?)\b""", RegexOption.IGNORE_CASE)),
    CLAUDE("Claude", "claude-haiku-5-5", "https://platform.claude.com/settings/keys",
        Regex("""\b(?:claude|anthropic)\b""", RegexOption.IGNORE_CASE)),
    GEMINI("Gemini", DefaultGeminiTextModel, "https://aistudio.google.com/api-keys",
        Regex("""\bgemini\b""", RegexOption.IGNORE_CASE)),
    OPENROUTER("OpenRouter", "openrouter/free", "https://openrouter.ai/settings/keys",
        Regex("""\bopenrouter\b""", RegexOption.IGNORE_CASE))
}

internal enum class RouteMode(val title: String, val engine: Engine? = null) {
    AUTO("Automático"), LOCAL("Helena Local"),
    COMPARE("Comparar IAs"),
    OPENAI("OpenAI", Engine.OPENAI),
    CLAUDE("Claude", Engine.CLAUDE),
    GEMINI("Gemini", Engine.GEMINI),
    OPENROUTER("OpenRouter", Engine.OPENROUTER)
}

internal enum class StepKind { ANSWER, SEQUENCE, INDEPENDENT, SYNTHESIS }
internal data class ChatStep(val engine: Engine, val kind: StepKind)

internal fun chatPlan(
    text: String,
    mode: RouteMode,
    connected: Set<Engine>,
    previous: Engine?,
    order: List<Engine> = Engine.entries.toList()
): List<ChatStep> {
    if(mode==RouteMode.LOCAL) return emptyList()
    mode.engine?.let { return listOf(ChatStep(it, StepKind.ANSWER)) }
    val named = Engine.entries.mapNotNull { engine ->
        engine.aliases.find(text)?.range?.first?.let { index -> engine to index }
    }.sortedBy { it.second }.map { it.first }

    val useAll = Regex("""\b(?:todas as (?:ias|inteligências)|todos os (?:provedores|modelos))\b""",
        RegexOption.IGNORE_CASE).containsMatchIn(text)
    val compare = mode == RouteMode.COMPARE || (named.size > 1 &&
        Regex("""\b(?:compare|comparar|comparação|contraste)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text))
    val selected = when {
        named.isNotEmpty() -> named
        compare || useAll -> order.filter { it in connected }
        previous in connected -> listOfNotNull(previous)
        else -> order.filter { it in connected }.take(1)
    }
    return when {
        selected.size < 2 -> selected.map { ChatStep(it, StepKind.ANSWER) }
        compare -> selected.map { ChatStep(it, StepKind.INDEPENDENT) } +
            ChatStep(selected.first(), StepKind.SYNTHESIS)
        else -> selected.map { ChatStep(it, StepKind.SEQUENCE) }
    }
}
