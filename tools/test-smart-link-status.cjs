const assert = require('node:assert/strict');
const fs = require('node:fs');
const {test} = require('node:test');
const vm = require('node:vm');
const {join} = require('node:path');

const source = fs.readFileSync(join(__dirname, '../app/src/main/assets/smart_link_status.js'), 'utf8');
const URL = 'https://cutty.io/test';
const node = (innerText, visibility = 'visible') => ({
    innerText, visibility, getAttribute: () => null, getClientRects: () => [1],
});
function inspect({challenge = [], actions = [], timers = [], expected = URL} = {}) {
    const context = {
        location: {href: URL},
        document: {querySelectorAll: selector => selector.startsWith('.g-recaptcha') ? challenge :
            selector.startsWith('button') ? actions : timers},
        getComputedStyle: element => ({visibility: element.visibility, display: 'block'}),
        expected,
    };
    return JSON.parse(JSON.stringify(vm.runInNewContext(source + '\nshivaShortLinkStatus(expected)', context)));
}

test('reads only the expected page and visible, explicitly labelled steps', () => {
    assert.equal(inspect({expected: URL + '/another'}), null);
    assert.deepEqual(inspect({
        challenge: [node('', 'hidden')],
        actions: [node('Click this advertisement'), node('Get   Link')],
        timers: [node('00:08')],
    }), {challenge: false, action: 'get link', seconds: 8});
});
test('recognizes a verification widget and ignores ambiguous timers and button text', () => {
    assert.deepEqual(inspect({
        challenge: [node('')],
        actions: [node('Continue to advertisement'), node('Proceed', 'hidden')],
        timers: [node('Waiting for 30 seconds'), node('45:01')],
    }), {challenge: true, action: '', seconds: null});
});
