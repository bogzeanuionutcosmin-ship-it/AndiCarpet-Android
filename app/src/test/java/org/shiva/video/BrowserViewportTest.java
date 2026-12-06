package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;

public class BrowserViewportTest {
    @Test public void normalMobileViewportIsUnscaled(){
        assertEquals(360,BrowserViewport.layoutSize(360,100));
        assertEquals(540,BrowserViewport.layoutSize(540,100));
    }
    @Test public void fitPresetMakesRoomWithoutTruncation(){
        assertEquals(480,BrowserViewport.layoutSize(360,75));
        assertEquals(960,BrowserViewport.layoutSize(720,75));
        double scale=75/100.0;
        assertTrue(BrowserViewport.layoutSize(709,75)*scale>=709);
        assertTrue(BrowserViewport.layoutSize(1066,75)*scale>=1066);
        for(int p=60;p<=100;p+=5)for(int available=0;available<=1600;available+=37){
            double actual=BrowserViewport.layoutSize(available,p)*p/100.0;
            assertTrue(actual>=available);assertTrue(actual-available<1.01);
        }
    }
    @Test public void fitIsBoundedAndHandlesZeroHeight(){
        assertEquals(60,BrowserViewport.clamp(0));
        assertEquals(100,BrowserViewport.clamp(200));
        assertEquals(0,BrowserViewport.layoutSize(0,75));
        assertEquals(600,BrowserViewport.layoutSize(360,1));
    }
}
