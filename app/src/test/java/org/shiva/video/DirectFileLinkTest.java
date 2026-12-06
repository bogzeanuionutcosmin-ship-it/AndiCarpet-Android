package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;
public class DirectFileLinkTest {
    @Test public void addsDocumentedAttachmentFlagOnlyToExactOfficialFileApis(){
        String base="https://pixeldrain.com/api/file/2bfsGYZn";
        assertEquals(base+"?download",DirectFileLink.downloadUrl(base));
        assertEquals(base+"?download",DirectFileLink.downloadUrl(base+"?download"));
        assertEquals(base+"?download#fragment",DirectFileLink.downloadUrl(base+"#fragment"));
        assertEquals(base+"?signed=a%2Bb",DirectFileLink.downloadUrl(base+"?signed=a%2Bb"));
        assertEquals("https://pixeldrain.net/api/file/Ab12Cd34?download",DirectFileLink.downloadUrl("https://pixeldrain.net/api/file/Ab12Cd34"));
        String[] unchanged={"https://cdn33.pixeldrain.eu.cc/api/file/2bfsGYZn","https://pixeldrain.com.evil.test/api/file/2bfsGYZn",
          "https://pixeldrain.com:8443/api/file/2bfsGYZn","https://pixeldrain.com/api/file/2bfsGYZn/info",
          "https://pixeldrain.com/u/2bfsGYZn","https://pixeldrain.com/api/file/2bfsGYZn,Ab12Cd34",""};
        for(String url:unchanged)assertEquals(url,DirectFileLink.downloadUrl(url));
    }
    @Test public void viewerUsesSameVerifiedDomainAndNeverReplaysTokens(){
        assertEquals("https://pixeldrain.com/u/2bfsGYZn",DirectFileLink.viewer("https://pixeldrain.com/api/file/2bfsGYZn?download"));
        assertNull(DirectFileLink.viewer("https://cdn33.pixeldrain.eu.cc/api/file/2bfsGYZn"));
        assertTrue(DirectFileLink.viewerNeeded(429));assertTrue(DirectFileLink.viewerNeeded(403));assertFalse(DirectFileLink.viewerNeeded(200));
    }
    @Test public void recognizesMediaAttachmentsButNotHtmlExecutablesOrManifests(){
        assertEquals("video/mp4",DirectFileLink.videoAttachmentMime("clip.mp4","application/octet-stream"));
        assertEquals("video/webm",DirectFileLink.videoAttachmentMime("clip.WEBM","video/webm; charset=binary"));
        assertNull(DirectFileLink.videoAttachmentMime("clip.mp4","text/html"));
        assertNull(DirectFileLink.videoAttachmentMime("clip.mp4","application/x-msdownload"));
        assertNull(DirectFileLink.videoAttachmentMime("setup.exe","application/octet-stream"));
        assertNull(DirectFileLink.videoAttachmentMime("clip.m3u8","video/mp4"));
    }
}
