const vm=require('node:vm');
const fs=require('node:fs');
const assert=require('node:assert/strict');
const script=fs.readFileSync('app/src/main/assets/page_translation.js','utf8');
function node(text,{lang='ru',privateText=false,visible=true}={}){
  const element={closest(sel){if(sel==='[lang]')return lang?{getAttribute:()=>lang}:null;return privateText?this:null;},getClientRects:()=>visible?[{}]:[]};
  return {nodeValue:text,parentElement:element,isConnected:true};
}
const title=node(' Привет мир! '),body=node('Добро пожаловать'),english=node('Already English',{lang:'en'}),password=node('Secret password',{privateText:true}),hidden=node('Невидимый',{visible:false}),number=node('12345');
const nodes=[title,body,english,password,hidden,number];
const ctx={window:{},document:{body:{},createTreeWalker(){let i=0;return{nextNode:()=>nodes[i++]||null};}},NodeFilter:{SHOW_TEXT:4},getComputedStyle:()=>({visibility:'visible'})};
vm.runInNewContext(script,ctx);
const tr=ctx.window.__shivaTranslatorV2;
const parse=x=>JSON.parse(JSON.stringify(x));
assert.deepEqual(parse(tr.collect('a','en')),{lang:'ru',texts:[' Привет мир! ','Добро пожаловать']});
assert.equal(tr.apply('wrong',['bad','bad']),false);
assert.equal(tr.apply('a',['Hello world!','Welcome']),true);
assert.equal(title.nodeValue,' Hello world! ');assert.equal(password.nodeValue,'Secret password');
assert.deepEqual(parse(tr.collect('b','en')),{lang:'en',texts:['Already English']});
assert.equal(tr.apply('b',null),true);assert.equal(english.nodeValue,'Already English');
assert.equal(tr.collect('c','en').texts.length,0);
const newContent=node('Новое содержание');nodes.push(newContent);
assert.deepEqual(parse(tr.collect('d','en')).texts,['Новое содержание']);
tr.apply('d',['New content']);assert.equal(newContent.nodeValue,'New content');
body.nodeValue='Site changed it'; // Do not clobber concurrently updated DOM.
tr.restore();assert.equal(title.nodeValue,' Привет мир! ');assert.equal(body.nodeValue,'Site changed it');assert.equal(newContent.nodeValue,'Новое содержание');
tr.collect('e','en');tr.restore();assert.equal(tr.apply('e',['Stale']),false);
tr.collect('f','en');tr.collect('g','fr');assert.equal(tr.apply('f',['Stale']),false);
assert.equal(hidden.nodeValue,'Невидимый');assert.equal(number.nodeValue,'12345');
console.log('Page translation passed: batches, English unchanged, dynamic content, original, stale callbacks, sensitive fields excluded');
