/* Observe metadata of ordinary responses the page itself requested.
 * Never read response bodies, modify a request, or expose a privileged command. */
(function () {
    'use strict';
    if (location.protocol !== 'https:' || window.__shivaManifestObserverInstalled) return;
    const bridge = window.ShivaManifestObserver;
    if (!bridge || typeof bridge.postMessage !== 'function') return;
    try { Object.defineProperty(window, '__shivaManifestObserverInstalled', {value: true}); } catch (_) { return; }
    const seen = new Set();
    function report(url, mime) {
        try {
            mime = String(mime || '').split(';')[0].trim().toLowerCase();
            if (!/^(?:application\/(?:vnd\.apple\.mpegurl|x-mpegurl|mpegurl|dash\+xml)|audio\/(?:mpegurl|x-mpegurl))$/.test(mime)) return;
            const target = new URL(url, document.baseURI);
            if (target.protocol !== 'https:' || target.username || target.password) return;
            target.hash = '';
            const value = target.href;
            if (value.length > 16384 || seen.size >= 64 || seen.has(value)) return;
            seen.add(value);
            bridge.postMessage(JSON.stringify({url: value, mime: mime}));
        } catch (_) {}
    }
    try {
        const original = window.fetch;
        if (typeof original === 'function') {
            window.fetch = function (input, options) {
                const response = Reflect.apply(original, this, arguments);
                try {
                    const method = String(options && options.method || (input && input.method) || 'GET').toUpperCase();
                    const url = input && typeof input === 'object' && typeof input.url === 'string' ? input.url : input;
                    if (method === 'GET') response.then(r => {
                        try { if (r.ok) report(url, r.headers.get('content-type')); } catch (_) {}
                    }, () => {});
                } catch (_) {}
                return response;
            };
        }
    } catch (_) {}
    try {
        const proto = XMLHttpRequest.prototype, open = proto.open, send = proto.send;
        const requests = new WeakMap();
        proto.open = function (method, url) {
            const result = Reflect.apply(open, this, arguments);
            try { requests.set(this, {method: String(method).toUpperCase(), url: String(url)}); } catch (_) {}
            return result;
        };
        proto.send = function () {
            try {
                const request = requests.get(this);
                if (request && request.method === 'GET') this.addEventListener('loadend', () => {
                    try {
                        if (this.status >= 200 && this.status < 300) report(request.url, this.getResponseHeader('Content-Type'));
                    } catch (_) {}
                }, {once: true});
            } catch (_) {}
            return Reflect.apply(send, this, arguments);
        };
    } catch (_) {}
})()
