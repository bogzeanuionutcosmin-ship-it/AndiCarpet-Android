const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const source = fs.readFileSync(require.resolve('./extension/background.js'),'utf8');
test('native request only scans its matching active non-private tab; returns just count and opaque ID', async () => {
  const replies=[], executions=[];
  let listener, active={id:5,url:'https://example.test/video',incognito:false};
  const port={onMessage:{addListener:fn=>listener=fn},postMessage:v=>replies.push(v)};
  vm.runInNewContext(source,{fetch:async()=>({ok:true,text:async()=> 'function shivaMediaPanel(expectedPage){return 2;}'}),browser:{runtime:{connectNative:name=>{assert.equal(name,'shiva_media');return port;},getURL:p=>p},tabs:{query:async()=>[active],executeScript:async(id,options)=>{executions.push({id,options});return [2];}}}});
  await listener({action:'scan', id:'one', page:active.url});
  assert.equal(executions.length,1); assert.equal(executions[0].id,5); assert.equal(executions[0].options.frameId,0);
  assert.match(executions[0].options.code, /shivaMediaPanel\("https:\/\/example.test\/video"\)/);
  assert.deepEqual(JSON.parse(JSON.stringify(replies[0])), {id:'one',count:2});
  await listener({action:'scan',id:'two',page:'https://example.test/stale'});
  active={...active,incognito:true}; await listener({action:'scan',id:'three',page:active.url});
  assert.equal(executions.length,1); assert.deepEqual(JSON.parse(JSON.stringify(replies.slice(1))),[{id:'two',count:0},{id:'three',count:0}]);
});
