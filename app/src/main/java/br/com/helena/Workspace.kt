package br.com.helena

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class Provider(
    val title: String,
    val home: String,
    val embeddedHosts: Set<String> = emptySet(),
    /**
     * Somente os quatro provedores internos históricos podem usar recursos
     * nativos (scripts de sessão/cota, ponte de download blob, leitura de
     * página). Provedores novos e sites personalizados são apenas navegação
     * isolada, sem interfaces nativas expostas à página.
     */
    val nativeCapabilities: Boolean = false
) {
    CHATGPT("ChatGPT", "https://chatgpt.com", setOf("chatgpt.com", "www.chatgpt.com", "chat.openai.com", "auth.openai.com", "auth0.openai.com"), nativeCapabilities = true),
    CLAUDE("Claude", "https://claude.ai", setOf("claude.ai", "www.claude.ai"), nativeCapabilities = true),
    // Hosts exatos de entrada. Redirecionamentos para outros hosts não são
    // autorizados até validação física de cada fluxo de login.
    GEMINI("Gemini", "https://gemini.google.com", setOf("gemini.google.com")),
    PERPLEXITY("Perplexity", "https://www.perplexity.ai", setOf("www.perplexity.ai", "perplexity.ai"), nativeCapabilities = true),
    COPILOT("Copilot", "https://copilot.microsoft.com", setOf("copilot.microsoft.com")),
    DEEPSEEK("DeepSeek", "https://chat.deepseek.com", setOf("chat.deepseek.com"), nativeCapabilities = true),
    // 0.8.4.1 · 001 · Login observado no aparelho passa por auth.muse.ai (host exato, sem curinga) e volta a muse.ai.
    MUSE("Muse", "https://muse.ai", setOf("muse.ai", "auth.muse.ai")),
    GROK("Grok", "https://grok.com", setOf("grok.com")),
    MISTRAL("Mistral Le Chat", "https://chat.mistral.ai", setOf("chat.mistral.ai")),
    QWEN("Qwen Chat", "https://chat.qwen.ai", setOf("chat.qwen.ai")),
    // Painel/chat do OpenRouter a confirmar fisicamente; não presumir caminho.
    OPENROUTER("OpenRouter", "https://openrouter.ai", setOf("openrouter.ai")),
    CUSTOM("Outro site", "")
}

internal data class AccountTab(
    val id: String,
    val provider: Provider,
    val label: String,
    val home: String,
    val email: String? = null,
    val originProject: String? = null
) {
    val profile: String get() = "helena-$id"
    val host: String get() = Uri.parse(home).host.orEmpty().lowercase()

    /**
     * Origem autorizada desta aba. Para "Outro site", é somente o host exato
     * escolhido pelo usuário nesta aba — nunca uma lista global nem todos os
     * subdomínios. Endereço personalizado inseguro não autoriza host algum,
     * mas a aba existente é preservada.
     */
    val allowedHosts: Set<String>
        get() = if (provider == Provider.CUSTOM) {
            customTabHost(home)?.let { setOf(it) }.orEmpty()
        } else {
            provider.embeddedHosts
        }

    val nativeCapabilities: Boolean get() = provider.nativeCapabilities

    /** H-SEC-01: hosts da ponte/scripts nativos, separados dos de navegacao. Login nunca entra. */
    val bridgeHosts: Set<String>
        get() = if (!provider.nativeCapabilities) emptySet()
            else provider.embeddedHosts - setOf("auth.openai.com", "auth0.openai.com", "auth.muse.ai", "accounts.google.com")

    fun usesInternalBrowser(supportsProfiles: Boolean): Boolean =
        supportsProfiles && allowedHosts.isNotEmpty()
}

internal fun httpsUri(value: String): Uri? {
    val parsed = Uri.parse(value)
    return parsed.takeIf {
        it.scheme == "https" && !it.host.isNullOrBlank() &&
            it.userInfo == null && !it.encodedAuthority.orEmpty().contains('%') &&
            !value.any { character -> character.isWhitespace() || character == '\\' || character.isISOControl() }
    }
}

internal fun newTab(
    provider: Provider,
    label: String = provider.title,
    home: String = provider.home,
    email: String? = null
) = AccountTab(UUID.randomUUID().toString(), provider, label, home, email)

private val WebEmailPattern = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")

internal fun webEmailOrNull(value: String): String? =
    value.trim().takeIf { it.length <= 254 && WebEmailPattern.matches(it) && it.none(Char::isISOControl) }

internal fun List<String>.withWebEmail(email: String): List<String> =
    if (any { it.equals(email, ignoreCase = true) }) this
    else (this + email).sortedWith(String.CASE_INSENSITIVE_ORDER)

internal fun nextAccountLabel(base: String, tabs: List<AccountTab>): String {
    val names = tabs.map { normalizedLabel(it.label) }.toSet()
    val title = base.take(48).trimEnd()
    if (normalizedLabel(title) !in names) return title
    return (2..tabs.size + 1).asSequence()
        .map { index ->
            val suffix = " Conta $index"
            title.take(48 - suffix.length).trimEnd() + suffix
        }
        .first { normalizedLabel(it) !in names }
}

internal fun decodeAccountTabs(json: String): List<AccountTab> {
    val array = JSONArray(json)
    return List(array.length()) { index ->
        val item = array.getJSONObject(index)
        AccountTab(
            item.getString("id"),
            Provider.valueOf(item.getString("provider")),
            item.getString("label"),
            item.getString("home"),
            item.optString("email").let(::webEmailOrNull),
            item.optString("originProject").takeIf { it.isNotBlank() }
        )
    }
}

internal fun encodeAccountTabs(tabs: List<AccountTab>): String {
    val array = JSONArray()
    for (tab in tabs) {
        val item = JSONObject().put("id", tab.id).put("provider", tab.provider.name)
            .put("label", tab.label).put("home", tab.home)
        tab.email?.let { item.put("email", it) }
        tab.originProject?.let { item.put("originProject", it) }
        array.put(item)
    }
    return array.toString()
}

internal class Workspace(context: Context) {
    private val preferences = context.getSharedPreferences("workspace", Context.MODE_PRIVATE)
    val selectedId: String? get() = preferences.getString("selected", null)
    val showAssistant: Boolean get() = preferences.getBoolean("assistant", selectedId == null)
    val removedProfiles: Set<String> get() = preferences.getStringSet("removed", emptySet()).orEmpty()

    fun tabs(): List<AccountTab> {
        preferences.getString("tabs", null)?.let { return decodeAccountTabs(it) }
        synchronized(TabRegistryLock) {
            preferences.getString("tabs", null)?.let { return decodeAccountTabs(it) }
            val initial = listOf(Provider.CHATGPT, Provider.CLAUDE, Provider.GEMINI).map { newTab(it) }
            save(initial, selectedId)
            return initial
        }
    }

    // Remember which tab was authenticating, without storing its URL or the code.
    val pendingWebSignIn: String? get() = preferences.getString("web-sign-in-tab", null)

    fun rememberWebSignIn(id: String?) {
        if (pendingWebSignIn != id) preferences.edit().putString("web-sign-in-tab", id).apply()
    }

    fun selectTab(id: String?) {
        if (selectedId != id) preferences.edit().putString("selected", id).apply()
    }

    fun savedWebEmails(): List<String> = preferences.getStringSet("web-emails", null)
        .orEmpty().sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun save(tabs: List<AccountTab>, selected: String?, removed: String? = null, emails: List<String>? = null) {
        val encoded = encodeAccountTabs(tabs)
        val registryChanged = preferences.getString("tabs", null) != encoded
        val edit = preferences.edit().putString("tabs", encoded).putString("selected", selected)
        if (removed != null) edit.putStringSet("removed", removedProfiles + removed)
        if (emails != null) edit.putStringSet("web-emails", emails.toSet())
        if (registryChanged || removed != null) edit.commit() else edit.apply()
    }

    fun employees(): List<Employee> = preferences.getString("office-v1", null)
        ?.let { decodeOffice(JSONArray(it)) }.orEmpty()

    fun saveEmployees(employees: List<Employee>) {
        check(preferences.edit().putString("office-v1", encodeOffice(employees).toString()).commit()) {
            "Não foi possível salvar a equipe."
        }
    }

    fun mergePortableWorkspace(backup: PortableBackup): WorkspaceRestore {
        val currentTabs = tabs()
        val currentOffice = employees()
        val tabPlan = planOfficeTabRestore(currentTabs, backup.tabs) { sourceId ->
            preferences.getString("office-import-$sourceId", null)
        }
        val mergedOffice = mergeOffice(currentOffice, backup.employees, tabPlan.bindings)
        val edit = preferences.edit().putString("tabs", encodeAccountTabs(tabPlan.tabs))
            .putString("office-v1", encodeOffice(mergedOffice).toString())
        for ((sourceId, tabId) in tabPlan.bindings) {
            if (sourceId != tabId) edit.putString("office-import-$sourceId", tabId)
        }
        check(edit.commit()) { "Não foi possível guardar as abas e a equipe." }
        return WorkspaceRestore(tabPlan.tabs.size - currentTabs.size, mergedOffice.size - currentOffice.size)
    }

    fun setAssistantVisible(visible: Boolean) {
        preferences.edit().putBoolean("assistant", visible).apply()
    }

    fun conversationPage(tab: AccountTab): String? = preferences.getString("page-${tab.id}", null)
        ?.let { conversationAddress(tab, it) }

    fun rememberConversation(tab: AccountTab, address: String) {
        val page = conversationAddress(tab, address) ?: return
        if (page != conversationPage(tab)) preferences.edit().putString("page-${tab.id}", page).apply()
    }

    fun forgetPage(id: String) {
        preferences.edit().remove("page-$id").apply()
    }

    fun conversationAddress(tab: AccountTab, address: String): String? =
        durableConversationAddress(tab.provider, address)

    fun forgetRemoved(profile: String) {
        preferences.edit().putStringSet("removed", removedProfiles - profile).apply()
    }

    private companion object {
        val TabRegistryLock = Any()
    }

}
