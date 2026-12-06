package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;
import static org.shiva.video.NavigationGuard.Decision.*;

public class NavigationGuardTest {
    private static final String A="https://example.com/a", B="https://www.example.com/b";
    @Test public void unsolicitedRedirectsAndKnownAdvertisingStayBlocked(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);g.finished(A);
        assertEquals(BLOCK,g.decide("https://other.example/x",false,true,false));
        assertEquals(BLOCK,g.decide("https://other.example/x",false,false,false));
        assertEquals(BLOCK,g.decide("https://doubleclick.net/banner",true,false,true));
        assertEquals(BLOCK,g.decide("https://doubleclick.net/banner",false,true,true));
        assertFalse(g.acceptStarted("https://example.com.evil.example/a"));
        assertFalse(g.acceptHistory("https://other.example/x"));
        assertEquals(A,g.approved());
    }
    @Test public void backgroundWindowStillRequiresGuardedDestinationApproval(){
        assertEquals(USER_LINK,NavigationGuard.newWindowDestination("https://player.example/watch",true,true));
        assertEquals(BLOCK,NavigationGuard.newWindowDestination("https://doubleclick.net/banner",true,true));
        assertEquals(BLOCK,NavigationGuard.newWindowDestination("https://player.example/form",true,false));
        assertEquals(BLOCK,NavigationGuard.newWindowDestination("http://player.example/watch",false,true));
        assertEquals(ALLOW,NavigationGuard.newWindowDestination("https://player.example/watch",false,true));
        assertEquals(USER_LINK,NavigationGuard.newWindowDestination("https://accounts.google.com/signin",false,true));
    }
    @Test public void javascriptPlayerAndTargetBlankCanRequestConfirmation(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);g.finished(A);
        String player="https://player.example/watch";
        assertEquals(USER_LINK,g.decide(player,true,false,false));
        assertEquals(USER_LINK,g.decide(player,false,false,true));
        assertEquals(USER_LINK,g.decide(player,false,true,true));
        assertEquals(A,g.approved()); // no navigation until user confirms
        g.confirm(player,false);assertTrue(g.acceptStarted(player));g.finished(player);
        assertEquals(A,g.back());assertNull(g.back());
    }
    @Test public void confirmedServerRedirectSkipsIntermediateBackEntry(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);g.finished(A);
        assertEquals(ALLOW,g.decide(B,true,false,false));g.begin(B,true);
        String player="https://player.example/watch";
        assertEquals(USER_LINK,g.decide(player,false,true,false));
        assertFalse(g.acceptStarted(player));
        g.confirm(player,true);assertTrue(g.acceptStarted(player));g.finished(player);
        assertEquals(A,g.back());assertNull(g.back());
    }
    @Test public void recentNativeTapExpiresAndIsClearedByNavigation(){
        NavigationGuard g=new NavigationGuard(A);
        assertFalse(g.recentTap(1000));
        g.noteTap(1000);assertTrue(g.recentTap(1600));assertFalse(g.recentTap(3501));
        assertFalse(g.recentTap(999));g.noteTap(4000);
        assertTrue(g.recentTap(4001));g.begin(B,true);assertFalse(g.recentTap(4002));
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
        assertEquals(ALLOW,g.decide(B,false,false,true));
        assertTrue(g.acceptHistory(B));g.history(B);assertEquals(A,g.back());
        assertTrue(NavigationGuard.sameSite("https://youtu.be/123","https://m.youtube.com/watch?v=123"));
        assertFalse(NavigationGuard.sameSite("https://foo.co.uk/a","https://bar.co.uk/a"));
        assertFalse(NavigationGuard.sameSite("https://example.com","https://example.com.evil.com"));
    }
    @Test public void explicitlyApprovedChainFollowsOnlyBoundedServerGetRedirects(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);
        assertFalse(g.followRedirect("https://files.example/a",true,true,1000));
        assertTrue(g.startRedirectChain(A,1000));
        String next="https://files.example/a";
        assertTrue(g.followRedirect(next,true,true,1100));
        assertTrue(g.acceptStarted(next));
        assertFalse(g.followRedirect("https://other.example/x",false,true,1200));
        assertFalse(g.followRedirect("https://other.example/x",true,true,1300));
        g.begin(A,false);assertTrue(g.startRedirectChain(A,2000));
        assertFalse(g.followRedirect("https://accounts.google.com/signin",true,true,2100));
        g.begin(A,false);assertTrue(g.startRedirectChain(A,3000));
        assertFalse(g.followRedirect("https://127.0.0.1/x",true,true,3100));
        g.begin(A,false);assertTrue(g.startRedirectChain(A,4000));
        assertFalse(g.followRedirect("https://doubleclick.net/banner",true,true,4100));
        g.begin(A,false);assertTrue(g.startRedirectChain(A,5000));
        assertFalse(g.followRedirect("https://other.example/a",true,false,5100));
        g.begin(A,false);assertTrue(g.startRedirectChain(A,6000));
        assertFalse(g.followRedirect("https://other.example/a",true,true,66001));
    }
    @Test public void chainRejectsLoopsAndStopsAfterEightHopsOrFinishedPage(){
        NavigationGuard g=new NavigationGuard(A);g.begin(A,false);assertTrue(g.startRedirectChain(A,100));
        for(int i=1;i<=8;i++)assertTrue(g.followRedirect("https://file"+i+".example/video",true,true,200+i));
        assertFalse(g.followRedirect("https://file9.example/video",true,true,300));
        g.begin(A,false);assertTrue(g.startRedirectChain(A,1000));
        assertTrue(g.followRedirect("https://other.example/x",true,true,1100));
        assertFalse(g.followRedirect(A,true,true,1200));
        g.begin(A,false);assertTrue(g.startRedirectChain(A,2000));g.finished(A);
        assertFalse(g.followRedirect("https://other.example/x",true,true,2100));
    }
}
