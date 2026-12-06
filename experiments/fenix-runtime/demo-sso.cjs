// Test-only, single-process simulated external identity provider. No real OAuth
// client, credentials, provider tokens, or results are handled by this fixture.
const { randomBytes } = require('node:crypto');
const SESSION = 'shiva_fenix_fixture=demo; Path=/; Max-Age=3600; HttpOnly; SameSite=Lax';
const STATE_COOKIE = 'shiva_fenix_fixture_state';
const EXPIRED_STATE = STATE_COOKIE + '=; Path=/sso; Max-Age=0; HttpOnly; SameSite=Lax';
const routes = new Set(['/sso/start', '/sso/popup-start', '/sso/authorize', '/sso/callback', '/sso/popup-complete', '/sso/logout']);
const token = () => randomBytes(24).toString('hex');
const validToken = x => typeof x === 'string' && /^[a-f0-9]{48}$/.test(x);

function createDemoSso(siteOrigin, providerOrigin) {
  const site = new URL(siteOrigin), provider = new URL(providerOrigin);
  if (site.protocol !== 'http:' || provider.protocol !== 'http:' || site.hostname !== '127.0.0.1' || provider.hostname !== 'localhost' || site.port !== provider.port || !site.port || site.pathname !== '/' || provider.pathname !== '/') {
    throw new Error('SSO fixture requires two local host names on a common test port');
  }
  const transactions = new Map();
  function redirect(res, location, cookies) {
    res.writeHead(303, {Location: location, ...(cookies ? {'Set-Cookie': cookies} : {})});
    res.end();
  }
  function reject(res) { res.writeHead(400); res.end('Invalid or expired fixture authorization'); }
  return {
    route(pathname) { return routes.has(pathname) ? pathname : null; },
    handle(req, res, url) {
      const route = url.pathname;
      if (!routes.has(route)) return false;
      const expectedHost = route === '/sso/authorize' ? provider.host : site.host;
      if (req.headers.host !== expectedHost) { reject(res); return true; }
      for (const [state, txn] of transactions) if (txn.expiry <= Date.now()) transactions.delete(state);
      if ((route === '/sso/start' || route === '/sso/popup-start') && req.method === 'GET' && !url.search) {
        if (transactions.size >= 64) { res.writeHead(429); res.end(); return true; }
        const state = token();
        transactions.set(state, {expiry: Date.now() + 180_000, code: null, popup: route === '/sso/popup-start'});
        redirect(res, provider.origin + '/sso/authorize?state=' + state, STATE_COOKIE + '=' + state + '; Path=/sso; Max-Age=180; HttpOnly; SameSite=Lax');
        return true;
      }
      if (route === '/sso/logout' && req.method === 'POST' && !url.search) {
        redirect(res, site.origin + '/watch', ['shiva_fenix_fixture=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax', EXPIRED_STATE]);
        return true;
      }
      if (route === '/sso/popup-complete' && req.method === 'GET' && !url.search) {
        if (!(req.headers.cookie || '').split(/;\s*/).includes(SESSION.split(';')[0])) { reject(res); return true; }
        res.writeHead(200, {'Content-Type':'text/html; charset=utf-8'});
        // A test notification, not credentials or tokens. The original site reloads
        // and must demonstrate the browser-owned session using a normal request.
        res.end('<!doctype html><html lang="en"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Demo connection complete</title><body><h1>Demo connection complete</h1><p>If this window stays open, close it and return to the original tab.</p><script>if(window.opener){window.opener.postMessage("shiva-fixture-login-complete",location.origin);window.close();}</script></body></html>');
        return true;
      }
      const state = url.searchParams.get('state');
      const txn = validToken(state) && transactions.get(state);
      if (!txn) { reject(res); return true; }
      if (route === '/sso/authorize' && !txn.code) {
        if (req.method === 'GET') {
          res.writeHead(200, {'Content-Type':'text/html; charset=utf-8'});
          res.end('<!doctype html><html lang="en"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Demo identity provider</title><body><h1>Local demo identity provider</h1><p>No real account or credentials.</p><form method="post" action="/sso/authorize?state=' + state + '"><button>Approve demo connection</button></form></body></html>');
          return true;
        }
        if (req.method === 'POST') {
          txn.code = token();
          redirect(res, site.origin + '/sso/callback?state=' + state + '&code=' + txn.code);
          return true;
        }
      }
      if (route === '/sso/callback' && req.method === 'GET') {
        const code = url.searchParams.get('code');
        const browserState = (req.headers.cookie || '').split(/;\s*/).includes(STATE_COOKIE + '=' + state);
        if (validToken(code) && code === txn.code && browserState) {
          transactions.delete(state);
          redirect(res, site.origin + (txn.popup ? '/sso/popup-complete' : '/watch'), [SESSION, EXPIRED_STATE]);
          return true;
        }
      }
      reject(res);
      return true;
    }
  };
}
module.exports = { createDemoSso };
