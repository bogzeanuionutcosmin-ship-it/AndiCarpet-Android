const {test} = require('node:test');
const assert = require('node:assert/strict');
const {parseHosts, filterRequest, filterAcknowledgment, combineRules} = require('./filters/background.js');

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


test('curated and packaged hosts are deduplicated and readiness requires both lists', () => {
  const combined = combineRules(rules, parseHosts('ads.example\nadservice.google.com\n'));
  assert.equal(combined.size, 3);
  const config = {enabled: true, exceptions: new Set()};
  const req = {type:'media',tabId:1,frameId:0,documentUrl:'https://reader.test/'};
  assert.equal(filterRequest({...req,url:'https://adservice.google.com/creative'},combined,config,new Map()),true);
  assert.equal(filterRequest({...req,url:'https://googlevideo.com/content'},combined,config,new Map()),false);
  assert.equal(filterRequest({...req,url:'https://accounts.google.com/signin'},combined,config,new Map()),false);
  assert.deepEqual(filterAcknowledgment(9, combined, false), {revision:9,rulesReady:false});
  assert.deepEqual(filterAcknowledgment(10, combined, true), {revision:10,rulesReady:true});
});

test('restored tabs preserve exact top-level exceptions when iframe requests arrive first', () => {
  const config = {enabled:true,exceptions:new Set(['reader.test'])};
  const top = new Map();
  const request = {type:'media',tabId:7,url:'https://ads.example/ad',documentUrl:'https://iframe.test/',frameId:4};
  assert.equal(filterRequest(request,rules,config,top),false);
  assert.equal(filterRequest({...request,frameId:0,documentUrl:'https://reader.test/'},rules,config,top),false);
  assert.equal(filterRequest({...request,frameId:0,documentUrl:'https://other.test/'},rules,config,top),true);
  filterRequest({type:'main_frame',tabId:7,url:'https://other.test/'},rules,config,top);
  assert.equal(filterRequest(request,rules,config,top),true);
  filterRequest({type:'main_frame',tabId:7,url:'https://reader.test/'},rules,config,top);
  assert.equal(filterRequest(request,rules,config,top),false);
});
