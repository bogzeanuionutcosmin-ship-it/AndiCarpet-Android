package org.shiva.video;

import java.net.URI;
import java.util.*;

/** Evidence from visible media elements; network observation alone never proves content identity. */
final class MediaSelection {
    static final class Observation {
        final String url;
        final double area,duration,time;
        final int width,height,ready;
        final boolean playing,ad;
        Observation(String u,double area,double duration,double time,int w,int h,int ready,boolean playing,boolean ad){
            url=u;this.area=area;this.duration=duration;this.time=time;width=w;height=h;this.ready=ready;this.playing=playing;this.ad=ad;
        }
        boolean visible(){return !ad&&!advertising(url)&&Double.isFinite(area)&&area>=2400;}
        boolean usable(){return visible()&&url!=null&&!url.isEmpty()&&ready>=1&&width>0&&height>0;}
        double score(){return area*(playing?1.5:1.0)*(duration>=30?1.15:1.0)*(time>0?1.08:1.0);}
    }
    static boolean advertising(String url){
        try{return AdBlockRules.blocks(URI.create(url).getHost(),true,false);}catch(Exception e){return false;}
    }
    static Observation primary(List<Observation> observations){
        Observation best=null;
        for(Observation o:observations)if(o.usable()&&(best==null||o.score()>best.score()))best=o;
        return best;
    }
    /** A visible player exists even with preload=none and no currentSrc yet. */
    static Observation preferredPlayer(List<Observation> observations){
        Observation best=null;
        for(Observation o:observations)if(o.visible()&&(best==null||o.score()>best.score()))best=o;
        return best;
    }
    /** Do not offer random MP4 network traffic as a video when an HLS player is known. */
    static boolean selectable(boolean hasConfirmed,boolean confirmed,boolean hlsObserved,boolean streaming){
        if(hasConfirmed)return confirmed;
        return !hlsObserved||streaming;
    }
    static boolean matches(String player,String source,String parent){
        if(player==null||player.isEmpty()||player.startsWith("blob:"))return false;
        // Exact full path AND query; distinct signed resources or ads must not be conflated.
        return player.equals(source)||player.equals(parent);
    }
    static boolean excluded(String source,String parent,Set<String> ads){
        return advertising(source)||advertising(parent)||ads.contains(source)||(parent!=null&&ads.contains(parent));
    }
    static boolean sameManifestGroup(String parent,Set<String> groups){return parent!=null&&groups.contains(parent);}
    /** Higher known vertical resolution wins, then pixels and bitrate, independent of transport/playback. */
    static int compareQuality(int aw,int ah,long ar,int bw,int bh,long br){
        int h=Integer.compare(bh,ah);if(h!=0)return h;
        int pixels=Long.compare((long)bw*bh,(long)aw*ah);
        return pixels!=0?pixels:Long.compare(br,ar);
    }
    static String origin(String url){
        try{
            URI u=URI.create(url);String h=u.getHost();
            if(h==null||u.getUserInfo()!=null||!"https".equalsIgnoreCase(u.getScheme()))return null;
            return new URI("https",null,h,u.getPort(),"/",null,null).toASCIIString();
        }catch(Exception e){return null;}
    }
}
