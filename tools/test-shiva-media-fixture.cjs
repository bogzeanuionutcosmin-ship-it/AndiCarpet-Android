'use strict';

const assert = require('node:assert/strict');
const {test} = require('node:test');
const {execFileSync} = require('node:child_process');
const {mkdtempSync, readFileSync, rmSync, writeFileSync} = require('node:fs');
const {get} = require('node:https');
const {tmpdir} = require('node:os');
const {join} = require('node:path');
const {once} = require('node:events');
const {createFixture} = require('./shiva-media-fixture.cjs');

test('HTTPS fixture keeps HLS initialization complete and interrupts only direct test files', {timeout: 20000}, async (t) => {
    const dir = mkdtempSync(join(tmpdir(), 'shiva-media-fixture-'));
    let server;
    t.after(() => {
        if (server) { server.closeAllConnections(); server.close(); }
        rmSync(dir, {recursive: true, force: true});
    });
    execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes',
        '-days', '1', '-subj', '/CN=127.0.0.1', '-addext', 'subjectAltName=IP:127.0.0.1',
        '-keyout', join(dir, 'key.pem'), '-out', join(dir, 'leaf.pem')], {stdio: 'ignore'});
    const files = new Map([
        ['/init.mp4', Buffer.from('local HLS initialization bytes')],
        ['/fixture.m3u8', Buffer.from('#EXTM3U\n#EXT-X-MAP:URI="init.mp4"\n')],
        ['/segment0.m4s', Buffer.from('local segment zero')],
        ['/segment1.m4s', Buffer.from('local segment one')],
        ['/fixture.mp4', Buffer.alloc(32768, 61)],
        ['/restart.mp4', Buffer.alloc(32768, 77)],
    ]);
    for (const [route, bytes] of files) writeFileSync(join(dir, route.slice(1)), bytes);
    const events = join(dir, 'events');
    server = createFixture(dir, events);
    server.listen(0, '127.0.0.1');
    await once(server, 'listening');
    const base = 'https://127.0.0.1:' + server.address().port;
    const certificate = readFileSync(join(dir, 'leaf.pem'));
    function request(route, {authorized = true, range, stopAtPartial = false} = {}) {
        return new Promise((resolve, reject) => {
            const headers = authorized ? {cookie: 'shiva_media=authorized'} : {};
            if (range) Object.assign(headers, {range: 'bytes=' + range + '-', 'if-range': '"shiva-authorized-mp4"'});
            const req = get(base + route, {headers, ca: certificate, agent: false}, (res) => {
                const chunks = [];
                const response = complete => ({complete, status: res.statusCode,
                    headers: res.headers, bytes: Buffer.concat(chunks)});
                res.on('data', chunk => {
                    chunks.push(chunk);
                    if (stopAtPartial) {
                        resolve(response(false));
                        res.destroy();
                    }
                });
                res.on('end', () => resolve(response(true)));
                res.on('aborted', () => resolve(response(false)));
                res.on('error', reject);
            });
            req.setTimeout(3000, () => req.destroy(new Error('Fixture did not finish: ' + route)));
            req.on('error', reject);
        });
    }
    assert.equal((await request('/init.mp4', {authorized: false})).status, 403);
    for (const route of ['/fixture.m3u8', '/init.mp4', '/segment0.m4s', '/segment1.m4s', '/init.mp4']) {
        const response = await request(route);
        assert.equal(response.status, 200);
        assert.equal(response.complete, true, route + ' must finish');
        assert.deepEqual(response.bytes, files.get(route));
        assert.equal(response.headers.etag, undefined, route + ' is not a direct resume fixture');
    }
    const cut = await request('/fixture.mp4');
    assert.equal(cut.complete, false);
    assert.deepEqual(cut.bytes, files.get('/fixture.mp4').subarray(0, 16384));
    const resumed = await request('/fixture.mp4', {range: cut.bytes.length});
    assert.equal(resumed.status, 206);
    assert.equal(resumed.complete, true);
    assert.deepEqual(Buffer.concat([cut.bytes, resumed.bytes]), files.get('/fixture.mp4'));
    for (const route of ['/restart.mp4', '/pause.mp4']) {
        const partial = await request(route, {stopAtPartial: true});
        assert.equal(partial.complete, false);
        assert.ok(partial.bytes.length > 0 && partial.bytes.length < files.get('/restart.mp4').length);
    }
    const observed = readFileSync(events, 'utf8').trim().split('\n');
    assert.deepEqual(observed, ['/fixture.m3u8', '/init.mp4', '/segment0.m4s', '/segment1.m4s',
        '/init.mp4', 'mp4-cut', 'mp4-resumed', 'restart-partial', 'pause-partial']);
});
