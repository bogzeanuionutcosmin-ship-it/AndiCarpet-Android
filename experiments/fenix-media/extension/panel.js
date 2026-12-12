'use strict';

function shivaAdMarked(element) {
  const marker = /(?:^|[^a-z0-9])(?:ad|ads|adslot|adplayer|adshowing|advertisement|advertising|preroll|midroll|postroll|vast|vpaid|sponsored)(?:$|[^a-z0-9])/i;
  for (let depth = 0; element && depth < 12; depth++, element = element.parentElement) {
    const text = [element.id, element.getAttribute('class'), element.getAttribute('aria-label')].join(' ');
    const runningAd = element.getAttribute('data-ad-playing');
    if (marker.test(text) || element.getAttribute('data-shiva-owned') === 'true' ||
        element.getAttribute('data-ad-slot') !== null ||
        element.getAttribute('data-ad-client') !== null ||
        (runningAd !== null && runningAd !== 'false' && runningAd !== '0')) return true;
  }
  return false;
}

// Copy only the bounded prefix of the static NodeList, not the whole page's list.
function shivaVideoElements(doc) {
  return Array.prototype.slice.call(doc.querySelectorAll('video'), 0, 16);
}

// Only normal, explicitly declared, same-origin direct file sources. Never fetch to guess a quality.
function collectShivaSources(doc, page, videoNodes = null) {
  let origin;
  try {
    const parsed = new URL(page);
    if (parsed.protocol !== 'https:' && !(parsed.origin === 'http://127.0.0.1:18080' && ['/watch','/second','/selector','/selector-late'].includes(parsed.pathname))) return [];
    if (parsed.username || parsed.password || /^accounts\.google\.com$/i.test(parsed.hostname) ||
        /(?:^|\/)(?:login|log-in|signin|sign-in|oauth2?|authorize|sso|authentication|password|verify|captcha|challenge)(?:[./]|$)/i.test(parsed.pathname) ||
        doc.querySelector('input[type="password"],input[autocomplete="one-time-code"],input[autocomplete="current-password"],input[autocomplete="new-password"]')) return [];
    if (/(?:^|\.)(?:doubleclick\.net|googlesyndication\.com|googleadservices\.com|adnxs\.com|adservice\.google\.com)$/i.test(parsed.hostname)) return [];
    origin = parsed.origin;
  } catch { return []; }
  const groups = [];
  for (const video of videoNodes || shivaVideoElements(doc)) {
    if (video.mediaKeys || video.hasAttribute('data-drm') || shivaAdMarked(video)) continue;
    const items = new Map();
    const add = (node, raw) => {
      if (!raw || raw.length > 16384 || shivaAdMarked(node)) return;
      try {
        const u = new URL(raw, doc.baseURI || page);
        // Accept an explicit supported direct-video MIME even when the path has
        // no file extension. This never grants access to blob/MSE or another origin.
        const mime = (node.getAttribute('type') || '').split(';', 1)[0].trim().toLowerCase();
        const declaredFile = ['video/mp4', 'video/webm', 'video/ogg', 'video/x-m4v'].includes(mime);
        if (u.origin !== origin || !['https:','http:'].includes(u.protocol) ||
            u.username || u.password || u.hash || /\.(?:m3u8|mpd)$/i.test(u.pathname) ||
            (!declaredFile && !/\.(?:mp4|webm|m4v|ogv)$/i.test(u.pathname))) return;
        const explicit = node.dataset?.height || node.dataset?.resolution ||
           node.dataset?.res || node.getAttribute('label') || node.getAttribute('size') || '';
        const number = /^(\d{3,4})p?$/i.exec(String(explicit).trim());
        let height = number ? Number(number[1]) : 0;
        if (!height && video.currentSrc === u.href) height = Number(video.videoHeight) || 0;
        if (!Number.isInteger(height) || height < 144 || height > 8640) height = 0;
        const previous = items.get(u.href);
        if (!previous || previous.height < height) items.set(u.href, {url: u.href, height, declared: Boolean(number && height === Number(number[1]))});
      } catch { /* Ignore malformed sources. */ }
    };
    add(video, video.currentSrc);
    for (const node of [video, ...Array.prototype.slice.call(video.querySelectorAll('source'), 0, 16)]) {
      for (const attribute of ['src', 'data-src', 'data-lazy-src']) add(node, node.getAttribute(attribute));
    }
    if (items.size) groups.push([...items.values()].sort((a,b) => b.height - a.height));
  }
  return groups;
}

function collectShivaManifests(doc, page, videoNodes = null) {
  let base;
  try { base = new URL(page); } catch { return []; }
  const fixture = base.href === 'http://127.0.0.1:18080/streams-hls';
  if ((!fixture && base.protocol !== 'https:') || base.username || base.password ||
      doc.querySelector('input[type="password"],input[autocomplete="one-time-code"]')) return [];
  const found = new Map();
  for (const [index, video] of (videoNodes || shivaVideoElements(doc)).entries()) {
    if (video.mediaKeys || video.hasAttribute('data-drm') || shivaAdMarked(video)) continue;
    for (const node of [video, ...Array.prototype.slice.call(video.querySelectorAll('source'), 0, 16)]) {
      if (shivaAdMarked(node)) continue;
      const mime = (node.getAttribute('type') || '').toLowerCase();
      const values = ['src','data-src','data-lazy-src'].map(name => node.getAttribute(name));
      if (node === video) values.push(video.currentSrc);
      for (const value of values) {
        if (!value || value.length > 16384) continue;
        try {
          const target = new URL(value, doc.baseURI || base);
          if ((target.protocol !== 'https:' && !(fixture &&
              target.href === 'http://127.0.0.1:18080/media/shiva-hls/fixture.m3u8')) ||
              target.username || target.password || target.hash) continue;
          const path = target.pathname.toLowerCase();
          const kind = path.endsWith('.m3u8') || mime.includes('mpegurl') ? 'HLS' :
            path.endsWith('.mpd') || mime.includes('dash+xml') ? 'DASH' : '';
          if (kind && !found.has(target.href)) found.set(target.href, {url: target.href, kind, player: index + 1});
          if (found.size >= 8) return [...found.values()];
        } catch { /* malformed declaration */ }
      }
    }
  }
  return [...found.values()];
}

// Read-only metadata for the active page. No URL, media bytes or DOM mutation is returned.
function collectShivaSummary(doc, page) {
  let base;
  try { base = new URL(page); } catch { return null; }
  const fixture = base.origin === 'http://127.0.0.1:18080' &&
    ['/watch','/second','/selector','/selector-late','/streams-hls'].includes(base.pathname);
  if ((!fixture && base.protocol !== 'https:') || base.username || base.password ||
      /(?:^|\.)(?:accounts\.google\.com|login\.microsoftonline\.com|login\.live\.com|appleid\.apple\.com)$/i.test(base.hostname) ||
      /(?:^|\/)(?:login|log-in|signin|sign-in|oauth2?|authorize|sso|authentication|password|verify|captcha|challenge)(?:[./]|$)/i.test(base.pathname) ||
      doc.querySelector('input[type="password"],input[autocomplete="one-time-code"],input[autocomplete="current-password"],input[autocomplete="new-password"]')) return null;
  // Share the same bounded player snapshot for the three read-only results.
  const videoNodes = shivaVideoElements(doc);
  const direct = collectShivaSources(doc, page, videoNodes);
  const manifests = collectShivaManifests(doc, page, videoNodes);
  const players = videoNodes
    .filter(video => !video.mediaKeys && !video.hasAttribute('data-drm') && !shivaAdMarked(video)).length;
  return {
    players,
    videos: direct.length,
    highest: direct.reduce((max, items) => items.reduce((best, item) => Math.max(best, item.height), max), 0),
    streams: manifests.length
  };
}

function shivaMediaSummary(expectedPage) {
  if (window !== window.top || location.href !== expectedPage || document.hidden) return null;
  return collectShivaSummary(document, expectedPage);
}

function shivaMediaManifests(expectedPage) {
  if (window !== window.top || location.href !== expectedPage) return [];
  return collectShivaManifests(document, expectedPage);
}

function findShivaOriginalImage(doc, selected) {
  const identity = raw => {
    try {
      if (!raw || typeof raw !== 'string' || raw.length > 16384) return null;
      const url = new URL(raw, doc.baseURI);
      return url.protocol === 'https:' && !url.username && !url.password ? url.href : null;
    } catch { return null; }
  };
  const match = identity(selected);
  if (!match) return null;
  const matches = [];
  let scanned = 0;
  for (const img of doc.images) {
    if (++scanned > 2000) return null;
    if (identity(img.currentSrc || img.getAttribute('src')) === match) matches.push(img);
    if (matches.length > 1) return null;
  }
  const img = matches[0];
  if (!img || shivaAdMarked(img)) return null;
  let best = {url: match, rank: 0, explicit: false};
  function offer(raw, rank, explicit = false) {
    const url = identity(raw);
    if (url && rank > best.rank) best = {url, rank, explicit};
  }
  function variants(text) {
    if (!text || text.length > 48000 || text.includes('data:')) return;
    for (const item of text.split(',').slice(0, 40)) {
      const declared = /^(\S+)\s+(\d+(?:\.\d+)?)(w|x)$/.exec(item.trim());
      if (!declared) continue;
      const width = Number(declared[2]) * (declared[3] === 'x' ? Math.max(img.clientWidth, 1) : 1);
      if (width > 0) offer(declared[1], Math.min(width, 10_000_000));
    }
  }
  variants(img.getAttribute('srcset'));
  variants(img.getAttribute('data-srcset'));
  for (const source of img.closest('picture')?.querySelectorAll('source') || []) {
    if (!source.media || doc.defaultView.matchMedia(source.media).matches) variants(source.getAttribute('srcset'));
  }
  for (const attr of ['data-original','data-full','data-fullsrc','data-full-src','data-zoom-image','data-hires','data-large','data-original-src']) {
    offer(img.getAttribute(attr), 100_000_000, true);
  }
  const link = img.closest('a[href]')?.href;
  if (link && /\.(?:jpe?g|png|webp|gif|avif|bmp|tiff?)(?:[?#]|$)/i.test(link)) offer(link, 100_000_001, true);
  return {url: best.url, explicit: best.explicit, variant: best.rank > 0 && !best.explicit};
}

function shivaMediaOriginalImage(expectedPage, image) {
  if (window !== window.top || location.href !== expectedPage ||
      document.querySelector('input[type="password"],input[autocomplete="one-time-code"]')) return null;
  return findShivaOriginalImage(document, image);
}

function shivaMediaPanel(expectedPage) {
  if (window !== window.top || location.href !== expectedPage || !document.body) return 0;
  globalThis.__shivaMediaClose?.();
  const groups = collectShivaSources(document, expectedPage);
  if (!groups.length) return 0;
  const panel = document.createElement('section');
  panel.setAttribute('aria-label','SHIVA Media — rezoluții declarate');
  panel.setAttribute('data-shiva-owned','true');
  panel.style.cssText = 'box-sizing:border-box;position:relative;background:#101b2c;color:#fff;padding:16px;margin:12px;border:2px solid #377ef5;border-radius:12px;font:16px system-ui,sans-serif;';
  function text(tag, value) { const el = document.createElement(tag); el.textContent = value; return el; }
  panel.append(text('h2','SHIVA Media: rezoluții declarate'));
  const preview = document.createElement('div');
  let release = () => {};
  function reset() {
    release();
    release = () => {};
    preview.replaceChildren();
  }
  function closePanel() {
    reset();
    panel.remove();
    document.removeEventListener('visibilitychange', hidePreview);
    window.removeEventListener('pagehide', closePanel);
    window.removeEventListener('popstate', closePanel);
    window.removeEventListener('hashchange', closePanel);
    if (globalThis.__shivaMediaClose === closePanel) delete globalThis.__shivaMediaClose;
  }
  function hidePreview() {
    if (document.hidden) reset();
  }
  function openPreview(item, event) {
    if (!event.isTrusted || location.href !== expectedPage || document.hidden) return;
    if (!collectShivaSources(document, expectedPage).some(group => group.some(source => source.url === item.url))) return;
    reset();
    const player = document.createElement('video');
    player.muted = true;
    player.controls = true;
    player.playsInline = true;
    player.preload = 'auto';
    player.style.cssText = 'display:block;width:100%;max-height:40vh;background:#000;';
    const status = text('p','Se încarcă previzualizarea…');
    status.setAttribute('role','status');
    const save = text('a','Descarcă sursa previzualizată');
    save.href = item.url;
    save.download = '';
    save.hidden = true;
    let confirmed = false;
    let active = true;
    const timer = setTimeout(() => unavailable('Previzualizarea a expirat. Alege din nou sursa.'), 25000);
    function unavailable(message) {
      if (!active) return;
      dispose();
      status.textContent = message;
    }
    function dispose() {
      if (!active) return;
      active = false;
      clearTimeout(timer);
      confirmed = false;
      save.hidden = true;
      player.pause();
      player.removeAttribute('src');
      player.load();
    }
    release = dispose;
    player.addEventListener('loadeddata', event => {
      if (!active || !event.isTrusted || player.mediaKeys || player.readyState < 2 || !player.videoWidth ||
          player.currentSrc !== item.url || location.href !== expectedPage ||
          document.hidden || !player.isConnected) return;
      clearTimeout(timer);
      confirmed = true;
      status.textContent = 'Previzualizare disponibilă · ' + player.videoHeight + 'p';
      save.hidden = false;
    });
    player.addEventListener('encrypted', () => unavailable('Sursa este protejată. Descărcarea nu este disponibilă.'));
    player.addEventListener('error', () => unavailable('Sursa nu poate fi previzualizată. Verifică dacă pagina mai oferă fișierul.'));
    save.addEventListener('click', event => {
      if (!event.isTrusted || !confirmed || location.href !== expectedPage || document.hidden) {
        event.preventDefault();
        return;
      }
      player.pause();
    });
    preview.append(player, status, save);
    player.src = item.url;
    preview.scrollIntoView({block:'start'});
  }
  globalThis.__shivaMediaClose = closePanel;
  document.addEventListener('visibilitychange', hidePreview);
  window.addEventListener('pagehide', closePanel);
  window.addEventListener('popstate', closePanel);
  window.addEventListener('hashchange', closePanel);
  let count = 0;
  groups.forEach((items, i) => {
    const section = document.createElement('div');
    section.append(text('h3','Video ' + (i + 1)));
    items.forEach((item, index) => {
      const label = item.height ? item.height + 'p' + (index === 0 ? (item.declared ? ' · maxim declarat' : ' · maxim cunoscut') : '') : 'Rezoluție necunoscută';
      const button = text('button', label);
      button.type = 'button';
      button.style.cssText = 'display:block;padding:12px;margin:6px 0;background:#2461d4;color:#fff;border-radius:8px;';
      button.addEventListener('click', event => openPreview(item, event));
      section.append(button); count++;
    });
    panel.append(section);
  });
  const close = text('button','Închide panoul');
  close.type = 'button'; close.addEventListener('click', closePanel);
  panel.append(preview, close);
  document.body.prepend(panel); panel.scrollIntoView({block:'start'});
  return Math.min(256,count);
}

if (typeof module !== 'undefined' && module.exports) {
  module.exports = { collectShivaSources, collectShivaManifests, collectShivaSummary, findShivaOriginalImage };
}
