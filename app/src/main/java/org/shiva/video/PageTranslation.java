package org.shiva.video;

import android.app.*;
import android.os.SystemClock;
import android.webkit.WebView;
import android.widget.Toast;
import com.google.mlkit.nl.translate.*;
import com.google.mlkit.nl.languageid.*;
import com.google.mlkit.common.model.DownloadConditions;
import org.json.*;
import java.util.function.BooleanSupplier;
import java.io.*;

/** Per-tab, local, incremental translation. No HTML, credentials or form values uploaded. */
final class PageTranslation {
    static final String PREFERENCE="auto_translate_english";
    private static final String[] LANGS={"English","Română","Deutsch","Français","Español","Italiano"};
    private static final String[] CODES={"en","ro","de","fr","es","it"};
    private static String script;
    private static synchronized String script(Activity a){
        if(script==null)try(InputStream in=a.getAssets().open("page_translation.js");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);script=out.toString("UTF-8");
        }catch(IOException ignored){script="";}
        return script;
    }
    private final Activity a;
    private final WebView web;
    private String override; // null follows global preference; "" = original on this document.
    private Job job;
    private long nextAt,serial;
    private boolean closed,reportedFailure;
    private final BooleanSupplier valid;
    PageTranslation(Activity a,WebView web,BooleanSupplier valid){this.a=a;this.web=web;this.valid=valid;}
    private final class Job {
        final String token="shiva-"+(++serial)+"-"+SystemClock.elapsedRealtime();
        final String target;
        LanguageIdentifier detector;
        Translator translator;
        JSONArray text;
        Job(String target){this.target=target;}
        void close(){if(detector!=null){detector.close();detector=null;}if(translator!=null){translator.close();translator=null;}}
    }
    private boolean alive(Job j){return !closed&&job==j&&!a.isDestroyed()&&valid.getAsBoolean();}
    private void stop(){Job old=job;job=null;if(old!=null)old.close();}
    void navigation(){stop();override=null;nextAt=0;reportedFailure=false;restore();}
    void close(){closed=true;stop();}
    void globalChanged(boolean enabled){
        stop();override=null;nextAt=0;reportedFailure=false;
        if(!enabled)restore();
    }
    private void restore(){
        if(!closed)web.evaluateJavascript("if(window.__shivaTranslatorV2)window.__shivaTranslatorV2.restore()",null);
    }
    void original(){stop();override="";restore();}
    void choose(boolean enabled){
        String[] items={enabled?"Engleză automată (activă)":"Tradu în engleză","Română","Deutsch","Français","Español","Italiano","Afișează originalul (pagina curentă)"};
        new AlertDialog.Builder(a).setTitle("Traducere pagină").setItems(items,(d,i)->{
            if(closed||!valid.getAsBoolean())return;
            if(i==items.length-1){original();return;}
            stop();override=i==0&&enabled?null:CODES[i];nextAt=0;reportedFailure=false;restore();tick(enabled);
        }).setNegativeButton("Renunță",null).show();
    }
    void tick(boolean auto){
        if(closed||a.isDestroyed()||!valid.getAsBoolean()||job!=null||SystemClock.elapsedRealtime()<nextAt)return;
        String target=override==null?(auto?"en":""):override;
        if(target.isEmpty()||script(a).isEmpty())return;
        Job j=new Job(target);job=j;
        web.evaluateJavascript(script+"\nwindow.__shivaTranslatorV2.collect("+JSONObject.quote(j.token)+","+JSONObject.quote(target)+")",raw->{
            if(!alive(j)){finishStale(j);return;}
            try{
                JSONObject result=new JSONObject(raw);j.text=result.getJSONArray("texts");
                if(j.text.length()==0){finish(j,5000);return;}
                StringBuilder sample=new StringBuilder();for(int i=0;i<j.text.length()&&sample.length()<3500;i++)sample.append(j.text.optString(i)).append(' ');
                String hint=result.optString("lang","");
                String known=hint.isEmpty()?null:TranslateLanguage.fromLanguageTag(hint);
                // Detect from text first; use a declared language when the sample is too short/uncertain.
                j.detector=LanguageIdentification.getClient();
                j.detector.identifyLanguage(sample.toString()).addOnSuccessListener(src->{
                    if(!alive(j)){finishStale(j);return;}
                    if(j.detector!=null){j.detector.close();j.detector=null;}
                    String from=TranslateLanguage.fromLanguageTag(src);
                    if(from==null||"und".equals(src))from=known;
                    source(j,from);
                }).addOnFailureListener(err->{if(alive(j)&&known!=null)source(j,known);else fail(j);});
            }catch(Exception e){fail(j);}
        });
    }
    private void source(Job j,String from){
        if(!alive(j)){finishStale(j);return;}
        if(from==null||from.equals(j.target)){apply(j,null);return;}
        try{
            j.translator=Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(j.target).build());
            j.translator.downloadModelIfNeeded(new DownloadConditions.Builder().build())
                .addOnSuccessListener(x->next(j,0,new JSONArray())).addOnFailureListener(e->fail(j));
        }catch(RuntimeException e){fail(j);}
    }
    private void next(Job j,int pos,JSONArray out){
        if(!alive(j)){finishStale(j);return;}
        if(pos>=j.text.length()){apply(j,out);return;}
        j.translator.translate(j.text.optString(pos)).addOnSuccessListener(t->{out.put(t);next(j,pos+1,out);}).addOnFailureListener(e->fail(j));
    }
    private void apply(Job j,JSONArray out){
        if(!alive(j)){finishStale(j);return;}
        web.evaluateJavascript("window.__shivaTranslatorV2&&window.__shivaTranslatorV2.apply("+JSONObject.quote(j.token)+","+(out==null?"null":out.toString())+")",x->{
            if(alive(j)){reportedFailure=false;finish(j,750);}else finishStale(j);
        });
    }
    private void finish(Job j,long wait){
        if(job==j){job=null;nextAt=SystemClock.elapsedRealtime()+wait;}
        j.close();
    }
    private void finishStale(Job j){finish(j,1000);}
    private void fail(Job j){
        if(alive(j)&&!reportedFailure){reportedFailure=true;Toast.makeText(a,"Traducerea nu este disponibilă momentan. Se reîncearcă automat.",Toast.LENGTH_SHORT).show();}
        finish(j,60000);
    }
}
