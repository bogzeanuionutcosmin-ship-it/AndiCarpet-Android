package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class MediaDiagnosticsTest {
    @Test public void choosesLargestValidExposedImage(){
        ImageSource.Candidate low=new ImageSource.Candidate("https://example.com/thumb.jpg",10160,"variante");
        ImageSource.Candidate hi=new ImageSource.Candidate("https://example.com/full.jpg",14000,"variante");
        ImageSource.Candidate bad=new ImageSource.Candidate("javascript:alert(1)",999999999,"original");
        assertEquals(hi,ImageSource.best(Arrays.asList(low,hi,bad)));
        assertFalse(ImageSource.valid("https://example.com@evil.com/img.jpg"));
        assertTrue(ImageSource.valid("https://example.com/full.jpg?x=1"));
    }
    @Test public void reportsActualReason(){
        assertTrue(DownloadError.describe(403).contains("403"));
        assertTrue(DownloadError.describe(1006).contains("spațiu"));
        assertTrue(DownloadError.suggestion(401).contains("sesiune"));
        assertTrue(DownloadError.describe(429).contains("429"));
    }
}
