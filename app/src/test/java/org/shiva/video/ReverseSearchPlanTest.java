package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class ReverseSearchPlanTest {
    @Test public void allFourProvidersBothOrientations(){
        List<ReverseSearchPlan.Step> list=ReverseSearchPlan.all();
        assertEquals(8,list.size());Set<String> seen=new HashSet<>();
        for(ReverseSearchPlan.Step step:list){assertTrue(step.engine.accepts(step.engine.entry));assertTrue(seen.add(step.label()));}
        for(ReverseSearchPlan.Engine e:ReverseSearchPlan.Engine.values()){
            assertTrue(seen.contains(e.label+" · Originală"));assertTrue(seen.contains(e.label+" · Oglindită"));
        }
    }
    @Test public void providerUploadHostMustBeExactHttps(){
        ReverseSearchPlan.Engine lens=ReverseSearchPlan.Engine.GOOGLE;
        assertTrue(lens.accepts("https://lens.google.com/upload"));
        assertTrue(lens.accepts("https://www.google.com:443/"));
        assertFalse(lens.accepts("https://www.google.com.evil.example/"));
        assertFalse(lens.accepts("https://evil.example/?next=www.google.com"));
        assertFalse(lens.accepts("http://www.google.com/"));
        assertFalse(lens.accepts("https://evil@www.google.com/"));
        assertFalse(lens.accepts("https://www.google.com:444/"));
        assertFalse(lens.accepts("content://org.shiva.video/"));
        assertFalse(lens.accepts(null));
        assertFalse(ReverseSearchPlan.Engine.BING.accepts("https://www.google.com/"));
    }
    @Test public void scalePreservesOrientationAndAvoidsUpsize(){
        assertArrayEquals(new int[]{2560,1280},ReverseSearchPlan.fit(6000,3000,2560));
        assertArrayEquals(new int[]{1280,2560},ReverseSearchPlan.fit(3000,6000,2560));
        assertArrayEquals(new int[]{120,80},ReverseSearchPlan.fit(120,80,2560));
        assertArrayEquals(new int[]{2560,1},ReverseSearchPlan.fit(100000,1,2560));
    }
    @Test public void desktopModeUsesInstalledChromeVersion(){
        String agent=ReverseSearchPlan.desktopAgent("Mozilla/5.0 (Linux; Android) Chrome/131.0.1.2 Mobile Safari/537.36");
        assertTrue(agent.contains("Chrome/131.0.1.2"));assertFalse(agent.contains("Android"));assertFalse(agent.contains("Mobile"));
    }
}
