package br.com.helena

internal enum class BrowserRoute { INTERNAL, EXTERNAL_SIGN_IN, EXTERNAL_LINK, UNSUPPORTED }

internal fun browserRoute(
    provider: Provider,
    scheme: String?,
    host: String?,
    port: Int,
    hasUserInfo: Boolean = false
): BrowserRoute {
    if (scheme != "https" || host.isNullOrBlank() || port !in setOf(-1, 443) || hasUserInfo) {
        return BrowserRoute.UNSUPPORTED
    }
    return when {
        host in ExternalIdentityHosts -> BrowserRoute.EXTERNAL_SIGN_IN
        host in provider.embeddedHosts -> BrowserRoute.INTERNAL
        else -> BrowserRoute.EXTERNAL_LINK
    }
}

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
