package br.com.helena

import org.json.JSONObject

/** Runs only in the visible ChatGPT document, using the site's composer and rendered output. */
internal object MediaScripts {
    private const val Composer = """
        const visible = el => el.getClientRects().length > 0 && el.checkVisibility?.() !== false;
        const candidates = [
            '#prompt-textarea', '[data-testid="prompt-textarea"]',
            'form [contenteditable="true"][role="textbox"]', 'form .tiptap[contenteditable="true"]',
            'form textarea'
        ];
        let box = null;
        for (const selector of candidates) {
            box = [...document.querySelectorAll(selector)].find(el =>
                visible(el) && (el.isContentEditable || el instanceof HTMLTextAreaElement ||
                el instanceof HTMLInputElement) && !el.readOnly && !el.disabled);
            if (box) break;
        }
        const form = box?.closest('form') || box?.closest('[data-testid="composer"]');
        const send = [...(form || document).querySelectorAll(
            'button[data-testid="send-button"],button#composer-submit-button,button[aria-label="Enviar mensagem"],' +
            'button[aria-label="Send message"],button[aria-label="Enviar"],button[aria-label="Send"]'
        )].find(el => visible(el) &&
            !/voice|voz|dictat|ditado|stop|parar/i.test(
                [el.getAttribute('aria-label'), el.getAttribute('data-testid')].join(' ')));
    """

    private const val Transcript = """
        const clean = text => (text || '').normalize('NFKC')
            .replace(/[\u200B-\u200F\u202A-\u202E\u2060\uFEFF]/g, '').replace(/\s+/g, ' ').trim();
        const RoleSelector = '[data-message-author-role],[data-turn],[data-author-role],' +
            '[data-testid="user-message"],[data-testid="assistant-message"]';
        const TurnSelector = 'article[data-testid^="conversation-turn-"],[data-turn-id][data-turn]';
        const roleOf = node => {
            const role = node.getAttribute('data-message-author-role') ||
                node.getAttribute('data-turn') || node.getAttribute('data-author-role') ||
                node.getAttribute('data-testid')?.split('-message')[0];
            return ['user', 'assistant', 'tool'].includes(role) ? role : null;
        };
        const turns = [...document.querySelectorAll(TurnSelector + ',' + RoleSelector)]
            .flatMap(node => {
                if (node.closest('button,nav,form,[role="button"],[role="listbox"],[data-testid*="suggestion"],[data-testid*="starter"],[aria-hidden="true"]')) return [];
                if (node.parentElement?.closest(TurnSelector)) return [];
                const outer = node.matches(TurnSelector);
                const inner = [...node.querySelectorAll(RoleSelector)].find(child => roleOf(child));
                const heading = outer ? clean(node.querySelector('h5,h6')?.textContent).toLowerCase() : '';
                const role = roleOf(node) || (inner && roleOf(inner)) ||
                    (/^(?:you said|você disse|tu disseste):?$/.test(heading) ? 'user' :
                    /^(?:chatgpt said|o chatgpt disse|chatgpt disse):?$/.test(heading) ? 'assistant' : null);
                if (!role || (!outer && node.parentElement?.closest(RoleSelector))) return [];
                return [{node, content: inner || node, role}];
            });
        const latestUser = () => turns.filter(t => t.role === 'user').pop();
        const turnKey = turn => turn.content.getAttribute('data-message-id') ||
            turn.node.getAttribute('data-turn-id') || turn.node;
        const promptMatches = (turn, prompt) => {
            const expected = clean(prompt);
            const parts = [...turn.content.querySelectorAll(
                '[data-message-content],[data-testid="message-content"],.whitespace-pre-wrap,.markdown,[class*="user-message"]'
            )];
            const matches = text => clean(text).replace(/^(?:you said|você disse|tu disseste)\s*:?\s*/i, '') === expected;
            if ([...parts, turn.content].some(node => matches(node.innerText) || matches(node.textContent))) return true;
            const copy = turn.content.cloneNode(true);
            copy.querySelectorAll('button,nav,svg,h5,h6,[role="toolbar"],.sr-only,[aria-hidden="true"]').forEach(n => n.remove());
            return matches(copy.textContent);
        };
    """

    fun send(prompt: String, submit: Boolean = false, requestId: String = ""): String = onChatGpt("""
        $Composer
        if (!box || document.querySelector('[data-testid="stop-button"]')) return 'wait';
        const prompt = ${JSONObject.quote(prompt)};
        const normalize = text => (text || '').replace(/\s+/g, ' ').trim();
        const value = () => normalize(box.value ?? box.innerText ?? box.textContent);
        if (value() !== normalize(prompt)) {
            if (value()) return 'draft';
            if ($submit) return 'wait';
            box.focus({preventScroll: true});
            if (box.isContentEditable) {
                const range = document.createRange();
                range.selectNodeContents(box);
                range.collapse(false);
                const selection = window.getSelection();
                selection.removeAllRanges();
                selection.addRange(range);
                document.execCommand('insertText', false, prompt);
                if (!value()) {
                    const transfer = new DataTransfer();
                    transfer.setData('text/plain', prompt);
                    box.dispatchEvent(new ClipboardEvent('paste', {
                        clipboardData: transfer, bubbles: true, cancelable: true
                    }));
                }
            } else {
                const proto = box instanceof HTMLTextAreaElement
                    ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                Object.getOwnPropertyDescriptor(proto, 'value').set.call(box, prompt);
                box.dispatchEvent(new InputEvent('input', {inputType: 'insertText', data: prompt, bubbles: true}));
            }
            return 'wait';
        }
        if (!send || send.disabled || send.getAttribute('aria-disabled') === 'true') return 'wait';
        if (!$submit) return 'ready';
        $Transcript
        const previous = latestUser();
        window.__helenaSubmitted = {
            id: ${JSONObject.quote(requestId)}, clickedAt: Date.now(),
            previous: previous ? turnKey(previous) : null,
            userCount: turns.filter(t => t.role === 'user').length
        };
        send.click();
        return 'clicked';
    """)

    fun findResult(prompt: String, video: Boolean, maxBytes: Long, requestId: String): String = onChatGpt("""
        $Transcript
        const state = window.__helenaReadMedia;
        const prompt = ${JSONObject.quote(prompt)};
        const requestId = ${JSONObject.quote(requestId)};
        const video = $video;
        const user = latestUser();
        if (!user) return 'wait';
        const answers = turns.slice(turns.indexOf(user) + 1)
            .filter(t => ['assistant', 'tool'].includes(t.role)).map(t => t.node);
        // A click can be followed by a new user turn before the site publishes its text node.
        const submission = window.__helenaSubmitted;
        const key = turnKey(user);
        const visibleText = clean(user.content.innerText || user.content.textContent);
        const matches = promptMatches(user, prompt);
        const sameSubmission = submission?.id === requestId;
        const newTurn = sameSubmission && submission.previous !== key &&
            turns.filter(t => t.role === 'user').length === submission.userCount + 1;
        const generating = !!document.querySelector('[data-testid="stop-button"]');
        const observed = sameSubmission && submission.observed === key;
        // Never accept suggested prompts or a count change as proof of submission.
        if (!observed && (!matches || (sameSubmission && !newTurn))) return 'wait';
        if (sameSubmission && matches && newTurn) submission.observed = key;
        if (state?.id === requestId && state.user === key) {
            if (state.remote) return JSON.stringify({url: state.remote});
            if (state.error) { delete window.__helenaReadMedia; return 'media-error'; }
            return state.blob ? JSON.stringify({type: state.blob.type, size: state.blob.size}) : 'posted';
        }
        const rendered = answers.flatMap(t => [...t.querySelectorAll(video ? 'video' : 'img')])
            .filter(e => e.getClientRects().length);
        const item = rendered.find(e => video ? e.currentSrc : e.complete && e.naturalWidth >= 256 && e.naturalHeight >= 256);
        if (!video && !item) {
            rendered.filter(e => !e.complete && e.loading === 'lazy').forEach(e => { e.loading = 'eager'; });
        }
        const download = video && !item ? answers.flatMap(t => [...t.querySelectorAll('a[download],a[href]')])
            .find(link => /\.(mp4|webm)(?:[?#]|$)/i.test(link.href) || /\.(mp4|webm)$/i.test(link.download)) : null;
        if (!item && !download) {
            const stop = document.querySelector('[data-testid="stop-button"]');
            const declined = answers.some(t => /(?:não (?:consigo|posso) (?:gerar|criar)(?:\s+um)?\s+vídeo|(?:cannot|can't) (?:generate|create)(?:\s+a)?\s+video)/i.test(t.innerText));
            return video && !stop && declined ? 'video-unavailable' : 'posted';
        }
        const url = new URL(item ? (item.currentSrc || item.src) : download.href, location.href);
        const isCdn = address => address.protocol === 'https:' && !address.port &&
            !address.username && !address.password &&
            (address.hostname === 'oaiusercontent.com' || address.hostname.endsWith('.oaiusercontent.com'));
        const trusted = (url.protocol === 'blob:' || url.protocol === 'https:') &&
            url.origin === location.origin || isCdn(url);
        if (!trusted) return 'media-error';
        const isChatGptMedia = url.protocol === 'https:' && url.origin === location.origin &&
            /^\/backend-api\/estuary\/(?:content|public_content)$/.test(url.pathname);
        const pending = {id: requestId, user: key};
        window.__helenaReadMedia = pending;
        (async () => {
            try {
                const response = await fetch(url, {credentials: 'same-origin', redirect: 'error'});
                const finalUrl = new URL(response.url || url.href);
                if (!response.ok || (finalUrl.origin !== location.origin && !isCdn(finalUrl))) throw new Error();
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
                const failed = () => {
                    if (isCdn(url) || isChatGptMedia) pending.remote = url.href;
                    else pending.error = true;
                };
                if (video || !item || item.naturalWidth * item.naturalHeight > 16000000) { failed(); return; }
                try {
                    const canvas = document.createElement('canvas');
                    canvas.width = item.naturalWidth;
                    canvas.height = item.naturalHeight;
                    canvas.getContext('2d').drawImage(item, 0, 0);
                    canvas.toBlob(blob => {
                        if (blob && blob.size && blob.size <= $maxBytes) pending.blob = blob;
                        else failed();
                    }, 'image/png');
                } catch (_) { failed(); }
            }
        })();
        return 'posted';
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
        if (form?.querySelector('[data-testid*="attachment"] img,button[data-testid*="remove-attachment"],button[aria-label^="Remover anexo"]')) return 'draft';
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
        const area = form || send?.closest('form');
        if (!area || area.getAttribute('aria-busy') === 'true' ||
            area.querySelector('[role="progressbar"],[data-testid*="upload-progress"]')) return 'wait';
        const named = [...area.querySelectorAll('[title],[aria-label],img')].some(e =>
            [e.title, e.getAttribute('aria-label'), e.alt].some(v => v && v.includes(name)));
        const attachment = area.querySelector(
            '[data-testid*="attachment"] img,[data-testid*="attachment-thumbnail"],' +
            'button[data-testid*="remove-attachment"],button[aria-label^="Remove attachment"],button[aria-label^="Remover anexo"]');
        return named || attachment || area.innerText.includes(name) ? 'ok' : 'wait';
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
