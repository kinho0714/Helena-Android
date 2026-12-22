package androidx.webkit
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
object WebViewFeature { const val MULTI_PROFILE = "MULTI_PROFILE"; const val WEB_MESSAGE_LISTENER = "WEB_MESSAGE_LISTENER"; const val DOCUMENT_START_SCRIPT = "DOCUMENT_START_SCRIPT"
    @JvmStatic fun isFeatureSupported(f: String): Boolean = stub() }
interface Profile { val name: String; val cookieManager: android.webkit.CookieManager }
interface ProfileStore { fun getOrCreateProfile(name: String): Profile; fun getProfile(name: String): Profile?; val allProfileNames: List<String>; fun deleteProfile(name: String): Boolean
    companion object { @JvmStatic fun getInstance(): ProfileStore = stub() } }
class WebMessageCompat { val data: String? get() = stub() }
class JavaScriptReplyProxy
class ScriptHandler { fun remove() { stub() } }
object WebViewCompat {
    fun interface WebMessageListener { fun onPostMessage(view: android.webkit.WebView, message: WebMessageCompat, sourceOrigin: android.net.Uri, isMainFrame: Boolean, replyProxy: JavaScriptReplyProxy) }
    @JvmStatic fun setProfile(view: android.webkit.WebView, name: String) { stub() }
    @JvmStatic fun getProfile(view: android.webkit.WebView): Profile = stub()
    @JvmStatic fun addWebMessageListener(view: android.webkit.WebView, name: String, origins: Set<String>, listener: WebMessageListener) { stub() }
    @JvmStatic fun addDocumentStartJavaScript(view: android.webkit.WebView, script: String, origins: Set<String>): ScriptHandler = stub()
}
