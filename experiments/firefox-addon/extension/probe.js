(() => {
  "use strict";
  // A deliberately narrow test origin and page. No page-wide extension access.
  if (location.href !== "http://127.0.0.1:18080/watch" ||
      !document.querySelector("main[data-shiva-fixture='authorized']") ||
      document.querySelector("input[type='password']")) return { count: 0 };

  const candidates = new Map();
  for (const source of document.querySelectorAll("video source[data-height][src]")) {
    try {
      const height = Number(source.getAttribute("data-height"));
      if (![480, 2160].includes(height)) continue;
      const expected = location.origin + "/media/video-" + height + ".mp4";
      const url = new URL(source.getAttribute("src"), location.href);
      if (url.href !== expected) continue;
      candidates.set(height, url.href);
    } catch {
      // Ignore malformed/undeclared URLs; never guess sources.
    }
  }
  document.getElementById("shiva-media-probe")?.remove();
  if (!candidates.size) return { count: 0 };

  const panel = document.createElement("section");
  panel.id = "shiva-media-probe";
  panel.setAttribute("aria-label", "SHIVA Media — fișiere de test");
  panel.style.cssText = "border:2px solid #3478ed;padding:16px;margin:12px 0;background:#fff;color:#152239;font:16px system-ui,sans-serif;position:relative;";
  const title = document.createElement("h2");
  title.textContent = "SHIVA Media: rezoluții declarate";
  panel.append(title);
  const info = document.createElement("p");
  info.textContent = "Alege fișierul. Firefox descarcă folosind sesiunea acestei pagini.";
  panel.append(info);
  [...candidates.entries()].sort((a, b) => b[0] - a[0]).forEach(([height, url], index) => {
    const link = document.createElement("a");
    link.href = url;
    link.download = "video-" + height + "p.mp4";
    link.textContent = height + "p" + (index === 0 ? " · maxim declarat" : "");
    link.style.cssText = "display:block;padding:12px;margin:8px 0;background:#2461d4;color:white;border-radius:8px;text-decoration:none;";
    panel.append(link);
  });
  const close = document.createElement("button");
  close.type = "button";
  close.textContent = "Închide panoul";
  close.addEventListener("click", () => panel.remove());
  panel.append(close);
  document.body.prepend(panel);
  // Only a count leaves the page; no URL, cookies, headers or authentication data.
  return { count: candidates.size };
})();
