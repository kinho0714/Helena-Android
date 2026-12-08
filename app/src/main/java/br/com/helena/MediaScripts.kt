package br.com.helena

import org.json.JSONObject

/** Runs only in the visible ChatGPT document, using the site's composer and rendered output. */
internal object MediaScripts {
    private const val Composer = """
        const box = document.querySelector('#prompt-textarea,[data-testid="prompt-textarea"]');
        const send = document.querySelector('button[data-testid="send-button"],button#composer-submit-button');
    """

    fun send(prompt: String, submit: Boolean = false): String = onChatGpt("""
        $Composer
        if (!box) return 'wait';
        if (document.querySelector('[data-testid="stop-button"]')) return 'wait';
        const prompt = ${JSONObject.quote(prompt)};
        if ((box.value ?? box.textContent).trim() !== prompt) {
            if ((box.value ?? box.textContent).trim()) return 'draft';
            if ($submit) return 'wait';
            box.focus();
            if (box.isContentEditable) {
                document.execCommand('insertText', false, prompt);
            } else {
                Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(box, prompt);
                box.dispatchEvent(new Event('input', {bubbles: true}));
            }
            return 'wait';
        }
        if (!send || send.disabled || send.getAttribute('aria-disabled') === 'true') return 'wait';
        if (!$submit) return 'ready';
        send.click();
        return 'sent';
    """)

    fun findResult(prompt: String, video: Boolean, maxBytes: Long): String = onChatGpt("""
        const state = window.__helenaReadMedia;
        const prompt = ${JSONObject.quote(prompt)};
        const video = $video;
        if (state && state.prompt === prompt && state.video === video) {
            if (state.error) return 'media-error';
            return state.blob ? JSON.stringify({type: state.blob.type, size: state.blob.size}) : 'wait';
        }
        const turns = [...document.querySelectorAll('[data-message-author-role]')];
        const normalize = s => s.replace(/\s+/g, ' ').trim();
        const index = turns.findLastIndex(t =>
            t.dataset.messageAuthorRole === 'user' && normalize(t.innerText) === normalize(prompt));
        if (index < 0 || turns.slice(index + 1).some(t => t.dataset.messageAuthorRole === 'user')) return 'wait';
        const answers = turns.slice(index + 1).filter(t => ['assistant', 'tool'].includes(t.dataset.messageAuthorRole));
        const rendered = answers.flatMap(t => [...t.querySelectorAll(video ? 'video' : 'img')]);
        const item = rendered.find(e => video ? e.currentSrc : (e.complete && e.naturalWidth >= 256 && e.naturalHeight >= 256));
        const download = video && !item ? answers.flatMap(t => [...t.querySelectorAll('a[download],a[href]')])
            .find(link => /\.(mp4|webm)(?:[?#]|$)/i.test(link.href) || /\.(mp4|webm)$/i.test(link.download)) : null;
        if (!item && !download) {
            const stop = document.querySelector('[data-testid="stop-button"]');
            const declined = answers.some(t => /(?:não (?:consigo|posso) (?:gerar|criar)(?:\s+um)?\s+vídeo|(?:cannot|can't) (?:generate|create)(?:\s+a)?\s+video)/i.test(t.innerText));
            return video && !stop && declined ? 'video-unavailable' : 'wait';
        }
        const url = new URL(item ? (item.currentSrc || item.src) : download.href, location.href);
        const host = url.hostname;
        const trusted = url.protocol === 'blob:' && url.origin === location.origin ||
            url.protocol === 'https:' && (url.origin === location.origin ||
                host === 'oaiusercontent.com' || host.endsWith('.oaiusercontent.com'));
        if (!trusted) return 'media-error';
        const pending = {prompt, video};
        window.__helenaReadMedia = pending;
        (async () => {
            try {
                const response = await fetch(url, {credentials: 'same-origin', redirect: 'error'});
                if (!response.ok) throw new Error();
                const type = (response.headers.get('content-type') || '').split(';')[0];
                if (!(video ? /^video\/(mp4|webm)$/ : /^image\/(png|jpeg|webp|gif)$/).test(type)) throw new Error();
                const reader = response.body.getReader();
                const chunks = [];
                let size = 0;
                for (;;) {
                    const {done, value} = await reader.read();
                    if (done) break;
                    size += value.byteLength;
                    if (size > $maxBytes) { await reader.cancel(); throw new Error(); }
                    chunks.push(value);
                }
                if (!size) throw new Error();
                pending.blob = new Blob(chunks, {type});
            } catch (_) {
                if (video || item.naturalWidth * item.naturalHeight > 16000000) { pending.error = true; return; }
                try {
                    const canvas = document.createElement('canvas');
                    canvas.width = item.naturalWidth;
                    canvas.height = item.naturalHeight;
                    canvas.getContext('2d').drawImage(item, 0, 0);
                    canvas.toBlob(blob => {
                        if (blob && blob.size && blob.size <= $maxBytes) pending.blob = blob;
                        else pending.error = true;
                    }, 'image/png');
                } catch (_) { pending.error = true; }
            }
        })();
        return 'wait';
    """)

    fun readChunk(start: Long, end: Long): String = onChatGpt("""
        const s = window.__helenaReadMedia;
        if (!s || !s.blob) return 'media-error';
        const key = '$start-$end';
        if (s.key !== key) {
            s.key = key;
            s.chunk = null;
            const reader = new FileReader();
            reader.onload = () => { s.chunk = reader.result.split(',')[1]; };
            reader.onerror = () => { s.error = true; };
            reader.readAsDataURL(s.blob.slice($start, $end));
        }
        return s.error ? 'media-error' : (s.chunk || 'wait');
    """)

    val finishRead: String get() = onChatGpt("delete window.__helenaReadMedia; return 'ok';")

    fun uploadChunk(base64: String, start: Boolean): String = onChatGpt("""
        if ($start) window.__helenaUploadMedia = [];
        const chunks = window.__helenaUploadMedia;
        if (!chunks) return 'upload-error';
        chunks.push(Uint8Array.from(atob(${JSONObject.quote(base64)}), c => c.charCodeAt(0)));
        return 'ok';
    """)

    fun attach(name: String, mime: String): String = onChatGpt("""
        $Composer
        const chunks = window.__helenaUploadMedia;
        if (!box || !chunks) return 'wait';
        const name = ${JSONObject.quote(name)};
        const mime = ${JSONObject.quote(mime)};
        const data = new DataTransfer();
        data.items.add(new File(chunks, name, {type: mime}));
        const input = [...document.querySelectorAll('input[type="file"]')].find(el =>
            !el.disabled && (!el.accept || /image|\.png|\.jpg|\.jpeg|\.webp|\.gif|\*\/\*/i.test(el.accept)));
        if (input) {
            input.files = data.files;
            input.dispatchEvent(new Event('change', {bubbles: true}));
        } else {
            box.dispatchEvent(new ClipboardEvent('paste', {bubbles: true, cancelable: true, clipboardData: data}));
        }
        delete window.__helenaUploadMedia;
        return 'ok';
    """)

    fun attachmentReady(name: String): String = onChatGpt("""
        $Composer
        const name = ${JSONObject.quote(name)};
        const form = box?.closest('form') || box?.closest('[data-testid="composer"]') || send?.closest('form');
        if (!form || form.getAttribute('aria-busy') === 'true' ||
            form.querySelector('[role="progressbar"],[data-testid*="upload-progress"]')) return 'wait';
        const named = [...form.querySelectorAll('[title],[aria-label],img')].some(e =>
            [e.title, e.getAttribute('aria-label'), e.alt].some(v => v && v.includes(name)));
        const attachment = form.querySelector(
            '[data-testid*="attachment"] img,[data-testid*="attachment-thumbnail"],' +
            'button[data-testid*="remove-attachment"],button[aria-label^="Remove attachment"],button[aria-label^="Remover anexo"]');
        return named || attachment || form.innerText.includes(name) ? 'ok' : 'wait';
    """)

    private fun onChatGpt(body: String): String = """
        (() => {
            if (location.protocol !== 'https:' || !['chatgpt.com', 'www.chatgpt.com', 'chat.openai.com'].includes(location.hostname))
                return 'sign-in';
            if (document.querySelector('[data-testid="login-button"],[data-testid="signup-button"]') ||
                [...document.querySelectorAll('header button,header a')].some(el =>
                    /^(Log in|Sign in|Entrar|Iniciar sessão)$/i.test(el.innerText.trim()) && el.getClientRects().length))
                return 'sign-in';
            $body
        })()
    """.trimIndent()
}
