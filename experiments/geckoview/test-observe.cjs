const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, 'app/src/main/assets/probe/observe.js'), 'utf8');
const manifest = JSON.parse(fs.readFileSync(path.join(__dirname, 'app/src/main/assets/probe/manifest.json'), 'utf8'));
assert.deepEqual([...manifest.permissions].sort(), ['geckoViewAddons', 'nativeMessaging', 'nativeMessagingFromContent']);
assert.deepEqual(manifest.content_scripts[0].matches, ['http://127.0.0.1/media']);
assert.equal(manifest.content_scripts[0].all_frames, false);

function run({origin = 'http://127.0.0.1:18080', pathname = '/media', search = '', hash = '', subframe = false, heights = ['480', '2160']} = {}) {
    const messages = [];
    const window = {};
    window.top = subframe ? {} : window;
    vm.runInNewContext(source, {
        location: {origin, pathname, search, hash},
        window,
        document: {querySelectorAll: selector => {
            assert.equal(selector, 'video source[data-height]');
            return heights.map(height => ({dataset: {height}}));
        }},
        browser: {runtime: {sendNativeMessage: (channel, payload) => {
            messages.push([channel, payload.maxHeight]);
            return Promise.resolve();
        }}},
        console
    });
    return messages;
}
assert.deepEqual(run(), [['fixture_metadata', 2160]]);
assert.deepEqual(run({heights: ['no', '-1', '9999', '1080.5', '720']}), [['fixture_metadata', 720]]);
assert.deepEqual(run({heights: []}), []);
assert.deepEqual(run({origin: 'http://127.0.0.1:8080'}), []);
assert.deepEqual(run({origin: 'https://other.invalid'}), []);
assert.deepEqual(run({pathname: '/account'}), []);
assert.deepEqual(run({subframe: true}), []);
assert.deepEqual(run({search: '?x=1'}), []);
assert.deepEqual(run({hash: '#x'}), []);
console.log('PASS: bounded fixture-only metadata; highest declared height; origin/frame checks');
