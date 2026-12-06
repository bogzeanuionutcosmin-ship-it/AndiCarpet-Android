// Optional real desktop-browser regression against the two local host names.
// This does not test Android or a real identity provider.
const assert = require('node:assert/strict');
const { chromium, firefox } = require('playwright');
const fs = require('node:fs/promises');
const path = require('node:path');
const os = require('node:os');
const {createFixture} = require('./fixture.cjs');
const SITE='http://127.0.0.1:18080', PROVIDER='http://localhost:18080';
async function main(){
  const profile=await fs.mkdtemp(path.join(os.tmpdir(),'shiva-sso-profile-'));
  const events=[];
  const server=createFixture('.', e=>events.push(e), {site:SITE,provider:PROVIDER});
  await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(18080,'127.0.0.1',resolve);});
  const kind=process.env.SHIVA_BROWSER_ENGINE || 'chromium';
  assert.ok(['chromium','firefox'].includes(kind));
  const engine=kind==='firefox'?firefox:chromium;
  const options={headless:true,...(process.env.SHIVA_BROWSER_EXECUTABLE?{executablePath:process.env.SHIVA_BROWSER_EXECUTABLE}:{}),...(kind==='chromium'?{args:['--no-sandbox']}: {})};
  let ctx;
  try{
    ctx=await engine.launchPersistentContext(profile, options);
    const page=ctx.pages()[0]||await ctx.newPage();
    await page.goto(SITE+'/watch');
    await page.getByRole('heading',{name:'Fixture signed out'}).waitFor();
    await page.getByRole('link',{name:'Continue with demo identity provider'}).click();
    await page.getByRole('heading',{name:'Local demo identity provider'}).waitFor();
    assert.equal(new URL(page.url()).origin,PROVIDER);
    await page.getByRole('button',{name:'Approve demo connection'}).click();
    await page.getByRole('heading',{name:'Fixture session active'}).waitFor();
    assert.equal(page.url(),SITE+'/watch');
    const [tab]=await Promise.all([ctx.waitForEvent('page'),page.getByRole('link',{name:'Open second fixture tab'}).click()]);
    await tab.getByRole('heading',{name:'Fixture session active'}).waitFor();
    await ctx.close();ctx=null;
    ctx=await engine.launchPersistentContext(profile,options);
    const restored=ctx.pages()[0]||await ctx.newPage();
    await restored.goto(SITE+'/watch');
    await restored.getByRole('heading',{name:'Fixture session active'}).waitFor();
    assert.ok(events.some(e=>e.route==='/sso/callback' && e.status===303));
    assert.ok(!events.some(e=>e.route==='/login'));
    console.log('PASS '+kind+' desktop: cross-site redirect, same browser session, second tab, persistent profile without direct login.');
    await restored.getByRole('button',{name:'End fixture session'}).click();
    await restored.getByRole('heading',{name:'Fixture signed out'}).waitFor();
    const mark=events.length;
    const [popup]=await Promise.all([restored.waitForEvent('popup'), restored.getByRole('button',{name:'Connect in demo sign-in window'}).click()]);
    await popup.getByRole('button',{name:'Approve demo connection'}).waitFor();
    assert.equal(new URL(popup.url()).origin,PROVIDER);
    const closed=popup.waitForEvent('close');
    await popup.getByRole('button',{name:'Approve demo connection'}).click();
    await closed;
    await restored.getByRole('heading',{name:'Fixture session active'}).waitFor();
    assert.equal(restored.url(),SITE+'/watch');
    assert.ok(events.slice(mark).some(e=>e.route==='/sso/popup-complete' && e.authorized && e.status===200));
    assert.ok(events.slice(mark).some(e=>e.route==='/watch' && e.authorized && e.status===200));
    console.log('PASS '+kind+' desktop: demo provider popup closes and original opener authenticates without manual navigation.');
  }finally{await ctx?.close();server.closeAllConnections();await new Promise(r=>server.close(r));await fs.rm(profile,{recursive:true,force:true});}
}
main().catch(e=>{console.error(e);process.exitCode=1;});
