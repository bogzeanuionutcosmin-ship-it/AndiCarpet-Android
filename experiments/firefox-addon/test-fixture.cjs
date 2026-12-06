const assert = require("node:assert/strict");
const fs = require("node:fs/promises");
const path = require("node:path");
const { test } = require("node:test");
const vm = require("node:vm");
const { createFixture } = require("./fixture.cjs");
const base = "http://127.0.0.1:18080";

test("fixture blocks unauthenticated media and serves original bytes only with its session", async () => {
  const dir = path.join(__dirname, "generated");
  const server = createFixture(dir);
  await new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(0, "127.0.0.1", resolve);
  });
  const origin = "http://127.0.0.1:" + server.address().port;
  try {
    let response = await fetch(origin + "/watch");
    assert.doesNotMatch(await response.text(), /data-shiva-fixture="authorized"/);
    response = await fetch(origin + "/media/video-2160.mp4");
    assert.equal(response.status, 403);
    response = await fetch(origin + "/login", { method: "POST", redirect: "manual" });
    assert.equal(response.status, 303);
    const setCookie = response.headers.get("set-cookie");
    assert.match(setCookie, /HttpOnly; SameSite=Strict/);
    const headers = { cookie: setCookie.split(";")[0] };
    response = await fetch(origin + "/watch", { headers });
    assert.match(await response.text(), /data-height="2160"/);
    for (const height of [480, 2160]) {
      const file = "video-" + height + ".mp4";
      response = await fetch(origin + "/media/" + file, { headers });
      assert.equal(response.status, 200);
      assert.equal(response.headers.get("content-disposition"), 'attachment; filename="' + file + '"');
      assert.deepEqual(Buffer.from(await response.arrayBuffer()), await fs.readFile(path.join(dir, file)));
    }
    assert.equal((await fetch(origin + "/media/video-720.mp4", { headers })).status, 404);
    assert.equal((await fetch(origin + "/media/video-2160.mp4?token=demo", { headers })).status, 404);
  } finally {
    await new Promise(resolve => server.close(resolve));
  }
});

test("injected fixture script sorts heights and rejects unlisted URLs and non-fixture pages", async () => {
  const script = await fs.readFile(path.join(__dirname, "extension/probe.js"), "utf8");
  function run(url, authorized, password, entries) {
    class Element {
      constructor(tag) { this.tag = tag; this.children = []; this.style = {}; }
      setAttribute() {}
      append(element) { this.children.push(element); }
      addEventListener() {}
    }
    const body = new Element("body");
    body.prepend = element => body.children.unshift(element);
    const document = {
      querySelector: s => s.includes("authorized") ? (authorized ? {} : null) : (password ? {} : null),
      querySelectorAll: () => entries.map(([height, src]) => ({getAttribute: key => key === "src" ? src : String(height)})),
      getElementById: () => null,
      createElement: tag => new Element(tag),
      body
    };
    const result = vm.runInNewContext(script, { URL, location: new URL(url), document });
    return { count: result.count, links: body.children.flatMap(panel => panel.children.filter(el => el.tag === "a")) };
  }
  const sources = [
    [480, "/media/video-480.mp4"], [2160, "/media/video-2160.mp4"],
    [2160, "/media/video-2160.mp4"], [2160, "https://example.invalid/media/video-2160.mp4"],
    [2160, "/media/video-2160.mp4?token=demo"], [480, "/media/video-2160.mp4"],
    [720, "/media/video-720.mp4"], [2160, "javascript:alert(1)"]
  ];
  const result = run(base + "/watch", true, false, sources);
  assert.equal(result.count, 2);
  assert.deepEqual(result.links.map(link => link.textContent), ["2160p · maxim declarat", "480p"]);
  assert.deepEqual(result.links.map(link => link.href), [base + "/media/video-2160.mp4", base + "/media/video-480.mp4"]);
  assert.equal(run(base + "/watch", true, false, sources.slice(3)).count, 0);
  assert.equal(run(base + "/watch", false, false, sources).count, 0);
  assert.equal(run(base + "/watch", true, true, sources).count, 0);
  assert.equal(run(base + "/login", true, false, sources).count, 0);
  assert.equal(run("https://example.invalid/watch", true, false, sources).count, 0);
});
