package org.shiva.video;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class EarlyMediaTest {
    private JSONObject player(String url,int area,int ready,boolean ad,boolean drm) throws JSONException{
        return new JSONObject().put("url",url).put("area",area).put("ready",ready)
            .put("w",ready==0?0:1920).put("h",ready==0?0:1080).put("ad",ad).put("protected",drm);
    }
    private JSONObject source(String url,String mime) throws JSONException{return new JSONObject().put("url",url).put("mime",mime);}
    private JSONObject scan(JSONObject... players) throws JSONException{return new JSONObject().put("videos",new JSONArray(Arrays.asList(players)));}
    @Test public void preloadNoneStillFindsDeclaredVideoAndExcludesAds() throws JSONException{
        JSONObject movie=player("",90000,0,false,false).put("sources",new JSONArray().put(source("https://cdn.example/movie.mp4","video/mp4")));
        JSONObject ad=player("https://cdn.example/ad.mp4",110000,3,true,false).put("sources",new JSONArray().put(source("https://cdn.example/ad2.mp4","")));
        JSONObject small=player("https://cdn.example/other.mp4",3000,3,false,false);
        EarlyMedia.Snapshot s=EarlyMedia.parse(scan(ad,small,movie));
        assertTrue(s.player);assertNull(s.primary);assertEquals(1,s.hints.size());
        assertEquals("https://cdn.example/movie.mp4",s.hints.get(0).url);assertTrue(s.ads.contains("https://cdn.example/ad2.mp4"));
    }
    @Test public void emptyVisiblePlayerAndIframeAreDetectedWithoutFakeDownload() throws JSONException{
        assertTrue(EarlyMedia.parse(scan(player("",10000,0,false,false))).player);
        EarlyMedia.Snapshot s=EarlyMedia.parse(scan().put("embeds",1));
        assertTrue(s.player);assertTrue(s.hints.isEmpty());assertNull(s.primary);
    }
    @Test public void actualSourceBeatsPageMetadata() throws JSONException{
        JSONObject doc=scan(player("https://cdn.example/main.mp4",10000,3,false,false));
        doc.put("metadata",new JSONObject().put("video",true).put("sources",new JSONArray().put(source("https://cdn.example/unrelated.mp4",""))));
        EarlyMedia.Snapshot s=EarlyMedia.parse(doc);
        assertEquals("https://cdn.example/main.mp4",s.primary.url);assertTrue(s.hints.isEmpty());
    }
    @Test public void samePlayerAlternativesSurvivePlaybackAtLowerQuality() throws JSONException{
        JSONObject movie=player("https://cdn.example/480.mp4",110000,3,false,false)
            .put("w",854).put("h",480)
            .put("sources",new JSONArray().put(source("https://cdn.example/480.mp4","video/mp4"))
                .put(source("https://cdn.example/2160.mp4","video/mp4").put("width",3840).put("height",2160))
                .put(source("https://cdn.example/master.m3u8","application/vnd.apple.mpegurl")));
        EarlyMedia.Snapshot s=EarlyMedia.parse(scan(movie));
        assertEquals(480,s.primary.height);assertEquals(3,s.hints.size());
        assertEquals(2160,s.hints.get(1).height);assertEquals(3840,s.hints.get(1).width);
        assertEquals("https://cdn.example/master.m3u8",s.hints.get(2).url);
    }
    @Test public void encryptedPlayerProvidesNoCandidates() throws JSONException{
        JSONObject doc=scan(player("https://cdn.example/main.mp4",10000,3,false,true));
        doc.put("metadata",new JSONObject().put("video",true).put("sources",new JSONArray().put(source("https://cdn.example/other.mp4",""))));
        EarlyMedia.Snapshot s=EarlyMedia.parse(doc);
        assertTrue(s.protectedPlayer);assertNull(s.primary);assertTrue(s.hints.isEmpty());
    }
    @Test public void metadataAndManifestHintsAreUnconfirmed() throws JSONException{
        EarlyMedia.Snapshot s=EarlyMedia.parse(scan().put("metadata",new JSONObject().put("video",true).put("title","Clip").put("duration","PT90S").put("poster",true)
            .put("sources",new JSONArray().put(source("https://cdn.example/playlist","application/vnd.apple.mpegurl")).put(source("https://cdn.example/stream.mpd","")))));
        assertTrue(s.player);assertNull(s.primary);assertTrue(s.poster);assertEquals(2,s.hints.size());assertEquals("Clip",s.title);
        assertEquals("PT90S",s.declaredDuration);assertTrue(EarlyMedia.matches(Collections.singleton("https://cdn.example/playlist"),"https://cdn.example/720.m3u8","https://cdn.example/playlist"));
        assertFalse(EarlyMedia.matches(Collections.singleton("https://cdn.example/playlist?t=1"),"https://cdn.example/playlist?t=2",null));
    }
    @Test public void unsafeOrUnrelatedEndpointsAreNotMedia() throws JSONException{
        for(String url:Arrays.asList("https://example.com/embed/123","http://example.com/a.mp4","blob:https://example.com/abc","https://u:p@example.com/a.mp4","https://example.com/fragment.m4s","https://ad.doubleclick.net/a.mp4"))
            assertNull(url,EarlyMedia.hint(url,""));
        assertNull(EarlyMedia.hint("https://example.com/video.mp4","text/html"));
        assertNotNull(EarlyMedia.hint("https://example.com/video?token=a","video/webm"));
    }
}
