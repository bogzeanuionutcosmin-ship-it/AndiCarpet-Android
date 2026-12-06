const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const script = fs.readFileSync('app/src/main/assets/landscape_video.js','utf8');
function fixture(options={}) {
    const map = new Map([['width',['320px','']],['margin-left',['5px','important']]]);
    const style={getPropertyValue:k=>map.get(k)?.[0]||'',getPropertyPriority:k=>map.get(k)?.[1]||'',
        setProperty:(k,v,p)=>map.set(k,[v,p]),removeProperty:k=>map.delete(k)};
    const video={paused:false,ended:false,readyState:4,videoWidth:320,videoHeight:180,controls:true,style,
        closest:()=>options.ad?{}:null,
        getBoundingClientRect:()=>map.get('position')?.[0]==='fixed'&&!options.transformed?
            {left:0,top:0,right:800,bottom:400,width:800,height:400}:
            {left:20,top:30,right:340,bottom:210,width:320,height:180},
        play(){throw Error('must not autoplay');},load(){throw Error('must not reload');},click(){throw Error('must not click');},
        ...options.video};
    const window={};
    const context={window,innerWidth:800,innerHeight:400,getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),document:{
        fullscreenElement:options.fullscreen?{}:null,querySelector:()=>options.auth?{}:null,
        querySelectorAll:()=>[video],elementFromPoint:()=>options.covered?{}:video}};
    return {map,window,style,run:()=>vm.runInNewContext(script,context)};
}
let f=fixture();
assert.equal(f.run(),'video');assert.equal(f.map.get('position')[0],'fixed');assert.equal(f.map.get('width')[0],'100vw');
f.window.__shivaLandscapeVideoFit();assert.deepEqual([...f.map],[['width',['320px','']],['margin-left',['5px','important']]]);
f=fixture();assert.equal(f.run(),'video');f.style.setProperty('width','512px','');f.window.__shivaLandscapeVideoFit();assert.deepEqual(f.map.get('width'),['512px','']);
f=fixture({transformed:true});assert.equal(f.run(),'page');assert.equal(f.map.has('position'),false);
for(const options of [{video:{paused:true}},{video:{ended:true}},{video:{readyState:1}},{fullscreen:true},{auth:true},{ad:true},{covered:true}]){
    f=fixture(options);assert.equal(f.run(),'none');assert.equal(f.map.has('position'),false);
}
for(const options of [{video:{controls:false}},{video:{mediaKeys:{}}}]){
    f=fixture(options);assert.equal(f.run(),'page');assert.equal(f.map.has('position'),false);
}
f=fixture();assert.equal(f.run(),'video');assert.equal(f.run(),'video');f.window.__shivaLandscapeVideoFit();assert.equal(f.map.get('width')[0],'320px');
console.log('Landscape video: visible playback, reversible fit, no reload/play, fallback and eligibility checks passed.');
