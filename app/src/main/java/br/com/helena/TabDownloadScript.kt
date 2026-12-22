package br.com.helena

import org.json.JSONObject

internal object TabDownloadScript {
    const val Bridge = "laCremeDownloads"

    // Keep an in-page reader for URLs that are revoked immediately after clicking.
    val install = """
        (() => {
            if (window !== window.top || !window.$Bridge || window.__lcDownloads) return;
            const transfers = new Map();
            let recentTap = -Infinity;
            const queue = (address, name, fromNative) => {
                // AUD-WEB-01: pagina nao inicia download sem gesto confiavel recente;
                // chamada nativa (download listener do WebView) e a unica excecao.
                if (!fromNative && performance.now() - recentTap >= 30000) return false;
                if (!(address.startsWith('blob:') || address.startsWith('data:'))) return false;
                if (transfers.size) return true;
                let url;
                try { url = new URL(address); } catch (_) { return false; }
                if (url.protocol === 'blob:' && url.origin !== location.origin) return false;
                if (url.protocol === 'data:' && address.length > 16 * 1024 * 1024) return false;
                const id = crypto.randomUUID();
                // AUD-WEB-03: leitura em fluxo com teto durante a leitura; blob sem
                // tamanho nunca e materializado inteiro antes do limite.
                const request = (async () => {
                    const controller = new AbortController();
                    const response = await fetch(address, {signal: controller.signal});
                    if (!response.ok) throw new Error();
                    const declared = Number(response.headers.get('content-length'));
                    if (declared > $MaxWebBlobBytes) { controller.abort(); throw new Error(); }
                    if (!response.body || !response.body.getReader) {
                        // Sem fluxo: so com tamanho declarado dentro do teto.
                        if (!(declared > 0 && declared <= $MaxWebBlobBytes)) { controller.abort(); throw new Error(); }
                        const blob = await response.blob();
                        if (blob.size > $MaxWebBlobBytes) throw new Error();
                        return {size: blob.size, type: blob.type, blob};
                    }
                    const reader = response.body.getReader();
                    const parts = [];
                    let total = 0;
                    for (;;) {
                        const {done, value} = await reader.read();
                        if (done) break;
                        total += value.byteLength;
                        if (total > $MaxWebBlobBytes) { controller.abort(); throw new Error(); }
                        parts.push(value);
                    }
                    const type = response.headers.get('content-type') || '';
                    return {size: total, type, blob: new Blob(parts, {type})};
                })().then(result => result, () => null);
                transfers.set(id, request);
                setTimeout(() => {
                    if (!('result' in request)) transfers.delete(id);
                }, 12000);
                setTimeout(() => transfers.delete(id), 180000);
                try {
                    window.$Bridge.postMessage(JSON.stringify({id, name: (name || '').slice(0, 240)}));
                    return true;
                } catch (_) {
                    transfers.delete(id);
                    return false;
                }
            };
            window.__lcDownloads = {queue, transfers};
            const onLink = anchor => {
                if (!anchor || !anchor.hasAttribute('download')) return false;
                return queue(anchor.href, anchor.download);
            };
            document.addEventListener('click', event => {
                if (!event.isTrusted) return;
                recentTap = performance.now();
                if (onLink(event.target.closest?.('a[href]'))) {
                    event.preventDefault();
                    event.stopImmediatePropagation();
                    return;
                }
                const control = event.target.closest?.('a[href],button,[role="button"]');
                if (!control) return;
                const labels = [control.getAttribute('aria-label'), control.getAttribute('title'),
                    control.getAttribute('data-testid'), (control.textContent || '').trim()];
                const markedLink = control.hasAttribute('download') || control.getAttribute('href')?.startsWith('sandbox:');
                const downloadButton = labels.some(label => label && /^(?:download|baixar|descarregar|salvar imagem)(?:$|[\s-])/i.test(label));
                if (markedLink || downloadButton) window.$Bridge.postMessage(JSON.stringify({event: 'prepare'}));
            }, true);
            const click = HTMLAnchorElement.prototype.click;
            HTMLAnchorElement.prototype.click = function() {
                if (performance.now() - recentTap < 30000 && onLink(this)) return;
                return click.call(this);
            };
        })();
    """.trimIndent()

    fun prepare(url: String, name: String?) =
        "window.__lcDownloads?.queue(${JSONObject.quote(url)}, ${JSONObject.quote(name.orEmpty())}, true) || false"

    fun metadata(id: String) = entry(id, """
        if (!s) return 'error';
        return JSON.stringify({size:s.size, type:s.type});
    """)

    fun chunk(id: String, start: Long, end: Long) = entry(id, """
        if (!s) return 'error';
        if (s.offset !== $start) {
            s.offset = $start;
            s.chunk = null;
            const reader = new FileReader();
            reader.onload = () => s.chunk = reader.result.split(',')[1];
            reader.onerror = () => s.chunk = 'error';
            reader.readAsDataURL(s.blob.slice($start, $end));
        }
        return s.chunk || 'wait';
    """)

    fun release(id: String) = "window.__lcDownloads?.transfers.delete(${JSONObject.quote(id)})"

    private fun entry(id: String, body: String) = """
        (() => {
            const promise = window.__lcDownloads?.transfers.get(${JSONObject.quote(id)});
            if (!promise) return 'error';
            if (!('result' in promise)) {
                promise.result = 'pending';
                promise.then(s => promise.result = s);
            }
            const s = promise.result;
            if (s === 'pending') return 'wait';
            $body
        })()
    """
}

// A página não pode autorizar a gravação só passando fromNative=true.
internal class DownloadGesture085 {
    private var at: Long? = null
    private var document: String? = null
    fun mark(now: Long, page: String?) { at = now; document = page }
    fun valid(now: Long, page: String?): Boolean =
        page != null && page == document && at?.let { now - it in 0L until 30000L } == true
    fun consume(now: Long, page: String?): Boolean {
        if (!valid(now,page)) return false
        at = null
        return true
    }
}
