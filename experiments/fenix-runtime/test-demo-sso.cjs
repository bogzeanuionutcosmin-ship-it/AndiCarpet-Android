const { test } = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const { createFixture } = require('./fixture.cjs');
const { createDemoSso } = require('./demo-sso.cjs');
function request(url, {method = 'GET', cookie} = {}) {
  const target = new URL(url);
  return new Promise((resolve, reject) => {
    const req = http.request({host:'127.0.0.1', port:target.port, path:target.pathname+target.search, method, headers:{host:target.host, ...(cookie ? {cookie} : {})}}, res => {
      let body = ''; res.setEncoding('utf8'); res.on('data', chunk=>body+=chunk); res.on('end',()=>resolve({status:res.statusCode, headers:res.headers, body}));
    });
    req.on('error', reject); req.end();
  });
}
const SITE='http://127.0.0.1:18080', PROVIDER='http://localhost:18080';
test('demo cross-site SSO requires state cookie and one-time code and returns site session', async () => {
  assert.throws(()=>createDemoSso(SITE,'https://accounts.example.com'));
  const events=[];
  const server=createFixture('.', event=>events.push(event), {site:SITE,provider:PROVIDER});
  await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(18080,'127.0.0.1',resolve);});
  try {
    const start=await request(SITE+'/sso/start');
    assert.equal(start.status,303);
    assert.equal(new URL(start.headers.location).origin,PROVIDER);
    const stateCookie=start.headers['set-cookie'][0].split(';')[0];
    const authorize=await request(start.headers.location);
    assert.equal(authorize.status,200);assert.match(authorize.body,/Approve demo connection/);
    const approval=await request(start.headers.location,{method:'POST'});
    assert.equal(approval.status,303);assert.equal(new URL(approval.headers.location).origin,SITE);
    assert.equal((await request(approval.headers.location)).status,400);
    assert.equal((await request(approval.headers.location,{cookie:'shiva_fenix_fixture_state=bad'})).status,400);
    const tampered=new URL(approval.headers.location);tampered.searchParams.set('code','0'.repeat(48));
    assert.equal((await request(tampered.href,{cookie:stateCookie})).status,400);
    const callback=await request(approval.headers.location,{cookie:stateCookie});
    assert.equal(callback.status,303);
    const cookie=callback.headers['set-cookie'][0].split(';')[0];
    assert.match(await request(SITE+'/watch',{cookie}).then(r=>r.body),/Fixture session active/);
    assert.equal((await request(approval.headers.location,{cookie:stateCookie})).status,400);
    assert.equal((await request(start.headers.location,{method:'POST'})).status,400);
    assert.equal((await request(PROVIDER+'/watch',{cookie})).status,404);
    const logout=await request(SITE+'/sso/logout',{method:'POST',cookie});assert.equal(logout.status,303);assert.match(logout.headers['set-cookie'][0],/Max-Age=0/);
    // The popup transaction has its own server-bound completion destination.
    // Unauthenticated or wrong-host visits to the completion page cannot work.
    assert.equal((await request(SITE+'/sso/popup-complete')).status,400);
    assert.equal((await request(PROVIDER+'/sso/popup-complete',{cookie})).status,400);
    const page=await request(SITE+'/watch');
    assert.match(page.body,/window\.open\("\/sso\/popup-start"/);
    assert.match(page.body,/e\.source===popup&&e\.origin===location\.origin/);
    const popupStart=await request(SITE+'/sso/popup-start');
    assert.equal(popupStart.status,303);
    const popupCookie=popupStart.headers['set-cookie'][0].split(';')[0];
    const popupApproval=await request(popupStart.headers.location,{method:'POST'});
    assert.equal(popupApproval.status,303);
    assert.equal((await request(popupApproval.headers.location,{cookie:stateCookie})).status,400);
    const popupCallback=await request(popupApproval.headers.location,{cookie:popupCookie});
    assert.equal(popupCallback.status,303);
    assert.equal(popupCallback.headers.location,SITE+'/sso/popup-complete');
    const popupSession=popupCallback.headers['set-cookie'][0].split(';')[0];
    const complete=await request(popupCallback.headers.location,{cookie:popupSession});
    assert.equal(complete.status,200);
    assert.match(complete.body,/window\.opener\.postMessage\("shiva-fixture-login-complete",location\.origin\);window\.close\(\)/);
    assert.match((await request(SITE+'/watch',{cookie:popupSession})).body,/Fixture session active/);
    assert.equal((await request(popupApproval.headers.location,{cookie:popupCookie})).status,400);
    assert.doesNotMatch(JSON.stringify(events),/[a-f0-9]{48}|state=|code=|shiva_fenix_fixture/);
  } finally {server.closeAllConnections();await new Promise(r=>server.close(r));}
});
