const vm = require('node:vm');
const fs = require('node:fs');
const assert = require('node:assert/strict');
const script = fs.readFileSync('app/src/main/assets/media_observation.js','utf8');
function inspect({videos=[],frames=[],meta={},structured=[]}={}){
    const doc = {baseURI:'https://test.example/watch/',title:'Test clip',
        defaultView:{innerWidth:1000,innerHeight:1000,getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'})},
        querySelectorAll(sel){
            if(sel==='video')return videos;
            if(sel==='iframe')return frames;
            if(sel==='script[type="application/ld+json"]')return structured.map(o=>({textContent:JSON.stringify(o)}));
            return [];
        },
        querySelector(sel){const m=sel.match(/property="([^"]+)"/);return m&&meta[m[1]]?{getAttribute:()=>meta[m[1]]}:null;}
    };
    function element(attrs,extras={}){
        return {ownerDocument:doc,id:'',getAttribute:k=>attrs[k]??null,hasAttribute:k=>k in attrs,
            getBoundingClientRect:()=>({left:0,top:0,right:500,bottom:400}),getClientRects:()=>[1],
            getRootNode:()=>doc,querySelectorAll:()=>[],...extras};
    }
    for(let i=0;i<videos.length;i++){
        const row=videos[i];
        videos[i]=element(row.attrs||{},{readyState:0,paused:true,duration:NaN,currentSrc:'',currentTime:0,
            querySelectorAll:()=> (row.sources||[]).map(a=>element(a)),...row.props,
            play(){throw Error('must not autoplay');},load(){throw Error('must not preload');},click(){throw Error('must not click');}});
    }
    for(let i=0;i<frames.length;i++)frames[i]=Object.defineProperty(element(frames[i]),'contentDocument',{get(){throw Error('cross-origin');}});
    const ctx={document:doc,location:{href:doc.baseURI},URL};
    return JSON.parse(JSON.stringify(vm.runInNewContext(script,ctx)));
}
let r=inspect({videos:[{attrs:{poster:'/poster.jpg'},sources:[{src:'/video.mp4?token=abc',type:'video/mp4'},{'data-src':'/hls','type':'application/vnd.apple.mpegurl'},{src:'http://evil.example/x.mp4'}]}]});
assert.equal(r.videos[0].ready,0);assert.equal(r.videos[0].url,'');assert.equal(r.videos[0].poster,true);
assert.deepEqual(r.videos[0].sources,[{url:'https://test.example/video.mp4?token=abc',mime:'video/mp4'},{url:'https://test.example/hls',mime:'application/vnd.apple.mpegurl'}]);
r=inspect({videos:[{attrs:{class:'preroll',src:'/ad.mp4'}},{attrs:{src:'/main.webm'},props:{currentSrc:'https://test.example/main.webm',readyState:1}}]});
assert.equal(r.videos[0].ad,true);assert.equal(r.videos[1].ad,false);assert.equal(r.videos[1].url,'https://test.example/main.webm');
r=inspect({frames:[{src:'https://player.vimeo.com/video/123'},{src:'https://maps.example/embed/abc'}]});
assert.equal(r.embeds,1);
r=inspect({structured:[{'@type':'VideoObject',name:'Clip',contentUrl:'/movie.mp4',duration:'PT1M',thumbnailUrl:'/poster.jpg',embedUrl:'https://example.com/player'}]});
assert.equal(r.metadata.title,'Clip');assert.equal(r.metadata.poster,true);assert.equal(r.metadata.duration,'PT1M');
assert.deepEqual(r.metadata.sources,[{url:'https://test.example/movie.mp4',mime:''}]);
r=inspect({meta:{'og:video':'/manifest.m3u8','og:title':'Video','og:video:type':'application/vnd.apple.mpegurl'}});
assert.equal(r.metadata.sources[0].url,'https://test.example/manifest.m3u8');
r=inspect({videos:[{attrs:{src:'/protected.mp4'},props:{mediaKeys:{}}}]});
assert.equal(r.videos[0].protected,true);
console.log('Early media observation passed (no playback, HLS, ads, iframe, structured metadata, protection)');
r=inspect({videos:[{attrs:{},props:{currentSrc:'https://test.example/480.mp4',readyState:2,videoWidth:854,videoHeight:480},sources:[
    {src:'/480.mp4',type:'video/mp4','data-width':'854','data-height':'480'},
    {src:'/master.m3u8',type:'application/vnd.apple.mpegurl'},
    {src:'/2160.mp4',type:'video/mp4','data-width':'3840','data-height':'2160'},
    {src:'/unknown.webm',type:'video/webm','data-height':'500000'}]}]});
assert.equal(r.videos[0].h,480);
assert.equal(r.videos[0].sources[2].height,2160);
assert.equal(r.videos[0].sources[2].width,3840);
assert.equal(r.videos[0].sources[3].height,undefined);
console.log('Retained explicit higher-quality sources during lower-quality playback.');
r=inspect({videos:[{sources:[{src:'/video-high.mp4',type:'video/mp4',label:'1080p'},{src:'/video-low.mp4',type:'video/mp4',size:'480'}]}]});
assert.equal(r.videos[0].sources[0].height,1080);
assert.equal(r.videos[0].sources[1].height,480);
