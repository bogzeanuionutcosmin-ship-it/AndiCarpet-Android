package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class BrowserPrivacyTest {
    @Test public void thirdPartyCookieAuthorizationIsExactHostOnly(){
        Set<String> hosts=new HashSet<>(Arrays.asList("example.org"));
        assertTrue(BrowserCookiePolicy.allowed(hosts,"https://EXAMPLE.org/site"));
        assertTrue(BrowserCookiePolicy.allowed(hosts,"https://example.org./site"));
        assertFalse(BrowserCookiePolicy.allowed(hosts,"https://sub.example.org/site"));
        assertFalse(BrowserCookiePolicy.allowed(hosts,"https://example.org.attacker.test/"));
        assertFalse(BrowserCookiePolicy.allowed(hosts,"http://example.org/"));
        assertFalse(BrowserCookiePolicy.allowed(hosts,"https://example.org@attacker.test/"));
    }
    @Test public void noThumbnailsForKnownSensitiveAddresses(){
        assertFalse(TabPreviewStore.previewable(""));
        assertFalse(TabPreviewStore.previewable("https://accounts.example.org/"));
        assertFalse(TabPreviewStore.previewable("https://example.org/login"));
        assertFalse(TabPreviewStore.previewable("https://example.org/sign-in/step"));
        assertFalse(TabPreviewStore.previewable("https://example.org/oauth2/callback"));
        assertFalse(TabPreviewStore.previewable("https://example.org/checkout"));
        assertFalse(TabPreviewStore.previewable("https://example.org/path?code=secret"));
        assertFalse(TabPreviewStore.previewable("https://example.org/path#access_token=secret"));
        assertTrue(TabPreviewStore.previewable("https://example.org/articles/video"));
    }
    @Test public void snapshotKeyBindsToTabAndPageWithoutRawUrl(){
        String tab="01234567-89ab-cdef-0123-456789abcdef";
        String a=TabPreviewStore.cacheKey(tab,"https://example.org/a");
        assertNotNull(a);
        assertTrue(a.matches("[a-f0-9-]{36}-[a-f0-9]{32}\\.jpg"));
        assertFalse(a.contains("example"));
        assertNotEquals(a,TabPreviewStore.cacheKey(tab,"https://example.org/b"));
        assertNotEquals(a,TabPreviewStore.cacheKey("11234567-89ab-cdef-0123-456789abcdef","https://example.org/a"));
        assertNull(TabPreviewStore.cacheKey("../x","https://example.org/a"));
        assertNull(TabPreviewStore.cacheKey(tab,"https://example.org/login"));
    }
}
