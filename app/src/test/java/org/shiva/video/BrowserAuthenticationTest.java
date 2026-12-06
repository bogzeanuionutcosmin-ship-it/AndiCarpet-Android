package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;

public class BrowserAuthenticationTest {
    @Test public void exactGoogleProviderOnly(){
        assertTrue(BrowserAuthentication.externalRequired("https://accounts.google.com/o/oauth2/v2/auth"));
        assertTrue(BrowserAuthentication.externalRequired("https://ACCOUNTS.GOOGLE.COM./signin"));
        assertFalse(BrowserAuthentication.externalRequired("https://accounts.google.com.evil.example/login"));
        assertFalse(BrowserAuthentication.externalRequired("https://example.com/?return=accounts.google.com"));
        assertFalse(BrowserAuthentication.externalRequired("http://accounts.google.com/"));
    }
    @Test public void protectLoginAndVerificationRoutes(){
        assertTrue(BrowserAuthentication.sensitive("https://example.com/login.php"));
        assertTrue(BrowserAuthentication.sensitive("https://example.com/auth/captcha"));
        assertTrue(BrowserAuthentication.sensitive("https://login.microsoftonline.com/common/whatever"));
        assertTrue(BrowserAuthentication.sensitive("https://appleid.apple.com/auth/authorize"));
        assertFalse(BrowserAuthentication.sensitive("https://example.com/watch?next=login"));
        assertFalse(BrowserAuthentication.sensitive("https://example.com/login-guide"));
    }
    @Test public void handoffNeverReplaysGoogleAuthorizationRequest(){
        String target="https://accounts.google.com/o/oauth2/v2/auth?state=not-for-external";
        assertEquals("https://example.com/watch?v=123",BrowserAuthentication.handoff("https://example.com/watch?v=123",target));
        assertEquals("https://accounts.google.com/",BrowserAuthentication.handoff(target,target));
        assertEquals("https://accounts.google.com/",BrowserAuthentication.handoff("",target));
        assertNull(BrowserAuthentication.handoff("", "https://evil.example/"));
    }
}
