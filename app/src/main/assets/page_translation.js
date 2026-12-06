(function(){
  'use strict';
  if(window.__shivaTranslatorV2)return;
  const ignored='script,style,noscript,textarea,input,select,option,[contenteditable]:not([contenteditable="false"]),pre,code,[hidden],[aria-hidden=true],[translate=no],.notranslate';
  let target='', done=new WeakMap(), changed=[], pending=null;
  function restore(){
    for(const x of changed){
      if(x.n.isConnected&&x.n.nodeValue===x.t)x.n.nodeValue=x.o;
    }
    changed=[];done=new WeakMap();pending=null;target='';
  }
  function sensitive(){
    return !!(document.querySelector && document.querySelector('input[type=password],input[autocomplete=current-password],input[autocomplete=new-password],input[autocomplete=one-time-code],input[autocomplete=webauthn]'));
  }
  function collect(token,wanted){
    if(sensitive()){restore();return {lang:'',texts:[]};}
    if(wanted!==target){restore();target=wanted;}
    pending=null;
    if(!document.body)return {lang:'',texts:[]};
    changed=changed.filter(x=>x.n.isConnected&&x.n.nodeValue===x.t);
    const walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);
    let list=[],len=0,visited=0,n,lang=null;
    while((n=walker.nextNode())&&list.length<100&&len<16000&&++visited<=16000){
      const o=n.nodeValue,e=n.parentElement;
      if(!e||!o||!o.trim()||o.length>12000||!/[\p{L}]/u.test(o)||done.get(n)===o)continue;
      if(e.closest(ignored)||!e.getClientRects().length||getComputedStyle(e).visibility==='hidden')continue;
      // Use explicit language tags to keep separately marked text in its own batch.
      const tag=e.closest('[lang]');
      const hint=((tag?tag.getAttribute('lang'):'')||'').trim().toLowerCase().split(/[-_]/)[0];
      if(lang===null)lang=hint;
      if(hint!==lang)continue;
      if(list.length&&len+o.length>16000)break;
      list.push({n,o});len+=o.length;
    }
    pending={token,list};
    return {lang:lang||'',texts:list.map(x=>x.o)};
  }
  function apply(token,values){
    if(sensitive()){restore();return false;}
    if(!pending||pending.token!==token)return false;
    const list=pending.list;pending=null;
    if(values!==null&&(!Array.isArray(values)||values.length!==list.length))return false;
    for(let i=0;i<list.length;i++){
      const x=list[i];
      if(!x.n.isConnected||x.n.nodeValue!==x.o)continue;
      let t=x.o;
      if(values!==null&&typeof values[i]==='string'&&values[i].trim()){
        // Do not collapse whitespace between inline text nodes.
        t=(x.o.match(/^\s*/)||[''])[0]+values[i].trim()+(x.o.match(/\s*$/)||[''])[0];
      }
      if(t!==x.o){x.n.nodeValue=t;changed.push({n:x.n,o:x.o,t});}
      done.set(x.n,t);
    }
    return true;
  }
  window.__shivaTranslatorV2={collect,apply,restore};
})();
