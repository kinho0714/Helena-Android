package br.com.helena

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class Provider(
    val title: String,
    val home: String,
    val embeddedHosts: Set<String> = emptySet()
) {
    CHATGPT("ChatGPT", "https://chatgpt.com", setOf("chatgpt.com", "www.chatgpt.com", "chat.openai.com", "auth.openai.com", "auth0.openai.com")),
    CLAUDE("Claude", "https://claude.ai", setOf("claude.ai", "www.claude.ai")),
    GEMINI("Gemini", "https://gemini.google.com"),
    PERPLEXITY("Perplexity", "https://www.perplexity.ai", setOf("www.perplexity.ai", "perplexity.ai")),
    COPILOT("Copilot", "https://copilot.microsoft.com"),
    DEEPSEEK("DeepSeek", "https://chat.deepseek.com", setOf("chat.deepseek.com")),
    CUSTOM("Outro site", "")
}

internal data class AccountTab(
    val id: String,
    val provider: Provider,
    val label: String,
    val home: String,
    val email: String? = null
) {
    val profile: String get() = "helena-$id"
    val host: String get() = Uri.parse(home).host.orEmpty()

    fun usesInternalBrowser(supportsProfiles: Boolean): Boolean =
        supportsProfiles && provider.embeddedHosts.isNotEmpty()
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
            item.optString("email").let(::webEmailOrNull)
        )
    }
}

internal fun encodeAccountTabs(tabs: List<AccountTab>): String {
    val array = JSONArray()
    for (tab in tabs) {
        val item = JSONObject().put("id", tab.id).put("provider", tab.provider.name)
            .put("label", tab.label).put("home", tab.home)
        tab.email?.let { item.put("email", it) }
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
        val json = preferences.getString("tabs", null)
            ?: return listOf(Provider.CHATGPT, Provider.CLAUDE, Provider.GEMINI)
                .map { newTab(it) }
                .also { initial -> save(initial, selectedId) }
        return decodeAccountTabs(json)
    }

    fun savedWebEmails(): List<String> = preferences.getStringSet("web-emails", null)
        .orEmpty().sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun save(tabs: List<AccountTab>, selected: String?, removed: String? = null, emails: List<String>? = null) {
        val edit = preferences.edit().putString("tabs", encodeAccountTabs(tabs)).putString("selected", selected)
        if (removed != null) edit.putStringSet("removed", removedProfiles + removed)
        if (emails != null) edit.putStringSet("web-emails", emails.toSet())
        edit.apply()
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

    private fun conversationAddress(tab: AccountTab, address: String): String? {
        val url = httpsUri(address) ?: return null
        if (url.host != tab.host || url.port !in listOf(-1, 443)) return null
        val path = url.encodedPath ?: return null
        val pattern = when (tab.provider) {
            Provider.CHATGPT -> chatGptConversation
            Provider.CLAUDE -> claudeConversation
            Provider.DEEPSEEK -> deepSeekConversation
            else -> return null
        }
        return if (pattern.matches(path)) "https://${tab.host}$path" else null
    }

    private companion object {
        val chatGptConversation = Regex("/(?:g/[A-Za-z0-9_-]+/)?c/[A-Za-z0-9_-]{8,100}/?")
        val claudeConversation = Regex("/chat/[A-Za-z0-9_-]{8,100}/?")
        val deepSeekConversation = Regex("/a/chat/s/[A-Za-z0-9_-]{8,100}/?")
    }

    fun forgetRemoved(profile: String) {
        preferences.edit().putStringSet("removed", removedProfiles - profile).apply()
    }
}
