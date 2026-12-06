package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReleasePolicyTest {
    @Test public void stableOnly() {
        String tag = "shiva-personal-1008";
        assertTrue(ReleasePolicy.accepts(tag, ReleasePolicy.APK, ReleasePolicy.BASE+tag+"/"+ReleasePolicy.APK, 1007));
        assertFalse(ReleasePolicy.accepts(tag, ReleasePolicy.APK, ReleasePolicy.BASE+tag+"/"+ReleasePolicy.APK, 1008));
        assertEquals(-1, ReleasePolicy.version("shiva-9999"));
        assertEquals(-1, ReleasePolicy.version("v3.0.0"));
        assertFalse(ReleasePolicy.accepts(tag, ReleasePolicy.APK, "https://example.com/evil.apk", 1));
    }
}
