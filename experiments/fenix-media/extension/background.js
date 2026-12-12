'use strict';
// Packaged extension code; no remote code, cookie permission or traffic interception. Metadata-only checks are bounded by the native UI.
const channel = browser.runtime.connectNative('shiva_media');
const programs = {
  manifests: {file: 'panel.js', functionName: 'shivaMediaManifests'},
  'original-image': {file: 'panel.js', functionName: 'shivaMediaOriginalImage'},
  scan: {file: 'panel.js', functionName: 'shivaMediaPanel'},
  summary: {file: 'panel.js', functionName: 'shivaMediaSummary'},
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
  if (request.action === 'original-image' &&
      (typeof request.image !== 'string' || request.image.length > 16384)) return;
  let value = null;
  try {
    const [tab] = await browser.tabs.query({active: true, currentWindow: true});
    if (!tab || tab.incognito || !Number.isInteger(tab.id) || tab.url !== request.page) throw Error('Page changed');
    // Both executing scanners recheck the exact location after injection, avoiding navigation races.
    const args = [request.page];
    if (request.action === 'original-image') args.push(request.image);
    const code = (await packagedScript(program.file)) + '\n' + program.functionName + '(' + args.map(arg => JSON.stringify(arg)).join(',') + ');';
    const result = await browser.tabs.executeScript(tab.id, {code, frameId: 0, runAt: 'document_idle'});
    value = result?.[0];
  } catch { /* No URL or diagnostic detail leaves the browser. */ }
  if (request.action === 'scan') {
    const count = Number.isInteger(value) ? Math.min(256, Math.max(0, value)) : 0;
    channel.postMessage({id: request.id, count});
  } else if (request.action === 'summary') {
    const count = (n, max) => Number.isInteger(n) && n >= 0 && n <= max;
    const summary = value && count(value.players, 16) && count(value.videos, 16) &&
      value.videos <= value.players && count(value.streams, 8) &&
      (value.streams === 0 || value.players > 0) &&
      count(value.highest, 8640) && (value.highest === 0 || (value.highest >= 144 && value.videos > 0))
      ? {players: value.players, videos: value.videos, streams: value.streams, highest: value.highest} : null;
    channel.postMessage({id: request.id, summary});
  } else if (request.action === 'manifests') {
    const sources = Array.isArray(value) ? value.slice(0, 8).filter(item =>
      item && typeof item.url === 'string' && item.url.length <= 16384 &&
      ['HLS','DASH'].includes(item.kind) && Number.isInteger(item.player) && item.player > 0 && item.player <= 16
    ).map(({url, kind, player}) => ({url, kind, player})) : [];
    channel.postMessage({id: request.id, sources});
  } else if (request.action === 'original-image') {
    const image = value && typeof value.url === 'string' && value.url.length <= 16384
      ? {url: value.url, explicit: value.explicit === true, variant: value.variant === true}
      : null;
    channel.postMessage({id: request.id, image});
  } else {
    channel.postMessage({id: request.id, status: safeStatus(value)});
  }
});
