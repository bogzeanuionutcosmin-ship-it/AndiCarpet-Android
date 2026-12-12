const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const { createFixture } = require('./fixture.cjs');
test('standalone browser fixture requires persistent first-party session, serves exact bytes and logs only fixed route metadata', async () => {
  const dir = await fs.mkdtemp(path.join(os.tmpdir(), 'shiva-fenix-'));
  const content = Buffer.from('synthetic media bytes');
  await fs.writeFile(path.join(dir, 'video-2160.mp4'), content);
  await fs.writeFile(path.join(dir, 'video-export.mp4'), content);
  const events = [];
  const server = createFixture(dir, event => events.push(event));
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  try {
    assert.match(await (await fetch(base + '/watch')).text(), /Fixture signed out/);
    assert.equal((await fetch(base + '/media/video-2160.mp4')).status, 403);
    assert.match(await (await fetch(base + '/selector')).text(), /Selector fixture signed out/);
    assert.equal((await fetch(base + '/media/selector-2160.mp4')).status, 403);
    assert.equal((await fetch(base + '/media/export-source.mp4')).status, 403);
    const login = await fetch(base + '/login', {method:'POST', redirect:'manual'});
    assert.equal(login.status, 303);
    assert.match(login.headers.get('set-cookie'), /Max-Age=3600; HttpOnly; SameSite=Lax/);
    const headers = {cookie: login.headers.get('set-cookie').split(';')[0]};
    assert.match(await (await fetch(base + '/watch', {headers})).text(), /target="_blank"/);
    assert.match(await (await fetch(base + '/second', {headers})).text(), /Fixture session active/);
    const selector = await (await fetch(base + '/selector', {headers})).text();
    assert.match(selector, /data-height="480"[\s\S]*data-height="2160"/);
    const delayed = await (await fetch(base + '/selector-late', {headers})).text();
    assert.match(delayed, /setTimeout[\s\S]*video\/mp4[\s\S]*\/media\/selector-late/);
    const selected = await fetch(base + '/media/selector-2160.mp4', {headers});
    assert.equal(selected.status, 200);
    assert.match(selected.headers.get('content-disposition'), /shiva-selector-2160.mp4/);
    assert.deepEqual(Buffer.from(await selected.arrayBuffer()), content);
    const preview = await fetch(base + '/media/selector-2160.mp4', {
      headers: {...headers, 'Sec-Fetch-Dest': 'video', Range: 'bytes=0-4'}
    });
    assert.equal(preview.status, 206);
    assert.equal(preview.headers.get('content-range'), 'bytes 0-4/' + content.length);
    assert.deepEqual(Buffer.from(await preview.arrayBuffer()), content.subarray(0,5));
    assert.match(await (await fetch(base + '/export-page', {headers})).text(), /Export fixture active/);
    const exportFile = await fetch(base + '/media/export-source.mp4', {headers});
    assert.equal(exportFile.status, 200);
    assert.match(exportFile.headers.get('content-disposition'), /shiva-export-source.mp4/);
    assert.deepEqual(Buffer.from(await exportFile.arrayBuffer()), content);
    const file = await fetch(base + '/media/video-2160.mp4', {headers});
    assert.equal(file.status, 200);
    assert.match(file.headers.get('content-disposition'), /shiva-fenix-fixture-2160.mp4/);
    assert.deepEqual(Buffer.from(await file.arrayBuffer()), content);
    assert.equal((await fetch(base + '/media/video-2160.mp4?secret=example', {headers})).status, 404);
    for (let i = 0; i < 50 && !events.some(e => e.route === '/media/video-2160.mp4' && e.authorized && e.status === 200); i++) {
      await new Promise(resolve => setTimeout(resolve, 20));
    }
    assert.equal(events.filter(e => e.route === '/login').length, 1);
    assert.ok(events.some(e => e.route === '/second' && e.authorized));
    assert.ok(events.some(e => e.route === '/media/video-2160.mp4' && e.authorized && e.status === 200));
    assert.doesNotMatch(JSON.stringify(events), /secret|demo|shiva_fenix_fixture/);
  } finally { server.closeAllConnections(); await new Promise(resolve => server.close(resolve)); await fs.rm(dir, {recursive:true, force:true}); }
});

test('retry fixture really loses the connection, then restores exact media bytes', async () => {
  const dir = await fs.mkdtemp(path.join(os.tmpdir(), 'shiva-fenix-retry-'));
  const content = Buffer.alloc(4096, 42);
  await fs.writeFile(path.join(dir, 'video-2160.mp4'), content);
  const events = [];
  const server = createFixture(dir, event => events.push(event));
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  try {
    assert.equal((await fetch(base + '/media/retry-2160.mp4')).status, 403);
    const login = await fetch(base + '/login', {method:'POST', redirect:'manual'});
    const headers = {cookie: login.headers.get('set-cookie').split(';')[0]};
    assert.match(await (await fetch(base + '/retry-page', {headers})).text(), /Download retry fixture/);
    await assert.rejects(async () => {
      const response = await fetch(base + '/media/retry-2160.mp4', {headers});
      await response.arrayBuffer();
    });
    assert.ok(events.some(e => e.route === '/media/retry-2160.mp4' && e.status === 0 && e.authorized));
    assert.equal((await fetch(base + '/retry-ready')).status, 204);
    const response = await fetch(base + '/media/retry-2160.mp4', {headers});
    assert.equal(response.status, 200);
    assert.deepEqual(Buffer.from(await response.arrayBuffer()), content);
  } finally { server.closeAllConnections(); await new Promise(resolve => server.close(resolve)); await fs.rm(dir, {recursive:true, force:true}); }
});
