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
  const top = pageHosts.get(details.tabId) || host(details.documentUrl);
  if (!top && config.exceptions.size) return false;
  return !config.exceptions.has(top) && containsHost(rules, host(details.url));
}

function filterAcknowledgment(revision, rules) {
  return {revision, rulesReady: rules.size > 0};
}

if (typeof module !== 'undefined' && module.exports) {
  module.exports = {parseHosts, filterRequest, filterAcknowledgment};
} else {
  const policy = {enabled: false, exceptions: new Set()};
  const pageHosts = new Map();
  let rules = new Set();
  const loaded = fetch(browser.runtime.getURL('ad_hosts.txt')).then(async response => {
    if (response.ok) rules = parseHosts(await response.text());
  }).catch(() => {});
  const port = browser.runtime.connectNative('shiva_filters');
  port.onMessage.addListener(async config => {
    if (!config || !Number.isSafeInteger(config.revision)) return;
    policy.enabled = config.enabled === true;
    policy.exceptions = new Set(Array.isArray(config.exceptions) ? config.exceptions : []);
    await loaded;
    port.postMessage(filterAcknowledgment(config.revision, rules));
  });
  browser.tabs.onRemoved.addListener(tabId => pageHosts.delete(tabId));
  browser.webRequest.onBeforeRequest.addListener(
    details => ({cancel: filterRequest(details, rules, policy, pageHosts)}),
    {urls: ['https://*/*', 'http://*/*']}, ['blocking'],
  );
}
