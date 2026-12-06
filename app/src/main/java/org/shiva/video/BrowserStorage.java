package org.shiva.video;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** App-private, single snapshot: tab order, current URL/title, selected tab and bookmarks. */
final class BrowserStorage {
    private final SharedPreferences prefs;
    BrowserStorage(Context c){prefs=c.getSharedPreferences("browser_session",Context.MODE_PRIVATE);}
    BrowserSession load(){
        BrowserSession session=new BrowserSession();
        try{
            JSONObject o=new JSONObject(prefs.getString("snapshot","{}"));
            ArrayList<BrowserSession.Page> tabs=new ArrayList<>();
            JSONArray arr=o.optJSONArray("tabs");
            if(arr!=null)for(int i=0;i<Math.min(arr.length(),BrowserSession.MAX_TABS*2);i++){
                JSONObject p=arr.optJSONObject(i);if(p!=null)tabs.add(new BrowserSession.Page(p.optString("id"),p.optString("url"),p.optString("title")));
            }
            ArrayList<BrowserSession.Bookmark> bookmarks=new ArrayList<>();
            JSONArray marks=o.optJSONArray("bookmarks");
            if(marks!=null)for(int i=0;i<Math.min(marks.length(),BrowserSession.MAX_BOOKMARKS*2);i++){
                JSONObject b=marks.optJSONObject(i);if(b!=null)bookmarks.add(new BrowserSession.Bookmark(b.optString("url"),b.optString("title")));
            }
            session.restore(tabs,o.optString("active"),bookmarks);
        }catch(Exception ignored){}
        return session;
    }
    void save(BrowserSession session,boolean durable){
        try{
            JSONObject o=new JSONObject();JSONArray tabs=new JSONArray(),marks=new JSONArray();
            for(BrowserSession.Page p:session.pages())tabs.put(new JSONObject().put("id",p.id).put("url",p.url).put("title",p.title));
            for(BrowserSession.Bookmark b:session.bookmarks())marks.put(new JSONObject().put("url",b.url).put("title",b.title));
            o.put("tabs",tabs).put("active",session.selected().id).put("bookmarks",marks);
            SharedPreferences.Editor e=prefs.edit().putString("snapshot",o.toString());
            if(durable)e.commit();else e.apply();
        }catch(JSONException ignored){}
    }
}
