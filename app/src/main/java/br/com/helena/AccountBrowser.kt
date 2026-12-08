package br.com.helena

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.webkit.CookieManager
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.mutableStateMapOf
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal data class PageState(
    val host: String? = null,
    val canGoBack: Boolean = false,
    val loading: Boolean = false,
    val notice: String? = null,
    val blocked: BlockedNavigation? = null,
    val signInRecovery: SignInRecovery? = null
) {
    fun interruptSignIn(host: String?): PageState = when (signInRecovery) {
        SignInRecovery.SCHEDULED, SignInRecovery.FAILED -> this
        SignInRecovery.RETURNING -> copy(loading = false, signInRecovery = SignInRecovery.FAILED)
        null -> copy(
            loading = false,
            notice = "Esta conta pediu entrada com ${externalIdentityName(host)}. A entrada por e-mail depende dos métodos disponíveis na conta.",
            signInRecovery = SignInRecovery.SCHEDULED
        )
    }
}

internal enum class SignInRecovery { SCHEDULED, RETURNING, FAILED }

internal data class BlockedNavigation(
    val route: BrowserRoute,
    val host: String?,
    val externalLink: String? = null
)

internal class AccountBrowser(
    private val activity: MainActivity,
    private val workspace: Workspace,
    restoredHistory: Bundle?,
    private val pickFile: (Intent) -> Unit
) {
    val supportsProfiles: Boolean by lazy {
        try {
            WebView.getCurrentWebViewPackage() != null &&
                WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        } catch (_: RuntimeException) {
            false
        } catch (_: LinkageError) {
            // A missing or broken WebView can fail during initialization of AndroidX WebKit.
            false
        }
    }

    private val launcher = BrowserLauncher(activity)
    private val pages = mutableStateMapOf<String, PageState>()
    private val views = LinkedHashMap<String, WebView>()
    private val history = Bundle(restoredHistory ?: Bundle())
    private val cookies = mutableMapOf<String, CookieManager>()
    private val pendingPages = mutableMapOf<String, String>()
    private var visibleTab: String? = null
    private var fileRequest: ValueCallback<Array<Uri>>? = null
    private var fileTab: String? = null
    private var pickerOpen = false

    fun state(id: String): PageState = pages[id] ?: PageState()

    fun attach(container: FrameLayout, tab: AccountTab) {
        val view = views.remove(tab.id) ?: create(tab)
        views[tab.id] = view
        visibleTab = tab.id
        (view.parent as? ViewGroup)?.removeView(view)
        container.addView(view, FrameLayout.LayoutParams(-1, -1))
        view.onResume()
        if (views.size > 3) release(views.keys.first(), keepHistory = true)
    }

    fun detach(container: FrameLayout) {
        (container.getChildAt(0) as? WebView)?.let { view ->
            if (views[visibleTab] === view) visibleTab = null
            view.onPause()
        }
        container.removeAllViews()
        crashedContainers.entries.removeAll { it.value.get() === container }
    }

    fun back(tab: AccountTab) {
        val view = views[tab.id] ?: return
        val offset = view.backOffset(tab) ?: return
        view.goBackOrForward(offset)
    }

    private fun WebView.backOffset(tab: AccountTab): Int? {
        if (!canGoBack()) return null
        if (tab.provider != Provider.CHATGPT) return -1
        val entries = copyBackForwardList()
        return previousPageOffset(entries.currentIndex) { index ->
            val entry = entries.getItemAtIndex(index) ?: return@previousPageOffset false
            val url = entry.url ?: return@previousPageOffset false
            val current = httpsUri(url) ?: return@previousPageOffset false
            val original = entry.originalUrl?.let(::httpsUri)
            route(tab, url) == BrowserRoute.INTERNAL &&
                !isChatGptSignInPage(current.host, current.path) &&
                !isChatGptSignInPage(original?.host, original?.path)
        }
    }

    fun reload(tab: AccountTab) {
        if (state(tab.id).blocked != null || state(tab.id).signInRecovery != null) {
            returnToService(tab)
            return
        }
        val view = views[tab.id]
        if (view == null) {
            crashedContainers.remove(tab.id)?.get()?.let { attach(it, tab) }
            return
        }
        pages[tab.id] = state(tab.id).copy(notice = null)
        if (view.url == null || state(tab.id).host == null) view.loadUrl(tab.home) else view.reload()
    }

    fun startInternalLogin(tab: AccountTab) = navigate(tab, tab.provider.internalLoginPage)

    fun returnToService(tab: AccountTab) = navigate(tab, workspace.conversationPage(tab) ?: tab.home)

    suspend fun prepareMediaConversation(tab: AccountTab) {
        val visible = withTimeoutOrNull(10000L) {
            while (visibleTab != tab.id || views[tab.id] == null) delay(150)
            true
        }
        if (visible != true) throw ApiFailure("Abra a aba ${tab.label} para continuar.")
        navigate(tab, tab.provider.home)
    }

    suspend fun runMediaScript(tab: AccountTab, script: String): String {
        if (visibleTab != tab.id || tab.provider != Provider.CHATGPT) return "wait"
        val view = views[tab.id] ?: return "wait"
        val address = view.url?.let(::httpsUri) ?: return "wait"
        val current = state(tab.id)
        if (current.signInRecovery != null || isChatGptSignInPage(address.host, address.path)) return "sign-in"
        if (current.loading || current.blocked != null || address.host !in tab.provider.embeddedHosts) return "wait"
        return suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(script) { value ->
                if (continuation.isActive) {
                    val result = runCatching { org.json.JSONTokener(value).nextValue() as? String }.getOrNull()
                    continuation.resume(result ?: "wait")
                }
            }
        }
    }

    private fun navigate(tab: AccountTab, address: String, signInNotice: String? = null) {
        val view = views[tab.id]
        val next = PageState(
            host = httpsUri(address)?.host,
            loading = true,
            notice = signInNotice,
            signInRecovery = signInNotice?.let { SignInRecovery.RETURNING }
        )
        pages[tab.id] = next
        if (view == null) {
            pendingPages[tab.id] = address
            crashedContainers.remove(tab.id)?.get()?.let { attach(it, tab) }
        } else {
            view.stopLoading()
            view.loadUrl(address)
            if (next.signInRecovery == SignInRecovery.RETURNING) {
                view.postDelayed({
                    if (views[tab.id] === view && state(tab.id) === next) showPageError(tab.id)
                }, 15000L)
            }
        }
    }

    private fun route(tab: AccountTab, url: String): BrowserRoute {
        val parsed = httpsUri(url) ?: return BrowserRoute.UNSUPPORTED
        return browserRoute(tab.provider, parsed.scheme, parsed.host, parsed.port)
    }

    fun openInBrowser(address: String) {
        launcher.open(address)
    }

    fun openChatGptInChrome() {
        launcher.open(Provider.CHATGPT.home, onlyChrome = true)
    }

    fun cookieManagers(): List<CookieManager> = cookies.values.toList()

    fun resize() {
        views.values.forEach { it.invalidate() }
    }

    fun saveHistory(): Bundle {
        val state = Bundle()
        val ids = (listOfNotNull(visibleTab) + views.keys.toList().asReversed() + history.keySet()).distinct()
        var remaining = MaxSavedHistoryBytes
        for (id in ids) {
            if (state(id).signInRecovery != null) continue
            val snapshot = views[id]?.let(::capture) ?: history.getBundle(id) ?: continue
            val size = snapshot.parcelSize()
            if (size <= remaining) {
                state.putBundle(id, snapshot)
                remaining -= size
            }
        }
        return state
    }

    private fun capture(view: WebView): Bundle? {
        val saved = Bundle()
        if (view.saveState(saved) == null) return null
        return saved.takeIf { it.parcelSize() <= MaxTabHistoryBytes }
    }

    private fun Bundle.parcelSize(): Int {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(this)
            parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }

    fun deleteProfile(name: String): Boolean {
        if (!supportsProfiles) return false
        val store = ProfileStore.getInstance()
        return try {
            store.deleteProfile(name)
            true
        } catch (_: IllegalStateException) {
            // The WebView provider may still be using the profile. Retry on the next launch.
            false
        }
    }

    fun drop(id: String) {
        release(id)
        history.remove(id)
        pendingPages.remove(id)
        workspace.forgetPage(id)
        crashedContainers.remove(id)
        pages.remove(id)
        cookies.remove(id)
    }

    fun destroy() {
        views.keys.toList().forEach { release(it) }
    }

    private fun release(id: String, keepHistory: Boolean = false) {
        if (fileTab == id) {
            fileRequest?.onReceiveValue(null)
            fileRequest = null
            fileTab = null
        }
        val view = views.remove(id) ?: return
        if (visibleTab == id) visibleTab = null
        if (keepHistory && state(id).signInRecovery == null) capture(view)?.let { history.putBundle(id, it) }
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    suspend fun checkSessions(tabs: List<AccountTab>): String {
        val states = mutableMapOf<String, TabSession>()
        val internal = tabs.filter { tab ->
            when {
                !tab.usesInternalBrowser(supportsProfiles) -> {
                    states[tab.id] = if (tab.provider.embeddedHosts.isEmpty()) TabSession.EXTERNAL
                    else TabSession.WEBVIEW_REQUIRED
                    false
                }
                state(tab.id).signInRecovery != null -> {
                    states[tab.id] = TabSession.EXTERNAL_SIGN_IN
                    false
                }
                else -> true
            }
        }
        withTimeoutOrNull(22_000) {
            for (tab in internal.sortedByDescending { it.id in views }) {
                states[tab.id] = try {
                    withTimeoutOrNull(5_000) {
                        val view = views[tab.id]
                        if (view != null && view.url != null) waitForSession(view, tab)
                        else checkTemporaryView(tab)
                    } ?: TabSession.UNKNOWN
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: RuntimeException) {
                    TabSession.UNKNOWN
                } catch (_: LinkageError) {
                    TabSession.UNKNOWN
                }
            }
        }
        return sessionReport(tabs, states)
    }

    private suspend fun waitForSession(view: WebView, tab: AccountTab, failed: () -> Boolean = { false }): TabSession {
        val script = sessionProbeScript(tab.provider)
        var last: Pair<String?, TabSession>? = null
        while (!failed()) {
            val currentUrl = view.url
            if (currentUrl != null && route(tab, currentUrl) == BrowserRoute.INTERNAL) {
                val verdict = suspendCancellableCoroutine { continuation ->
                    view.evaluateJavascript(script) { result ->
                        if (continuation.isActive) continuation.resume(
                            TabSession.entries.firstOrNull { result == "\"${it.name}\"" } ?: TabSession.UNKNOWN
                        )
                    }
                }
                val reading = currentUrl to verdict
                if (verdict != TabSession.UNKNOWN && view.url == currentUrl) {
                    if (reading == last) return verdict
                    last = reading
                } else last = null
            } else last = null
            delay(450)
        }
        return TabSession.UNKNOWN
    }

    private suspend fun checkTemporaryView(tab: AccountTab): TabSession {
        val view = WebView(activity)
        var failed = false
        var destroyed = false
        try {
            WebViewCompat.setProfile(view, tab.profile)
            configure(view)
            val width = activity.resources.displayMetrics.widthPixels.coerceAtLeast(1)
            val height = activity.resources.displayMetrics.heightPixels.coerceAtLeast(1)
            view.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, width, height)
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame && route(tab, request.url.toString()) != BrowserRoute.INTERNAL

                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    if (route(tab, url) != BrowserRoute.INTERNAL) {
                        failed = true
                        view.stopLoading()
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failed = true
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) failed = true
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    failed = true
                    destroyed = true
                    view.destroy()
                    return true
                }
            }
            view.loadUrl(tab.home)
            return waitForSession(view, tab) { failed }
        } finally {
            if (!destroyed) view.destroy()
        }
    }

    private fun configure(view: WebView) {
        view.settings.apply {
            // These provider sites require JavaScript and DOM storage.
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
    }

    private fun create(tab: AccountTab): WebView {
        val view = WebView(activity)
        WebViewCompat.setProfile(view, tab.profile)
        cookies[tab.id] = WebViewCompat.getProfile(view).cookieManager
        configure(view)
        view.webViewClient = client(tab)
        view.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                if (pickerOpen || views[tab.id] !== webView || webView.parent == null) {
                    callback.onReceiveValue(null)
                    return true
                }
                val acceptedTypes = params.acceptTypes.filter { it.contains('/') }.distinct()
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = acceptedTypes.singleOrNull() ?: "*/*"
                    if (acceptedTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, acceptedTypes.toTypedArray())
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                }
                pickerOpen = true
                fileTab = tab.id
                fileRequest = callback
                try {
                    pickFile(intent)
                } catch (_: ActivityNotFoundException) {
                    completeFileRequest(0, null)
                }
                return true
            }
        }
        view.setDownloadListener { _, _, _, _, _ ->
            pages[tab.id] = state(tab.id).copy(notice = "Abra o serviço no navegador para baixar arquivos.")
        }
        pendingPages.remove(tab.id)?.let { address ->
            history.remove(tab.id)
            view.loadUrl(address)
            return view
        }
        val interrupted = state(tab.id)
        if (interrupted.signInRecovery != null) {
            history.remove(tab.id)
            if (interrupted.signInRecovery != SignInRecovery.FAILED) {
                view.post {
                    if (views[tab.id] === view && state(tab.id) === interrupted) {
                        navigate(tab, tab.home, interrupted.notice)
                    }
                }
            }
            return view
        }
        val snapshot = history.getBundle(tab.id)
        history.remove(tab.id)
        val restored = snapshot?.let { view.restoreState(it) }
        val currentUrl = restored?.currentItem?.url
        if (currentUrl == null) {
            view.loadUrl(workspace.conversationPage(tab) ?: tab.home)
        } else {
            pages[tab.id] = PageState(
                host = httpsUri(currentUrl)?.host,
                canGoBack = view.backOffset(tab) != null,
                loading = true
            )
        }
        return view
    }

    fun completeFileRequest(resultCode: Int, data: Intent?) {
        pickerOpen = false
        val callback = fileRequest
        fileRequest = null
        fileTab = null
        val uris = if (resultCode == android.app.Activity.RESULT_OK && data != null) {
            val items = data.clipData
            val candidates = if (items == null) listOfNotNull(data.data)
                else List(items.itemCount) { items.getItemAt(it).uri }.filterNotNull()
            candidates.filter { it.scheme == "content" }.takeIf { it.isNotEmpty() }?.toTypedArray()
        } else null
        callback?.onReceiveValue(uris)
    }

    private fun client(tab: AccountTab) = object : WebViewClient() {
        private fun allowed(url: String): Boolean = route(tab, url) == BrowserRoute.INTERNAL

        private fun showBlocked(view: WebView, url: String, decision: BrowserRoute, tapped: Boolean = false) {
            val current = state(tab.id)
            if (decision == BrowserRoute.EXTERNAL_SIGN_IN) {
                val interrupted = current.interruptSignIn(httpsUri(url)?.host)
                if (interrupted === current) return
                pages[tab.id] = interrupted
                if (interrupted.signInRecovery == SignInRecovery.SCHEDULED) {
                    view.post {
                        if (views[tab.id] === view && state(tab.id) === interrupted) {
                            navigate(tab, tab.home, interrupted.notice)
                        }
                    }
                }
                return
            }
            val external = if (tapped && decision == BrowserRoute.EXTERNAL_LINK) url else null
            pages[tab.id] = current.copy(
                loading = false,
                canGoBack = view.backOffset(tab) != null,
                notice = null,
                blocked = BlockedNavigation(decision, httpsUri(url)?.host, external),
                signInRecovery = null
            )
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url.toString()
            val decision = route(tab, url)
            if (decision == BrowserRoute.INTERNAL) return false
            showBlocked(view, url, decision, request.hasGesture())
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            val decision = route(tab, url)
            if (decision != BrowserRoute.INTERNAL) {
                view.stopLoading()
                showBlocked(view, url, decision)
                return
            }
            val current = state(tab.id)
            if (current.blocked == null && current.signInRecovery == null) {
                pages[tab.id] = PageState(
                    host = Uri.parse(url).host, canGoBack = view.backOffset(tab) != null, loading = true
                )
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            val current = state(tab.id)
            if (!allowed(url) || current.blocked != null || current.signInRecovery != null) return
            pages[tab.id] = current.copy(host = Uri.parse(url).host, canGoBack = view.backOffset(tab) != null)
            workspace.rememberConversation(tab, url)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            val current = state(tab.id)
            if (current.signInRecovery == SignInRecovery.RETURNING && allowed(url) && view.url == url) {
                pages[tab.id] = current.copy(
                    host = Uri.parse(url).host,
                    loading = false,
                    signInRecovery = null,
                    canGoBack = view.backOffset(tab) != null
                )
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            val current = state(tab.id)
            if (current.signInRecovery == null && current.blocked == null && allowed(url) && view.url == url) {
                pages[tab.id] = current.copy(loading = false, canGoBack = view.backOffset(tab) != null)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) showPageError(tab.id)
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame) showPageError(tab.id)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val parent = view.parent as? FrameLayout
            release(tab.id)
            history.remove(tab.id)
            pages[tab.id] = PageState(
                notice = "A página foi interrompida pelo Android. Tente recarregar."
            )
            if (parent != null) crashedContainers[tab.id] = java.lang.ref.WeakReference(parent)
            return true
        }
    }

    private val crashedContainers = mutableMapOf<String, java.lang.ref.WeakReference<FrameLayout>>()

    private fun showPageError(id: String) {
        val current = state(id)
        if (current.blocked == null) {
            when (current.signInRecovery) {
                SignInRecovery.RETURNING -> pages[id] = current.copy(loading = false, signInRecovery = SignInRecovery.FAILED)
                null -> pages[id] = current.copy(loading = false, notice = "A página não respondeu. Tente recarregar.")
                else -> Unit
            }
        }
    }

    private companion object {
        const val MaxTabHistoryBytes = 96 * 1024
        const val MaxSavedHistoryBytes = 256 * 1024
    }
}
