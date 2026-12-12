'use strict';

function host(url) {
  try { return new URL(url).hostname.toLowerCase().replace(/\.$/, ''); }
  catch { return ''; }
}

function containsHost(hosts, value) {
  for (let suffix = value; suffix;) {
    if (hosts.has(suffix)) return true;
    const dot = suffix.indexOf('.');
    suffix = dot < 0 ? '' : suffix.slice(dot + 1);
  }
  return false;
}

function parseHosts(text) {
  return new Set(text.split(/\r?\n/).map(line => line.trim().toLowerCase())
    .filter(line => /^[a-z0-9][a-z0-9.-]*\.[a-z0-9-]+$/.test(line)));
}

function filterRequest(details, rules, config, pageHosts) {
  if (details.incognito === true) {
    return config.enabled && details.type !== 'main_frame' && containsHost(rules, host(details.url));
  }
  if (details.type === 'main_frame') {
    if (details.tabId >= 0) pageHosts.set(details.tabId, host(details.url));
    return false;
  }
  if (!config.enabled) return false;
  // An unobserved embedded frame is not proof of the restored tab's top-level site.
  const topDocument = details.tabId >= 0 && (details.frameId === 0 ||
    (details.type === 'sub_frame' && details.parentFrameId === 0));
  const top = pageHosts.get(details.tabId) || (topDocument ? host(details.documentUrl) : '');
  if (!top && config.exceptions.size) return false;
  return !config.exceptions.has(top) && containsHost(rules, host(details.url));
}

function filterAcknowledgment(revision, rules, complete = true) {
  return {revision, rulesReady: complete && rules.size > 0};
}

function combineRules(...lists) {
  return new Set(lists.flatMap(list => [...list]));
}

if (typeof module !== 'undefined' && module.exports) {
  module.exports = {parseHosts, filterRequest, filterAcknowledgment, combineRules};
} else {
  const policy = {enabled: false, exceptions: new Set()};
  const pageHosts = new Map();
  let rules = new Set();
  async function loadRules(name) {
    try {
      const response = await fetch(browser.runtime.getURL(name));
      return response.ok ? parseHosts(await response.text()) : new Set();
    } catch { return new Set(); }
  }
  const loaded = Promise.all([loadRules('ad_hosts.txt'), loadRules('curated_hosts.txt')])
    .then(lists => {
      rules = combineRules(...lists);
      return lists.every(list => list.size > 0);
    });
  const port = browser.runtime.connectNative('shiva_filters');
  port.onMessage.addListener(async config => {
    if (!config || !Number.isSafeInteger(config.revision)) return;
    policy.enabled = config.enabled === true;
    policy.exceptions = new Set(Array.isArray(config.exceptions) ? config.exceptions : []);
    const complete = await loaded;
    port.postMessage(filterAcknowledgment(config.revision, rules, complete));
  });
  browser.tabs.onRemoved.addListener(tabId => pageHosts.delete(tabId));
  browser.webRequest.onBeforeRequest.addListener(
    details => ({cancel: filterRequest(details, rules, policy, pageHosts)}),
    {urls: ['https://*/*', 'http://*/*']}, ['blocking'],
  );
}
