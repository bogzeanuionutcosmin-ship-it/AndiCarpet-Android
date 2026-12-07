'use strict';

// Only normal, explicitly declared, same-origin direct file sources. Never fetch to guess a quality.
function collectShivaSources(doc, page) {
  let origin;
  try {
    const parsed = new URL(page);
    if (parsed.protocol !== 'https:' && !(parsed.origin === 'http://127.0.0.1:18080' && ['/watch','/second','/selector'].includes(parsed.pathname))) return [];
    if (parsed.username || parsed.password || /^accounts\.google\.com$/i.test(parsed.hostname) ||
        /(?:^|\/)(?:login|log-in|signin|sign-in|oauth2?|authorize|sso|authentication|password|verify|captcha|challenge)(?:[./]|$)/i.test(parsed.pathname) ||
        doc.querySelector('input[type="password"]')) return [];
    origin = parsed.origin;
  } catch { return []; }
  const groups = [];
  for (const video of Array.from(doc.querySelectorAll('video')).slice(0, 16)) {
    if (video.mediaKeys || video.hasAttribute('data-drm')) continue;
    const items = new Map();
    const add = (node, raw) => {
      if (!raw) return;
      try {
        const u = new URL(raw, doc.baseURI || page);
        if (u.origin !== origin || u.username || u.password || u.hash || !/\.(?:mp4|webm|m4v|ogv)$/i.test(u.pathname)) return;
        const explicit = node.dataset?.height || node.dataset?.resolution || node.getAttribute('label') || '';
        const number = /^(\d{3,4})p?$/i.exec(String(explicit).trim());
        let height = number ? Number(number[1]) : 0;
        if (!height && video.currentSrc === u.href) height = Number(video.videoHeight) || 0;
        if (!Number.isInteger(height) || height < 144 || height > 8640) height = 0;
        const previous = items.get(u.href);
        if (!previous || previous.height < height) items.set(u.href, {url: u.href, height, declared: Boolean(number && height === Number(number[1]))});
      } catch { /* Ignore malformed sources. */ }
    };
    add(video, video.getAttribute('src'));
    for (const source of Array.from(video.querySelectorAll('source[src]')).slice(0, 16)) add(source, source.getAttribute('src'));
    if (items.size) groups.push([...items.values()].sort((a,b) => b.height - a.height));
  }
  return groups;
}

function shivaMediaPanel(expectedPage) {
  if (window !== window.top || location.href !== expectedPage || !document.body) return 0;
  const groups = collectShivaSources(document, expectedPage);
  // The selected page owns the resulting links. Nothing auto-downloads or changes playback.
  const prior = globalThis.__shivaMediaOwnedPanel;
  if (prior?.isConnected) prior.remove();
  if (!groups.length) return 0;
  const panel = document.createElement('section');
  globalThis.__shivaMediaOwnedPanel = panel;
  panel.setAttribute('aria-label','SHIVA Media — rezoluții declarate');
  panel.style.cssText = 'box-sizing:border-box;position:relative;background:#101b2c;color:#fff;padding:16px;margin:12px;border:2px solid #377ef5;border-radius:12px;font:16px system-ui,sans-serif;';
  function text(tag, value) { const el = document.createElement(tag); el.textContent = value; return el; }
  panel.append(text('h2','SHIVA Media: rezoluții declarate'),text('p','Alege un fișier disponibil. Descărcarea folosește sesiunea browserului. Dimensiunile sunt cele declarate de pagină.'));
  let count = 0;
  groups.forEach((items, i) => {
    const section = document.createElement('div');
    section.append(text('h3','Video ' + (i + 1)));
    items.forEach((item, index) => {
      const a = document.createElement('a');
      a.href = item.url;
      // Let the browser and response determine the real filename and enforce normal download policy.
      a.download = '';
      a.textContent = item.height ? item.height + 'p' + (index === 0 ? (item.declared ? ' · maxim declarat' : ' · maxim cunoscut') : '') : 'Rezoluție necunoscută';
      a.style.cssText = 'display:block;padding:12px;margin:6px 0;background:#2461d4;color:#fff;border-radius:8px;';
      section.append(a); count++;
    });
    panel.append(section);
  });
  const close = text('button','Închide panoul');
  close.type = 'button'; close.addEventListener('click', () => panel.remove()); panel.append(close);
  document.body.prepend(panel); panel.scrollIntoView({block:'start'});
  return Math.min(256,count);
}

if (typeof module !== 'undefined' && module.exports) module.exports = { collectShivaSources };
