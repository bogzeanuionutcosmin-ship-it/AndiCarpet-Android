(function () {
    const out = [];
    let embeds = 0;
    const metadata = {title: '', duration: '', poster: false, sources: [], video: false};
    function cleanText(value) { return typeof value === 'string' ? value.trim().slice(0, 180) : ''; }
    function mediaUrl(raw, base) {
        try {
            if (!raw || typeof raw !== 'string' || raw.length > 16384) return '';
            const url = new URL(raw, base);
            if (url.protocol !== 'https:' || url.username || url.password) return '';
            url.hash = '';
            return url.href;
        } catch (_) { return ''; }
    }
    function source(list, raw, mime, base, width, height) {
        const url = mediaUrl(raw, base);
        if (!url || list.length >= 8 || list.some(x => x.url === url)) return;
        const item = {url: url, mime: cleanText(mime).split(';')[0].trim().toLowerCase()};
        if (/^\d{1,5}$/.test(width || '') && Number(width) > 0 && Number(width) <= 32768) item.width = Number(width);
        if (/^\d{1,5}$/.test(height || '') && Number(height) > 0 && Number(height) <= 32768) item.height = Number(height);
        list.push(item);
    }
    function declared(v) {
        const list = [], base = v.ownerDocument.baseURI;
        function add(el) {
            if (el !== v && markedAd(el) && !markedAd(v)) return;
            const type = el.getAttribute('type') || '';
            let height = el.getAttribute('data-height');
            if (el !== v && !height) {
                for (const attr of ['data-resolution', 'data-res', 'label', 'size']) {
                    const value = (el.getAttribute(attr) || '').trim();
                    const match = /^(\d{3,4})p$/i.exec(value);
                    if (match) { height = match[1]; break; }
                    if (attr === 'size' && /^\d{3,4}$/.test(value)) { height = value; break; }
                }
            }
            for (const attr of ['src', 'data-src', 'data-lazy-src'])
                source(list, el.getAttribute(attr), type, base, el.getAttribute('data-width'), height);
        }
        add(v);
        for (const el of v.querySelectorAll('source')) { add(el); if (list.length >= 8) break; }
        return list;
    }
    function meta(name) {
        const el = document.querySelector('meta[property="' + name + '"],meta[name="' + name + '"]');
        return el ? el.getAttribute('content') || '' : '';
    }
    function pageMetadata() {
        const base = document.baseURI;
        const og = meta('og:video:secure_url') || meta('og:video:url') || meta('og:video');
        const ogType = meta('og:type');
        if (og || /^video(?:[.]|$)/i.test(ogType)) {
            metadata.video = true;
            metadata.title = cleanText(meta('og:title'));
            metadata.duration = cleanText(meta('video:duration'));
            metadata.poster = !!mediaUrl(meta('og:image'), base);
            source(metadata.sources, og, meta('og:video:type'), base);
        }
        let nodes = 0;
        function visit(obj, depth) {
            if (!obj || typeof obj !== 'object' || depth > 7 || ++nodes > 160) return;
            if (Array.isArray(obj)) { for (const item of obj.slice(0, 40)) visit(item, depth + 1); return; }
            const types = Array.isArray(obj['@type']) ? obj['@type'] : [obj['@type']];
            if (types.some(t => typeof t === 'string' && /(?:^|[/#])VideoObject$/.test(t))) {
                metadata.video = true;
                metadata.title = metadata.title || cleanText(obj.name);
                metadata.duration = metadata.duration || cleanText(obj.duration);
                const thumb = Array.isArray(obj.thumbnailUrl) ? obj.thumbnailUrl[0] : obj.thumbnailUrl;
                metadata.poster = metadata.poster || !!mediaUrl(thumb, base);
                source(metadata.sources, obj.contentUrl, obj.encodingFormat, base);
            }
            // Only standard structured metadata, never arbitrary player scripts or API URLs.
            for (const key of ['@graph', 'mainEntity', 'video', 'subjectOf'])
                visit(obj[key], depth + 1);
        }
        let scripts = 0;
        for (const el of document.querySelectorAll('script[type="application/ld+json"]')) {
            if (++scripts > 12 || nodes > 160) break;
            const raw = el.textContent || '';
            if (raw.length <= 96000) { try { visit(JSON.parse(raw), 0); } catch (_) {} }
        }
        if (metadata.video && !metadata.title) metadata.title = cleanText(document.title);
    }
    function videoFrame(f) {
        const label = [f.getAttribute('title'), f.getAttribute('aria-label')].join(' ');
        if (/\b(?:video|media)\s*(?:player|playback)\b|\bplayer video\b/i.test(label)) return true;
        try {
            const u = new URL(f.getAttribute('src') || f.getAttribute('data-src') || '', f.ownerDocument.baseURI);
            return /^(?:www\.|m\.)?(?:youtube(?:-nocookie)?\.com|youtu\.be)$/.test(u.hostname) && /\/embed\//.test(u.pathname) ||
                u.hostname === 'player.vimeo.com' && /^\/video\//.test(u.pathname) ||
                u.hostname === 'www.dailymotion.com' && /^\/embed\/video\//.test(u.pathname) ||
                /^\/embed\//.test(u.pathname) && /\b(?:video|player)\b/i.test(label);
        } catch (_) { return false; }
    }
    let roots = 0;
    const visited = new Set();
    const adTokens = /(?:^|[^a-z0-9])(?:ad|ads|adslot|adplayer|adshowing|advertisement|advertising|preroll|midroll|postroll|vast|vpaid|sponsored)(?:$|[^a-z0-9])/i;
    function markedAd(el) {
        for (let n = 0; el && n < 12; n++) {
            if (el.getAttribute) {
                const label = [el.id, el.getAttribute('class'), el.getAttribute('aria-label')].join(' ');
                if (adTokens.test(label) || el.hasAttribute('data-ad-slot') || el.hasAttribute('data-ad-client') || (el.hasAttribute('data-ad-playing') && el.getAttribute('data-ad-playing') !== 'false' && el.getAttribute('data-ad-playing') !== '0')) return true;
            }
            const parent = el.parentElement;
            if (parent) el = parent;
            else { const root = el.getRootNode && el.getRootNode(); el = root && root.host; }
        }
        return false;
    }
    function visibleArea(el) {
        try {
            const win = el.ownerDocument.defaultView;
            const r = el.getBoundingClientRect();
            const style = win.getComputedStyle(el);
            if (style.display === 'none' || style.visibility !== 'visible' || Number(style.opacity) === 0 || !el.getClientRects().length) return 0;
            return Math.max(0, Math.min(r.right, win.innerWidth) - Math.max(0, r.left)) *
                   Math.max(0, Math.min(r.bottom, win.innerHeight) - Math.max(0, r.top));
        } catch (_) { return 0; }
    }
    function scan(root, limit, ancestorAd) {
        if (!root || visited.has(root) || ++roots > 40 || out.length >= 30) return;
        visited.add(root);
        for (const v of root.querySelectorAll('video')) {
            if (out.length >= 30) break;
            out.push({
                url: v.currentSrc || '',
                sources: declared(v),
                poster: !!mediaUrl(v.getAttribute('poster'), v.ownerDocument.baseURI),
                protected: !!v.mediaKeys,
                w: v.videoWidth || 0, h: v.videoHeight || 0, ready: v.readyState || 0,
                area: Math.min(limit, visibleArea(v)),
                duration: Number.isFinite(v.duration) ? v.duration : 0,
                time: Number.isFinite(v.currentTime) ? v.currentTime : 0,
                playing: !v.paused && !v.ended && v.readyState >= 2,
                ad: ancestorAd || markedAd(v)
            });
        }
        for (const f of root.querySelectorAll('iframe')) {
            const area = Math.min(limit, visibleArea(f)), ad = ancestorAd || markedAd(f);
            if (area >= 2400 && !ad && embeds < 30 && videoFrame(f)) embeds++;
            try { scan(f.contentDocument, area, ad); } catch (_) {}
        }
        let count = 0;
        for (const e of root.querySelectorAll('*')) {
            if (++count > 3000) break;
            if (e.shadowRoot) scan(e.shadowRoot, Math.min(limit, visibleArea(e)), ancestorAd || markedAd(e));
        }
    }
    scan(document, Number.MAX_SAFE_INTEGER, false);
    try { pageMetadata(); } catch (_) {}
    return {documentUrl: location.href, videos: out, embeds: embeds, metadata: metadata};
})()
