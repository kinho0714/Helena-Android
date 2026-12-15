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
            const queue = (address, name) => {
                if (!(address.startsWith('blob:') || address.startsWith('data:'))) return false;
                if (transfers.size) return true;
                let url;
                try { url = new URL(address); } catch (_) { return false; }
                if (url.protocol === 'blob:' && url.origin !== location.origin) return false;
                if (url.protocol === 'data:' && address.length > 16 * 1024 * 1024) return false;
                const id = crypto.randomUUID();
                const request = fetch(address).then(response => {
                    if (!response.ok) throw new Error();
                    const size = Number(response.headers.get('content-length'));
                    if (size > $MaxWebBlobBytes) throw new Error();
                    return response.blob();
                }).then(blob => ({size: blob.size, type: blob.type, blob}), () => null);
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
        "window.__lcDownloads?.queue(${JSONObject.quote(url)}, ${JSONObject.quote(name.orEmpty())}) || false"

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
