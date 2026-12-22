package br.com.helena

import java.net.URI
import java.util.Locale

internal enum class BrowserRoute { INTERNAL, EXTERNAL_SIGN_IN, EXTERNAL_LINK, UNSUPPORTED }

internal fun browserRoute(
    provider: Provider,
    scheme: String?,
    host: String?,
    port: Int,
    hasUserInfo: Boolean = false
): BrowserRoute = routeForHosts(provider.embeddedHosts, scheme, host, port, hasUserInfo)

/** Rota validada pela origem exata desta aba, inclusive "Outro site". */
internal fun browserRoute(
    tab: AccountTab,
    scheme: String?,
    host: String?,
    port: Int,
    hasUserInfo: Boolean = false
): BrowserRoute = routeForHosts(tab.allowedHosts, scheme, host, port, hasUserInfo)

private fun routeForHosts(
    allowedHosts: Set<String>,
    scheme: String?,
    host: String?,
    port: Int,
    hasUserInfo: Boolean
): BrowserRoute {
    val normalizedHost = host?.lowercase(Locale.ROOT)?.removeSuffix(".")
    if (scheme != "https" || normalizedHost.isNullOrBlank() || port !in setOf(-1, 443) || hasUserInfo) {
        return BrowserRoute.UNSUPPORTED
    }
    return when {
        // Host escolhido explicitamente para esta aba tem precedência: uma
        // aba personalizada pode ser o próprio provedor de identidade.
        normalizedHost in allowedHosts -> BrowserRoute.INTERNAL
        normalizedHost in ExternalIdentityHosts -> BrowserRoute.EXTERNAL_SIGN_IN
        else -> BrowserRoute.EXTERNAL_LINK
    }
}

/**
 * Valida e normaliza o endereço de uma aba "Outro site".
 *
 * Aceita somente HTTPS público, sem credenciais embutidas, sem porta
 * alternativa e sem fragmento. Recusa localhost, sufixos locais/internos,
 * IPs privados/reservados, literais IPv6, hosts de um rótulo só, IDN
 * (punycode/unicode, por risco de homógrafo) e caracteres de controle.
 * O retorno preserva caminho e consulta escolhidos pelo usuário.
 */
internal fun customTabAddress(value: String): String? {
    val text = value.trim()
    if (text.isEmpty() || text.length > 2048 ||
        text.any { it.isWhitespace() || it.isISOControl() || it == '\\' }
    ) return null
    val uri = try {
        URI(text)
    } catch (_: Exception) {
        return null
    }
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
        uri.port !in setOf(-1, 443) || uri.rawAuthority.orEmpty().contains('%') ||
        uri.rawAuthority.orEmpty().contains('@')
    ) return null
    val host = customTabHost(text) ?: return null
    val path = uri.rawPath.orEmpty()
    val query = uri.rawQuery?.let { "?$it" }.orEmpty()
    return "https://$host$path$query"
}

/** Host seguro de uma aba personalizada, ou null se o endereço for recusado. */
internal fun customTabHost(value: String): String? {
    val text = value.trim()
    if (text.isEmpty() || text.length > 2048 ||
        text.any { it.isWhitespace() || it.isISOControl() || it == '\\' }
    ) return null
    val uri = try {
        URI(text)
    } catch (_: Exception) {
        return null
    }
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
        uri.port !in setOf(-1, 443)
    ) return null
    val host = uri.host?.lowercase(Locale.ROOT)?.removeSuffix(".") ?: return null
    return host.takeIf { isSafeCustomHost(it) }
}

internal fun isSafeCustomHost(host: String): Boolean {
    if (host.length !in 4..253 || ':' in host || '_' in host) return false
    if (host.any { it.code > 127 }) return false
    if (host == "localhost" || LocalSuffixes.any { host.endsWith(it) }) return false
    if (host.all { it.isDigit() || it == '.' }) return isPublicIpv4(host)
    val labels = host.split('.')
    if (labels.size < 2) return false
    if (labels.any { label ->
            label.isEmpty() || label.length > 63 || label.startsWith("xn--") ||
                !label.first().isLetterOrDigit() || !label.last().isLetterOrDigit() ||
                label.any { !it.isLetterOrDigit() && it != '-' }
        }
    ) return false
    val tld = labels.last()
    return tld.length >= 2 && tld.all { it.isLetter() }
}

private fun isPublicIpv4(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    val octets = parts.map { part ->
        if (part.isEmpty() || part.length > 3 || (part.length > 1 && part.startsWith('0'))) return false
        part.toIntOrNull()?.takeIf { it in 0..255 } ?: return false
    }
    val (a, b, c, _) = octets
    return when {
        a == 0 || a == 10 || a == 127 -> false
        a == 169 && b == 254 -> false
        a == 172 && b in 16..31 -> false
        a == 192 && b == 168 -> false
        a == 192 && b == 0 && c in setOf(0, 2) -> false
        a == 192 && b == 88 && c == 99 -> false
        a == 198 && b in 18..19 -> false
        a == 198 && b == 51 && c == 100 -> false
        a == 203 && b == 0 && c == 113 -> false
        a >= 224 -> false
        else -> true
    }
}

private val LocalSuffixes = listOf(
    ".localhost", ".local", ".internal", ".home", ".lan", ".intranet",
    ".corp", ".onion", ".test", ".invalid", ".example"
)

internal val Provider.internalLoginPage: String
    get() = when (this) {
        Provider.CHATGPT -> "https://chatgpt.com/auth/login"
        Provider.CLAUDE -> "https://claude.ai/login"
        else -> home
    }

internal fun isChatGptSignInPage(host: String?, path: String?): Boolean = when (host) {
    "auth.openai.com", "auth0.openai.com" -> true
    "chatgpt.com", "www.chatgpt.com", "chat.openai.com" ->
        path == "/auth" || path == "/api/auth" ||
            path?.startsWith("/auth/") == true || path?.startsWith("/api/auth/") == true
    else -> false
}

internal fun previousPageOffset(currentIndex: Int, canReopen: (Int) -> Boolean): Int? =
    (currentIndex - 1 downTo 0).firstOrNull(canReopen)?.minus(currentIndex)

internal fun externalIdentityName(host: String?): String = when (host) {
    "accounts.google.com" -> "Google"
    "appleid.apple.com", "account.apple.com" -> "Apple"
    "login.microsoftonline.com", "login.live.com" -> "Microsoft"
    else -> "Esse provedor"
}

private val ExternalIdentityHosts = setOf(
    "accounts.google.com",
    "appleid.apple.com",
    "account.apple.com",
    "login.microsoftonline.com",
    "login.live.com"
)

internal fun tabEvictions(oldestFirst: List<String>, limit: Int, keep: Set<String>): List<String> =
    oldestFirst.filterNot { it in keep }.take((oldestFirst.size - limit).coerceAtLeast(0))

/** A durable fallback can reopen a conversation without carrying query or fragment data. */
internal fun durableConversationAddress(provider: Provider, value: String): String? {
    val uri = downloadAddress(value) ?: return null
    val host = uri.host.lowercase()
    if (host !in provider.embeddedHosts || isChatGptSignInPage(host, uri.path)) return null
    val path = uri.rawPath ?: return null
    val pattern = when (provider) {
        Provider.CHATGPT -> ChatGptConversation
        Provider.CLAUDE -> ClaudeConversation
        Provider.DEEPSEEK -> DeepSeekConversation
        Provider.PERPLEXITY -> PerplexityConversation
        else -> return null
    }
    return if (pattern.matches(path)) "https://$host$path" else null
}

internal fun isWebSignInPage(host: String?, path: String?): Boolean =
    isChatGptSignInPage(host, path) || AuthNavigation.matches(path.orEmpty())

internal fun canSnapshotWebPage(host: String?, path: String?): Boolean =
    !host.isNullOrBlank() && !isWebSignInPage(host, path)

private val AuthNavigation = Regex(
    "/(?:login|log-in|sign-in|sign_in|signin|sign-up|signup|auth|api/auth|oauth|authenticate|verify|otp|email-verification)(?:/.*)?",
    RegexOption.IGNORE_CASE
)

/** Preserve the current chooser/transfer and at most one additional login view. */
internal fun protectedWebTabs(visible: String?, focused: String?, chooser: String?, signIn: String?,
    transfers: Set<String>): Set<String> = setOfNotNull(visible, focused, chooser, signIn) + transfers
private val ChatGptConversation = Regex("/(?:g/[A-Za-z0-9_-]+/)?c/[A-Za-z0-9_-]{8,100}/?")
private val ClaudeConversation = Regex("/chat/[A-Za-z0-9_-]{8,100}/?")
private val DeepSeekConversation = Regex("/a/chat/s/[A-Za-z0-9_-]{8,100}/?")
private val PerplexityConversation = Regex("/search/[A-Za-z0-9_.-]{1,240}/?")

/**
 * 0.8.4.1 · 002 · Entrada federada sem ambiguidade: o laCreme não abre login de identidade externa dentro da aba
 * (sem curinga de host, cópia de cookie ou troca de agente de navegador). Diz onde a sessão fica ativa e qual é a
 * alternativa suportada.
 */
internal data class FederatedGuide(val support: String, val session: String, val alternative: String)

/** 0.8.5 · Opcoes Gemini explicitas p/ a UI expor (sem copiar cookie, sem host arbitrario). */
internal enum class GeminiAccess { TAB_NO_LOGIN, BROWSER_ACCOUNT, HELENA_API }
internal data class GeminiOption(val access: GeminiAccess, val title: String, val detail: String, val available: Boolean)

internal fun geminiOptions(apiConfigured: Boolean, apiFreeConfirmed: Boolean): List<GeminiOption> = listOf(
    GeminiOption(GeminiAccess.TAB_NO_LOGIN, "Aba sem login",
        "Usar gemini.google.com nesta aba isolada, sem conta. A disponibilidade sem login depende do site.", true),
    GeminiOption(GeminiAccess.BROWSER_ACCOUNT, "Conta no navegador do aparelho",
        "Entrar pelo navegador: a sessão fica no navegador, não entra nesta aba nem autentica a Helena. " +
            "Para trocar de conta no navegador, use o seletor do site.", true),
    GeminiOption(GeminiAccess.HELENA_API, "API da Helena",
        when {
            !apiConfigured -> "Conectar a chave da API Gemini em Configurações para a Helena usar o modelo."
            apiFreeConfirmed -> "Chave configurada com uso gratuito confirmado por você."
            else -> "Chave configurada; cota e custo seguem a sua chave, sem promessa pela assinatura do site."
        }, apiConfigured)
)

internal fun federatedGuide(host: String?, service: String): FederatedGuide {
    val identity = externalIdentityName(host)
    return FederatedGuide(
        support = "Entrada com $identity dentro desta aba: não suportada.",
        session = "Ao entrar pelo navegador do aparelho, a sessão fica ativa lá, não nesta aba.",
        alternative = if (service == "Gemini") "Para a Helena usar o Gemini, conecte a chave da API em Integrações. A aba segue disponível sem login."
            else "Se $service aceitar entrada por e-mail, use esse método aqui na aba."
    )
}
