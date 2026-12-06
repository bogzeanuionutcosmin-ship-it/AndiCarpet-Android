// Standalone browser acceptance fixture. Never handles real accounts or external URLs.
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { createDemoSso } = require('./demo-sso.cjs');

const pages = new Set(['/watch', '/second']);
const media = '/media/video-2160.mp4';
const session = 'shiva_fenix_fixture=demo';
function createFixture(mediaDir, record = () => {}, ssoConfig = null) {
  const sso = ssoConfig ? createDemoSso(ssoConfig.site, ssoConfig.provider) : null;
  return http.createServer((req, res) => {
    const authorized = (req.headers.cookie || '').split(/;\s*/).includes(session);
    const url = new URL(req.url, 'http://fixture.invalid');
    const route = sso?.route(url.pathname) || (pages.has(req.url) || [media, '/login'].includes(req.url) ? req.url : 'other');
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
    if (pages.has(req.url)) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      const content = authorized
        ? `<h1>Fixture session active</h1><p>Local test, no real account.</p><a href="/second" target="_blank" rel="noopener">Open second fixture tab</a><p><a href="${media}" download>Download fixture 2160p</a></p>${sso ? '<form action="/sso/logout" method="post"><button>End fixture session</button></form>' : ''}`
        : '<h1>Fixture signed out</h1><form action="/login" method="post"><button>Start fixture session</button></form>' + (sso ? '<p><a href="/sso/start">Continue with demo identity provider</a></p><p><button id="demo-popup">Connect in demo sign-in window</button></p><script>let popup=null;document.getElementById("demo-popup").addEventListener("click",()=>{popup=window.open("/sso/popup-start","demo-fixture-sign-in","popup,width=420,height=600");});window.addEventListener("message",e=>{if(popup&&e.source===popup&&e.origin===location.origin&&e.data==="shiva-fixture-login-complete"){location.reload();}});</script>' : '');
      return res.end('<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>SHIVA Fenix runtime fixture</title><style>body{font:16px sans-serif;padding:8px}button,a{display:inline-block;padding:8px}h1{font-size:21px}p{margin:8px 0}</style><body>' + content + '</body></html>');
    }
    if (req.url === media) {
      if (!authorized) { res.writeHead(403); return res.end('Fixture session required'); }
      const file = path.join(mediaDir, 'video-2160.mp4');
      if (!fs.existsSync(file)) { res.writeHead(404); return res.end(); }
      res.writeHead(200, { 'Content-Type': 'video/mp4', 'Content-Disposition': 'attachment; filename="shiva-fenix-fixture-2160.mp4"', 'Content-Length': fs.statSync(file).size });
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
