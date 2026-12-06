package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class StreamManifestTest {
    private final String base="https://example.com/v/master.m3u8";
    @Test public void hlsResolutionsAndAudio() throws Exception{
        List<StreamManifest.Variant> all=StreamManifest.hls(base,"#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"stereo\",DEFAULT=YES,URI=\"audio.m3u8\"\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,AUDIO=\"stereo\"\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,AUDIO=\"stereo\"\nhi.m3u8\n");
        assertEquals(2,all.size());assertEquals(1080,all.get(1).height);assertEquals("https://example.com/v/audio.m3u8",all.get(1).audioUrl);
        assertEquals("https://example.com/v/hi.m3u8",all.get(1).url);
    }
    @Test public void hlsVodFragments() throws Exception{
        StreamManifest.Track t=StreamManifest.hls(base,"#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:5,\n001.m4s\n#EXTINF:5,\n002.m4s\n#EXT-X-ENDLIST").get(0).video;
        assertTrue(t.mp4);assertEquals(3,t.urls.size());assertEquals("https://example.com/v/init.mp4",t.urls.get(0));
    }
    @Test public void rejectsProtectedOrLiveHls() throws Exception{
        reject(()->StreamManifest.hls(base,"#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\nvideo.ts\n#EXT-X-ENDLIST"));
        reject(()->StreamManifest.hls(base,"#EXTM3U\nvideo.ts"));
        reject(()->StreamManifest.hls(base,"#EXTM3U\n#EXT-X-BYTERANGE:200\nvideo.ts\n#EXT-X-ENDLIST"));
        reject(()->StreamManifest.hls(base,"#EXTM3U\nhttp://example.com/seg.ts\n#EXT-X-ENDLIST"));
    }
    @Test public void dashSegmentsAndSeparateAudio() throws Exception{
        String mpd="<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" type=\"static\" mediaPresentationDuration=\"PT4S\"><Period>"+
          "<AdaptationSet mimeType=\"video/mp4\"><SegmentTemplate timescale=\"1\" duration=\"2\" initialization=\"$RepresentationID$-init.mp4\" media=\"$RepresentationID$-$Number%03d$.m4s\"/><Representation id=\"v\" width=\"1920\" height=\"1080\" bandwidth=\"1000\"/></AdaptationSet>"+
          "<AdaptationSet mimeType=\"audio/mp4\"><Representation id=\"a\" bandwidth=\"128000\"><SegmentList><Initialization sourceURL=\"a-init.mp4\"/><SegmentURL media=\"a-1.m4s\"/><SegmentURL media=\"a-2.m4s\"/></SegmentList></Representation></AdaptationSet></Period></MPD>";
        List<StreamManifest.Variant> list=StreamManifest.dash("https://example.com/v/manifest.mpd",mpd);
        assertEquals(1,list.size());assertEquals(1080,list.get(0).height);assertEquals(3,list.get(0).video.urls.size());assertEquals(3,list.get(0).audio.urls.size());
        assertEquals("https://example.com/v/v-001.m4s",list.get(0).video.urls.get(1));
    }
    @Test public void dashTimeline() throws Exception{
        String mpd="<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"><Period><AdaptationSet mimeType=\"video/mp4\"><Representation id=\"v\"><SegmentTemplate initialization=\"init.mp4\" media=\"$Time$.m4s\"><SegmentTimeline><S t=\"10\" d=\"2\" r=\"2\"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>";
        StreamManifest.Track t=StreamManifest.dash("https://example.com/v.mpd",mpd).get(0).video;
        assertEquals(4,t.urls.size());assertEquals("https://example.com/14.m4s",t.urls.get(3));
    }
    @Test public void rejectsDrmXmlAndUnsafeUrls() throws Exception{
        reject(()->StreamManifest.dash(base,"<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"><Period><ContentProtection/></Period></MPD>"));
        reject(()->StreamManifest.dash(base,"<!DOCTYPE MPD [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><MPD>&x;</MPD>"));
        reject(()->StreamManifest.resolve(base,"https://user:pass@example.com/secret"));
        reject(()->StreamManifest.expand("$Unknown$","v","1",1,0));
    }
    @Test public void detectsManifestTypes(){assertEquals("HLS",StreamManifest.kind(base,null));assertEquals("DASH",StreamManifest.kind("https://example.com/api","application/dash+xml"));assertEquals("",StreamManifest.kind("https://example.com/v.mp4",null));}
    @Test public void extensionlessManifestDetectionUsesMimeOrExplicitFormat(){
        assertEquals("HLS",StreamManifest.kind("https://media.example/api?id=1","application/vnd.apple.mpegurl; charset=utf-8"));
        assertEquals("HLS",StreamManifest.kind("https://media.example/api?format=hls&token=123",null));
        assertEquals("HLS",StreamManifest.kind("https://media.example/api?id=1&type=m3u8",null));
        assertEquals("DASH",StreamManifest.kind("https://media.example/api?format=mpd",null));
        assertEquals("",StreamManifest.kind("https://media.example/api?notformat=hls",null));
        assertEquals("",StreamManifest.kind("https://media.example/api?token=hls",null));
        assertEquals("",StreamManifest.kind("https://media.example/init.mp4",null));
    }
    interface Action{void run()throws Exception;}
    void reject(Action action)throws Exception{try{action.run();fail("Expected unsupported");}catch(StreamManifest.Unsupported expected){}}
}
