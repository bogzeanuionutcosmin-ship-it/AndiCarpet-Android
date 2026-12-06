package org.shiva.video;

import org.junit.Test;
import java.io.IOException;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class AdvancedFeaturesTest {
    @Test public void resumeNeedsValidContentRange(){
        assertEquals(1000,DirectTransfer.rangeTotal("bytes 100-999/1000",100));
        assertEquals(-1,DirectTransfer.rangeTotal("bytes 0-999/1000",100));
        assertEquals(-1,DirectTransfer.rangeTotal("bytes 100-1000/1000",100));
        assertEquals(-1,DirectTransfer.rangeTotal("bytes 100-999/*",100));
        assertEquals(-1,DirectTransfer.rangeTotal(null,100));
    }
    @Test public void retryOnlyTransientServerFailures(){
        assertTrue(DirectTransfer.retryable(408));assertTrue(DirectTransfer.retryable(503));
        for(int s:new int[]{401,403,404,410,451})assertFalse(DirectTransfer.retryable(s));
    }
    @Test public void desktopAgentKeepsRealBrowserVersion(){
        String userAgent=SitePreferences.desktopAgent("Mozilla/5.0 (Linux; Android) Chrome/133.0.1 Mobile Safari/537.36");
        assertTrue(userAgent.contains("Chrome/133.0.1"));assertFalse(userAgent.contains("Mobile"));
        assertEquals("Custom",SitePreferences.desktopAgent("Custom"));
    }
    @Test public void safeFileNames(){
        assertEquals("SHIVA",MediaDestination.safeName(".."));
        assertEquals("a_b_c.mp4",MediaDestination.safeName("a/b:c.mp4"));
        String longName=MediaDestination.safeName(new String(new char[220]).replace('\0','x')+".mp4");
        assertTrue(longName.length()<=150);assertTrue(longName.endsWith(".mp4"));
    }
    @Test public void pauseResumeAndCancel()throws Exception{
        StreamDownloads.Job j=new StreamDownloads.Job("test","test");j.pauseAllowed=true;
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try{
            j.togglePause();assertTrue(j.paused);CountDownLatch entered=new CountDownLatch(1);
            Future<?> f=pool.submit(()->{entered.countDown();j.checkpoint();return null;});
            assertTrue(entered.await(2,TimeUnit.SECONDS));
            try{f.get(80,TimeUnit.MILLISECONDS);fail("Paused operation advanced");}catch(TimeoutException expected){}
            j.togglePause();f.get(2,TimeUnit.SECONDS);assertFalse(j.paused);
            j.togglePause();j.cancel();try{j.checkpoint();fail("Cancelled operation advanced");}catch(IOException expected){}
        }finally{pool.shutdownNow();}
    }
}
