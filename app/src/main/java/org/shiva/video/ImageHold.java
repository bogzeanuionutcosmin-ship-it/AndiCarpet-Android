package org.shiva.video;

import android.os.*;
import android.view.*;
import android.webkit.*;
import org.json.*;
import java.util.*;

/** A native two-second hold, not a script-injected download trigger. */
final class ImageHold {
    interface Callback {void selected(ImageSource.Candidate image);}
    interface LinkCallback {void selected(String url);}
    private final WebView web;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Callback callback;
    private final float slop;
    private float x,y;
    private boolean down,consumed,closed;
    private long epoch;
    private final Runnable trigger=()->findImage();
    ImageHold(WebView web,Callback callback,LinkCallback link,Runnable tapped){
        this.web=web;this.callback=callback;slop=ViewConfiguration.get(web.getContext()).getScaledTouchSlop()*1.5f;
        web.setOnLongClickListener(v->{
            WebView.HitTestResult h=web.getHitTestResult();if(h==null)return false;
            if(h.getType()==WebView.HitTestResult.SRC_ANCHOR_TYPE&&BrowserSession.safeUrl(h.getExtra())){invalidate();link.selected(h.getExtra());return true;}
            return h.getType()==WebView.HitTestResult.IMAGE_TYPE||h.getType()==WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        });
        web.setOnTouchListener((v,e)->{
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    cancel();down=true;consumed=false;epoch++;x=e.getX();y=e.getY();handler.postDelayed(trigger,2000);break;
                case MotionEvent.ACTION_MOVE:
                    if(down&&Math.hypot(e.getX()-x,e.getY()-y)>slop){cancel();epoch++;}
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:cancel();epoch++;break;
                case MotionEvent.ACTION_UP:
                    boolean result=consumed;
                    boolean tap=down&&!consumed&&e.getEventTime()-e.getDownTime()<=650;
                    cancel();if(tap)tapped.run();return result;
                case MotionEvent.ACTION_CANCEL:
                    boolean handled=consumed;cancel();epoch++;return handled;
            }
            return consumed;
        });
    }
    void cancel(){down=false;handler.removeCallbacks(trigger);}
    void invalidate(){cancel();epoch++;consumed=false;}
    void close(){closed=true;invalidate();}
    private void findImage(){
        if(!down||closed||web.getWidth()==0||web.getHeight()==0)return;
        long gesture=epoch;String page=web.getUrl();
        double fx=Math.max(0,Math.min(1,x/web.getWidth())),fy=Math.max(0,Math.min(1,y/web.getHeight()));
        WebView.HitTestResult hit=web.getHitTestResult();
        String fallback=hit!=null&&(hit.getType()==WebView.HitTestResult.IMAGE_TYPE||hit.getType()==WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)?hit.getExtra():null;
        String js="(function(){try{const vv=window.visualViewport;const x="+fx+"*(vv?vv.width:innerWidth)+(vv?vv.offsetLeft:0),y="+fy+"*(vv?vv.height:innerHeight)+(vv?vv.offsetTop:0);let e=document.elementFromPoint(x,y);let img=e&&e.closest&&e.closest('img');if(!img&&e&&e.closest){const p=e.closest('picture');if(p)img=p.querySelector('img');}if(!img)return [];const out=[];const add=(u,r,k)=>{if(!u)return;try{const a=new URL(u,document.baseURI);if(a.protocol==='https:')out.push({url:a.href,rank:r,kind:k});}catch(_){}};const srcset=(v)=>{if(!v)return;v.split(',').forEach(part=>{const m=part.trim().match(/^(\\S+)(?:\\s+(\\d+(?:\\.\\d+)?)(w|x))?$/);if(m){const n=m[3]==='x'?Number(m[2])*Math.max(img.clientWidth,img.naturalWidth,1):Number(m[2]||1);add(m[1],10000+Math.min(n,10000000),'variante');}});};add(img.currentSrc,Math.max(img.naturalWidth||1,1),'curent');add(img.getAttribute('src'),1,'curent');srcset(img.getAttribute('srcset'));srcset(img.getAttribute('data-srcset'));const picture=img.closest('picture');if(picture)picture.querySelectorAll('source').forEach(s=>{if(!s.media||matchMedia(s.media).matches)srcset(s.getAttribute('srcset'));});['data-original','data-full','data-fullsrc','data-full-src','data-zoom-image','data-hires','data-large','data-original-src'].forEach(a=>add(img.getAttribute(a),100000000,'original indicat'));['data-src','data-lazy-src'].forEach(a=>add(img.getAttribute(a),2,'curent'));const link=img.closest('a[href]');if(link&&/\\.(?:jpe?g|png|webp|gif|avif|bmp|tiff?)(?:[?#]|$)/i.test(link.href))add(link.href,100000001,'link original');return out.slice(0,100);}catch(_){return [];}})()";
        web.evaluateJavascript(js,result->{
            if(closed||epoch!=gesture||!Objects.equals(page,web.getUrl()))return;
            List<ImageSource.Candidate> options=new ArrayList<>();
            try{JSONArray arr=new JSONArray(result);for(int i=0;i<arr.length();i++){JSONObject o=arr.getJSONObject(i);options.add(new ImageSource.Candidate(o.optString("url"),o.optLong("rank"),o.optString("kind")));}}catch(Exception ignored){}
            if(fallback!=null&&(hit.getType()==WebView.HitTestResult.IMAGE_TYPE||fallback.toLowerCase(Locale.ROOT).matches(".*\\.(?:jpg|jpeg|png|gif|webp|avif|bmp|tiff?)(?:[?#].*)?$")))options.add(new ImageSource.Candidate(fallback,0,"sursă disponibilă"));
            ImageSource.Candidate best=ImageSource.best(options);if(best==null)return;
            if(down){consumed=true;MotionEvent cancel=MotionEvent.obtain(SystemClock.uptimeMillis(),SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,x,y,0);web.onTouchEvent(cancel);cancel.recycle();}
            callback.selected(best);
        });
    }
}
