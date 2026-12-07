'use strict';
// Packaged extension code; no remote code, cookie permission, traffic interception or automatic scans.
const channel = browser.runtime.connectNative('shiva_media');
const scanner = fetch(browser.runtime.getURL('panel.js')).then(r => {
  if (!r.ok) throw Error('Packaged scanner unavailable');
  return r.text();
});
channel.onMessage.addListener(async request => {
  if (!request || request.action !== 'scan' || typeof request.id !== 'string' ||
      typeof request.page !== 'string' || request.page.length > 16384) return;
  let count = 0;
  try {
    const [tab] = await browser.tabs.query({active: true, currentWindow: true});
    if (!tab || tab.incognito || !Number.isInteger(tab.id) || tab.url !== request.page) throw Error('Page changed');
    // The executing scanner rechecks the exact location after injection, avoiding navigation races.
    const code = (await scanner) + '\nshivaMediaPanel(' + JSON.stringify(request.page) + ');';
    const result = await browser.tabs.executeScript(tab.id, {code, frameId: 0, runAt: 'document_idle'});
    count = Number.isInteger(result?.[0]) ? Math.min(256, Math.max(0, result[0])) : 0;
  } catch { /* No URL or diagnostic detail leaves the browser. */ }
  channel.postMessage({id: request.id, count});
});
