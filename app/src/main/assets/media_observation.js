(function () {
    const out = [];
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
                url: v.currentSrc || v.src || '',
                w: v.videoWidth || 0, h: v.videoHeight || 0, ready: v.readyState || 0,
                area: Math.min(limit, visibleArea(v)),
                duration: Number.isFinite(v.duration) ? v.duration : 0,
                time: Number.isFinite(v.currentTime) ? v.currentTime : 0,
                playing: !v.paused && !v.ended && v.readyState >= 2,
                ad: ancestorAd || markedAd(v)
            });
        }
        for (const f of root.querySelectorAll('iframe')) {
            try { scan(f.contentDocument, Math.min(limit, visibleArea(f)), ancestorAd || markedAd(f)); } catch (_) {}
        }
        let count = 0;
        for (const e of root.querySelectorAll('*')) {
            if (++count > 3000) break;
            if (e.shadowRoot) scan(e.shadowRoot, Math.min(limit, visibleArea(e)), ancestorAd || markedAd(e));
        }
    }
    scan(document, Number.MAX_SAFE_INTEGER, false);
    return out;
})()
