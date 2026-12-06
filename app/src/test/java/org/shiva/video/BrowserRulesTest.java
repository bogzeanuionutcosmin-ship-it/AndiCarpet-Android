package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;
public class BrowserRulesTest {
    @Test public void bareAndSharedAddresses(){
        assertEquals("https://facebook.com/reel/123",UrlInput.normalize("facebook.com/reel/123"));
        assertEquals("https://example.com",UrlInput.normalize("example.com"));
        assertEquals("https://www.example.com/a?x=1",UrlInput.normalize("http://www.example.com/a?x=1"));
        assertEquals("https://example.com/video",UrlInput.normalize("Watch https://example.com/video"));
        assertEquals("https://example.com:8443/path",UrlInput.normalize("example.com:8443/path"));
        assertNull(UrlInput.normalize("javascript:alert(1)"));
        assertNull(UrlInput.normalize("a b"));
        assertNull(UrlInput.normalize("https://example.com@evil.com"));
        assertNull(UrlInput.normalize("file:///etc/password"));
    }
    @Test public void adFiltering(){
        assertTrue(AdBlockRules.blocks("pagead2.googlesyndication.com",true,false));
        assertTrue(AdBlockRules.blocks("DOUBLECLICK.NET.",true,false));
        assertFalse(AdBlockRules.blocks("notdoubleclick.net",true,false));
        assertFalse(AdBlockRules.blocks("doubleclick.net.example.com",true,false));
        assertFalse(AdBlockRules.blocks("doubleclick.net",false,false));
        assertFalse(AdBlockRules.blocks("doubleclick.net",true,true));
        assertFalse(AdBlockRules.blocks("video.example.com",true,false));
        assertFalse(AdBlockRules.blocks("www.youtube.com",true,false));
        assertFalse(AdBlockRules.blocks("rr1.googlevideo.com",true,false));
    }
}
