// No cookie, credentials, network interception, OAuth or external-origin access.
const button = document.getElementById("scan");
const status = document.getElementById("status");
button.addEventListener("click", async () => {
  button.disabled = true;
  try {
    const [tab] = await browser.tabs.query({ active: true, currentWindow: true });
    const url = new URL(tab.url);
    if (!Number.isInteger(tab.id) || url.href !== "http://127.0.0.1:18080/watch") {
      status.textContent = "Deschide pagina autenticată a testului local.";
      return;
    }
    const [entry] = await browser.scripting.executeScript({
      target: { tabId: tab.id },
      files: ["probe.js"]
    });
    const result = entry?.result;
    status.textContent = result?.count
      ? result.count + " rezoluții. Închide meniul extensiei și alege fișierul din panoul paginii."
      : "Nu au fost găsite fișiere media autorizate în pagina de test.";
  } catch {
    status.textContent = "Nu pot verifica pagina. Revino la pagina de test și încearcă din nou.";
  } finally {
    button.disabled = false;
  }
});
