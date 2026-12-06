package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;
public class MediaObservationTest {
    @Test public void actualPlayerIsNotReportedAsMissing(){
        assertTrue(MediaObservation.emptyLabel(true,false).contains("Video detectat"));
        assertTrue(MediaObservation.emptyLabel(false,true).contains("Video detectat"));
        assertEquals("Niciun video detectat",MediaObservation.emptyLabel(false,false));
        assertTrue(MediaObservation.status(true,false,true,720).contains("720p redare"));
    }
    @Test public void youtubeHostsExact(){
        assertTrue(MediaObservation.youtube("https://m.youtube.com/watch?v=12"));
        assertTrue(MediaObservation.youtube("https://youtu.be/12"));
        assertFalse(MediaObservation.youtube("https://youtube.com.example.org/"));
        assertFalse(MediaObservation.youtube("https://example.org/youtube.com"));
    }
}
