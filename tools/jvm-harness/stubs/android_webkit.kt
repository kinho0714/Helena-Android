package android.webkit
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
class MimeTypeMap { fun getExtensionFromMimeType(m: String?): String? = stub(); fun getMimeTypeFromExtension(e: String?): String? = stub(); companion object { @JvmStatic fun getSingleton(): MimeTypeMap = stub() } }
fun interface ValueCallback<T> { fun onReceiveValue(value: T) }
fun interface DownloadListener { fun onDownloadStart(url: String, userAgent: String, contentDisposition: String, mimetype: String, contentLength: Long) }
abstract class WebSettings {
    open var javaScriptEnabled: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var domStorageEnabled: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var userAgentString: String? get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var mediaPlaybackRequiresUserGesture: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var javaScriptCanOpenWindowsAutomatically: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var setSupportMultipleWindows: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var allowFileAccess: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var allowContentAccess: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var mixedContentMode: Int get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var loadWithOverviewMode: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var useWideViewPort: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var builtInZoomControls: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var displayZoomControls: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var cacheMode: Int get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var safeBrowsingEnabled: Boolean get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open fun setSupportMultipleWindows(v: Boolean) { stub() }
    open fun setSupportZoom(v: Boolean) { stub() }
    companion object { const val MIXED_CONTENT_NEVER_ALLOW = 1; const val LOAD_DEFAULT = -1 }
}
class WebBackForwardList { val currentIndex: Int get() = stub(); val size: Int get() = stub(); fun getItemAtIndex(i: Int): WebHistoryItem? = stub(); val currentItem: WebHistoryItem? get() = stub() }
class WebHistoryItem { val url: String get() = stub(); val originalUrl: String get() = stub(); val title: String? get() = stub() }
open class WebView(context: android.content.Context) : android.widget.FrameLayout(context) {
    open val url: String? get() = stub()
    open val title: String? get() = stub()
    open val settings: WebSettings get() = stub()
    open var webViewClient: WebViewClient get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open var webChromeClient: WebChromeClient? get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open val hitTestResult: HitTestResult get() = stub()
    open fun evaluateJavascript(script: String, callback: ValueCallback<String>?) { stub() }
    open fun loadUrl(url: String) { stub() }
    open fun loadUrl(url: String, headers: Map<String, String>) { stub() }
    open fun stopLoading() { stub() }
    open fun destroy() { stub() }
    open fun reload() { stub() }
    open fun onResume() { stub() }
    open fun onPause() { stub() }
    open fun goBack() { stub() }
    open fun canGoBack(): Boolean = stub()
    open fun goBackOrForward(steps: Int) { stub() }
    open fun canGoBackOrForward(steps: Int): Boolean = stub()
    open fun copyBackForwardList(): WebBackForwardList = stub()
    open fun clearHistory() { stub() }
    open fun saveState(state: android.os.Bundle): WebBackForwardList? = stub()
    open fun restoreState(state: android.os.Bundle): WebBackForwardList? = stub()
    open fun postDelayed(action: Runnable, delay: Long): Boolean = stub()
    open fun measure(w: Int, h: Int) { stub() }
    open fun layout(l: Int, t: Int, r: Int, b: Int) { stub() }
    open fun setOnLongClickListener(listener: ((android.view.View) -> Boolean)?) { stub() }
    open fun setDownloadListener(listener: DownloadListener?) { stub() }
    class HitTestResult { val type: Int get() = stub(); val extra: String? get() = stub()
        companion object { const val IMAGE_TYPE = 5; const val SRC_IMAGE_ANCHOR_TYPE = 8; const val SRC_ANCHOR_TYPE = 7; const val UNKNOWN_TYPE = 0 } }
    companion object { @JvmStatic fun getCurrentWebViewPackage(): android.content.pm.PackageInfo? = stub(); @JvmStatic fun setWebContentsDebuggingEnabled(v: Boolean) { stub() } }
}
abstract class WebResourceRequest { abstract val url: android.net.Uri; abstract val isForMainFrame: Boolean; abstract val method: String; abstract fun hasGesture(): Boolean; abstract val requestHeaders: Map<String, String> }
abstract class WebResourceError { abstract val errorCode: Int; abstract val description: CharSequence }
open class WebResourceResponse(mime: String?, encoding: String?, data: java.io.InputStream?) { open val statusCode: Int get() = stub(); open val reasonPhrase: String? get() = stub() }
abstract class RenderProcessGoneDetail { abstract fun didCrash(): Boolean; abstract fun rendererPriorityAtExit(): Int }
open class WebViewClient {
    open fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
    open fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {}
    open fun onPageFinished(view: WebView, url: String) {}
    open fun onPageCommitVisible(view: WebView, url: String) {}
    open fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {}
    open fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {}
    open fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {}
    open fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean = false
}
open class WebChromeClient {
    open fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<android.net.Uri>>, fileChooserParams: FileChooserParams): Boolean = false
    open fun onProgressChanged(view: WebView, newProgress: Int) {}
    open fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean = false
    abstract class FileChooserParams { abstract val acceptTypes: Array<String>; abstract val mode: Int; abstract fun createIntent(): android.content.Intent
        companion object { const val MODE_OPEN = 0; const val MODE_OPEN_MULTIPLE = 1; @JvmStatic fun parseResult(code: Int, data: android.content.Intent?): Array<android.net.Uri>? = stub() } }
}
abstract class CookieManager {
    abstract fun getCookie(url: String): String?
    abstract fun setCookie(url: String, value: String)
    abstract fun setCookie(url: String, value: String, callback: ValueCallback<Boolean>?)
    abstract fun flush()
    abstract fun removeAllCookies(callback: ValueCallback<Boolean>?)
    abstract fun setAcceptCookie(accept: Boolean)
    abstract fun setAcceptThirdPartyCookies(view: WebView, accept: Boolean)
    companion object { @JvmStatic fun getInstance(): CookieManager = stub() }
}
object URLUtil { @JvmStatic fun isHttpsUrl(url: String?): Boolean = stub(); @JvmStatic fun guessFileName(url: String?, cd: String?, mime: String?): String = stub(); @JvmStatic fun isValidUrl(url: String?): Boolean = stub() }
