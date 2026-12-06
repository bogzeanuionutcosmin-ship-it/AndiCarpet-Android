package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;

public class MediaHealthTest {
    @Test public void retiredSignedUrlDoesNotPoisonOtherResources(){
        MediaHealth health=new MediaHealth();
        String old="https://cdn.example/video.m3u8?token=old", next="https://cdn.example/video.m3u8?token=new";
        assertTrue(health.retire(old,410,100));
        assertTrue(health.unavailable(old,200));
        assertFalse(health.unavailable(next,200));assertFalse(health.unavailable(null,200));
        assertEquals(1,health.count(200));
        assertFalse(health.unavailable(old,600100));
    }
    @Test public void temporaryErrorsAndRestrictionsDoNotBecomeExpired(){
        MediaHealth health=new MediaHealth();
        for(int code:new int[]{0,401,403,429,500})assertFalse(health.retire("https://cdn.example/video",code,100));
        assertTrue(health.retire("https://cdn.example/video",404,100));
        assertTrue(health.unavailable("https://cdn.example/video",119999));
        assertFalse(health.unavailable("https://cdn.example/video",120100));
    }
    @Test public void hintsMustMatchActuallyObservedUrls(){
        ObservedMediaRequests r=new ObservedMediaRequests();
        r.record("https://cdn.example/playlist?token=1");
        r.record("file:///private.txt");
        assertTrue(r.contains("https://cdn.example/playlist?token=1"));
        assertFalse(r.contains("https://cdn.example/playlist?token=2"));
        assertFalse(r.contains("file:///private.txt"));
        r.clear();assertFalse(r.contains("https://cdn.example/playlist?token=1"));
    }
}
