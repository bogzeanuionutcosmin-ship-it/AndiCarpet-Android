package org.shiva.video;

import android.app.Dialog;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;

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

    private static <T> T field(Object activity, String name, Class<T> type) {
        try {
            Field f=activity.getClass().getDeclaredField(name);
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

    private static void waitFor(String label,BooleanSupplier condition) throws Exception {
        long end=android.os.SystemClock.elapsedRealtime()+25000;
        do{if(condition.getAsBoolean())return;Thread.sleep(150);}while(android.os.SystemClock.elapsedRealtime()<end);
        fail(label);
    }
    private static String javascript(ActivityScenario<MainActivity> scenario,String script){
        CountDownLatch ready=new CountDownLatch(1);AtomicReference<String> result=new AtomicReference<>();
        scenario.onActivity(a->web(a).evaluateJavascript(script,value->{result.set(value);ready.countDown();}));
        try{assertTrue("JavaScript callback",ready.await(5,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
        return result.get();
    }
    private static int orientation(ActivityScenario<MainActivity> scenario){
        java.util.concurrent.atomic.AtomicInteger value=new java.util.concurrent.atomic.AtomicInteger();
        scenario.onActivity(a->value.set(a.getResources().getConfiguration().orientation));return value.get();
    }
    /** Real local HTML video, actual Activity configuration change, no external video or account. */
    @Test public void testRotationKeepsVideoAndPage() throws Exception {
        String base64;
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("rotation-fixture-base64.txt");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);base64=out.toString("UTF-8");
        }
        String html="<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>"
            +"<body style='margin:0'><video id='clip' controls muted playsinline style='width:320px;max-width:100%;height:180px' src='data:video/mp4;base64,"+base64+"'></video>"
            +"<script>window.rotationMarker=37;document.getElementById('clip').play().catch(e=>{window.playError=e.name;});</script></body>";
        AtomicReference<MainActivity> originalActivity=new AtomicReference<>();AtomicReference<WebView> originalWeb=new AtomicReference<>();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);});
            waitFor("Portrait before playback",()->orientation(scenario)==Configuration.ORIENTATION_PORTRAIT);
            scenario.onActivity(a->{originalActivity.set(a);originalWeb.set(web(a));
                // Only this disposable synthetic local fixture bypasses the autoplay prompt.
                web(a).getSettings().setMediaPlaybackRequiresUserGesture(false);
                // Approve the exact local synthetic document as a typed address would.
                // The normal navigation guard stays enabled; a bare loadData call is
                // rejected as unexpected navigation from the blank tab.
                String url=FIXTURE+"/rotation";
                field(field(a,"current",Object.class),"navigation",NavigationGuard.class).begin(url,true);
                web(a).loadDataWithBaseURL(url,html,"text/html","UTF-8",url);
            });
            try{
                waitFor("Fixture video playing",()->"true".equals(javascript(scenario,"!!(window.rotationMarker===37&&document.getElementById('clip')&&!document.getElementById('clip').paused&&document.getElementById('clip').currentTime>0.3)")));
            }catch(AssertionError failure){
                // Only synthetic fixture state, never page HTML, cookies or credentials.
                System.out.println("Rotation fixture diagnostic: "+javascript(scenario,"(()=>{const v=document.getElementById('clip');return {marker:window.rotationMarker||0,playError:window.playError||'',hasVideo:!!v,paused:v?.paused,ready:v?.readyState,time:v?.currentTime,error:v?.error?.code,mp4:v?.canPlayType('video/mp4')};})()"));
                throw failure;
            }
            javascript(scenario,"window.beforeRotationTime=document.getElementById('clip').currentTime");
            scenario.onActivity(a->a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            waitFor("Actual landscape orientation",()->orientation(scenario)==Configuration.ORIENTATION_LANDSCAPE);
            waitFor("Playing video fitted in landscape",()->"true".equals(javascript(scenario,"document.getElementById('clip').style.position==='fixed'&&window.rotationMarker===37")));
            scenario.onActivity(a->{assertSame(originalActivity.get(),a);assertSame(originalWeb.get(),web(a));
                assertEquals(View.GONE,field(a,"topBar",View.class).getVisibility());
                assertEquals(LandscapeVideo.Mode.VIDEO,field(a,"landscapeVideo",LandscapeVideo.class).mode());});
            assertEquals("true",javascript(scenario,"!document.getElementById('clip').paused&&document.getElementById('clip').currentTime>=window.beforeRotationTime"));
            scenario.onActivity(a->a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            waitFor("Return to portrait",()->orientation(scenario)==Configuration.ORIENTATION_PORTRAIT);
            waitFor("Original player style restored",()->"true".equals(javascript(scenario,"document.getElementById('clip').style.position===''&&document.getElementById('clip').style.width==='320px'&&window.rotationMarker===37")));
            scenario.onActivity(a->{assertSame(originalActivity.get(),a);assertSame(originalWeb.get(),web(a));assertEquals(View.VISIBLE,field(a,"topBar",View.class).getVisibility());});
            assertEquals("true",javascript(scenario,"!document.getElementById('clip').paused&&document.getElementById('clip').currentTime>=window.beforeRotationTime"));
            javascript(scenario,"document.getElementById('clip').pause()");
            scenario.onActivity(a->a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            waitFor("Landscape with paused video",()->orientation(scenario)==Configuration.ORIENTATION_LANDSCAPE);
            assertEquals("true",javascript(scenario,"document.getElementById('clip').paused&&document.getElementById('clip').style.position===''"));
            scenario.onActivity(a->{assertSame(originalActivity.get(),a);assertSame(originalWeb.get(),web(a));assertEquals(View.VISIBLE,field(a,"topBar",View.class).getVisibility());
                a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);});
            waitFor("Restore emulator orientation",()->orientation(scenario)==Configuration.ORIENTATION_PORTRAIT);
            // Also exercise the actual registered WebChromeClient custom-view lifecycle.
            AtomicReference<View> nativeView=new AtomicReference<>();AtomicBoolean nativeHidden=new AtomicBoolean();
            scenario.onActivity(a->{View overlay=new View(a);nativeView.set(overlay);
                web(a).getWebChromeClient().onShowCustomView(overlay,()->nativeHidden.set(true));
                assertSame(overlay,field(a,"customVideo",View.class));a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);});
            waitFor("Native custom view landscape",()->orientation(scenario)==Configuration.ORIENTATION_LANDSCAPE);
            scenario.onActivity(a->{assertSame(originalActivity.get(),a);assertSame(originalWeb.get(),web(a));
                assertSame(nativeView.get(),field(a,"customVideo",View.class));assertFalse(nativeHidden.get());a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);});
            waitFor("Native custom view exits in portrait",()->orientation(scenario)==Configuration.ORIENTATION_PORTRAIT&&nativeHidden.get());
            scenario.onActivity(a->{assertNull(field(a,"customVideo",View.class));assertEquals(View.VISIBLE,field(a,"topBar",View.class).getVisibility());assertSame(originalWeb.get(),web(a));});
        }
    }

    @Test public void testSmartLinkShowsPageChallenge() throws Exception {
        String url="https://cutty.io/shiva-ui-fixture";
        String html="<!doctype html><body><div class='g-recaptcha'>Synthetic challenge</div>"
            +"<div role='timer'>00:10</div><button>Get Link</button></body>";
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(activity->{
                activity.getSharedPreferences("browser_settings",0).edit().putBoolean(SmartLinkResolver.ENABLED,true).apply();
                Object tab=field(activity,"current",Object.class);
                field(tab,"navigation",NavigationGuard.class).begin(url,true);
                web(activity).loadDataWithBaseURL(url,html,"text/html","UTF-8",url);
            });
            waitFor("Smart Link fixture visible",()->"true".equals(javascript(scenario,
                "location.href==='https://cutty.io/shiva-ui-fixture' && !!document.querySelector('.g-recaptcha')")));
            showSmartLinkPanel(scenario);
            waitFor("Actual Smart Link dialog reports a CAPTCHA",()->visibleAndroidText("Finalizează verificarea CAPTCHA"));
            try(android.os.ParcelFileDescriptor ignored=
                    InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand("input keyevent 4")){}
            waitFor("Challenge dialog closed",()->!visibleAndroidText("Finalizează verificarea CAPTCHA"));
            javascript(scenario,"document.querySelector('.g-recaptcha').remove()");
            showSmartLinkPanel(scenario);
            waitFor("Smart Link reports the current countdown",()->visibleAndroidText("Timp afișat de pagină: 10 s."));
            javascript(scenario,"document.querySelector('[role=timer]').innerText='00:03'");
            waitFor("Smart Link refreshes the countdown in the open dialog",()->visibleAndroidText("Timp afișat de pagină: 3 s."));
            javascript(scenario,"document.querySelector('[role=timer]').innerText='00:00'");
            waitFor("Smart Link reports the next control after the timer",()->visibleAndroidText("Buton găsit pe pagină: get link."));
        }
    }

    private static void showSmartLinkPanel(ActivityScenario<MainActivity> scenario){
        scenario.onActivity(activity->{
            Object tab=field(activity,"current",Object.class);
            try{
                Method details=MainActivity.class.getDeclaredMethod("showSmartLink",tab.getClass());
                details.setAccessible(true);
                details.invoke(activity,tab);
            }catch(ReflectiveOperationException error){throw new AssertionError(error);}
        });
    }

    private static boolean visibleAndroidText(String text){
        android.view.accessibility.AccessibilityNodeInfo root=
            InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();
        return root!=null&&!root.findAccessibilityNodeInfosByText(text).isEmpty();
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

    @Test public void testReverseSearchCropMakesOriginalAndMirroredCopies() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.ContentResolver resolver=context.getContentResolver();
        android.content.ContentValues values=new android.content.ContentValues();
        values.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,"SHIVA-crop-fixture.png");
        values.put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/png");
        Uri source=resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
        assertNotNull(source);
        SearchImage full=null,cropped=null;
        try{
            android.graphics.Bitmap fixture=android.graphics.Bitmap.createBitmap(64,32,android.graphics.Bitmap.Config.ARGB_8888);
            try(java.io.OutputStream output=resolver.openOutputStream(source)){
                assertNotNull(output);
                for(int y=0;y<32;y++)for(int x=0;x<64;x++){
                    int gray=x<32?0:x<48?70:230;
                    fixture.setPixel(x,y,android.graphics.Color.rgb(gray,gray,gray));
                }
                assertTrue(fixture.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output));
            }finally{fixture.recycle();}
            full=SearchImage.prepare(context,source);
            cropped=full.crop(context,new android.graphics.RectF(.5f,0,1,1));
            assertEquals(32,cropped.width);
            assertEquals(32,cropped.height);
            assertEquals(64,full.width);
            android.graphics.Bitmap original=cropped.preview(ReverseSearchPlan.Variant.ORIGINAL);
            android.graphics.Bitmap mirror=cropped.preview(ReverseSearchPlan.Variant.MIRROR);
            try{
                assertNotNull(original);assertNotNull(mirror);
                assertTrue(android.graphics.Color.red(original.getPixel(4,16))<100);
                assertTrue(android.graphics.Color.red(original.getPixel(28,16))>200);
                assertTrue(android.graphics.Color.red(mirror.getPixel(4,16))>200);
                assertTrue(android.graphics.Color.red(mirror.getPixel(28,16))<100);
            }finally{
                if(original!=null)original.recycle();
                if(mirror!=null)mirror.recycle();
            }
            try(InputStream input=resolver.openInputStream(source)){
                assertNotNull(input);
                android.graphics.Bitmap unchanged=android.graphics.BitmapFactory.decodeStream(input);
                assertNotNull(unchanged);
                try{assertEquals(64,unchanged.getWidth());}finally{unchanged.recycle();}
            }
        }finally{
            if(cropped!=null)cropped.close();
            if(full!=null)full.close();
            resolver.delete(source,null,null);
        }
    }

    private static javax.net.ssl.SSLSocketFactory mediaFixtureTrust(android.os.Bundle arguments) throws Exception {
        byte[] der=android.util.Base64.decode(arguments.getString("shivaTlsCertificate"),android.util.Base64.DEFAULT);
        java.security.cert.Certificate leaf=java.security.cert.CertificateFactory.getInstance("X.509")
            .generateCertificate(new java.io.ByteArrayInputStream(der));
        java.security.KeyStore trust=java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());
        trust.load(null,null);
        trust.setCertificateEntry("disposable-media-fixture",leaf);
        javax.net.ssl.TrustManagerFactory managers=javax.net.ssl.TrustManagerFactory.getInstance(
            javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trust);
        javax.net.ssl.SSLContext tls=javax.net.ssl.SSLContext.getInstance("TLS");
        tls.init(null,managers.getTrustManagers(),null);
        return tls.getSocketFactory();
    }

    @Test public void testAuthorizedMp4RangeAndHlsDownload() throws Exception {
        android.os.Bundle arguments=InstrumentationRegistry.getArguments();
        javax.net.ssl.SSLSocketFactory before=javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory();
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        StreamDownloads streams=StreamDownloads.get(context);
        String origin="https://127.0.0.1:18082";
        String mp4=origin+"/fixture.mp4", hls=origin+"/fixture.m3u8";
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            // Instrumentation trusts only the disposable loopback certificate for this test.
            // Hostname verification still runs, and the previous trust setup is restored.
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(mediaFixtureTrust(arguments));
            CountDownLatch cookieReady=new CountDownLatch(1);
            AtomicBoolean cookieSet=new AtomicBoolean();
            scenario.onActivity(activity->CookieManager.getInstance().setCookie(origin,
                "shiva_media=authorized; Secure; HttpOnly; Path=/",result->{
                    cookieSet.set(Boolean.TRUE.equals(result));
                    cookieReady.countDown();
                }));
            assertTrue("Fixture session cookie",cookieReady.await(10,TimeUnit.SECONDS)&&cookieSet.get());
            String manifest="#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=480x270\nfixture.m3u8\n";
            StreamManifest.Variant variant=StreamManifest.hls(hls,manifest).get(0);
            scenario.onActivity(activity->{
                assertTrue(streams.enqueueDirect(mp4,"SHIVA Android fixture",origin,
                    "SHIVA authorized MP4 fixture","video/mp4",false,"media-fixture","mp4",origin));
                assertTrue(streams.enqueue(variant,"SHIVA Android fixture",origin,false,"media-fixture","hls",origin));
            });
            StreamDownloads.Job direct=streams.snapshot().stream().filter(j->"SHIVA authorized MP4 fixture".equals(j.title))
                .findFirst().orElseThrow(AssertionError::new);
            StreamDownloads.Job segmented=streams.snapshot().stream().filter(j->j.title.startsWith("HLS · 270p"))
                .findFirst().orElseThrow(AssertionError::new);
            waitFor("MP4 and HLS transfers settle",()->!direct.active()&&!segmented.active());
            verifyStoredMedia(context,direct,arguments.getString("shivaMp4Sha"));
            verifyStoredMedia(context,segmented,arguments.getString("shivaHlsSha"));
        }finally{
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(before);
        }
    }

    private static final String RESTART_ORIGIN="https://127.0.0.1:18082";
    private static final String RESTART_MEDIA=RESTART_ORIGIN+"/restart.mp4";
    private static final String RESTART_TITLE="SHIVA Android restart fixture";
    private static final String PAUSED_TITLE="SHIVA Android pause fixture";

    @Test public void testSeedPartialForProcessRestart() throws Exception {
        android.os.Bundle arguments=InstrumentationRegistry.getArguments();
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        StreamDownloads streams=StreamDownloads.get(context);
        javax.net.ssl.SSLSocketFactory before=javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory();
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(mediaFixtureTrust(arguments));
            CountDownLatch stored=new CountDownLatch(1);
            AtomicBoolean accepted=new AtomicBoolean();
            scenario.onActivity(activity->CookieManager.getInstance().setCookie(RESTART_ORIGIN,
                "shiva_media=authorized; Secure; HttpOnly; Path=/; Max-Age=3600",result->{
                    accepted.set(Boolean.TRUE.equals(result));
                    stored.countDown();
                }));
            assertTrue(stored.await(10,TimeUnit.SECONDS)&&accepted.get());
            CookieManager.getInstance().flush();
            scenario.onActivity(activity->{
                assertTrue(streams.enqueueDirect(RESTART_MEDIA,"SHIVA Android fixture",RESTART_ORIGIN,
                    RESTART_TITLE,"video/mp4",false,"restart-fixture","restart",RESTART_ORIGIN));
                assertTrue(streams.enqueueDirect(RESTART_ORIGIN+"/pause.mp4","SHIVA Android fixture",RESTART_ORIGIN,
                    PAUSED_TITLE,"video/mp4",false,"restart-fixture","pause",RESTART_ORIGIN));
            });
            for(String title:new String[]{RESTART_TITLE,PAUSED_TITLE}){
                StreamDownloads.Job job=streams.snapshot().stream().filter(j->title.equals(j.title))
                    .findFirst().orElseThrow(AssertionError::new);
                java.io.File directory=new java.io.File(new java.io.File(context.getCacheDir(),"stream-work"),job.directWorkId);
                DirectDownloadCheckpoint checkpoint=new DirectDownloadCheckpoint(directory,job.directWorkId,job.sourceKey);
                java.io.File input=new java.io.File(directory,"input");
                waitFor("Download is in progress with a durable checkpoint",()->job.bytes>16384&&checkpoint.load(input)!=null);
                assertTrue(job.active());
                if(PAUSED_TITLE.equals(title)){
                    scenario.onActivity(activity->streams.pause(job));
                    assertTrue(job.paused);
                }
            }
        }finally{
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(before);
        }
    }

    @Test public void testResumePartialAfterProcessRestart() throws Exception {
        android.os.Bundle arguments=InstrumentationRegistry.getArguments();
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        StreamDownloads streams=StreamDownloads.get(context);
        javax.net.ssl.SSLSocketFactory before=javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory();
        StreamDownloads.Job old=streams.snapshot().stream().filter(j->RESTART_TITLE.equals(j.title))
            .findFirst().orElseThrow(AssertionError::new);
        assertTrue("Recovered direct download can resume",old.retryable());
        assertFalse("Persisted checkpoint identity",old.directWorkId.isEmpty());
        javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(mediaFixtureTrust(arguments));
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            waitFor("Opening SHIVA resumes the interrupted download",()->!streams.snapshot().contains(old));
            StreamDownloads.Job resumed=streams.snapshot().stream().filter(j->RESTART_TITLE.equals(j.title))
                .findFirst().orElseThrow(AssertionError::new);
            assertEquals(old.directWorkId,resumed.directWorkId);
            assertNotEquals(old.id,resumed.id);
            waitFor("Resumed download completes",()->!resumed.active());
            verifyStoredMedia(context,resumed,arguments.getString("shivaRestartSha"));
            StreamDownloads.Job paused=streams.snapshot().stream().filter(j->PAUSED_TITLE.equals(j.title))
                .findFirst().orElseThrow(AssertionError::new);
            assertTrue("Paused partial stays available for an explicit retry",paused.retryable());
            assertFalse("Opening SHIVA did not restart a paused transfer",paused.active());
            assertFalse("The paused checkpoint was not scheduled",paused.resumeOnLaunch);
        }finally{
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(before);
        }
    }

    private static void verifyStoredMedia(android.content.Context context,StreamDownloads.Job job,String expected) throws Exception {
        assertEquals(job.title+" • "+job.error,"Finalizat",job.state);
        assertEquals("video/mp4",job.mime);
        java.security.MessageDigest sha=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream input=context.getContentResolver().openInputStream(Uri.parse(job.uri))){
            assertNotNull(input);
            byte[] buffer=new byte[32768];int read;
            while((read=input.read(buffer))!=-1)sha.update(buffer,0,read);
        }
        StringBuilder actual=new StringBuilder();
        for(byte value:sha.digest())actual.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
        assertEquals(job.title,expected,actual.toString());
    }

    private static final String RETRY_URL="https://127.0.0.1:9/shiva-retry.mp4?signature=synthetic-retry-token";
    private static final String RETRY_PAGE="https://shiva-runtime.invalid/retry-source";
    private static final String RETRY_TITLE="Runtime network failure fixture";
    @Test public void testRecordFailedDownloadSource() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        StreamDownloads streams=StreamDownloads.get(context);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            AtomicBoolean queued=new AtomicBoolean(false);
            scenario.onActivity(a->queued.set(streams.enqueueDirect(RETRY_URL,"SHIVA runtime test",MediaSelection.origin(RETRY_PAGE),
                RETRY_TITLE,"video/mp4",false,"synthetic-tab",MediaLibrary.hash(RETRY_PAGE),RETRY_PAGE)));
            assertTrue("Start real connection-refused transfer",queued.get());
            StreamDownloads.Job job=streams.snapshot().stream().filter(j->RETRY_TITLE.equals(j.title)).findFirst().orElseThrow(AssertionError::new);
            long deadline=System.currentTimeMillis()+90000;
            while(job.active()&&System.currentTimeMillis()<deadline)Thread.sleep(250);
            assertEquals("Eșuat",job.state);
            assertNotNull(job.retrySource);assertEquals(RETRY_URL,job.retrySource.url);assertEquals(RETRY_PAGE,job.retrySource.page);
            assertFalse("Persisted authenticated ciphertext",job.retryBlob.isEmpty());
            // Android's JSONObject escapes slash characters (including Base64 slash);
            // compare decoded field values, not the serialized JSON text.
            org.json.JSONObject record=null;
            long persistedDeadline=System.currentTimeMillis()+10000;
            while(System.currentTimeMillis()<persistedDeadline){
                org.json.JSONArray items=new org.json.JSONArray(context.getSharedPreferences("stream_downloads",0).getString("history","[]"));
                for(int i=0;i<items.length();i++){
                    org.json.JSONObject row=items.getJSONObject(i);
                    if(job.id.equals(row.optString("id"))&&"Eșuat".equals(row.optString("state"))){record=row;break;}
                }
                if(record!=null)break;
                Thread.sleep(100);
            }
            assertNotNull("Failed transfer record persisted",record);
            assertEquals("Exact ciphertext in decoded JSON",job.retryBlob,record.optString("retrySource"));
            java.util.Iterator<String> fields=record.keys();
            while(fields.hasNext()){
                String value=record.optString(fields.next());
                assertFalse("Source token must not appear in plaintext",value.contains("synthetic-retry-token"));
                assertFalse("Original page must not appear in plaintext",value.contains(RETRY_PAGE));
            }
            try{RetrySourceVault.open("different-job",job.retryBlob);fail("Ciphertext was transplantable");}catch(Exception expected){}
        }
    }
    @Test public void testRetryAfterProcessRestart() throws Exception {
        android.content.Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        StreamDownloads streams=StreamDownloads.get(context);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            StreamDownloads.Job old=streams.snapshot().stream().filter(j->RETRY_TITLE.equals(j.title)).findFirst().orElseThrow(AssertionError::new);
            assertTrue(old.retryable());assertEquals(RETRY_URL,old.retrySource.url);assertEquals(RETRY_PAGE,old.retrySource.page);
            AtomicBoolean queued=new AtomicBoolean(false);
            scenario.onActivity(a->queued.set(streams.retry(old)));
            assertTrue("Retry accepted after Android process restart",queued.get());
            assertFalse(streams.snapshot().contains(old));
            StreamDownloads.Job next=streams.snapshot().stream().filter(j->RETRY_TITLE.equals(j.title)).findFirst().orElseThrow(AssertionError::new);
            assertNotEquals(old.id,next.id);assertEquals(RETRY_URL,next.retrySource.url);assertEquals(RETRY_PAGE,next.retrySource.page);
            scenario.onActivity(a->{assertFalse("Repeated tap must not duplicate retry",streams.retry(old));streams.cancel(next);});
        }
    }
}
