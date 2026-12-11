const {test} = require('node:test');
const assert = require('node:assert/strict');
const {parseHosts, filterRequest, filterAcknowledgment} = require('./filters/background.js');

const rules = parseHosts('# source\r\nADS.example\nspecific.tracker.test\nhttps://invalid.example/path\n');

test('only blocks a listed resource host and its subdomains while enabled', () => {
  const config = {enabled: true, exceptions: new Set()};
  const top = new Map();
  const script = {type: 'script', tabId: 7, documentUrl: 'https://reader.test/'};
  assert.equal(rules.size, 2);
  assert.equal(filterRequest({...script,url:'https://img.ads.example/x'},rules,config,top),true);
  assert.equal(filterRequest({...script,url:'https://notads.example/x'},rules,config,top),false);
  assert.equal(filterRequest({...script,url:'https://ads.example.lookalike.test/x'},rules,config,top),false);
  assert.equal(filterRequest({...script,type:'main_frame',url:'https://ads.example/'},rules,config,top),false);
  config.enabled = false;
  assert.equal(filterRequest({...script,url:'https://ads.example/x'},rules,config,top),false);
});

test('exceptions apply only to the exact top-level site and follow subsequent navigations', () => {
  const config = {enabled: true, exceptions: new Set(['reader.test'])};
  const top = new Map();
  const request = {type:'image',tabId:1,url:'https://ads.example/file',documentUrl:'https://iframe.test/'};
  filterRequest({type:'main_frame',tabId:1,url:'https://reader.test/'},rules,config,top);
  assert.equal(filterRequest(request,rules,config,top),false);
  filterRequest({type:'main_frame',tabId:1,url:'https://sub.reader.test/'},rules,config,top);
  assert.equal(filterRequest(request,rules,config,top),true);
  assert.equal(filterRequest({...request,tabId:-1,documentUrl:undefined},rules,config,top),false);
});

test('private requests use the global rule without remembering a top-level host', () => {
  const config = {enabled: true, exceptions: new Set(['reader.test'])};
  const top = new Map();
  filterRequest({type:'main_frame',tabId:1,url:'https://reader.test/',incognito:true},rules,config,top);
  assert.equal(top.size,0);
  assert.equal(filterRequest({
    type:'image',tabId:1,incognito:true,url:'https://ads.example/ad',documentUrl:'https://reader.test/'
  },rules,config,top),true);
});

test('acknowledgment reports usable rules and never claims readiness for an empty list', () => {
  assert.deepEqual(filterAcknowledgment(7, rules), {revision:7, rulesReady:true});
  assert.deepEqual(filterAcknowledgment(8, parseHosts('# unavailable\n')), {revision:8, rulesReady:false});
});
