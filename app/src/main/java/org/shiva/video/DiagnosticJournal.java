package org.shiva.video;

import android.content.*;
import android.net.Uri;
import android.os.Build;
import org.json.*;
import java.util.*;

final class DiagnosticJournal {
    private static final int MAX=100;
    private static final Object LOCK=new Object();
    private final SharedPreferences prefs;
    DiagnosticJournal(Context context){prefs=context.getSharedPreferences("download_diagnostics",Context.MODE_PRIVATE);}
    static String host(String url){
        try{
            String h=Uri.parse(url==null?"":url).getHost();
            if(h==null||!h.matches("[a-zA-Z0-9.:-]{1,253}"))return "(necunoscut)";
            return h.toLowerCase(Locale.ROOT);
        }catch(Exception e){return "(necunoscut)";}
    }
    private JSONArray array(){try{return new JSONArray(prefs.getString("events","[]"));}catch(Exception e){return new JSONArray();}}
    void attempt(long id,String kind,String url,String page,int width,int height){
        synchronized(LOCK){
            String key="attempt."+id;
            String value=kind+" | sursă: "+host(url)+" | pagină: "+host(page)+(width>0&&height>0?" | "+width+"×"+height:"");
            SharedPreferences.Editor edit=prefs.edit().putString(key,value);
            List<Long> ids=new ArrayList<>();
            for(String k:prefs.getAll().keySet())if(k.startsWith("attempt."))try{ids.add(Long.parseLong(k.substring(8)));}catch(Exception ignored){}
            ids.add(id);Collections.sort(ids);
            for(int i=0;i<ids.size()-300;i++)edit.remove("attempt."+ids.get(i));
            edit.apply();
        }
    }
    String kind(long id){String v=prefs.getString("attempt."+id,"");return v.startsWith("Imagine |")?"Imagine":"Video";}
    void failed(long id,String url,int code,long bytes,long total,long time){
        String details=prefs.getString("attempt."+id,"Sursă: "+host(url));
        record("download."+id,details+"\n"+DownloadError.describe(code)+"\nTransfer: "+Math.max(0,bytes)+" / "+(total>0?total:"?")+" octeți\nPosibilă remediere: "+DownloadError.suggestion(code),time);
    }
    void invalidContent(long id,String url,String mime,long time){
        String details=prefs.getString("attempt."+id,"Sursă: "+host(url));
        record("download."+id,details+"\nTransfer finalizat, însă tipul de conținut raportat nu este media: "+mime+"\nPosibilă remediere: sursa poate fi o pagină de eroare, o redirecționare sau o autentificare necesară. Reîncarcă pagina și selectează din nou sursa.",time);
    }
    void event(String kind,String url,String reason,String advice){
        record("event."+System.currentTimeMillis()+"."+UUID.randomUUID(),kind+" | sursă: "+host(url)+"\n"+reason+"\nPosibilă remediere: "+advice,System.currentTimeMillis());
    }
    private void record(String key,String details,long time){
        synchronized(LOCK){
            JSONArray old=array();JSONArray next=new JSONArray();
            for(int i=0;i<old.length();i++){JSONObject e=old.optJSONObject(i);if(e!=null&&key.equals(e.optString("key")))return;}
            try{
                JSONObject entry=new JSONObject();entry.put("key",key);entry.put("time",time);entry.put("details",details);next.put(entry);
                for(int i=0;i<old.length()&&next.length()<MAX;i++)next.put(old.get(i));
                prefs.edit().putString("events",next.toString()).apply();
            }catch(JSONException ignored){}
        }
    }
    String report(){
        synchronized(LOCK){
            JSONArray entries=array();StringBuilder s=new StringBuilder("SHIVA • Error log\nAndroid "+Build.VERSION.RELEASE+"\n");
            if(entries.length()==0)return s.append("Nicio eroare înregistrată.").toString();
            for(int i=0;i<entries.length();i++){
                JSONObject e=entries.optJSONObject(i);if(e==null)continue;
                s.append("\n").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT).format(new Date(e.optLong("time")))).append("\n").append(e.optString("details")).append("\n");
            }
            return s.toString();
        }
    }
    String detail(long id){synchronized(LOCK){JSONArray all=array();for(int i=0;i<all.length();i++){JSONObject e=all.optJSONObject(i);if(e!=null&&("download."+id).equals(e.optString("key")))return e.optString("details");}return "Detaliile nu sunt încă disponibile.";}}
    void copy(Context c,String report){
        ClipboardManager cb=(ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText("SHIVA error log",report));
    }
}
