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
