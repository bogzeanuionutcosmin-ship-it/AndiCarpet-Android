package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class BrowserSessionTest {
    @Test public void parallelIndependentTabsAndClose(){
        BrowserSession s=new BrowserSession();BrowserSession.Page first=s.selected();
        assertTrue(s.navigate(first,"https://example.com/one",true));s.rename(first,"One");
        BrowserSession.Page second=s.add("https://example.org/two");s.rename(second,"Two");
        assertSame(first,s.selected());assertEquals(2,s.pages().size());
        assertTrue(s.select(second));assertSame(second,s.selected());
        assertTrue(s.select(first));assertEquals("One",first.label());assertEquals("https://example.org/two",second.url);
        s.close(second);assertSame(first,s.selected());
        s.close(first);assertEquals(1,s.pages().size());assertEquals("",s.selected().url);
    }
    @Test public void allNewTabsStayInBackgroundUntilExplicitSelection(){
        BrowserSession s=new BrowserSession();BrowserSession.Page first=s.selected();
        s.navigate(first,"https://example.com/playing",true);s.rename(first,"Playing");
        BrowserSession.Page blank=s.add("");
        BrowserSession.Page link=s.add("https://example.org/article");
        BrowserSession.Page popup=s.add("");
        assertSame(first,s.selected());assertEquals("Playing",first.label());
        assertEquals(4,s.pages().size());
        s.navigate(popup,"https://example.net/popup",true);
        assertSame(first,s.selected());
        assertTrue(s.select(link));assertSame(link,s.selected());
        s.close(blank);s.close(popup);assertSame(link,s.selected());
        BrowserSession copy=new BrowserSession();
        copy.restore(new ArrayList<>(s.pages()),s.selected().id,null);
        assertEquals(link.id,copy.selected().id);
        assertEquals("https://example.com/playing",copy.pages().get(0).url);
    }
    @Test public void restoreOrderSelectedAndBookmarks(){
        BrowserSession s=new BrowserSession();BrowserSession.Page a=s.selected();s.navigate(a,"https://example.com/a",true);s.rename(a,"A");
        BrowserSession.Page b=s.add("https://example.com/b");s.rename(b,"B");BrowserSession.Page c=s.add("");
        s.select(b);s.bookmark(a.url,a.title);s.bookmark(b.url,b.title);
        BrowserSession copy=new BrowserSession();copy.restore(new ArrayList<>(s.pages()),s.selected().id,new ArrayList<>(s.bookmarks()));
        assertEquals(Arrays.asList("A","B","Tab nou"),Arrays.asList(copy.pages().get(0).label(),copy.pages().get(1).label(),copy.pages().get(2).label()));
        assertEquals(b.id,copy.selected().id);assertEquals(2,copy.bookmarks().size());assertEquals(a.url,copy.bookmarks().get(1).url);
        assertEquals(c.id,copy.pages().get(2).id);
    }
    @Test public void bookmarksDeduplicateAndRemove(){
        BrowserSession s=new BrowserSession();assertTrue(s.bookmark("https://example.com/a","First"));assertTrue(s.bookmark("https://example.com/a","New title"));
        assertEquals(1,s.bookmarks().size());assertEquals("New title",s.bookmarks().get(0).title);
        assertTrue(s.removeBookmark(s.bookmarks().get(0)));assertTrue(s.bookmarks().isEmpty());
    }
    @Test public void hundredsOfTabsRemainSelectableAndRestoreWithoutTruncation(){
        BrowserSession s=new BrowserSession();
        BrowserSession.Page first=s.selected();
        for(int i=1;i<512;i++){
            BrowserSession.Page page=s.add("https://example.org/"+i);
            assertNotNull(page);s.rename(page,"Tab "+i);
        }
        assertSame(first,s.selected());assertEquals(512,s.pages().size());
        BrowserSession.Page last=s.pages().get(511);assertTrue(s.select(last));
        BrowserSession restored=new BrowserSession();
        restored.restore(new ArrayList<>(s.pages()),last.id,null);
        assertEquals(512,restored.pages().size());assertEquals(last.id,restored.selected().id);
        for(int i=0;i<512;i++){
            assertEquals(s.pages().get(i).id,restored.pages().get(i).id);
            assertEquals(s.pages().get(i).url,restored.pages().get(i).url);
            assertEquals(s.pages().get(i).title,restored.pages().get(i).title);
        }
        assertTrue(restored.close(restored.pages().get(400)));assertEquals(last.id,restored.selected().id);
        assertNotNull(restored.add("https://example.org/more"));assertEquals(512,restored.pages().size());
    }
    @Test public void invalidUrlsRemainRejected(){
        BrowserSession s=new BrowserSession();
        assertNull(s.add("http://example.org/"));assertNull(s.add("javascript:alert(1)"));assertNull(s.add(null));
        assertFalse(s.bookmark("file:///data/local.txt","bad"));assertFalse(s.bookmark("https://user:pass@example.com/","bad"));
        assertFalse(s.navigate(s.selected(),"javascript:alert(1)",true));assertFalse(BrowserSession.safeUrl("http://example.org/"));
        BrowserSession clean=new BrowserSession();clean.restore(Collections.singletonList(new BrowserSession.Page("bad","https://example.com","bad")),"bad",null);
        assertEquals("",clean.selected().url);
    }
    @Test public void routeChangesResetStaleTitle(){
        BrowserSession s=new BrowserSession();BrowserSession.Page p=s.selected();
        s.navigate(p,"https://example.com/a",true);s.rename(p,"A");s.navigate(p,"https://example.com/b",true);
        assertEquals("example.com",p.label());assertFalse(s.rename(p,""));
    }
}
