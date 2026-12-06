package org.shiva.video;

import android.app.Dialog;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.GridView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

/** Exercises actual SHIVA Activity, views, and registered WebView callbacks on Android.
 * All test destinations are synthetic. No external OAuth flows or accounts are used. */
@RunWith(AndroidJUnit4.class)
public final class BrowserRuntimeTest {
    private static final String FIXTURE = "https://shiva-runtime.invalid";
    private static final String LINK = FIXTURE + "/watch";
    private static final String COOKIE = "shiva_runtime=fixture";
    private static final String FIRST = "Runtime first";
    private static final String SECOND = "Runtime second";
    private static final String LAST = "Runtime beyond old limit";
    private static final int MANY_TABS = 69;

    private static <T> T field(MainActivity activity, String name, Class<T> type) {
        try {
            Field f=MainActivity.class.getDeclaredField(name);
            f.setAccessible(true);
            return type.cast(f.get(activity));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name,e);
        }
    }

    private static BrowserSession session(MainActivity a) {
        return field(a,"browserSession",BrowserSession.class);
    }
    private static WebView web(MainActivity a) {
        return field(a,"web",WebView.class);
    }
    private static int tabCount(MainActivity a) {
        return Integer.parseInt(field(a,"tabOverview",Button.class).getText().toString());
    }
    private static View find(View view,String description) {
        if(description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View found=find(group.getChildAt(i),description);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private static void click(View root,String description){
        View view=find(root,description);
        assertNotNull(description,view);
        assertTrue("Click: "+description,view.performClick());
    }

    private static BrowserSession.Page addLink(MainActivity a,String url){
        // Call the same Activity path used by history, bookmarks and long-press links.
        try{
            Method method=MainActivity.class.getDeclaredMethod("newTab",String.class);
            method.setAccessible(true);
            return (BrowserSession.Page)method.invoke(a,url);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }

    private static WebView popup(WebView opener,boolean gesture){
        WebView.WebViewTransport transport=opener.new WebViewTransport();
        Handler sink=new Handler(Looper.getMainLooper(),message->true);
        Message message=sink.obtainMessage(1,transport);
        boolean accepted=opener.getWebChromeClient().onCreateWindow(opener,false,gesture,message);
        assertEquals(gesture,accepted);
        return transport.getWebView();
    }

    private static WebResourceRequest request(String url){
        return new WebResourceRequest(){
            @Override public Uri getUrl(){return Uri.parse(url);}
            @Override public boolean isForMainFrame(){return true;}
            @Override public boolean isRedirect(){return false;}
            @Override public boolean hasGesture(){return true;}
            @Override public String getMethod(){return "GET";}
            @Override public Map<String,String> getRequestHeaders(){return Collections.emptyMap();}
        };
    }

    /** CI clears only the debug application's data before this test. */
    @Test public void testTabLifecycleAndCookiePersistence() throws Exception {
        CountDownLatch cookieReady=new CountDownLatch(1);
        AtomicBoolean cookieSet=new AtomicBoolean();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                BrowserSession s=session(a);
                BrowserSession.Page first=s.selected();
                assertEquals(1,tabCount(a));
                assertTrue(s.rename(first,FIRST));
                WebView original=web(a);
                View root=a.getWindow().getDecorView();
                click(root,"Deschide tab nou");
                BrowserSession.Page second=s.pages().get(1);
                assertTrue(s.rename(second,SECOND));
                assertEquals(2,tabCount(a));
                assertSame(first,s.selected());
                assertSame(original,web(a));
                assertEquals(View.VISIBLE,original.getVisibility());

                BrowserSession.Page link=addLink(a,LINK);
                assertNotNull(link);
                assertSame(first,s.selected());
                assertSame(original,web(a));
                assertEquals(3,tabCount(a));
                assertFalse("Background link must not start a WebView",
                    field(a,"runtimes",Map.class).containsKey(link));

                assertNull(popup(original,false));
                assertEquals(3,tabCount(a));
                WebView child=popup(original,true);
                assertNotNull(child);
                assertNotSame(original,child);
                assertEquals(View.GONE,child.getVisibility());
                assertSame(first,s.selected());
                assertSame(original,web(a));
                assertEquals(4,tabCount(a));

                // Explicitly blocked advertising destination closes only the child.
                assertTrue(child.getWebViewClient().shouldOverrideUrlLoading(child,
                    request("https://doubleclick.net/banner")));
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a->{
                BrowserSession s=session(a);
                assertEquals(3,tabCount(a));
                assertEquals(FIRST,s.selected().label());
                field(a,"tabOverview",Button.class).performClick();
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a->{
                BrowserSession s=session(a);
                Dialog grid=field(a,"tabDialog",Dialog.class);
                click(grid.getWindow().getDecorView(),"Deschide tab "+SECOND);
                assertEquals(SECOND,s.selected().label());
                assertEquals(View.VISIBLE,web(a).getVisibility());
                assertEquals(3,tabCount(a));
                CookieManager.getInstance().setCookie(FIXTURE,
                    COOKIE+"; Path=/; Max-Age=3600; Secure; HttpOnly; SameSite=Lax",
                    success->{cookieSet.set(Boolean.TRUE.equals(success));cookieReady.countDown();});
            });
            assertTrue("Synthetic cookie callback",cookieReady.await(20,TimeUnit.SECONDS));
            assertTrue("Synthetic cookie accepted",cookieSet.get());
            CookieManager.getInstance().flush();
            scenario.onActivity(a->{
                assertTrue(CookieManager.getInstance().getCookie(FIXTURE).contains(COOKIE));
                BrowserSession s=session(a);
                BrowserSession.Page selected=s.selected();
                WebView original=web(a);
                // Seed many inactive metadata entries, then exercise the actual plus,
                // background link and gesture-popup paths beyond the former limit.
                for(int i=0;i<64;i++){
                    BrowserSession.Page page=s.add("");
                    assertNotNull(page);assertTrue(s.rename(page,"Saved tab "+i));
                }
                click(a.getWindow().getDecorView(),"Deschide tab nou");
                BrowserSession.Page late=s.pages().get(67);
                assertTrue(s.rename(late,LAST));
                BrowserSession.Page link=addLink(a,FIXTURE+"/late-link");
                assertNotNull(link);
                assertEquals(MANY_TABS,tabCount(a));
                assertSame(selected,s.selected());assertSame(original,web(a));
                assertFalse(field(a,"runtimes",Map.class).containsKey(link));
                WebView popup=popup(original,true);
                assertNotNull(popup);assertEquals(MANY_TABS+1,tabCount(a));
                assertEquals(View.GONE,popup.getVisibility());
                popup.getWebChromeClient().onCloseWindow(popup);
                assertEquals(MANY_TABS,tabCount(a));assertSame(selected,s.selected());
                field(a,"tabOverview",Button.class).performClick();
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a->{
                GridView grid=field(a,"tabGrid",GridView.class);
                assertEquals(MANY_TABS,grid.getAdapter().getCount());
                assertTrue("Overview must not inflate all saved tab cards",grid.getChildCount()<MANY_TABS);
                grid.setSelection(67);
                grid.smoothScrollToPosition(67);
            });
            // Wait for the virtualized grid to attach the late-position card.
            AtomicBoolean lateVisible=new AtomicBoolean();
            long until=android.os.SystemClock.elapsedRealtime()+15000;
            while(!lateVisible.get()&&android.os.SystemClock.elapsedRealtime()<until){
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a->{
                    GridView grid=field(a,"tabGrid",GridView.class);
                    lateVisible.set(grid.getFirstVisiblePosition()<=67&&grid.getLastVisiblePosition()>=67
                        &&find(grid,"Deschide tab "+LAST)!=null);
                });
                if(!lateVisible.get())Thread.sleep(100);
            }
            assertTrue("Late tab can be reached in the overview",lateVisible.get());
            scenario.onActivity(a->{
                Dialog grid=field(a,"tabDialog",Dialog.class);
                click(grid.getWindow().getDecorView(),"Deschide tab "+LAST);
                assertEquals(LAST,session(a).selected().label());
                assertEquals(MANY_TABS,tabCount(a));
                assertEquals(View.VISIBLE,web(a).getVisibility());
            });
        }
    }

    /** Separate instrumentation process, same debug app storage; no credentials involved. */
    @Test public void testRestoredAfterProcessRestart(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                BrowserSession s=session(a);
                assertEquals(MANY_TABS,tabCount(a));
                assertEquals(FIRST,s.pages().get(0).label());
                assertEquals(SECOND,s.pages().get(1).label());
                assertEquals(LAST,s.selected().label());
                assertSame(s.pages().get(67),s.selected());
                assertEquals(LINK,s.pages().get(2).url);
                assertEquals(FIXTURE+"/late-link",s.pages().get(68).url);
                assertFalse(field(a,"runtimes",Map.class).containsKey(s.pages().get(2)));
                assertEquals(1,field(a,"runtimes",Map.class).size());
                String cookie=CookieManager.getInstance().getCookie(FIXTURE);
                assertNotNull(cookie);
                assertTrue(cookie.contains(COOKIE));
            });
        }
    }
}
