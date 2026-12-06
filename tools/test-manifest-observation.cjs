const vm = require('node:vm');
const fs = require('node:fs');
const assert = require('node:assert/strict');
const script = fs.readFileSync('app/src/main/assets/manifest_observation.js', 'utf8');
(async () => {
    const reports = [];
    const response = {ok: true, headers: {get: () => 'application/vnd.apple.mpegurl; charset=utf-8'},
        text() { throw new Error('must not read response body'); }};
    const context = {
        location:{protocol:'https:'}, document:{baseURI:'https://test.example/player/'}, URL,
        fetch: () => Promise.resolve(response),
        ShivaManifestObserver: {postMessage: value => reports.push(JSON.parse(value))},
    };
    context.window = context;
    vm.runInNewContext(script, context);
    assert.equal(await context.fetch('/api/playlist?token=1'), response);
    assert.deepEqual(reports, [{url:'https://test.example/api/playlist?token=1',mime:'application/vnd.apple.mpegurl'}]);
    await context.fetch('/api/playlist?token=1');
    await context.fetch('/post', {method:'POST'});
    await context.fetch('http://test.example/insecure');
    assert.equal(reports.length, 1);
    console.log('Manifest metadata observation passed');
})().catch(err => {console.error(err);process.exitCode=1;});
