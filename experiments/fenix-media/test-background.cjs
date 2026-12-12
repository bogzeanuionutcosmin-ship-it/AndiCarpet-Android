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

test('shortener status requires the matching regular tab and returns only bounded visible hints', async () => {
  const request = {action:'short-link-status', id:'status', page:'https://cutty.io/example'};
  const replies=[], executions=[], scripts=[];
  let listener, active={id:9,url:request.page,incognito:false};
  const port={onMessage:{addListener:fn=>listener=fn},postMessage:reply=>replies.push(JSON.parse(JSON.stringify(reply)))};
  vm.runInNewContext(source,{
    fetch:async file=>{
      scripts.push(file);
      return {ok:true,text:async()=> 'function shivaShortLinkStatus(expectedPage){return null;}'};
    },
    browser:{
      runtime:{connectNative:()=>port,getURL:name=>name},
      tabs:{
        query:async()=>[active],
        executeScript:async(tab, options)=>{
          executions.push({tab,options});
          return [{challenge:true, action:'https://private.test/', seconds:601, token:'never return this'}];
        }
      }
    }
  });
  await listener(request);
  assert.deepEqual(scripts,['smart_link_status.js']);
  assert.equal(executions[0].options.frameId,0);
  assert.match(executions[0].options.code,/shivaShortLinkStatus\("https:\/\/cutty.io\/example"\)/);
  assert.deepEqual(replies[0],{id:'status',status:{challenge:true,action:'',seconds:null}});
  active={...active,incognito:true};
  await listener({...request,id:'private'});
  active={...active,incognito:false,url:'https://example.test/'};
  await listener({...request,id:'changed'});
  assert.equal(executions.length,1);
  assert.deepEqual(replies.slice(1),[{id:'private',status:null},{id:'changed',status:null}]);
});

test('availability replies cannot return source URLs, private results or out-of-range values', async () => {
  const replies=[], executions=[];
  let listener, active={id:6,url:'https://example.test/video',incognito:false};
  let value={players:1,videos:1,highest:2160,streams:2,url:'https://example.test/private.mp4'};
  const port={onMessage:{addListener:fn=>listener=fn},postMessage:v=>replies.push(JSON.parse(JSON.stringify(v)))};
  vm.runInNewContext(source,{fetch:async()=>({ok:true,text:async()=>''}),browser:{runtime:{connectNative:()=>port,getURL:p=>p},tabs:{query:async()=>[active],executeScript:async(id,options)=>{executions.push({id,options});return [value];}}}});
  const request={action:'summary',id:'summary',page:active.url};
  await listener(request);
  assert.deepEqual(replies[0],{id:'summary',summary:{players:1,videos:1,highest:2160,streams:2}});
  value={players:1,videos:999,highest:2160,streams:2};
  await listener({...request,id:'invalid'});
  active={...active,incognito:true};
  await listener({...request,id:'private'});
  await listener({...request,id:'stale',page:'https://example.test/other'});
  assert.equal(executions.length,2);
  assert.match(executions[0].options.code,/shivaMediaSummary/);
  assert.deepEqual(replies.slice(1),[{id:'invalid',summary:null},{id:'private',summary:null},{id:'stale',summary:null}]);
});
