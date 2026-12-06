package org.shiva.video;

import android.content.Context;
import android.webkit.WebView;
import java.io.*;
import java.util.function.BooleanSupplier;

/** Temporary, reversible player fitting; never navigates, seeks or starts playback. */
final class LandscapeVideo {
    enum Mode { NONE, PAGE, VIDEO }
    private static final String RESTORE="(function(){if(typeof window.__shivaLandscapeVideoFit==='function')window.__shivaLandscapeVideoFit();})()";
    private final String script;
    private final BrowserViewport.Host host;
    private final Runnable changed;
    private WebView owner;
    private Mode mode=Mode.NONE;
    private int epoch,previousFit;

    LandscapeVideo(Context context,BrowserViewport.Host host,Runnable changed){
        this.host=host;this.changed=changed;
        String loaded="";
        try(InputStream in=context.getAssets().open("landscape_video.js");ByteArrayOutputStream data=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)data.write(buf,0,n);loaded=data.toString("UTF-8");
        }catch(IOException ignored){}
        script=loaded;
    }
    Mode mode(){return mode;}
    boolean pendingOrActive(){return owner!=null;}
    void enter(WebView view,BooleanSupplier stillAllowed){
        if(view==null||owner!=null||script.isEmpty()||!stillAllowed.getAsBoolean())return;
        owner=view;int request=++epoch;
        view.evaluateJavascript(script,result->{
            if(owner!=view||request!=epoch)return;
            if(!stillAllowed.getAsBoolean()){exit();return;}
            Mode newMode="\"video\"".equals(result)?Mode.VIDEO:"\"page\"".equals(result)?Mode.PAGE:Mode.NONE;
            if(newMode==Mode.NONE){exit();return;}
            previousFit=host.fit();mode=newMode;
            if(mode==Mode.VIDEO)host.fit(BrowserViewport.NORMAL);
            changed.run();
        });
    }
    void exit(){
        WebView view=owner;owner=null;epoch++;
        if(view!=null)try{view.evaluateJavascript(RESTORE,null);}catch(RuntimeException ignored){}
        if(mode!=Mode.NONE){if(mode==Mode.VIDEO)host.fit(previousFit);mode=Mode.NONE;changed.run();}
    }
}
