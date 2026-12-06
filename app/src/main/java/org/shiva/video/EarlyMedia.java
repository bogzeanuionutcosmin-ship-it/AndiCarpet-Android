package org.shiva.video;

import org.json.*;
import java.net.URI;
import java.util.*;

/** Passive, bounded page declarations. They are hints, not proof that a file will play. */
final class EarlyMedia {
    static final class Hint {
        final String url,mime;
        final int width,height;
        Hint(String url,String mime){this(url,mime,0,0);}
        Hint(String url,String mime,int width,int height){this.url=url;this.mime=mime;this.width=width;this.height=height;}
    }
    static final class Snapshot {
        MediaSelection.Observation primary;
        boolean player,protectedPlayer,poster;
        double duration;
        String title="",declaredDuration="";
        final Set<String> ads=new LinkedHashSet<>();
        final List<Hint> hints=new ArrayList<>();
    }
    static Hint hint(String url,String mime){
        if(!BrowserSession.safeUrl(url)||MediaSelection.advertising(url))return null;
        try{
            String p=URI.create(url).getPath().toLowerCase(Locale.ROOT);
            if(p.endsWith(".m4s")||p.endsWith(".ts"))return null;
            String type=mime==null?"":mime.trim().toLowerCase(Locale.ROOT);
            // Do not turn arbitrary embed HTML or unknown endpoints into fake MP4 files.
            if(!StreamManifest.kind(url,type).isEmpty())return new Hint(url,type);
            if(type.matches("video/(mp4|webm|quicktime|x-matroska)"))return new Hint(url,type);
            if(type.isEmpty()&&p.matches(".*\\.(mp4|webm|mov|mkv)$"))return new Hint(url,null);
        }catch(Exception ignored){}
        return null;
    }
    static int dimension(int value){return value>0&&value<=32768?value:0;}
    static void collect(List<Hint> found,JSONArray entries){
        if(entries==null)return;
        for(int i=0;i<Math.min(8,entries.length());i++){
            JSONObject row=entries.optJSONObject(i);if(row==null)continue;
            Hint h=hint(row.optString("url"),row.optString("mime"));
            if(h!=null&&found.size()<8&&found.stream().noneMatch(x->x.url.equals(h.url)))
                found.add(new Hint(h.url,h.mime,dimension(row.optInt("width")),dimension(row.optInt("height"))));
        }
    }
    static Snapshot parse(JSONObject result){
        Snapshot s=new Snapshot();
        JSONArray videos=result.optJSONArray("videos");
        List<MediaSelection.Observation> observations=new ArrayList<>();
        Map<MediaSelection.Observation,JSONObject> rows=new IdentityHashMap<>();
        if(videos!=null)for(int i=0;i<Math.min(30,videos.length());i++){
            JSONObject v=videos.optJSONObject(i);if(v==null)continue;
            String url=v.optString("url");
            boolean ad=v.optBoolean("ad")||MediaSelection.advertising(url);
            if(ad){
                if(BrowserSession.safeUrl(url))s.ads.add(url);
                JSONArray sources=v.optJSONArray("sources");
                if(sources!=null)for(int j=0;j<Math.min(8,sources.length());j++){
                    JSONObject r=sources.optJSONObject(j);if(r!=null&&BrowserSession.safeUrl(r.optString("url")))s.ads.add(r.optString("url"));
                }
            }
            MediaSelection.Observation o=new MediaSelection.Observation(url,v.optDouble("area",0),v.optDouble("duration",0),
                v.optDouble("time",0),v.optInt("w"),v.optInt("h"),v.optInt("ready"),v.optBoolean("playing"),ad);
            observations.add(o);rows.put(o,v);
        }
        MediaSelection.Observation visible=MediaSelection.preferredPlayer(observations);
        JSONObject meta=result.optJSONObject("metadata");
        s.player=visible!=null||result.optInt("embeds")>0||(meta!=null&&meta.optBoolean("video"));
        if(meta!=null&&meta.optBoolean("video")){
            s.title=shortText(meta.optString("title"));s.declaredDuration=shortText(meta.optString("duration"));s.poster=meta.optBoolean("poster");
        }
        if(visible!=null){
            JSONObject row=rows.get(visible);
            s.protectedPlayer=row.optBoolean("protected");
            s.poster|=row.optBoolean("poster");
            s.duration=visible.duration;
            if(!s.protectedPlayer){
                collect(s.hints,row.optJSONArray("sources"));
                if(visible.usable())s.primary=visible;
                else{
                    Hint h=hint(visible.url,null);
                    if(h!=null&&s.hints.size()<8&&s.hints.stream().noneMatch(x->x.url.equals(h.url)))s.hints.add(h);
                }
            }
        }
        // Page-level VideoObject/Open Graph may describe a different clip, so only use
        // it as secondary evidence when there is no actual selected media source.
        if(!s.protectedPlayer&&s.primary==null&&s.hints.isEmpty()&&meta!=null&&meta.optBoolean("video"))
            collect(s.hints,meta.optJSONArray("sources"));
        s.hints.removeIf(h->s.ads.contains(h.url));
        return s;
    }
    private static String shortText(String value){
        String text=value.replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();
        return text.length()>180?text.substring(0,180):text;
    }
    static boolean matches(Set<String> hints,String url,String parent){
        return hints.contains(url)||(parent!=null&&hints.contains(parent));
    }
}
