package org.shiva.video;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class MediaSelectionTest {
    private static MediaSelection.Observation obs(String url,double area,boolean playing,boolean ad,double duration){
        return new MediaSelection.Observation(url,area,duration,3,1920,1080,3,playing,ad);
    }
    @Test public void visibleClipWinsAgainstHiddenHighResolutionAd(){
        MediaSelection.Observation main=obs("https://media.example/clip.mp4",65000,true,false,120);
        MediaSelection.Observation hidden=obs("https://other.example/advert.mp4",0,true,false,15);
        MediaSelection.Observation ad=obs("https://other.example/roll.mp4",80000,true,true,15);
        assertSame(main,MediaSelection.primary(Arrays.asList(hidden,ad,main)));
    }
    @Test public void activeAdHostCannotBeChosen(){
        assertNull(MediaSelection.primary(Collections.singletonList(obs("https://ad.doubleclick.net/roll.mp4",80000,true,false,15))));
        assertFalse(MediaSelection.advertising("https://notdoubleclick.net/video.mp4"));
    }
    @Test public void largestActualPlayerWinsSmallAutoplay(){
        MediaSelection.Observation main=obs("https://media.example/clip.mp4",100000,false,false,200);
        MediaSelection.Observation small=obs("https://other.example/tiny.mp4",5000,true,false,15);
        assertSame(main,MediaSelection.primary(Arrays.asList(small,main)));
    }
    @Test public void noFalseEvidenceFromBlobOrDifferentSignedUrl(){
        assertFalse(MediaSelection.matches("blob:https://example/a","https://cdn.example/a.mp4",null));
        assertFalse(MediaSelection.matches("https://cdn.example/a.mp4?t=1","https://cdn.example/a.mp4?t=2",null));
        assertTrue(MediaSelection.matches("https://cdn.example/a.mp4?t=1","https://cdn.example/a.mp4?t=1",null));
        assertTrue(MediaSelection.matches("https://cdn.example/master.m3u8","https://cdn.example/720.m3u8","https://cdn.example/master.m3u8"));
    }
    @Test public void advertisementsExcludeManifestChildren(){
        Set<String> ads=new HashSet<>(Arrays.asList("https://cdn.example/ad.m3u8"));
        assertTrue(MediaSelection.excluded("https://cdn.example/ad720.m3u8","https://cdn.example/ad.m3u8",ads));
        assertFalse(MediaSelection.excluded("https://cdn.example/movie.m3u8",null,ads));
    }
    @Test public void hlsDoesNotOfferUnrelatedNetworkOnlyMp4(){
        assertFalse(MediaSelection.selectable(false,false,true,false));
        assertTrue(MediaSelection.selectable(false,false,true,true));
        assertTrue(MediaSelection.selectable(true,true,true,false));
        assertFalse(MediaSelection.selectable(true,false,true,true));
        assertTrue(MediaSelection.selectable(false,false,false,false));
    }
    @Test public void highestQualityWinsRegardlessOfPlaybackOrBitrate(){
        assertTrue(MediaSelection.compareQuality(3840,2160,1,854,480,10000000)<0);
        assertTrue(MediaSelection.compareQuality(1920,1080,100,1920,1080,200)>0);
        assertTrue(MediaSelection.compareQuality(0,720,0,0,0,100000)<0);
        assertTrue(MediaSelection.compareQuality(0,0,100000,0,720,0)>0);
    }
    @Test public void exactManifestParentsOnly(){
        Set<String> groups=Collections.singleton("https://cdn.example/master.m3u8?token=1");
        assertTrue(MediaSelection.sameManifestGroup("https://cdn.example/master.m3u8?token=1",groups));
        assertFalse(MediaSelection.sameManifestGroup("https://cdn.example/master.m3u8?token=2",groups));
        assertFalse(MediaSelection.sameManifestGroup(null,groups));
    }
    @Test public void refererOmitsPageAndQuery(){
        assertEquals("https://example.com/",MediaSelection.origin("https://example.com/watch?private=token"));
        assertNull(MediaSelection.origin("https://someone@example.com/"));
        assertNull(MediaSelection.origin("http://example.com/"));
    }
}
