'use strict';
// Packaged extension code; no remote code, cookie permission, traffic interception or automatic scans.
const channel = browser.runtime.connectNative('shiva_media');
const programs = {
  scan: {file: 'panel.js', functionName: 'shivaMediaPanel'},
  'short-link-status': {file: 'smart_link_status.js', functionName: 'shivaShortLinkStatus'}
};
const scripts = new Map();

function packagedScript(file) {
  if (!scripts.has(file)) {
    const script = fetch(browser.runtime.getURL(file)).then(response => {
      if (!response.ok) throw Error('Packaged scanner unavailable');
      return response.text();
    }).catch(error => {
      scripts.delete(file);
      throw error;
    });
    scripts.set(file, script);
  }
  return scripts.get(file);
}

function safeStatus(value) {
  if (!value || typeof value !== 'object') return null;
  const actions = ['continue', 'next', 'get link', 'proceed'];
  return {
    challenge: value.challenge === true,
    action: actions.includes(value.action) ? value.action : '',
    seconds: Number.isInteger(value.seconds) && value.seconds >= 0 && value.seconds <= 600 ? value.seconds : null
  };
}

channel.onMessage.addListener(async request => {
  if (!request || !Object.hasOwn(programs, request.action) || typeof request.id !== 'string' ||
      typeof request.page !== 'string' || request.page.length > 16384) return;
  const program = programs[request.action];
  let value = null;
  try {
    const [tab] = await browser.tabs.query({active: true, currentWindow: true});
    if (!tab || tab.incognito || !Number.isInteger(tab.id) || tab.url !== request.page) throw Error('Page changed');
    // Both executing scanners recheck the exact location after injection, avoiding navigation races.
    const code = (await packagedScript(program.file)) + '\n' + program.functionName + '(' + JSON.stringify(request.page) + ');';
    const result = await browser.tabs.executeScript(tab.id, {code, frameId: 0, runAt: 'document_idle'});
    value = result?.[0];
  } catch { /* No URL or diagnostic detail leaves the browser. */ }
  if (request.action === 'scan') {
    const count = Number.isInteger(value) ? Math.min(256, Math.max(0, value)) : 0;
    channel.postMessage({id: request.id, count});
  } else {
    channel.postMessage({id: request.id, status: safeStatus(value)});
  }
});
