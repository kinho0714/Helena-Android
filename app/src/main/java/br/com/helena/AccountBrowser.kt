package br.com.helena

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.util.Base64
import android.webkit.URLUtil
import androidx.lifecycle.lifecycleScope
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import java.io.File
import org.json.JSONObject
import org.json.JSONTokener

internal data class PageState(
    val host: String? = null,
    val canGoBack: Boolean = false,
    val loading: Boolean = false,
    val notice: String? = null,
    val blocked: BlockedNavigation? = null,
    val signInRecovery: SignInRecovery? = null,
    val federatedHost: String? = null,
    val loginInterrupted: Boolean = false,
    val profileFailed: Boolean = false
) {
    fun interruptSignIn(host: String?): PageState = when (signInRecovery) {
        SignInRecovery.SCHEDULED, SignInRecovery.FAILED -> this
        SignInRecovery.RETURNING -> copy(loading = false, signInRecovery = SignInRecovery.FAILED)
        null -> copy(
            loading = false,
            notice = "Esta conta pediu entrada com ${externalIdentityName(host)}. A entrada por e-mail depende dos métodos disponíveis na conta.",
            signInRecovery = SignInRecovery.SCHEDULED,
            federatedHost = host
        )
    }
}

internal enum class SignInRecovery { SCHEDULED, RETURNING, FAILED }

internal data class BlockedNavigation(
    val route: BrowserRoute,
    val host: String?,
    val externalLink: String? = null
)

private val webDownloadNotes = mutableStateMapOf<String, DownloadNotice>()
private val activeWebDownloads = mutableSetOf<String>()

internal enum class DownloadPhase { PREPARING, TRANSFERRING, SAVING, COMPLETE, FAILED }

internal data class DownloadNotice(
    val phase: DownloadPhase,
    val message: String,
    val percent: Int? = null,
    val retry: (() -> Unit)? = null,
    val saved: PublishedTabDownload? = null
) {
    val running: Boolean get() = phase in setOf(DownloadPhase.PREPARING, DownloadPhase.TRANSFERRING, DownloadPhase.SAVING)
}

internal class AccountBrowser(
    private val activity: MainActivity,
    private val workspace: Workspace,
    restoredHistory: Bundle?,
    private val pickFile: (Intent) -> Unit,
    private val exportDownload: (String, TabDownload) -> Unit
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
    private val cookies = mutableMapOf<String, CookieManager>()
    private val pendingPages = mutableMapOf<String, String>()
    private var visibleTab: String? = null
    private var lastFocusedTab: String? = null
    private var background = false
    private var loginTab: String? = null
    private val webTransfers = mutableSetOf<String>()
    private var fileRequest: ValueCallback<Array<Uri>>? = null
    private var fileTab: String? = null
    private var pickerOpen = false

    private val downloadNotes = webDownloadNotes
    private val activeDownloads = activeWebDownloads
    private val downloadRetries = mutableStateMapOf<String, () -> Unit>()

    fun downloadNote(id: String): DownloadNotice? = downloadNotes[id]?.copy(retry = downloadRetries[id])

    fun dismissDownload(id: String) {
        if (downloadNotes[id]?.running != true) {
            downloadNotes.remove(id)
            downloadRetries.remove(id)
        }
    }

    private fun downloadFinished(id: String, note: DownloadNotice, toast: String) {
        note.retry?.let { downloadRetries[id] = it } ?: downloadRetries.remove(id)
        downloadNotes[id] = note.copy(retry = null)
        android.widget.Toast.makeText(activity.applicationContext, toast, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun prepareDownload(id: String) {
        if (id in activeDownloads || downloadNotes[id]?.phase == DownloadPhase.PREPARING) return
        val preparing = DownloadNotice(DownloadPhase.PREPARING, "Preparando download…")
        downloadNotes[id] = preparing
        activity.lifecycleScope.launch {
            delay(20_000)
            if (downloadNotes[id] === preparing) {
                downloadFinished(id, DownloadNotice(DownloadPhase.FAILED,
                    "O site ainda não liberou o arquivo. Toque novamente no botão de download da página."),
                    "O download não começou")
            }
        }
    }

    private fun downloadPage(tab: AccountTab, view: WebView): java.net.URI? {
        if (views[tab.id] !== view || visibleTab != tab.id || state(tab.id).blocked != null) return null
        val page = view.url?.let(::downloadAddress) ?: return null
        return page.takeIf {
            it.host in tab.allowedHosts && it.host !in setOf("auth.openai.com", "auth0.openai.com") &&
                !isChatGptSignInPage(it.host, it.path)
        }
    }

    private fun startDownload(
        tab: AccountTab,
        retry: (() -> Unit)? = null,
        backgroundId: String? = null,
        load: suspend (suspend (Long, Long) -> Unit) -> TabDownload
    ): Boolean {
        if (!activeDownloads.add(tab.id)) return false
        downloadRetries.remove(tab.id)
        downloadNotes[tab.id] = DownloadNotice(DownloadPhase.TRANSFERRING, "Baixando arquivo…")
        val app = activity.applicationContext
        var blockExecuted = false
        val run: suspend (WorkProgress?) -> WorkOutcome = { work ->
            blockExecuted = true
            var latestUpdate = 0L
            var download: TabDownload? = null
            var handedOff = false
            try {
                var lastPercent = -1
                download = load { received, total ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - latestUpdate >= 750) {
                        latestUpdate = now
                        withContext(Dispatchers.Main.immediate) { work?.update("Baixando arquivo", received, total) }
                    }
                    val percent = tabDownloadPercent(received, total)
                    if (percent != null && percent != lastPercent) {
                        lastPercent = percent
                        withContext(Dispatchers.Main.immediate) {
                            downloadNotes[tab.id] = DownloadNotice(DownloadPhase.TRANSFERRING, "Baixando arquivo… $percent%", percent)
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    downloadNotes[tab.id] = DownloadNotice(DownloadPhase.SAVING, "Salvando arquivo…")
                    val saved = download.publish(app)
                    downloadFinished(tab.id, DownloadNotice(DownloadPhase.COMPLETE,
                        "Salvo em Downloads/laCreme • ${saved.name}", saved = saved), "Arquivo salvo em Downloads/laCreme")
                } else {
                    exportDownload(tab.id, download)
                    handedOff = true
                    downloadNotes[tab.id] = DownloadNotice(DownloadPhase.SAVING, "Escolha onde salvar • ${download.name}")
                }
                WorkOutcome(detail = "Arquivo salvo em Downloads/laCreme.")
            } catch (cancel: CancellationException) {
                downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED, "Download interrompido.", retry = retry), "Download interrompido")
                throw cancel
            } catch (_: Exception) {
                val guidance = if (retry == null) "Toque no botão de download da página para gerar um novo link."
                    else "Tente novamente. Se o link tiver expirado, baixe pela página."
                downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED,
                    "Não consegui baixar o arquivo. $guidance", retry = retry), "Falha no download")
                WorkOutcome(WorkStatus.MANUAL, guidance)
            } finally {
                if (!handedOff) download?.file?.delete()
                if (!handedOff) activeDownloads.remove(tab.id)
            }
        }
        if (backgroundId == null || Build.VERSION.SDK_INT < 29) activity.lifecycleScope.launch { run(null) }
        else {
            val job = BackgroundTasks.get(app).start(backgroundId, "Download de aba", WorkKind.TRANSFER) { run(it) }
            if (job == null) {
                activeDownloads.remove(tab.id)
                downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED, "Abra a aba para tentar de novo.", retry = retry), "Download pausado")
                return false
            }
            // AUD-WEB-02: timeout/cancelamento antes de ready nao executa o bloco; libera o guard p/ retry.
            job.invokeOnCompletion {
                if (!blockExecuted && tab.id in activeDownloads) {
                    activeDownloads.remove(tab.id)
                    downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED,
                        "O download não começou. Toque novamente para tentar.", retry = retry), "Download pausado")
                }
            }
        }
        return true
    }

    fun finishDownloadExport(tabId: String, message: String, saved: Boolean) {
        activeDownloads.remove(tabId)
        downloadFinished(tabId, DownloadNotice(if (saved) DownloadPhase.COMPLETE else DownloadPhase.FAILED, message), message)
    }

    private fun downloadFromView(
        tab: AccountTab, view: WebView, address: String, disposition: String? = null,
        name: String? = null, mediaOnly: Boolean = false
    ) {
        if (tab.id in activeDownloads) return
        val page = downloadPage(tab, view) ?: return
        if (address.startsWith("blob:") || address.startsWith("data:")) {
            if (!tab.nativeCapabilities || page.host !in tab.bridgeHosts) {
                downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED,
                    "Este download temporário não é suportado nesta aba. Se o site oferecer um link direto HTTPS, toque nele."),
                    "Download temporário indisponível nesta aba")
                return
            }
            prepareDownload(tab.id)
            view.evaluateJavascript(TabDownloadScript.prepare(address, name ?: attachmentFilename(disposition))) { accepted ->
                if (accepted != "true" && downloadNotes[tab.id]?.phase == DownloadPhase.PREPARING) {
                    downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED,
                        "O arquivo temporário expirou. Toque novamente no botão de download da página."), "Arquivo temporário indisponível")
                }
            }
            return
        }
        val target = downloadAddress(address)
        if (target == null) {
            downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED,
                "Este botão não forneceu um link de download compatível."), "Link de download indisponível")
            return
        }
        val cookie = if (downloadOrigin(target) == downloadOrigin(page)) cookies[tab.id]?.getCookie(address) else null
        val agent = view.settings.userAgentString
        val retry = {
            // Stay with the same page and isolated account that initiated the download.
            if (downloadPage(tab, view) == page) downloadFromView(tab, view, address, disposition, name, mediaOnly)
            else downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED,
                "Volte à conversa e toque novamente no link do arquivo."), "Abra a conversa do arquivo")
        }
        val key = brainDigest("${tab.id}:${target}".toByteArray())
        startDownload(tab, retry, "download:${tab.id}:$key") { progress ->
            fetchTabDownload(activity.applicationContext.cacheDir, target, page, cookie, agent, name, disposition, mediaOnly, key, progress)
        }
    }

    private fun configureBlobDownloads(tab: AccountTab, view: WebView, gesture: DownloadGesture085) {
        // Ponte nativa de download somente nos provedores históricos.
        if (!tab.nativeCapabilities) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val origins = tab.bridgeHosts.map { "https://$it" }.toSet()
        WebViewCompat.addWebMessageListener(view, TabDownloadScript.Bridge, origins) { webView, message, source, isMainFrame, _ ->
            val page = downloadPage(tab, webView)
            if (!isMainFrame || page == null || page.host !in tab.bridgeHosts ||
                downloadOrigin(page) != source.toString()) return@addWebMessageListener
            val params = runCatching { JSONObject(message.data.orEmpty()) }.getOrNull() ?: return@addWebMessageListener
            if (!gesture.valid(android.os.SystemClock.elapsedRealtime(), webView.url)) return@addWebMessageListener
            if (params.optString("event") == "prepare") {
                prepareDownload(tab.id)
                return@addWebMessageListener
            }
            val id = params.optString("id").takeIf { runCatching { java.util.UUID.fromString(it).toString() == it }.getOrDefault(false) }
                ?: return@addWebMessageListener
            if (!gesture.consume(android.os.SystemClock.elapsedRealtime(), webView.url)) return@addWebMessageListener
            if (!startDownload(tab) { progress ->
                    webTransfers.add(tab.id)
                    try {
                        readPageDownload(webView, id, params.optString("name").take(240), progress)
                    } finally {
                        webTransfers.remove(tab.id)
                        trimViews()
                    }
                }) {
                webView.evaluateJavascript(TabDownloadScript.release(id), null)
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, TabDownloadScript.install, origins)
        }
    }

    private suspend fun readPageDownload(
        view: WebView, id: String, name: String, progress: suspend (Long, Long) -> Unit
    ): TabDownload {
        suspend fun read(script: String): String = checkNotNull(withTimeoutOrNull(12_000) {
            while (true) {
                val result = suspendCancellableCoroutine<String?> { continuation ->
                    view.evaluateJavascript(script) { value ->
                        if (continuation.isActive) {
                            continuation.resume(runCatching { JSONTokener(value).nextValue() as? String }.getOrNull())
                        }
                    }
                } ?: error("Page changed")
                if (result != "wait") return@withTimeoutOrNull result.also { check(it != "error") }
                delay(35)
            }
            @Suppress("UNREACHABLE_CODE")
            null
        })

        val temp = File.createTempFile("aba-", ".part", activity.cacheDir)
        try {
            val info = JSONObject(read(TabDownloadScript.metadata(id)))
            val size = info.getLong("size")
            check(size in 1..MaxWebBlobBytes)
            val (filename, mime) = tabDownloadMetadata(name.ifBlank { null }, info.optString("type"))
            val output = withContext(Dispatchers.IO) { temp.outputStream().buffered() }
            try {
                var start = 0L
                while (start < size) {
                    val end = minOf(size, start + 96 * 1024)
                    val encoded = read(TabDownloadScript.chunk(id, start, end))
                    withContext(Dispatchers.IO) {
                        val bytes = Base64.decode(encoded, Base64.DEFAULT)
                        check(bytes.size.toLong() == end - start)
                        output.write(bytes)
                    }
                    start = end
                    progress(start, size)
                }
            } finally {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { output.close() }
            }
            return TabDownload(temp, filename, mime)
        } catch (failure: Throwable) {
            temp.delete()
            throw failure
        } finally {
            if (views.containsValue(view)) view.evaluateJavascript(TabDownloadScript.release(id), null)
        }
    }

    fun state(id: String): PageState = pages[id] ?: PageState()

    fun attach(container: FrameLayout, tab: AccountTab) {
        val view = views.remove(tab.id) ?: try {
            create(tab)
        } catch (_: RuntimeException) {
            pages[tab.id] = PageState(profileFailed = true)
            return
        } catch (_: LinkageError) {
            pages[tab.id] = PageState(profileFailed = true)
            return
        }
        views[tab.id] = view
        visibleTab = tab.id
        lastFocusedTab = tab.id
        (view.parent as? ViewGroup)?.removeView(view)
        container.addView(view, FrameLayout.LayoutParams(-1, -1))
        if (!background) view.onResume()
        trimViews()
    }

    fun setBackground(inBackground: Boolean) {
        background = inBackground
        views[visibleTab]?.let {
            if (!inBackground) it.onResume()
            else if (visibleTab != loginTab) it.onPause()
        }
        if (!inBackground) {
            trimViews()
        } else if (loginTab != null ||
            activity.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true) {
            trimViewsUnderPressure()
        }
    }

    fun trimViewsUnderPressure() {
        trimViews(1)
    }

    private fun trimViews(limit: Int = if (background) 1 else MaxLiveTabs) {
        val keep = protectedWebTabs(visibleTab, lastFocusedTab, fileTab, loginTab, webTransfers)
        tabEvictions(views.keys.toList(), limit, keep).forEach { release(it, keepHistory = true) }
    }

    fun webViewDescription(): String {
        val packageInfo = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()
        return packageInfo?.let { "${it.packageName} ${it.versionName.orEmpty()}".trimEnd() }
            ?: "Provedor WebView indisponível"
    }

    fun detach(container: FrameLayout) {
        (container.getChildAt(0) as? WebView)?.let { view ->
            if (views[visibleTab] === view) visibleTab = null
            if (views[loginTab] !== view) view.onPause()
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
        if (state(tab.id).loginInterrupted) return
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
        if (view.url == null || state(tab.id).host == null) {
            if (route(tab, tab.home) == BrowserRoute.INTERNAL) view.loadUrl(tab.home)
            else pages[tab.id] = state(tab.id).copy(
                loading = false,
                blocked = BlockedNavigation(BrowserRoute.UNSUPPORTED, tab.host.ifBlank { null })
            )
        } else view.reload()
    }

    fun startInternalLogin(tab: AccountTab) =
        navigate(tab, if (tab.provider == Provider.CUSTOM) tab.home else tab.provider.internalLoginPage)

    fun returnToService(tab: AccountTab) = navigate(tab, workspace.conversationPage(tab) ?: tab.home)

    fun mediaConversation(tab: AccountTab): String? {
        if (visibleTab != tab.id) return null
        val url = views[tab.id]?.url ?: return null
        return workspace.conversationAddress(tab, url)
    }

    fun mediaDownloadSession(tab: AccountTab, address: java.net.URL): MediaDownloadSession? {
        if (visibleTab != tab.id || tab.provider != Provider.CHATGPT) return null
        val currentHost = views[tab.id]?.url?.let(::httpsUri)?.host ?: return null
        if (!scopedChatGptMedia(address, currentHost)) return null
        val cookie = cookies[tab.id]?.getCookie(address.toExternalForm()) ?: return null
        return MediaDownloadSession(currentHost, cookie)
    }

    suspend fun prepareMediaConversation(tab: AccountTab, conversation: String? = null) {
        val visible = withTimeoutOrNull(10000L) {
            while (visibleTab != tab.id || views[tab.id] == null) delay(150)
            true
        }
        if (visible != true) throw ApiFailure("Abra a aba ${tab.label} para continuar.")
        val target = conversation?.let { workspace.conversationAddress(tab, it) } ?: tab.provider.home
        if (conversation == null || mediaConversation(tab) != target || state(tab.id).blocked != null) {
            navigate(tab, target)
        }
    }

    suspend fun runMediaScript(tab: AccountTab, script: String): String {
        if (visibleTab != tab.id || tab.provider != Provider.CHATGPT) return "wait"
        val view = views[tab.id] ?: return "wait"
        val address = view.url?.let(::httpsUri) ?: return "wait"
        val current = state(tab.id)
        if (current.signInRecovery != null || isChatGptSignInPage(address.host, address.path)) return "sign-in"
        if (current.loading || current.blocked != null || address.host !in tab.bridgeHosts) return "wait"
        return suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(script) { value ->
                if (continuation.isActive) {
                    val result = runCatching { org.json.JSONTokener(value).nextValue() as? String }.getOrNull()
                    continuation.resume(result ?: "wait")
                }
            }
        }
    }

    suspend fun inspectQuota(tab: AccountTab): QuotaReading? {
        if (!tab.nativeCapabilities) return null
        if (tab.id != visibleTab || !tab.usesInternalBrowser(supportsProfiles)) return null
        val view = views[tab.id] ?: return null
        val page = state(tab.id)
        val origin = view.url?.let(::httpsUri) ?: return null
        if (origin.host !in tab.bridgeHosts || page.loading || page.blocked != null ||
            page.signInRecovery != null || isChatGptSignInPage(origin.host, origin.path)) return null
        val notices = withTimeoutOrNull(4_000L) {
            suspendCancellableCoroutine<List<String>> { continuation ->
                view.evaluateJavascript("""
                    (() => [...document.querySelectorAll(
                        '[role="alert"],[role="status"],[data-testid*="rate-limit"],[data-testid*="usage-limit"]'
                    )].filter(el => el.getClientRects().length).slice(0, 20)
                    .map(el => el.innerText.trim().slice(0, 260)))()
                """.trimIndent()) { json ->
                    val lines = runCatching {
                        val array = org.json.JSONArray(json)
                        List(array.length()) { array.optString(it) }
                    }.getOrDefault(emptyList())
                    if (continuation.isActive) continuation.resume(lines)
                }
            }
        } ?: return null
        if (tab.id != visibleTab || view.url?.let(::httpsUri)?.host != origin.host) return null
        return visibleQuota(notices)
    }

    private fun navigate(tab: AccountTab, address: String, signInNotice: String? = null) {
        if (route(tab, address) != BrowserRoute.INTERNAL) {
            pages[tab.id] = state(tab.id).copy(
                loading = false,
                blocked = BlockedNavigation(route(tab, address), httpsUri(address)?.host)
            )
            return
        }
        val view = views[tab.id]
        val target = httpsUri(address)
        if (target != null && isWebSignInPage(target.host, target.path)) {
            markSignIn(tab.id)
        } else {
            endSignIn(tab.id)
        }
        val next = PageState(
            host = httpsUri(address)?.host,
            loading = true,
            notice = signInNotice,
            signInRecovery = signInNotice?.let { SignInRecovery.RETURNING },
            federatedHost = if (signInNotice != null) state(tab.id).federatedHost else null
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
        return browserRoute(tab, parsed.scheme, parsed.host, parsed.port, parsed.userInfo != null)
    }

    fun openInBrowser(address: String) {
        launcher.open(address)
    }

    fun openProviderInBrowser(tab: AccountTab) {
        // Begin the provider's own login in the browser. Never forward an in-flight OAuth URL.
        launcher.open(if (tab.provider == Provider.CUSTOM) tab.home else tab.provider.internalLoginPage)
    }

    fun openGmailAlongside() {
        if (Build.VERSION.SDK_INT < 32) return
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage("com.google.android.gm")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        }
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            android.widget.Toast.makeText(activity, "Abra seu e-mail em tela dividida pelos Recentes.",
                android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun openChatGptInChrome() {
        launcher.open(Provider.CHATGPT.home, onlyChrome = true)
    }

    fun flushCookies() {
        val managers = cookies.values.toList()
        cookieFlushScope.launch {
            managers.forEach { manager -> runCatching { manager.flush() } }
        }
    }

    private fun markSignIn(id: String) {
        loginTab = id
        workspace.rememberWebSignIn(id)
    }

    private fun endSignIn(id: String): Boolean {
        if (loginTab == id) loginTab = null
        if (workspace.pendingWebSignIn != id) return false
        workspace.rememberWebSignIn(null)
        return true
    }

    private fun interruptedLogin(tab: AccountTab) = PageState(
        host = tab.host,
        notice = "A página de entrada foi encerrada. Se precisar entrar, comece uma nova tentativa nesta mesma aba.",
        loginInterrupted = true
    )

    fun resize() {
        views.values.forEach { it.invalidate() }
    }

    fun saveHistory(): Bundle {
        val state = Bundle()
        val ids = (listOfNotNull(visibleTab, lastFocusedTab) + views.keys.toList().asReversed() +
            cachedHistory.keys.toList().asReversed()).distinct()
        for (id in ids) {
            if (id == loginTab || id == workspace.pendingWebSignIn ||
                state(id).signInRecovery != null || state(id).blocked != null) continue
            val view = views[id]
            val tab = workspace.tabs().firstOrNull { it.id == id }
            val snapshot = if (view != null && tab != null) capture(tab, view) else cachedHistory[id]
            if (snapshot == null) continue
            state.putBundle(id, snapshot)
            if (state.parcelSize() > MaxSavedHistoryBytes) state.remove(id)
        }
        return state
    }

    private fun capture(tab: AccountTab, view: WebView): Bundle? = runCatching {
        val address = view.url?.let(::httpsUri) ?: return null
        if (!canSnapshotWebPage(address.host, address.path)) return null
        val history = view.copyBackForwardList()
        for (index in 0 until history.size) {
            val page = history.getItemAtIndex(index) ?: continue
            val urls = listOfNotNull(page.url, page.originalUrl)
            // Histórico restaurável só pode conter a origem desta aba.
            if (urls.any { route(tab, it) != BrowserRoute.INTERNAL }) return null
            val containsSignIn = urls.any { url ->
                httpsUri(url)?.let { isWebSignInPage(it.host, it.path) } == true
            }
            if (containsSignIn) return null
        }
        val saved = Bundle()
        if (view.saveState(saved) == null) return null
        saved.takeIf { it.parcelSize() <= MaxTabHistoryBytes }
    }.getOrNull()

    private val cachedHistory = linkedMapOf<String, Bundle>().apply {
        val selected = workspace.selectedId
        val ids = restoredHistory?.keySet().orEmpty().filterNot { it == selected } + listOfNotNull(selected)
        ids.forEach { id -> restoredHistory?.getBundle(id)?.let { put(id, it) } }
        while (size > MaxCachedHistories) remove(keys.first())
    }

    private fun cacheSnapshot(id: String, snapshot: Bundle) {
        cachedHistory.remove(id)
        cachedHistory[id] = snapshot
        while (cachedHistory.size > MaxCachedHistories) cachedHistory.remove(cachedHistory.keys.first())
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
        if (!supportsProfiles || !WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return false
        return try {
            ProfileStore.getInstance().deleteProfile(name)
            true
        } catch (_: IllegalStateException) {
            // The WebView provider may still be using the profile. Retry on the next launch.
            false
        }
    }

    fun drop(id: String) {
        endSignIn(id)
        checkedSessions.remove(id)
        release(id)
        cachedHistory.remove(id)
        if (lastFocusedTab == id) lastFocusedTab = null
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
        if (keepHistory && id != workspace.pendingWebSignIn && state(id).signInRecovery == null && state(id).blocked == null) {
            workspace.tabs().firstOrNull { it.id == id }?.let { tab -> capture(tab, view)?.let { cacheSnapshot(id, it) } }
        }
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    private val checkedSessions = mutableStateMapOf<String, TabSession>()

    fun checkedSession(tabId: String): TabSession? = checkedSessions[tabId]

    suspend fun probeOpenTab(tab: AccountTab) {
        if (!tab.nativeCapabilities) return
        val view = views[tab.id] ?: return
        val url = view.url ?: return
        if (state(tab.id).signInRecovery != null || state(tab.id).loading || route(tab, url) != BrowserRoute.INTERNAL) return
        val result = withTimeoutOrNull(2800) {
            waitForSession(view, tab) { views[tab.id] !== view || view.url != url }
        } ?: TabSession.UNKNOWN
        if (views[tab.id] === view && view.url == url && !state(tab.id).loading && checkedSessions[tab.id] == null)
            checkedSessions[tab.id] = result
    }

    suspend fun checkSessions(tabs: List<AccountTab>): String {
        val states = mutableMapOf<String, TabSession>()
        val internal = tabs.filter { tab ->
            when {
                !tab.usesInternalBrowser(supportsProfiles) -> {
                    states[tab.id] = if (tab.allowedHosts.isEmpty()) TabSession.EXTERNAL
                    else TabSession.WEBVIEW_REQUIRED
                    false
                }
                state(tab.id).signInRecovery != null -> {
                    states[tab.id] = TabSession.EXTERNAL_SIGN_IN
                    false
                }
                !tab.nativeCapabilities -> {
                    // Sem script de sessão em provedores novos/personalizados.
                    states[tab.id] = TabSession.UNKNOWN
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
        tabs.forEach { checkedSessions.remove(it.id) }
        checkedSessions.putAll(states)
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
        val view = newProfiledView(tab).first
        var failed = false
        var destroyed = false
        try {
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

    private fun newProfiledView(tab: AccountTab): Pair<WebView, CookieManager> {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val view = WebView(activity)
            try {
                WebViewCompat.setProfile(view, tab.profile)
                val profile = WebViewCompat.getProfile(view)
                check(profile.name == tab.profile)
                configure(view)
                return view to profile.cookieManager
            } catch (failure: Throwable) {
                view.destroy()
                throw failure
            }
        }
        throw UnsupportedOperationException("WebView does not support separate profiles")
    }

    private fun create(tab: AccountTab): WebView {
        val (view, cookieManager) = newProfiledView(tab)
        cookies[tab.id] = cookieManager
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
        val gesture = DownloadGesture085()
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP)
                gesture.mark(android.os.SystemClock.elapsedRealtime(), view.url)
            false
        }
        view.setOnKeyListener { _, key, event ->
            if (event.action == android.view.KeyEvent.ACTION_UP &&
                (key == android.view.KeyEvent.KEYCODE_ENTER || key == android.view.KeyEvent.KEYCODE_DPAD_CENTER))
                gesture.mark(android.os.SystemClock.elapsedRealtime(), view.url)
            false
        }
        configureBlobDownloads(tab, view, gesture)
        view.setDownloadListener { address, _, disposition, _, _ ->
            downloadFromView(tab, view, address, disposition)
        }
        view.setOnLongClickListener {
            val hit = view.hitTestResult
            if (hit.type !in setOf(WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                return@setOnLongClickListener false
            }
            val address = hit.extra ?: return@setOnLongClickListener false
            if (!URLUtil.isHttpsUrl(address) && !address.startsWith("blob:") && !address.startsWith("data:")) {
                return@setOnLongClickListener false
            }
            android.app.AlertDialog.Builder(activity)
                .setItems(arrayOf("Salvar imagem")) { _, _ ->
                    gesture.mark(android.os.SystemClock.elapsedRealtime(), view.url)
                    downloadFromView(tab, view, address, mediaOnly = true)
                }
                .show()
            true
        }
        pendingPages.remove(tab.id)?.let { address ->
            cachedHistory.remove(tab.id)
            view.loadUrl(address)
            return view
        }
        val interrupted = state(tab.id)
        if (interrupted.signInRecovery != null) {
            cachedHistory.remove(tab.id)
            if (interrupted.signInRecovery != SignInRecovery.FAILED) {
                view.post {
                    if (views[tab.id] === view && state(tab.id) === interrupted) {
                        navigate(tab, tab.home, interrupted.notice)
                    }
                }
            }
            return view
        }
        if (workspace.pendingWebSignIn == tab.id && (loginTab != tab.id || interrupted.loginInterrupted)) {
            cachedHistory.remove(tab.id)
            pages[tab.id] = interruptedLogin(tab)
            return view
        }
        val snapshot = cachedHistory.remove(tab.id)
        val restored = snapshot?.let { runCatching { view.restoreState(it) }.getOrNull() }
        val currentUrl = restored?.currentItem?.url
        val restoredOutsideTab = restored != null && (0 until restored.size).any { index ->
            val entry = restored.getItemAtIndex(index)
            listOfNotNull(entry?.url, entry?.originalUrl).any { route(tab, it) != BrowserRoute.INTERNAL }
        }
        if (currentUrl == null || restoredOutsideTab || route(tab, currentUrl) != BrowserRoute.INTERNAL) {
            if (currentUrl != null) {
                view.stopLoading()
                view.clearHistory()
            }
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
        trimViews()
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
            if (request.hasGesture() && (url.startsWith("blob:") || url.startsWith("data:"))) {
                downloadFromView(tab, view, url)
                return true
            }
            if (request.hasGesture() && url.startsWith("sandbox:") && downloadPage(tab, view) != null) {
                downloadFinished(tab.id, DownloadNotice(DownloadPhase.FAILED,
                    "O site não liberou o arquivo. Abra a mensagem do arquivo e toque novamente no link."), "O site não liberou o download")
                return true
            }
            val decision = route(tab, url)
            val page = downloadPage(tab, view)
            val target = downloadAddress(url)
            if (request.hasGesture() && request.method == "GET" && tab.provider == Provider.CHATGPT &&
                page != null && target != null && chatGptDownloadLink(target, page)) {
                downloadFromView(tab, view, url)
                return true
            }
            if (decision == BrowserRoute.INTERNAL) return false
            showBlocked(view, url, decision, request.hasGesture())
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            checkedSessions.remove(tab.id)
            val decision = route(tab, url)
            if (decision != BrowserRoute.INTERNAL) {
                view.stopLoading()
                showBlocked(view, url, decision)
                return
            }
            val address = httpsUri(url)
            if (address != null && isWebSignInPage(address.host, address.path)) markSignIn(tab.id)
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
            val address = httpsUri(url) ?: return
            if (isWebSignInPage(address.host, address.path)) markSignIn(tab.id)
            pages[tab.id] = current.copy(host = address.host, canGoBack = view.backOffset(tab) != null)
            workspace.rememberConversation(tab, url)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            val current = state(tab.id)
            if (current.blocked == null && allowed(url) && view.url == url &&
                (current.signInRecovery == null || current.signInRecovery == SignInRecovery.RETURNING)) {
                val address = httpsUri(url) ?: return
                if (isWebSignInPage(address.host, address.path)) markSignIn(tab.id)
                else if (endSignIn(tab.id)) cookies[tab.id]?.let { manager ->
                    cookieFlushScope.launch { runCatching { manager.flush() } }
                }
                workspace.rememberConversation(tab, url)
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
                if (tab.nativeCapabilities && url?.let(::httpsUri)?.host in tab.bridgeHosts)
                    view.evaluateJavascript(TabDownloadScript.install, null)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) showPageError(tab.id)
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame) showPageError(tab.id)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (views[tab.id] !== view) return true
            val parent = view.parent as? FrameLayout
            val wasSigningIn = workspace.pendingWebSignIn == tab.id
            if (loginTab == tab.id) loginTab = null
            release(tab.id)
            cachedHistory.remove(tab.id)
            pages[tab.id] = if (wasSigningIn) interruptedLogin(tab) else PageState(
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
        // A stopped Activity may be destroyed before its own coroutine can write the profile.
        val cookieFlushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        const val MaxLiveTabs = 3
        const val MaxCachedHistories = 6
        const val MaxTabHistoryBytes = 96 * 1024
        const val MaxSavedHistoryBytes = 256 * 1024
    }
}
