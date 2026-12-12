const {test} = require('node:test');
const assert = require('node:assert/strict');
const {collectShivaSources, collectShivaManifests, collectShivaSummary, findShivaOriginalImage} = require('./extension/panel.js');
const page = 'https://example.test/video';
function source(src, height, label='') { return {dataset:{height}, getAttribute:k=>k==='src'?src:k==='label'?label:null}; }
function video(sources, extra={}) {return {dataset:{},getAttribute:()=>null,hasAttribute:()=>false,querySelectorAll:()=>sources,mediaKeys:null,videoHeight:0,currentSrc:'',...extra};}
function doc(videos, password=false, baseURI=page){return {querySelector:()=>password?{}:null,querySelectorAll:()=>videos,baseURI};}
test('sort declared file resolutions before playback, group independent videos, deduplicate', () => {
  const d=doc([video([source('/480.mp4','480'),source('/2160.mp4','2160'),source('/2160.mp4','2160'),source('/720.webm',null,'720p')]),video([source('/other.mp4','1080')])]);
  const groups=collectShivaSources(d,page);
  assert.deepEqual(groups.map(g=>g.map(v=>v.height)), [[2160,720,480],[1080]]);
  assert.equal(groups[0][0].url,'https://example.test/2160.mp4');
});
test('does not invent an unknown maximum, reads current actual dimensions only for matching source',()=>{
  const d=doc([video([source('/a.mp4',null),source('/b.mp4','99999')],{videoHeight:1080,currentSrc:'https://example.test/a.mp4'})]);
  assert.deepEqual(collectShivaSources(d,page)[0].map(v=>v.height),[1080,0]);
});
test('cross-origin, credentials, blobs, streams, DRM, auth screens are excluded',()=>{
  const d=doc([video([source('https://other.test/x.mp4','2160'),source('blob:https://example.test/1','1080'),source('/playlist.m3u8','1080'),source('/manifest.mpd','2160'),source('https://u:p@example.test/x.mp4','1080'),source('/x.mp4#secret','720')]),video([source('/drm.mp4','2160')],{mediaKeys:{}})]);
  assert.deepEqual(collectShivaSources(d,page),[]);
  const normal=doc([video([source('/one.mp4','1080')])]);
  assert.deepEqual(collectShivaSources(normal,'https://example.test/oauth/callback'),[]);
  assert.deepEqual(collectShivaSources(normal,'https://accounts.google.com/'),[]);
  assert.deepEqual(collectShivaSources(doc([video([source('/a.mp4','720')])],true),page),[]);
  assert.deepEqual(collectShivaSources(normal,'http://example.test/video'),[]);
});
test('excludes marked ads and their sources, keeps lazy and current declarations on their player', () => {
  const ad = {getAttribute: name => name === 'class' ? 'video-preroll' : null};
  const lazy = {getAttribute: name => ({'data-src':'/lazy.mp4', 'size':'720'})[name] ?? null};
  const d = doc([
    video([source('/ad.mp4','2160')], {parentElement: ad}),
    video([{...source('/sponsored.mp4','2160'),parentElement:ad}, lazy], {
      videoHeight:1080, currentSrc:'https://example.test/current.mp4?quality=hd'
    })
  ]);
  assert.deepEqual(collectShivaSources(d,page).map(group => group.map(item => [item.url,item.height])), [[
    ['https://example.test/current.mp4?quality=hd',1080], ['https://example.test/lazy.mp4',720]
  ]]);
});
test('declares only explicit HTTPS playlists and keeps their player association', () => {
  const typed = {getAttribute: name => ({'data-src':'/stream', type:'application/dash+xml'})[name] ?? null};
  const result = collectShivaManifests(doc([
    video([source('/one.m3u8?version=1',null),source('http://other.test/x.mpd',null)]),
    video([typed,source('/clear.mp4',null)]),
    video([source('/drm.mpd',null)],{mediaKeys:{}}),
  ]),page);
  assert.deepEqual(result,[
    {url:'https://example.test/one.m3u8?version=1',kind:'HLS',player:1},
    {url:'https://example.test/stream',kind:'DASH',player:2},
  ]);
});
test('prefers a declared original over srcset and avoids ambiguous image matches', () => {
  const image = attrs => ({
    currentSrc: 'https://example.test/visible.jpg',
    clientWidth: 100,
    closest: () => null,
    getAttribute: name => attrs[name] ?? null,
  });
  const images = [image({srcset:'/low.jpg 100w, /large.jpg 200w', 'data-original':'/full.jpg'})];
  assert.deepEqual(findShivaOriginalImage({baseURI:page,images},'/visible.jpg'),
    {url:'https://example.test/full.jpg',explicit:true,variant:false});
  images[0] = image({srcset:'/low.jpg 100w, /large.jpg 200w', 'data-original':'http://other.test/x.jpg'});
  assert.deepEqual(findShivaOriginalImage({baseURI:page,images},'/visible.jpg'),
    {url:'https://example.test/large.jpg',explicit:false,variant:true});
  images.push(image({'data-original':'/other.jpg'}));
  assert.equal(findShivaOriginalImage({baseURI:page,images},'/visible.jpg'),null);
});

test('read-only summary keeps only bounded counts and highest known direct quality', () => {
  const d = doc([
    video([source('/480.mp4','480'),source('/2160.mp4','2160'),source('/a.m3u8',null),
      source('https://other.test/x.mpd',null)]),
    video([source('/unknown.mp4',null)]),
    video([source('/drm.mp4','8640')], {mediaKeys:{}})
  ]);
  assert.deepEqual(collectShivaSummary(d,page), {players:2,videos:2,highest:2160,streams:2});
  assert.equal(collectShivaSummary(d,'https://example.test/login'),null);
  assert.equal(collectShivaSummary(doc([],true),page),null);
  assert.deepEqual(collectShivaSummary(doc([]),page),{players:0,videos:0,highest:0,streams:0});
});

test('player presence is not a claim that media is downloadable', () => {
  const d = doc([video([]), video([source('blob:https://example.test/1','1080')]),
    video([source('/protected.mp4','720')], {mediaKeys:{}})]);
  assert.deepEqual(collectShivaSummary(d,page), {players:2,videos:0,highest:0,streams:0});
  assert.equal(collectShivaSummary(d,'https://accounts.google.com/'),null);
});

test('typed same-origin extensionless files are supported without allowing blobs, streams or another origin', () => {
  const typed = (url, type, height) => ({dataset:{height}, getAttribute:k=>({src:url,type})[k]??null});
  const d = doc([
    video([typed('/file/clip','video/mp4; codecs="avc1"', '1080'),
      typed('blob:https://example.test/clip','video/mp4','2160'),
      typed('https://cdn.example.test/file','video/mp4','2160'),
      typed('/playlist.m3u8','video/mp4','2160'), typed('/unknown','application/octet-stream','720')]),
    video([typed('/protected','video/mp4','2160')], {mediaKeys:{}}),
    video([typed('/shiva-own','video/mp4','2160')], {parentElement:{getAttribute:k=>k==='data-shiva-owned'?'true':null}})
  ]);
  assert.deepEqual(collectShivaSources(d,page).map(items=>items.map(v=>[v.url,v.height])),
    [[['https://example.test/file/clip',1080]]]);
  assert.deepEqual(collectShivaSummary(d,page),{players:1,videos:1,highest:1080,streams:1});
});


test('summary shares one bounded video snapshot and ignores players beyond the limit', () => {
  const nodes = Array.from({length: 16}, (_, i) => video([source('/clip-' + i + '.mp4','720')]));
  nodes.push(video([source('/ignored.mp4','2160')]));
  const d = doc(nodes);
  let scans = 0;
  d.querySelectorAll = selector => { assert.equal(selector, 'video'); scans++; return nodes; };
  assert.deepEqual(collectShivaSummary(d,page), {players:16,videos:16,highest:720,streams:0});
  assert.equal(scans, 1);
});
