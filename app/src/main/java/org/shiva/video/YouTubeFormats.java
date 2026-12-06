package org.shiva.video;

import org.json.*;
import java.net.URI;
import java.util.*;

/** Format metadata only: no cookies, credentials, private URLs or DRM licenses. */
final class YouTubeFormats {
    static String videoId(String url){
        try{
            URI u=URI.create(url);
            String host=u.getHost();
            if(host==null||!"https".equalsIgnoreCase(u.getScheme())||u.getUserInfo()!=null||(u.getPort()!=-1&&u.getPort()!=443))return null;
            host=host.toLowerCase(Locale.ROOT);
            String path=u.getPath(),id=null;
            if(host.equals("youtu.be")){
                if(path!=null&&path.matches("/[A-Za-z0-9_-]{11}/?"))id=path.substring(1,12);
            }else if(Arrays.asList("youtube.com","www.youtube.com","m.youtube.com","music.youtube.com","www.youtube-nocookie.com","youtube-nocookie.com").contains(host)){
                if("/watch".equals(path)&&u.getRawQuery()!=null){
                    for(String q:u.getRawQuery().split("&"))if(q.startsWith("v=")){
                        if(id!=null)return null;id=q.substring(2);
                    }
                }else if(path!=null&&path.matches("/(shorts|embed|live)/[A-Za-z0-9_-]{11}/?")){
                    id=path.split("/")[2];
                }
            }
            return id!=null&&id.matches("[A-Za-z0-9_-]{11}")?id:null;
        }catch(Exception e){return null;}
    }
    static String url(String id){
        if(id==null||!id.matches("[A-Za-z0-9_-]{11}"))throw new IllegalArgumentException("Invalid video ID");
        return "https://www.youtube.com/watch?v="+id;
    }
    static class Failure extends Exception {
        Failure(String message){super(message);}
    }
    static final class Track {
        final String id,ext,vcodec,acodec,previewUrl;
        final int width,height,fps;
        final double rate;final long size;
        Track(JSONObject f){
            id=f.optString("format_id","");ext=f.optString("ext","");previewUrl=f.optString("url","");
            vcodec=f.optString("vcodec","none");acodec=f.optString("acodec","none");
            width=f.optInt("width",0);height=f.optInt("height",0);fps=f.optInt("fps",0);
            rate=f.optDouble("tbr",f.optDouble("abr",0));size=f.optLong("filesize",f.optLong("filesize_approx",-1));
        }
        boolean video(){return !vcodec.equals("none")&&!vcodec.isEmpty();}
        boolean audio(){return !acodec.equals("none")&&!acodec.isEmpty();}
        String selector(){
            // Require identical format properties at transfer time, not just a stale ID.
            return id+"[ext="+ext+"][protocol=https][vcodec="+vcodec+"][acodec="+acodec+"][has_drm!=?true]";
        }
    }
    static final class Choice {
        final String videoId,title,ext;
        final Track video,audio;
        Choice(String id,String title,Track video,Track audio){videoId=id;this.title=title;this.video=video;this.audio=audio;ext=video.ext;}
        long estimatedSize(){return video.size>0&&(audio==null||audio.size>0)?video.size+(audio==null?0:audio.size):-1;}
        String key(){return "yt:"+videoId+":"+video.id+(audio==null?"":":"+audio.id);}
        String label(){return video.width+" × "+video.height+(video.fps>30?" · "+video.fps+" fps":"")+" · "+ext.toUpperCase(Locale.ROOT)+" · YouTube"+(audio!=null?" + audio":"");}
    }
    private static boolean directClear(JSONObject f){
        String id=f.optString("format_id");
        if(!id.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,59}")||!"https".equals(f.optString("protocol")))return false;
        // Treat ambiguous DRM states as unsupported, not as a clear format.
        if(f.has("has_drm")&&!f.isNull("has_drm")&&!Boolean.FALSE.equals(f.opt("has_drm")))return false;
        try{
            URI u=URI.create(f.optString("url"));String host=u.getHost();
            return "https".equalsIgnoreCase(u.getScheme())&&u.getUserInfo()==null&&host!=null&&
                (host.equals("googlevideo.com")||host.endsWith(".googlevideo.com"))&&(u.getPort()==-1||u.getPort()==443);
        }catch(Exception e){return false;}
    }
    private static boolean codec(String s,String... prefixes){
        if(!s.matches("[A-Za-z0-9._-]{1,80}"))return false;
        for(String p:prefixes)if(s.equals(p)||s.startsWith(p+"."))return true;
        return false;
    }
    private static Track betterAudio(Track a,Track b){return a==null||b.rate>a.rate?b:a;}
    private static boolean better(Choice a,Choice b){
        if(a.video.fps!=b.video.fps)return a.video.fps>b.video.fps;
        if(!a.ext.equals(b.ext))return a.ext.equals("mp4");
        if(a.video.vcodec.startsWith("avc1")!=b.video.vcodec.startsWith("avc1"))return a.video.vcodec.startsWith("avc1");
        return a.video.rate>b.video.rate;
    }
    static List<Choice> parse(String expectedId,JSONObject info,int sdk)throws Failure{
        if(!expectedId.equals(info.optString("id"))||!"Youtube".equalsIgnoreCase(info.optString("extractor_key")))
            throw new Failure("Răspunsul nu corespunde clipului cerut.");
        if(!"public".equals(info.optString("availability"))||info.optInt("age_limit",18)>=18||
            info.optBoolean("is_live")||"is_live".equals(info.optString("live_status"))||"is_upcoming".equals(info.optString("live_status")))
            throw new Failure("Clipul nu este public, fără restricții de vârstă și disponibil ca video finalizat.");
        String title=info.optString("title","YouTube");
        title=title.replaceAll("[\\p{Cntrl}]"," ").trim();if(title.isEmpty())title="YouTube";
        if(title.length()>140)title=title.substring(0,140);
        JSONArray fs=info.optJSONArray("formats");
        if(fs==null)throw new Failure("YouTube nu a furnizat formate publice compatibile.");
        List<Track> tracks=new ArrayList<>();Track aac=null,opus=null;
        for(int i=0;i<fs.length()&&i<1200;i++){
            JSONObject f=fs.optJSONObject(i);if(f==null||!directClear(f))continue;
            Track t=new Track(f);
            if(!t.video()&&t.audio()){
                if(t.ext.equals("m4a")&&codec(t.acodec,"mp4a"))aac=betterAudio(aac,t);
                if(t.ext.equals("webm")&&codec(t.acodec,"opus","vorbis"))opus=betterAudio(opus,t);
            }
            tracks.add(t);
        }
        Map<Integer,Choice> byHeight=new TreeMap<>(Collections.reverseOrder());
        for(Track t:tracks){
            if(!t.video()||t.width<=0||t.height<=0||t.width>8192||t.height>8192)continue;
            Track audio=null;
            if(t.ext.equals("mp4")&&(codec(t.vcodec,"avc1","avc3","h264","hevc","hvc1","hev1")||sdk>=34&&codec(t.vcodec,"av01"))){
                if(t.audio()&&!codec(t.acodec,"mp4a"))continue;
                if(!t.audio())audio=aac;
            }else if(t.ext.equals("webm")&&codec(t.vcodec,"vp9","vp09","vp8")){
                if(t.audio()&&!codec(t.acodec,"opus","vorbis"))continue;
                if(!t.audio())audio=opus;
            }else continue;
            if(!t.audio()&&audio==null)continue;
            Choice c=new Choice(expectedId,title,t,audio),old=byHeight.get(t.height);
            if(old==null||better(c,old))byHeight.put(t.height,c);
        }
        if(byHeight.isEmpty())throw new Failure("Nicio variantă video + audio publică și neprotejată în format MP4/WebM compatibil.");
        return new ArrayList<>(byHeight.values());
    }
}
