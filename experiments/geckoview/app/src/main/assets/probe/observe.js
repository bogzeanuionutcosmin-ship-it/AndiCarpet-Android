// Exercise transport of bounded media metadata only, on our local test fixture.
// No cookies, credentials, request headers, or third-party browsing.
(() => {
    'use strict';
    if (location.origin !== 'http://127.0.0.1:18080' ||
        location.pathname !== '/media' || location.search || location.hash ||
        window !== window.top) return;
    const heights = [...document.querySelectorAll('video source[data-height]')]
        .map(source => Number(source.dataset.height))
        .filter(height => Number.isInteger(height) && height >= 144 && height <= 4320);
    if (heights.length) {
        browser.runtime.sendNativeMessage('fixture_metadata', {
            maxHeight: Math.max(...heights)
        }).catch(console.error);
    }
})();
