package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;

public class SmartLinkResolverTest {
    private static final String SOURCE = "https://cutty.io/example";
    private static final String SECOND = "https://loot-link.com/example";
    private static final String FINAL = "https://example.org/public/video.mp4";

    @Test public void detectsRealProviderHostsAndRejectsLookalikes() {
        assertEquals(SmartLinkResolver.Provider.CUTTY, SmartLinkResolver.Provider.detect(SOURCE));
        assertEquals(SmartLinkResolver.Provider.LOOTLABS, SmartLinkResolver.Provider.detect(SECOND));
        assertEquals(SmartLinkResolver.Provider.LINKVERTISE, SmartLinkResolver.Provider.detect("https://www.linkvertise.com/a"));
        assertNull(SmartLinkResolver.Provider.detect("https://cutty.io.evil.example/a"));
        assertNull(SmartLinkResolver.Provider.detect("https://cutty.io@evil.example/a"));
        assertNull(SmartLinkResolver.Provider.detect("https://cutty.io:444/a"));
        assertNull(SmartLinkResolver.Provider.detect("https://cutty.io/challenge"));
    }

    @Test public void tracksOnlyTheApprovedDestinationAndDoesNotSaveIntermediateProviders() {
        SmartLinkResolver resolver = new SmartLinkResolver();
        assertTrue(resolver.begin(SOURCE, SOURCE));
        resolver.redirected(SECOND);
        assertNull(resolver.finished(SOURCE));
        resolver.redirected(FINAL);
        assertEquals(FINAL, resolver.finished(FINAL));
        assertEquals(FINAL, resolver.destination(FINAL));
        assertNull(resolver.destination(SECOND));
        assertTrue(resolver.begin(SOURCE, SECOND));
        assertNull(resolver.finished(SECOND));
        assertNull(resolver.destination(FINAL));
    }

    @Test public void retriesTheInitialGetOnceAndInvalidatesStaleRetries() {
        SmartLinkResolver resolver = new SmartLinkResolver();
        assertTrue(resolver.begin(SOURCE, SOURCE));
        Object ticket = resolver.deferTransientFailure(SOURCE);
        assertNotNull(ticket);
        assertTrue(resolver.resolving());
        assertTrue(resolver.retry(ticket));
        assertNull(resolver.deferTransientFailure(SOURCE));
        assertFalse(resolver.retry(ticket));

        assertTrue(resolver.begin(SOURCE, SOURCE));
        resolver.redirected(SECOND);
        assertNull(resolver.deferTransientFailure(SECOND));
        assertTrue(resolver.begin(SOURCE, SOURCE));
        Object stale = resolver.deferTransientFailure(SOURCE);
        assertNotNull(stale);
        resolver.clear();
        assertFalse(resolver.retry(stale));
        assertFalse(resolver.resolving());
    }

    @Test public void failureOrUnsafeTargetCannotBecomeACompletedResolution() {
        SmartLinkResolver resolver = new SmartLinkResolver();
        assertFalse(resolver.begin(SOURCE, "https://doubleclick.net/banner"));
        assertFalse(resolver.begin(SOURCE, "https://127.0.0.1/"));
        assertTrue(resolver.begin(SOURCE, FINAL));
        resolver.failed(FINAL, "HTTP 403");
        assertEquals("HTTP 403", resolver.status(FINAL));
        assertNull(resolver.finished(FINAL));
        assertEquals(FINAL, SmartLinkResolver.historyUrl(FINAL));
        assertNull(SmartLinkResolver.historyUrl(FINAL + "?signature=secret"));
        assertNull(SmartLinkResolver.historyUrl(FINAL + "#session"));
    }
}
