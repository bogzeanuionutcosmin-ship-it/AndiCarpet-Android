// Standalone browser acceptance fixture. Never handles real accounts or external URLs.
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { createDemoSso } = require('./demo-sso.cjs');

const pages = new Set(['/watch', '/second', '/selector', '/selector-late', '/retry-page', '/export-page', '/short-link-demo', '/image-search', '/streams-hls']);
const searchPng = 'iVBORw0KGgoAAAANSUhEUgAAACAAAAAYCAIAAAAUMWhjAAAAJElEQVR4nGNQSbxCU8QwasGoBaMWjFowasGoBaMWjFowNCwAABDHCz2GcSWlAAAAAElFTkSuQmCC';
const media = '/media/video-2160.mp4';
const selectorMedia = new Map([['/media/selector-2160.mp4', 'video-2160.mp4'], ['/media/selector-480.mp4', 'video-480.mp4'], ['/media/selector-late', 'video-2160.mp4']]);
const session = 'shiva_fenix_fixture=demo';
const retryMedia = '/media/retry-2160.mp4';
const exportMedia = '/media/export-source.mp4';
const hlsFiles = new Map([
  ['/media/shiva-hls/fixture.m3u8', ['fixture.m3u8', 'application/vnd.apple.mpegurl']],
  ['/media/shiva-hls/init.mp4', ['init.mp4', 'video/mp4']],
  ['/media/shiva-hls/segment0.m4s', ['segment0.m4s', 'video/iso.segment']],
  ['/media/shiva-hls/segment1.m4s', ['segment1.m4s', 'video/iso.segment']],
]);
function createFixture(mediaDir, record = () => {}, ssoConfig = null) {
  const sso = ssoConfig ? createDemoSso(ssoConfig.site, ssoConfig.provider) : null;
  let retryReady = false;
  return http.createServer((req, res) => {
    const authorized = (req.headers.cookie || '').split(/;\s*/).includes(session);
    const url = new URL(req.url, 'http://fixture.invalid');
    const route = sso?.route(url.pathname) || (pages.has(req.url) || hlsFiles.has(req.url) ||
      [media, retryMedia, exportMedia, '/retry-ready', '/login', ...selectorMedia.keys()].includes(req.url) ? req.url : 'other');
    res.once('finish', () => record({ method: req.method, route, authorized, status: res.statusCode }));
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Referrer-Policy', 'no-referrer');
    if (sso?.handle(req, res, url)) return;
    if (ssoConfig && req.headers.host !== new URL(ssoConfig.site).host) { res.writeHead(404); return res.end(); }
    if (req.method === 'POST' && req.url === '/login') {
      res.writeHead(303, { 'Set-Cookie': session + '; Path=/; Max-Age=3600; HttpOnly; SameSite=Lax', Location: '/watch' });
      return res.end();
    }
    if (req.method !== 'GET') { res.writeHead(405); return res.end(); }
    // Only the disposable loopback test runner changes this fixture's network state.
    if (req.url === '/retry-ready') {
      retryReady = true; res.writeHead(204); return res.end();
    }
    if (hlsFiles.has(req.url)) {
      if (!authorized) { res.writeHead(403); return res.end('Fixture session required'); }
      const [name, type] = hlsFiles.get(req.url);
      const file = path.join(mediaDir, 'streams', name);
      if (!fs.existsSync(file)) { res.writeHead(404); return res.end(); }
      res.writeHead(200, {'Content-Type': type, 'Content-Length': fs.statSync(file).size});
      return fs.createReadStream(file).pipe(res);
    }
    if (req.url === exportMedia) {
      if (!authorized) { res.writeHead(403); return res.end('Fixture session required'); }
      const file = path.join(mediaDir, 'video-export.mp4');
      if (!fs.existsSync(file)) { res.writeHead(404); return res.end(); }
      res.writeHead(200, {
        'Content-Type': 'video/mp4',
        'Content-Disposition': 'attachment; filename="shiva-export-source.mp4"',
        'Content-Length': fs.statSync(file).size
      });
      return fs.createReadStream(file).pipe(res);
    }
    if (req.url === retryMedia) {
      if (!authorized) { res.writeHead(403); return res.end('Fixture session required'); }
      const file = path.join(mediaDir, 'video-2160.mp4');
      const length = fs.statSync(file).size;
      res.writeHead(200, {
        'Content-Type': 'video/mp4',
        'Content-Disposition': 'attachment; filename="shiva-retry-2160.mp4"',
        'Content-Length': length
      });
      if (retryReady) return fs.createReadStream(file).pipe(res);
      // Deliver only a prefix, then terminate the connection before Content-Length.
      // No successful completion event can be mistaken for a full transfer.
      res.write(fs.readFileSync(file).subarray(0, Math.min(256, length - 1)));
      return setTimeout(() => {
        record({ method: req.method, route: retryMedia, authorized, status: 0 });
        res.destroy();
      }, 400);
    }
    if (pages.has(req.url)) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      if (req.url === '/image-search') {
        return res.end(authorized
          ? '<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><h1>Image search fixture active</h1><img alt="Synthetic SHIVA image" width="160" height="120" src="data:image/png;base64,' + searchPng + '">'
          : '<h1>Fixture signed out</h1>');
      }
      if (req.url === '/streams-hls') {
        return res.end(authorized
          ? '<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><h1>HLS fixture active</h1><video preload="none" data-src="/media/shiva-hls/fixture.m3u8"></video>'
          : '<h1>Fixture signed out</h1>');
      }
      if (req.url === '/export-page') {
        return res.end(authorized
          ? '<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><h1>Export fixture active</h1><p><a href="/media/export-source.mp4" download>Download export fixture</a></p>'
          : '<h1>Fixture signed out</h1>');
      }
      if (req.url === '/retry-page') {
        return res.end(authorized
          ? '<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><h1>Retry fixture active</h1><p><a href="/media/retry-2160.mp4" download>Download retry fixture</a></p>'
          : '<h1>Fixture signed out</h1>');
      }
      if (req.url === '/short-link-demo') {
        return res.end('<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><h1>Smart Link fixture active</h1><p class="g-recaptcha">Local test verification widget</p>');
      }
      if (req.url === '/selector-late') {
        return res.end('<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><h1>Delayed selector fixture</h1>' +
          (authorized ? '<div id="player"></div><script>setTimeout(()=>{const video=document.createElement("video");video.preload="none";video.controls=true;const source=document.createElement("source");source.type="video/mp4";source.dataset.height="2160";source.src="/media/selector-late";video.append(source);document.getElementById("player").append(video);},6000);</script>' : '<p>Fixture signed out</p>'));
      }
      if (req.url === '/selector') {
        return res.end('<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><style>body{font:16px sans-serif}video{width:100%;max-height:160px}</style>' +
          (authorized ? '<h1>Selector fixture active</h1><video preload="none" controls><source src="/media/selector-480.mp4" data-height="480" type="video/mp4"><source src="/media/selector-2160.mp4" data-height="2160" type="video/mp4"></video>' : '<h1>Selector fixture signed out</h1>'));
      }
      const content = authorized
        ? `<h1>Fixture session active</h1><p>Local test, no real account.</p><a href="/second" target="_blank" rel="noopener">Open second fixture tab</a><p><a href="${media}" download>Download fixture 2160p</a></p>${sso ? '<form action="/sso/logout" method="post"><button>End fixture session</button></form>' : ''}`
        : '<h1>Fixture signed out</h1><form action="/login" method="post"><button>Start fixture session</button></form>' + (sso ? '<p><a href="/sso/start">Continue with demo identity provider</a></p><p><button id="demo-popup">Connect in demo sign-in window</button></p><script>let popup=null;document.getElementById("demo-popup").addEventListener("click",()=>{popup=window.open("/sso/popup-start","demo-fixture-sign-in","popup,width=420,height=600");});window.addEventListener("message",e=>{if(popup&&e.source===popup&&e.origin===location.origin&&e.data==="shiva-fixture-login-complete"){location.reload();}});</script>' : '');
      return res.end('<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>SHIVA Fenix runtime fixture</title><style>body{font:16px sans-serif;padding:8px}button,a{display:inline-block;padding:8px}h1{font-size:21px}p{margin:8px 0}</style><body>' + content + '</body></html>');
    }
    if (req.url === media || selectorMedia.has(req.url)) {
      if (!authorized) { res.writeHead(403); return res.end('Fixture session required'); }
      const file = path.join(mediaDir, selectorMedia.get(req.url) || 'video-2160.mp4');
      const filename = selectorMedia.has(req.url) ? 'shiva-' + req.url.split('/').pop() : 'shiva-fenix-fixture-2160.mp4';
      if (!fs.existsSync(file)) { res.writeHead(404); return res.end(); }
      const length = fs.statSync(file).size;
      if (selectorMedia.has(req.url) && req.headers['sec-fetch-dest'] === 'video') {
        const range = /^bytes=(\d+)-(\d*)$/.exec(req.headers.range || '');
        if (range) {
          const start = Number(range[1]);
          const end = range[2] ? Math.min(Number(range[2]), length - 1) : length - 1;
          if (start > end) {
            res.writeHead(416, {'Content-Range': 'bytes */' + length});
            return res.end();
          }
          res.writeHead(206, {'Content-Type': 'video/mp4', 'Accept-Ranges': 'bytes',
            'Content-Range': 'bytes ' + start + '-' + end + '/' + length, 'Content-Length': end - start + 1});
          return fs.createReadStream(file, {start, end}).pipe(res);
        }
        res.writeHead(200, {'Content-Type': 'video/mp4', 'Accept-Ranges': 'bytes', 'Content-Length': length});
        return fs.createReadStream(file).pipe(res);
      }
      res.writeHead(200, { 'Content-Type': 'video/mp4', 'Content-Disposition': 'attachment; filename="' + filename + '"', 'Content-Length': length });
      return fs.createReadStream(file).pipe(res);
    }
    res.writeHead(404); res.end();
  });
}
if (require.main === module) {
  if (!process.argv[2] || !process.argv[3]) throw Error('Usage: fixture.cjs MEDIA_DIR EVENT_FILE');
  createFixture(process.argv[2], event => fs.appendFileSync(process.argv[3], JSON.stringify(event) + '\n'), {site:'http://127.0.0.1:18080', provider:'http://localhost:18080'})
    .listen(18080, '127.0.0.1', () => console.log('Fenix fixture ready'));
}
module.exports = { createFixture };
