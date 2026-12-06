package org.shiva.video;

import android.app.*;
import android.webkit.WebView;
import android.widget.Toast;
import com.google.mlkit.nl.translate.*;
import com.google.mlkit.nl.languageid.*;
import com.google.mlkit.common.model.DownloadConditions;
import org.json.*;
import java.util.function.BooleanSupplier;
import java.util.*;

/** In-place translation of bounded plain text nodes, local ML Kit models only. */
final class PageTranslation {
    private static final String[] LANGS={"Română","English","Deutsch","Français","Español","Italiano"};
    private static final String[] CODES={"ro","en","de","fr","es","it"};
    private static final String COLLECT="(function(){if(window.__shivaText){for(const x of window.__shivaText)if(x.n.isConnected&&x.t===x.n.nodeValue)x.n.nodeValue=x.o;}" +
        "const w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);let nodes=[],n,total=0;while((n=w.nextNode())&&nodes.length<220&&total<24000){const e=n.parentElement,t=n.nodeValue;" +
        "if(!e||!t||t.trim().length<2||t.length>1200||e.closest('script,style,noscript,textarea,input,select,option,[contenteditable],pre,code,[hidden],[aria-hidden=true]')||!e.getClientRects().length||getComputedStyle(e).visibility==='hidden')continue;" +
        "nodes.push({n:n,o:t,t:null});total+=t.length;}window.__shivaText=nodes;return nodes.map(x=>x.o);})()";
    static void choose(Activity a,WebView web,BooleanSupplier valid){
        new AlertDialog.Builder(a).setTitle("Traducere locală • limbă").setItems(LANGS,(d,i)->translate(a,web,valid,CODES[i])).setNeutralButton("Original",(d,w)->{
            if(valid.getAsBoolean())web.evaluateJavascript("(function(){if(window.__shivaText){for(const x of window.__shivaText)if(x.n.isConnected&&x.t===x.n.nodeValue)x.n.nodeValue=x.o;delete window.__shivaText}})()",null);
        }).setNegativeButton("Renunță",null).show();
    }
    private static void translate(Activity a,WebView web,BooleanSupplier valid,String target){
        web.evaluateJavascript(COLLECT,raw->{
            if(!valid.getAsBoolean())return;
            try{
                JSONArray array=new JSONArray(raw);if(array.length()==0){toast(a,"Nu există text accesibil pentru traducere.");return;}
                StringBuilder sample=new StringBuilder();for(int i=0;i<array.length()&&sample.length()<3500;i++)sample.append(array.optString(i)).append(' ');
                LanguageIdentifier id=LanguageIdentification.getClient();
                id.identifyLanguage(sample.toString()).addOnSuccessListener(src->{
                    id.close();if(!valid.getAsBoolean())return;
                    String from=TranslateLanguage.fromLanguageTag(src);
                    if(from==null||src.equals("und")){toast(a,"Limba paginii nu a putut fi detectată.");return;}
                    if(from.equals(target)){toast(a,"Pagina este deja în această limbă.");return;}
                    new AlertDialog.Builder(a).setTitle("Traducere pe telefon").setMessage("La prima utilizare, modelul gratuit de traducere poate necesita descărcarea unor zeci de MB. Textul este procesat pe dispozitiv.")
                        .setPositiveButton("Tradu",(d,w)->begin(a,web,valid,array,from,target)).setNegativeButton("Renunță",null).show();
                }).addOnFailureListener(e->{id.close();toast(a,"Detectarea limbii a eșuat.");});
            }catch(Exception e){toast(a,"Pagina nu poate fi tradusă.");}
        });
    }
    private static void begin(Activity a,WebView web,BooleanSupplier valid,JSONArray text,String src,String target){
        if(!valid.getAsBoolean())return;
        Translator tr=Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(target).build());
        toast(a,"Se pregătește modelul de traducere…");
        tr.downloadModelIfNeeded(new DownloadConditions.Builder().build()).addOnSuccessListener(x->next(a,web,valid,text,tr,0,new JSONArray()))
            .addOnFailureListener(e->{tr.close();toast(a,"Modelul nu a putut fi descărcat.");});
    }
    private static void next(Activity a,WebView web,BooleanSupplier valid,JSONArray text,Translator tr,int pos,JSONArray out){
        if(!valid.getAsBoolean()){tr.close();return;}
        if(pos>=text.length()){
            tr.close();web.evaluateJavascript("(function(a){const s=window.__shivaText;if(!s||s.length!==a.length)return;for(let i=0;i<s.length;i++){let x=s[i];if(x.n.isConnected&&x.n.nodeValue===x.o){x.t=a[i];x.n.nodeValue=x.t;}}})("+out.toString()+")",null);
            toast(a,"Traducere finalizată. Pentru text nou, folosește din nou Traducere.");return;
        }
        tr.translate(text.optString(pos)).addOnSuccessListener(t->{out.put(t);next(a,web,valid,text,tr,pos+1,out);}).addOnFailureListener(e->{tr.close();toast(a,"Traducerea a eșuat.");});
    }
    private static void toast(Activity a,String s){if(!a.isDestroyed())Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
}
