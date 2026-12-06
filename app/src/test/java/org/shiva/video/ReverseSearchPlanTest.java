package org.shiva.video;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import org.json.JSONObject;

public class ReverseSearchPlanTest {
    @Test public void allConfiguredProvidersBothOrientations(){
        List<ReverseSearchPlan.Step> list=ReverseSearchPlan.all();
        assertEquals(4,list.size());Set<String> seen=new HashSet<>();
        for(ReverseSearchPlan.Step step:list)assertTrue(seen.add(step.label()));
        for(ReverseSearchPlan.Engine e:ReverseSearchPlan.Engine.values()){
            assertTrue(seen.contains(e.label+" · Originală"));assertTrue(seen.contains(e.label+" · Oglindită"));
        }
    }
    @Test public void resultIsPublicHttpsNotSearchEngineOrLocalPage(){
        assertEquals("https://example.org/a%2Fb?x=1",ReverseSearchPlan.publicLink("https://example.org/a%2Fb?x=1#test"));
        assertNull(ReverseSearchPlan.publicLink("http://www.example.org/"));
        assertNull(ReverseSearchPlan.publicLink("https://evil@www.example.org/"));
        assertNull(ReverseSearchPlan.publicLink("https://www.example.org:444/"));
        assertNull(ReverseSearchPlan.publicLink("https://www.bing.com/images/search?q=x"));
        assertNull(ReverseSearchPlan.publicLink("https://127.0.0.1/"));
        assertNull(ReverseSearchPlan.publicLink("content://org.shiva.video/"));
        assertEquals(ReverseSearchPlan.resultKey("https://EXAMPLE.org/a"),ReverseSearchPlan.resultKey("https://example.org/a"));
    }
    @Test public void scalePreservesOrientationAndAvoidsUpsize(){
        assertArrayEquals(new int[]{2560,1280},ReverseSearchPlan.fit(6000,3000,2560));
        assertArrayEquals(new int[]{1280,2560},ReverseSearchPlan.fit(3000,6000,2560));
        assertArrayEquals(new int[]{120,80},ReverseSearchPlan.fit(120,80,2560));
        assertArrayEquals(new int[]{2560,1},ReverseSearchPlan.fit(100000,1,2560));
    }
    @Test public void googleExactResultsOnly()throws Exception{
        JSONObject j=new JSONObject("{\"search_metadata\":{\"status\":\"Success\"},\"exact_matches\":[{\"link\":\"https://example.org/photo\",\"title\":\"Original\"},{\"link\":\"https://www.google.com/search\"}],\"visual_matches\":[{\"link\":\"https://example.org/similar\"}]}");
        List<ReverseSearchApi.Match> matches=ReverseSearchApi.parse(ReverseSearchPlan.Engine.GOOGLE,j);
        assertEquals(1,matches.size());assertEquals("https://example.org/photo",matches.get(0).url);
    }
    @Test public void bingUsesActualSourceNotNavigation()throws Exception{
        JSONObject j=new JSONObject("{\"search_metadata\":{\"status\":\"Success\"},\"pages_with_this_image\":[{\"title\":\"Page\",\"source\":\"https://example.org/photo\",\"link\":\"https://www.bing.com/images/search\"}]}");
        assertEquals("https://example.org/photo",ReverseSearchApi.parse(ReverseSearchPlan.Engine.BING,j).get(0).url);
    }
    @Test(expected=ReverseSearchApi.Failure.class) public void providerFailureIsNotEmptyResults()throws Exception{
        ReverseSearchApi.parse(ReverseSearchPlan.Engine.GOOGLE,new JSONObject("{\"error\":\"bad key\"}"));
    }
    @Test public void successfulEmptySearch()throws Exception{
        assertTrue(ReverseSearchApi.parse(ReverseSearchPlan.Engine.GOOGLE,new JSONObject("{\"search_metadata\":{\"status\":\"Success\"},\"exact_matches\":[]}")).isEmpty());
    }
    @Test public void successfulSearchWithNoResultsMessage()throws Exception{
        for(ReverseSearchPlan.Engine e:ReverseSearchPlan.Engine.values()){
            JSONObject j=new JSONObject().put("search_metadata",new JSONObject().put("status","Success"))
                .put("error","The search engine hasn't returned any results for this query.");
            assertTrue(ReverseSearchApi.parse(e,j).isEmpty());
        }
    }
    @Test public void failedSearchIsNotAnEmptyMatchSet()throws Exception{
        JSONObject j=new JSONObject().put("search_metadata",new JSONObject().put("status","Error"))
                .put("error","Please try again later");
        try{
            ReverseSearchApi.parse(ReverseSearchPlan.Engine.BING,j);
            fail("Expected provider failure");
        }catch(ReverseSearchApi.Failure e){assertEquals(ReverseSearchApi.Reason.PROVIDER,e.reason);}
    }
    @Test public void accountShowsOnlyQuota()throws Exception{
        JSONObject j=new JSONObject().put("account_status","Active").put("total_searches_left",4)
            .put("api_key","secret-key").put("email","private@example.org");
        ReverseSearchApi.Account account=ReverseSearchApi.parseAccount(j);
        assertEquals(4,account.remaining);
        assertFalse(account.label().contains("secret-key"));
        assertFalse(account.label().contains("private@example.org"));
    }
    @Test public void exhaustedAccountReportsZero()throws Exception{
        assertEquals(0,ReverseSearchApi.parseAccount(new JSONObject().put("account_status","Active")
            .put("total_searches_left",0)).remaining);
    }
    @Test public void errorsClassifiedWithoutLeakingProviderBody(){
        ReverseSearchApi.Failure auth=ReverseSearchApi.failure(ReverseSearchApi.Stage.ACCOUNT,401,"Invalid API key: confidential-token");
        assertEquals(ReverseSearchApi.Reason.KEY,auth.reason);
        assertTrue(auth.stopSearches());
        assertFalse(auth.getMessage().contains("confidential-token"));
        assertEquals(ReverseSearchApi.Reason.QUOTA,ReverseSearchApi.failure(ReverseSearchApi.Stage.SEARCH,429,"").reason);
        assertEquals(ReverseSearchApi.Reason.IMAGE,ReverseSearchApi.failure(ReverseSearchApi.Stage.UPLOAD,400,"Invalid image format").reason);
        assertEquals(ReverseSearchApi.Reason.IMAGE_ID,ReverseSearchApi.failure(ReverseSearchApi.Stage.SEARCH,400,"Invalid image_id").reason);
    }
    @Test(expected=ReverseSearchApi.Failure.class) public void inactiveAccountDoesNotPass()throws Exception{
        ReverseSearchApi.parseAccount(new JSONObject().put("account_status","Inactive"));
    }
}
