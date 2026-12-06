const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");

function createFixture(mediaDir) {
  return http.createServer((req, res) => {
    const authorized = (req.headers.cookie || "").split(/;\s*/).includes("shiva_fixture=demo");
    res.setHeader("Cache-Control", "no-store");
    if (req.method === "POST" && req.url === "/login") {
      res.writeHead(303, {
        "Set-Cookie": "shiva_fixture=demo; Path=/; HttpOnly; SameSite=Strict",
        Location: "/watch"
      });
      return res.end();
    }
    if (req.method !== "GET") {
      res.writeHead(405);
      return res.end();
    }
    if (req.url === "/watch" || req.url === "/") {
      res.writeHead(200, {"Content-Type": "text/html; charset=utf-8"});
      return res.end(`<!doctype html><html lang="ro"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>SHIVA fixture</title><body>
      ${authorized ? `<main data-shiva-fixture="authorized"><h1>Sesiune demonstrativă activă</h1>
      <video controls preload="none" width="320">
        <source src="/media/video-480.mp4" data-height="480" type="video/mp4">
        <source src="/media/video-2160.mp4" data-height="2160" type="video/mp4">
      </video><p>Nu porni redarea înainte de test.</p></main>` :
      `<h1>Test local, fără cont real</h1><form action="/login" method="post"><button>Pornește sesiunea demonstrativă</button></form>`}
      </body></html>`);
    }
    if (/^\/media\/video-(480|2160)\.mp4$/.test(req.url)) {
      if (!authorized) {
        res.writeHead(403);
        return res.end("Requires the fixture session");
      }
      const filename = path.basename(req.url);
      const file = path.join(mediaDir, filename);
      if (!fs.existsSync(file)) {
        res.writeHead(404);
        return res.end("Generate the synthetic videos first");
      }
      res.writeHead(200, {
        "Content-Type": "video/mp4",
        "Content-Disposition": 'attachment; filename="' + filename + '"',
        "Content-Length": fs.statSync(file).size
      });
      return fs.createReadStream(file).pipe(res);
    }
    res.writeHead(404);
    res.end();
  });
}

if (require.main === module) {
  const mediaDir = process.argv[2] || path.join(__dirname, "generated");
  createFixture(mediaDir).listen(18080, "127.0.0.1", () => {
    console.log("Fixture listening at http://127.0.0.1:18080/watch");
  });
}
module.exports = { createFixture };
