package org.shiva.video;

import org.junit.Test;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class DownloadRetrySourceTest {
    private static final String PAGE="https://video.example/watch?id=123";
    private static final String URL="https://cdn.example/video.mp4?signature=synthetic";
    @Test public void exactDirectSourceSurvivesSerialization()throws Exception{
        DownloadRetrySource source=DownloadRetrySource.direct(URL,PAGE,"UA","video.mp4","video/mp4",true);
        DownloadRetrySource copy=DownloadRetrySource.decode(source.encode());
        assertEquals(URL,copy.url);assertEquals(PAGE,copy.page);assertEquals("UA",copy.agent);
        assertEquals("video.mp4",copy.name);assertEquals("video/mp4",copy.mime);assertTrue(copy.audioOnly);
    }
    @Test public void hlsKeepsSelectedVariantAndSeparateAudio()throws Exception{
        StreamManifest.Variant v=new StreamManifest.Variant("https://cdn.example/1080.m3u8","https://cdn.example/audio.m3u8","HLS",1920,1080,3500000,null,null);
        DownloadRetrySource copy=DownloadRetrySource.decode(DownloadRetrySource.stream(v,PAGE,"UA",false).encode());
        assertEquals(v.url,copy.hls().url);assertEquals(v.audioUrl,copy.hls().audioUrl);assertEquals(1080,copy.hls().height);
        assertNull(copy.hls().video); // segment URLs are not persisted
    }
    @Test public void dashRequiresOneExactFreshQuality()throws Exception{
        StreamManifest.Track track=new StreamManifest.Track();track.urls.add("https://cdn.example/new-segment.m4s");
        StreamManifest.Variant old=new StreamManifest.Variant("https://cdn.example/stream.mpd",null,"DASH",1920,1080,3000000,null,null);
        StreamManifest.Variant fresh=new StreamManifest.Variant(old.url,null,"DASH",1920,1080,3000000,track,null);
        StreamManifest.Variant wrong=new StreamManifest.Variant(old.url,null,"DASH",1280,720,1000000,track,null);
        DownloadRetrySource source=DownloadRetrySource.decode(DownloadRetrySource.stream(old,PAGE,"UA",false).encode());
        assertSame(fresh,source.dash(Arrays.asList(wrong,fresh)));
        try{source.dash(Collections.singletonList(wrong));fail("Changed quality accepted");}catch(IOException expected){}
        try{source.dash(Arrays.asList(fresh,fresh));fail("Ambiguous quality accepted");}catch(IOException expected){}
    }
    @Test public void publicVideoUsesStableFormatKeyNotCdnCredentials()throws Exception{
        DownloadRetrySource copy=DownloadRetrySource.decode(DownloadRetrySource.youtube("abcdefghijk","yt:abcdefghijk:137:140",PAGE,false).encode());
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk",copy.url);
        assertEquals("yt:abcdefghijk:137:140",copy.formatKey);
    }
    @Test public void refusalsRequireSourcePageAndUnsafeUrlsAreRejected()throws Exception{
        DownloadRetrySource source=DownloadRetrySource.direct(URL,PAGE,"UA","video.mp4","video/mp4",false);
        for(int code:new int[]{0,408,416,503})assertTrue(source.canRetry(code));
        for(int code:new int[]{401,403,404,410,451})assertFalse(source.canRetry(code));
        for(String url:new String[]{"file:///private.mp4","http://cdn.example/video.mp4","https://user:pass@cdn.example/video.mp4","https://accounts.google.com/video.mp4"}){
            try{DownloadRetrySource.direct(url,PAGE,"UA","video.mp4","video/mp4",false);fail("Unsafe source accepted");}catch(IllegalArgumentException expected){}
        }
        try{DownloadRetrySource.direct(URL,"https://video.example/login","UA","video.mp4","video/mp4",false);fail("Authentication page accepted");}catch(IllegalArgumentException expected){}
        try{DownloadRetrySource.decode(new byte[]{0,0,0,2});fail("Unknown format accepted");}catch(IOException expected){}
    }
}
