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
    @Test public void cropUsesDisplayedImageFractionsAndClampsEdges(){
        assertArrayEquals(new int[]{10,5,20,10},ReverseSearchPlan.cropBounds(40,20,.25f,.25f,.75f,.75f));
        assertArrayEquals(new int[]{0,0,40,20},ReverseSearchPlan.cropBounds(40,20,-.5f,-.5f,1.5f,1.5f));
        assertThrows(IllegalArgumentException.class,()->ReverseSearchPlan.cropBounds(40,20,.5f,.5f,.5f,.9f));
        assertThrows(IllegalArgumentException.class,()->ReverseSearchPlan.cropBounds(40,20,.5f,1.1f,.8f,1.5f));
        assertThrows(IllegalArgumentException.class,()->ReverseSearchPlan.cropBounds(40,20,Float.NaN,0,1,1));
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
    private JSONObject freeAccount(long plan,long total,long hourlyLimit,long hourlyUsed)throws Exception{
        return new JSONObject().put("account_status","Active").put("plan_id","free").put("plan_name","Free Plan")
            .put("plan_monthly_price",0).put("plan_searches_left",plan).put("total_searches_left",total)
            .put("account_rate_limit_per_hour",hourlyLimit).put("this_hour_searches",hourlyUsed);
    }
    @Test public void accountShowsOnlyQuota()throws Exception{
        JSONObject j=freeAccount(4,4,50,5)
            .put("api_key","secret-key").put("account_email","private@example.org");
        ReverseSearchApi.Account account=ReverseSearchApi.parseAccount(j);
        assertEquals(4,account.remaining);
        assertEquals(45,account.hourly);
        assertFalse(account.label().contains("secret-key"));
        assertFalse(account.label().contains("private@example.org"));
    }
    @Test public void exhaustedAccountIgnoresExtraCredits()throws Exception{
        ReverseSearchApi.Account account=ReverseSearchApi.parseAccount(freeAccount(0,100,50,2).put("extra_credits",100));
        assertEquals(0,account.remaining);
        assertTrue(account.blocked.contains("lunară"));
    }
    @Test public void hourlyLimitBlocksEvenWithMonthlyQuota()throws Exception{
        ReverseSearchApi.Account account=ReverseSearchApi.parseAccount(freeAccount(244,244,50,50));
        assertEquals(0,account.remaining);
        assertTrue(account.blocked.contains("orară"));
    }
    @Test public void sharedBudgetReservesBeforeEveryAttempt()throws Exception{
        ReverseSearchApi.Budget budget=new ReverseSearchApi.Budget(ReverseSearchApi.parseAccount(freeAccount(244,244,50,48)));
        assertEquals(2,budget.remaining());
        assertTrue(budget.reserve()); // even a failed request consumes a local reservation
        budget.tighten(ReverseSearchApi.parseAccount(freeAccount(244,244,50,48)));
        assertTrue(budget.reserve());
        assertFalse(budget.reserve());assertFalse(budget.available());
    }
    @Test public void newAccountCheckCanStopBatchEarlier()throws Exception{
        ReverseSearchApi.Budget budget=new ReverseSearchApi.Budget(ReverseSearchApi.parseAccount(freeAccount(4,4,50,45)));
        assertTrue(budget.reserve());
        budget.tighten(ReverseSearchApi.parseAccount(freeAccount(1,1,50,46)));
        assertTrue(budget.reserve());assertFalse(budget.reserve());
    }
    @Test public void unknownQuotaFailsClosed()throws Exception{
        JSONObject j=freeAccount(244,244,50,5);j.remove("this_hour_searches");
        ReverseSearchApi.Account account=ReverseSearchApi.parseAccount(j);
        assertEquals(0,account.remaining);
        assertFalse(account.blocked.isEmpty());
    }
    @Test public void paidPlanNotAutomaticallyUsed()throws Exception{
        JSONObject j=freeAccount(1000,1000,200,5).put("plan_id","starter").put("plan_monthly_price",25);
        assertEquals(0,ReverseSearchApi.parseAccount(j).remaining);
    }
    @Test public void zeroTotalAlsoBlocks()throws Exception{
        assertEquals(0,ReverseSearchApi.parseAccount(freeAccount(30,0,50,2)).remaining);
    }
    @Test public void pauseExpiresAndHandlesClockChanges(){
        long hour=SearchQuotaPause.HOUR_MS;
        assertEquals(hour,SearchQuotaPause.remainingMillis(1000,1000+hour));
        assertEquals(1,SearchQuotaPause.remainingMillis(999,1000));
        assertEquals(0,SearchQuotaPause.remainingMillis(1000,1000));
        assertEquals(0,SearchQuotaPause.remainingMillis(1000,999));
        assertEquals(hour,SearchQuotaPause.remainingMillis(0,hour+10000));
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
