const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const path = require("node:path");
const { chromium, firefox } = require("playwright");
const { createFixture } = require("./fixture.cjs");

async function main() {
  const mediaDir = process.env.SHIVA_FIXTURE_DIR || path.join(__dirname, "generated");
  const source = await fs.readFile(path.join(__dirname, "extension/probe.js"), "utf8");
  const server = createFixture(mediaDir);
  await new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(18080, "127.0.0.1", resolve);
  });
  const base = "http://127.0.0.1:18080";
  let browser;
  try {
    const engine = process.env.SHIVA_BROWSER_ENGINE || "chromium";
    assert.ok(["chromium", "firefox"].includes(engine));
    browser = await (engine === "firefox" ? firefox : chromium).launch({
      headless: true,
      ...(process.env.SHIVA_BROWSER_EXECUTABLE ? { executablePath: process.env.SHIVA_BROWSER_EXECUTABLE } : {})
    });
    const ctx = await browser.newContext({ acceptDownloads: true });
    const page = await ctx.newPage();
    await page.goto(base + "/watch");
    assert.equal((await page.evaluate(source)).count, 0, "Signed-out page must not be modified");
    assert.equal((await ctx.request.get(base + "/media/video-2160.mp4")).status(), 403);
    await page.getByRole("button", { name: "Pornește sesiunea demonstrativă" }).click();
    await page.getByRole("heading", { name: "Sesiune demonstrativă activă" }).waitFor();
    assert.equal(await page.evaluate(() => document.querySelector("video").paused), true);
    // Security regression: malformed, foreign, token-like and unlisted paths are ignored.
    await page.evaluate(() => {
      for (const [height, src] of [
        [2160, "https://example.invalid/video.mp4"],
        [2160, "/media/video-2160.mp4?token=demo"],
        [480, "/media/video-2160.mp4"],
        [720, "/media/video-720.mp4"]
      ]) {
        const node = document.createElement("source");
        node.setAttribute("data-height", height);
        node.setAttribute("src", src);
        document.querySelector("video").append(node);
      }
    });
    assert.equal((await page.evaluate(source)).count, 2);
    assert.deepEqual(await page.locator("#shiva-media-probe a").allTextContents(), ["2160p · maxim declarat", "480p"]);
    assert.equal((await page.evaluate(source)).count, 2);
    assert.equal(await page.locator("#shiva-media-probe").count(), 1);
    // Test a real user-clicked page link with this browser's session and native download.
    const expected = await fs.readFile(path.join(mediaDir, "video-2160.mp4"));
    const [download] = await Promise.all([
      page.waitForEvent("download"),
      page.getByRole("link", { name: "2160p · maxim declarat" }).click()
    ]);
    assert.equal(await download.failure(), null);
    assert.deepEqual(await fs.readFile(await download.path()), expected);
    assert.equal(await page.evaluate(() => document.cookie), "", "Fixture uses HttpOnly cookie");
    assert.equal(page.url(), base + "/watch");
    await page.getByRole("button", { name: "Închide panoul" }).click();
    assert.equal(await page.locator("#shiva-media-probe").count(), 0);
    // Revisit page in a separate tab with the same profile.
    const secondTab = await ctx.newPage();
    await secondTab.goto(base + "/watch");
    assert.equal((await secondTab.evaluate(source)).count, 2);
    // Forbid probe on anything outside exact fixture path, and on credential forms.
    await secondTab.evaluate(() => document.body.insertAdjacentHTML("beforeend", '<input type="password">'));
    assert.equal((await secondTab.evaluate(source)).count, 0);
    await secondTab.goto(base + "/");
    assert.equal((await secondTab.evaluate(source)).count, 0);
    await ctx.close();
    console.log("PASS " + engine + " desktop: first-party session, 403 without session, declared 2160p before play, native download and byte match, source restrictions.");
  } finally {
    await browser?.close();
    await new Promise(resolve => server.close(resolve));
  }
}
main().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
