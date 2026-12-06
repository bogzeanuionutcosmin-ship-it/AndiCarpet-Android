package org.shiva.video;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class YouTubeFormatsTest {
    private static final String ID="AbCdEf_1234";
    private static JSONObject track(String id,String ext,String v,String a,int w,int h,int fps,double rate)throws Exception{
        return new JSONObject().put("format_id",id).put("ext",ext).put("vcodec",v).put("acodec",a)
            .put("width",w).put("height",h).put("fps",fps).put("tbr",rate)
            .put("url","https://rr1.googlevideo.com/videoplayback").put("protocol","https").put("has_drm",false);
    }
    private static JSONObject info(JSONObject... formats)throws Exception{
        return new JSONObject().put("id",ID).put("extractor_key","Youtube").put("title","Public sample")
            .put("availability","public").put("age_limit",0).put("is_live",false).put("formats",new JSONArray(Arrays.asList(formats)));
    }
    @Test public void acceptsOnlySingleOfficialVideoLinks(){
        assertEquals(ID,YouTubeFormats.videoId("https://m.youtube.com/watch?v="+ID+"&t=22&list=PLabc"));
        assertEquals(ID,YouTubeFormats.videoId("https://youtu.be/"+ID+"?si=abc"));
        assertEquals(ID,YouTubeFormats.videoId("https://www.youtube.com/shorts/"+ID));
        assertNull(YouTubeFormats.videoId("https://youtube.com.evil.example/watch?v="+ID));
        assertNull(YouTubeFormats.videoId("https://www.youtube.com/playlist?list="+ID));
        assertNull(YouTubeFormats.videoId("https://user@youtube.com/watch?v="+ID));
        assertNull(YouTubeFormats.videoId("https://youtube.com/watch?v="+ID+"&v=abcdefghijk"));
        assertNull(YouTubeFormats.videoId("http://youtube.com/watch?v="+ID));
    }
    @Test public void picksRealQualityWithAudioAndMaximumFirst()throws Exception{
        JSONObject meta=info(track("18","mp4","avc1.42001e","mp4a.40.2",640,360,30,600),
            track("137","mp4","avc1.640028","none",1920,1080,30,4000),
            track("140","m4a","none","mp4a.40.2",0,0,0,128),
            track("251","webm","none","opus",0,0,0,160),
            track("313","webm","vp9","none",3840,2160,30,18000),
            track("secret","mp4","avc1","none",7680,4320,30,90000).put("has_drm",true),
            track("wrong","mp4","avc1","none",7680,4320,30,90000).put("url","https://other.example/video"),
            track("manifest","mp4","avc1","none",7680,4320,30,90000).put("protocol","m3u8"));
        List<YouTubeFormats.Choice> choices=YouTubeFormats.parse(ID,meta,35);
        assertEquals(3,choices.size());
        assertEquals(2160,choices.get(0).video.height);assertEquals("251",choices.get(0).audio.id);
        assertEquals(1080,choices.get(1).video.height);assertEquals("140",choices.get(1).audio.id);
        assertNull(choices.get(2).audio);
        assertTrue(choices.get(1).video.selector().contains("[ext=mp4]"));
    }
    @Test public void olderAndroidDoesNotAdvertiseUnsupportedAv1Mux()throws Exception{
        JSONObject meta=info(track("399","mp4","av01.0.08M.08","none",1920,1080,30,3000),
            track("140","m4a","none","mp4a.40.2",0,0,0,128),
            track("18","mp4","avc1","mp4a.40.2",640,360,30,300));
        assertEquals(360,YouTubeFormats.parse(ID,meta,29).get(0).video.height);
        assertEquals(1080,YouTubeFormats.parse(ID,meta,34).get(0).video.height);
    }
    @Test(expected=YouTubeFormats.Failure.class) public void rejectsPrivate()throws Exception{
        YouTubeFormats.parse(ID,info().put("availability","private"),35);
    }
    @Test(expected=YouTubeFormats.Failure.class) public void rejectsAgeGate()throws Exception{
        YouTubeFormats.parse(ID,info().put("age_limit",18),35);
    }
    @Test(expected=YouTubeFormats.Failure.class) public void rejectsLive()throws Exception{
        YouTubeFormats.parse(ID,info().put("is_live",true),35);
    }
    @Test(expected=YouTubeFormats.Failure.class) public void rejectsVideoOnlyWhenNoAudio()throws Exception{
        YouTubeFormats.parse(ID,info(track("137","mp4","avc1","none",1920,1080,30,3000)),35);
    }
    @Test(expected=YouTubeFormats.Failure.class) public void rejectsMismatchedMetadata()throws Exception{
        YouTubeFormats.parse(ID,info().put("id","abcdefghijk"),35);
    }
}
