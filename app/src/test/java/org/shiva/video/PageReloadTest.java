package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;

public class PageReloadTest {
    @Test public void reloadUsesApprovedTabUrlEvenWhenWebViewHasNoPage(){
        String approved="https://example.com/watch?v=42#player";
        assertEquals(approved,PageReload.target(approved,approved,null,true));
        assertEquals(approved,PageReload.target(approved,"https://ads.example/banner","https://ads.example/banner",true));
        assertEquals(approved,PageReload.target(null,approved,null,false));
        assertNull(PageReload.target("about:blank","","about:blank",true));
    }
    @Test public void noSuccessUntilNewMainFrameStarts(){
        PageReload r=new PageReload("https://example.com/");
        assertFalse(r.mayCommit());assertTrue(r.retryIfIdle());
        assertTrue(r.retried());assertFalse(r.retryIfIdle());
        assertFalse(r.mayCommit());
        r.markStarted();assertTrue(r.mayCommit());assertFalse(r.retryIfIdle());
    }
    @Test public void slowNetworkLoadDoesNotRestartAnActiveNavigation(){
        PageReload r=new PageReload("https://example.com/");
        r.markStarted();assertFalse(r.retryIfIdle());assertTrue(r.mayCommit());
    }
    @Test public void refreshDoesNotInsertDuplicateBackEntry(){
        NavigationGuard g=new NavigationGuard("https://example.com/a");
        g.begin("https://example.com/b",true);g.finished("https://example.com/b");
        String target=PageReload.target(g.approved(),g.approved(),null,true);
        g.begin(target,false);g.finished(target);
        assertEquals("https://example.com/a",g.back());assertNull(g.back());
    }
}
