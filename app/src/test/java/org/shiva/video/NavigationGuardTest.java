package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;
import static org.shiva.video.NavigationGuard.Decision.*;

public class NavigationGuardTest {
    private static final String A="https://example.com/a", B="https://www.example.com/b";
    @Test public void redirectsAndClicksDoNotAuthorizeUnrelatedDomains(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);g.finished(A);
        assertEquals(BLOCK,g.decide("https://other.example/x",false,true,false));
        assertEquals(BLOCK,g.decide("https://other.example/x",true,false,false));
        assertEquals(BLOCK,g.decide("https://doubleclick.net/banner",true,false,true));
        assertEquals(USER_LINK,g.decide("https://other.example/x",true,false,true));
        assertFalse(g.acceptStarted("https://example.com.evil.example/a"));
        assertFalse(g.acceptHistory("https://other.example/x"));
        assertEquals(A,g.approved());
    }
    @Test public void approvedBackSkipsRedirects(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);g.finished(A);
        assertEquals(ALLOW,g.decide(B,true,false,true));g.begin(B,true);
        String redirected="https://example.com/c";
        assertEquals(ALLOW,g.decide(redirected,false,true,false));
        assertTrue(g.acceptStarted(redirected));g.finished(redirected);
        assertEquals(BLOCK,g.decide("https://example.com/ad",false,false,false));
        assertEquals(A,g.back());assertNull(g.back());
    }
    @Test public void manualNavigationReloadAndRecovery(){
        NavigationGuard g=new NavigationGuard(A);g.begin(B,true);g.finished(B);
        g.begin(B,false);g.finished(B);
        assertEquals(B,g.recover());assertNull(g.recover());
        assertEquals(A,g.back());assertNull(g.back());
    }
    @Test public void sameSiteSpaNavigationWorks(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);g.finished(A);
        assertTrue(g.acceptHistory(B));g.history(B);assertEquals(A,g.back());
        assertTrue(NavigationGuard.sameSite("https://youtu.be/123","https://m.youtube.com/watch?v=123"));
        assertFalse(NavigationGuard.sameSite("https://foo.co.uk/a","https://bar.co.uk/a"));
        assertFalse(NavigationGuard.sameSite("https://example.com","https://example.com.evil.com"));
    }
}
