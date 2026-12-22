package br.com.helena

internal enum class TabSession(val label: String) {
    ACTIVE("sessão ativa"),
    SIGN_IN("login necessário ou em andamento"),
    UNKNOWN("status indeterminado"),
    EXTERNAL_SIGN_IN("login federado indisponível na aba interna"),
    WEBVIEW_REQUIRED("requer uma WebView com suporte a perfis separados"),
    EXTERNAL("aba no navegador externo · confira por lá")
}

internal fun requestsSessionCheck(message: String): Boolean {
    val text = normalizedLabel(message)
    if (ExplainingCheck.containsMatchIn(text)) return false
    return TabWord.containsMatchIn(text) && LoginWord.containsMatchIn(text) &&
        CheckWord.containsMatchIn(text)
}

private val TabWord = Regex("""\babas?\b""")
private val LoginWord = Regex("""\b(?:logins?|logad[oa]s?|autenticad[oa]s?|conectad[oa]s?|sessoes|sessao)\b""")
private val CheckWord = Regex("""\b(?:verifi\w*|confir\w*|chequ\w*|chec\w*|vej\w*|test\w*|qual|quais|alguma)\b""")
private val ExplainingCheck = Regex("""^(?:me explique|explique|como (?:posso|faco|facemos|funciona))\b""")

internal fun sessionReport(tabs: List<AccountTab>, states: Map<String, TabSession>): String {
    if (tabs.isEmpty()) return "Você ainda não tem abas para verificar. Abra uma IA em Abas."
    return buildString {
        appendLine("**Verificação das abas**")
        appendLine()
        tabs.forEach { tab ->
            val safeLabel = buildString {
                for (character in tab.label.replace('\n', ' ').replace('\r', ' ')) {
                    if (character in "\\`*_[]<>#!&~|+-") append('\\')
                    append(character)
                }
            }
            appendLine("- $safeLabel — ${(states[tab.id] ?: TabSession.UNKNOWN).label}")
        }
    }.trimEnd()
}

internal fun sessionProbeScript(provider: Provider): String {
    val markers = when (provider) {
        Provider.CHATGPT -> """[data-testid="accounts-profile-button-mobile"],[data-testid="user-profile-button"],[data-testid="accounts-profile-button"],[data-testid="profile-button"],[data-testid="logout-menu-item"]"""
        Provider.CLAUDE -> """[data-testid="user-menu-button"],[data-testid="account-menu-button"],[data-testid="logout-menu-item"]"""
        else -> """[data-testid="account-menu-button"],[data-testid="logout-menu-item"]"""
    }
    val hosts = provider.embeddedHosts.joinToString(",") { "'$it'" }
    return """
        (() => {
          if (location.protocol !== 'https:' || location.port || ![$hosts].includes(location.hostname)) return 'UNKNOWN';
          if (!document.body || document.readyState === 'loading') return 'UNKNOWN';
          const path = location.pathname;
          const loginRoute = /^\/(?:auth\/)?(?:login|log-in|sign-in|signin|sign_in|signup|sign-up|authenticate|email-verification)(?:\/|$)/i;
          if (loginRoute.test(path)) return 'SIGN_IN';
          const visible = element => {
            const css = getComputedStyle(element);
            return element.getClientRects().length > 0 && css.visibility === 'visible' &&
              !element.closest('[hidden],[aria-hidden="true"]');
          };
          const usable = element => visible(element) && !element.closest('main article,[data-message-author-role]');
          const matches = selector => [...document.querySelectorAll(selector)].some(usable);
          const controls = [...document.querySelectorAll('button,a,[role="button"],[role="menuitem"]')].filter(usable);
          const label = element => {
            const value = element.getAttribute('aria-label') || element.textContent || '';
            return value.trim().toLowerCase().replace(/\s+/g, ' ');
          };
          const signIn = matches('[data-testid="login-button"],[data-testid="signin-button"]') ||
            controls.some(element => /^(log in|sign in|entrar|iniciar sess[aã]o|fazer login)$/.test(label(element)));
          const active = matches('$markers') || controls.some(element =>
            /^(open (?:account|profile|user) menu|account menu|profile menu|(?:abrir (?:o )?)?menu (?:da conta|do perfil|do usu[aá]rio)|log out|sign out|sair da conta)$/.test(label(element)));
          if (signIn === active) return 'UNKNOWN';
          return active ? 'ACTIVE' : 'SIGN_IN';
        })()
    """.trimIndent()
}
