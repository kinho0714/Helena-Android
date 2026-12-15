package br.com.helena

internal const val DefaultGeminiTextModel = "gemini-3.5-flash-lite"

private val FreeGeminiTextModels = setOf(DefaultGeminiTextModel, "gemini-3.1-flash-lite", "gemini-2.5-flash-lite")
private val ReviewedGeminiTextModels = FreeGeminiTextModels + setOf(
    "gemini-3.6-flash", "gemini-3.8-flash", "gemini-3.1-pro-preview",
    "gemini-4-carbon", "gemini-4-neon", "gemini-4-hydrogen"
)

// These IDs can be redirected by Google, including to a different billing rate.
private val RedirectedGeminiModels = setOf(
    "gemini-4-argon", "gemini-3.7-flash", "gemini-3.5-flash", "gemini-2.5-pro",
    "gemini-2.5-flash"
)

private val RetiredGeminiModels = setOf(
    "gemini-2.0-flash", "gemini-2.0-flash-001", "gemini-2.0-flash-lite", "gemini-2.0-flash-lite-001",
    "gemini-2.5-flash-lite-preview-09-2025", "gemini-3.1-flash-lite-preview"
)

internal fun geminiFreeTextModel(id: String): Boolean = id in FreeGeminiTextModels

internal fun geminiModelReview(id: String): String? = when {
    id in RedirectedGeminiModels -> "O identificador $id entrou em migração no Gemini. Escolha um modelo explícito em Inteligência da Helena."
    id in RetiredGeminiModels -> "O Gemini encerrou $id. Escolha outro modelo em Inteligência da Helena."
    id.endsWith("-latest", ignoreCase = true) -> "O alias $id pode mudar de modelo e de preço. Escolha um modelo explícito em Inteligência da Helena."
    id !in ReviewedGeminiTextModels -> "O modelo $id não está validado para texto nesta versão. Confira o catálogo em Inteligência da Helena."
    else -> null
}

internal fun requireReviewedGemini(id: String) {
    geminiModelReview(id)?.let { throw ApiFailure(it, ApiIssue.MODEL, modelReview = true) }
}
