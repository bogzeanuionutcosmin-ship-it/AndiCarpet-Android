package org.shiva.video;

import android.content.*;
import org.json.*;
import java.util.*;

final class BrowserHistory {
    static final class Entry {
        final String url,title;final long time;
        Entry(String u,String t,long n){url=u;title=t;time=n;}
    }
    private final SharedPreferences prefs;
    BrowserHistory(Context c){this(c,"browser_history");}
    BrowserHistory(Context c,String name){prefs=c.getSharedPreferences(name,0);}
    synchronized List<Entry> list(){
        List<Entry> result=new ArrayList<>();
        try{JSONArray a=new JSONArray(prefs.getString("entries","[]"));
            for(int i=0;i<Math.min(500,a.length());i++){JSONObject o=a.optJSONObject(i);if(o==null)continue;String u=o.optString("url");
                if(TabPreviewStore.previewable(u))result.add(new Entry(u,o.optString("title"),o.optLong("time")));}
        }catch(Exception ignored){}
        return result;
    }
    synchronized void visit(String url,String title){
        if(!TabPreviewStore.previewable(url))return;
        List<Entry> entries=list();entries.removeIf(e->e.url.equals(url));
        String t=title==null?"":title;
        entries.add(0,new Entry(url,t.length()>200?t.substring(0,200):t,System.currentTimeMillis()));save(entries);
    }
    synchronized void clear(){prefs.edit().remove("entries").apply();}
    synchronized void remove(String url){List<Entry> entries=list();entries.removeIf(e->e.url.equals(url));save(entries);}
    private void save(List<Entry> entries){
        JSONArray a=new JSONArray();for(Entry e:entries.subList(0,Math.min(500,entries.size())))try{
            a.put(new JSONObject().put("url",e.url).put("title",e.title).put("time",e.time));}catch(JSONException ignored){}
        prefs.edit().putString("entries",a.toString()).apply();
    }
}
