package org.shiva.video;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.UUID;

/** Separate process & WebView data directory. No normal SHIVA history, thumbnails or cookies. */
public final class PrivateBrowserActivity extends Activity {
    private static String suffix;
    private WebView web;
    private EditText address;
    private boolean leaving,wasPaused,active,ready,autoTranslate,mlkitReady;
    private String lastUrl="";
    private PageTranslation translation;
    private BrowserViewport.Host host;
    private BrowserViewport.Controls expandedBar;
    private LandscapeVideo landscapeVideo;
    private FrameLayout activityRoot;
    private View customVideo;
    private WebChromeClient.CustomViewCallback customVideoCallback;
    private int screenOrientation;
    private LinearLayout headerRow,toolbar;
    private boolean expanded;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable translateTick=new Runnable(){public void run(){
        if(!active||leaving)return;
        if(ready&&translation!=null&&mlkitReady)translation.tick(autoTranslate);
        handler.postDelayed(this,2500);
    }};
    private void initializeTranslation(){
        if(mlkitReady)return;
        try{com.google.mlkit.common.MlKit.initialize(getApplicationContext());mlkitReady=true;}
        catch(IllegalStateException alreadyInitialized){mlkitReady=true;}
        catch(RuntimeException e){Toast.makeText(this,"Traducerea nu este disponibilă în acest proces.",Toast.LENGTH_SHORT).show();}
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(suffix==null){
            File root=new File(getApplicationInfo().dataDir);File[] files=root.listFiles();
            if(files!=null)for(File f:files)if(f.getName().startsWith("app_webview_shiva_private_"))delete(f);
            suffix="shiva_private_"+UUID.randomUUID().toString().replace("-","");
            WebView.setDataDirectorySuffix(suffix);
        }
        try(InputStream ads=getAssets().open("ad_hosts.txt");InputStream pops=getAssets().open("popup_hosts.txt")){AdBlockRules.install(ads,pops);}catch(IOException ignored){}
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);layout.setBackgroundColor(0xff17131f);
        if(android.os.Build.VERSION.SDK_INT>=30){getWindow().setDecorFitsSystemWindows(false);layout.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });}
        headerRow=new LinearLayout(this);headerRow.setGravity(Gravity.CENTER_VERTICAL);layout.addView(headerRow,new LinearLayout.LayoutParams(-1,UiIcons.dp(this,44)));
        TextView header=new TextView(this);header.setText("  INCOGNITO");header.setTextSize(17);header.setTextColor(Color.WHITE);headerRow.addView(header,new LinearLayout.LayoutParams(0,-2,1));
        toolbar=new LinearLayout(this);layout.addView(toolbar,new LinearLayout.LayoutParams(-1,UiIcons.dp(this,48)));
        Button back=new Button(this);back.setText("‹");toolbar.addView(back);back.setOnClickListener(v->onBackPressed());
        address=new EditText(this);address.setSingleLine(true);address.setHint("Adresă sau caută");address.setInputType(17);address.setImeOptions(EditorInfo.IME_ACTION_GO);toolbar.addView(address,new LinearLayout.LayoutParams(0,-1,1));
        Button go=new Button(this);go.setText("GO");toolbar.addView(go);go.setOnClickListener(v->navigate());address.setOnEditorActionListener((v,a,e)->{if(a==EditorInfo.IME_ACTION_GO){navigate();return true;}return false;});
        Button close=new Button(this);close.setText("×");toolbar.addView(close);close.setOnClickListener(v->closeSession());
        autoTranslate=getIntent().getBooleanExtra(PageTranslation.PREFERENCE,true);
        Button translate=new Button(this);translate.setText(autoTranslate?"EN":"Original");translate.setTextSize(10);translate.setAllCaps(false);translate.setMinWidth(0);translate.setMinimumWidth(0);translate.setPadding(UiIcons.dp(this,6),0,UiIcons.dp(this,6),0);headerRow.addView(translate,new LinearLayout.LayoutParams(UiIcons.dp(this,64),-1));
        ImageButton expand=UiIcons.button(this,R.drawable.ic_fullscreen,"Extinde pagina și ajustează dimensiunea",0xff1a2636);headerRow.addView(expand,new LinearLayout.LayoutParams(UiIcons.dp(this,44),-1));expand.setOnClickListener(v->expandPage(true));
        host=new BrowserViewport.Host(this);landscapeVideo=new LandscapeVideo(this,host,this::renderFullscreen);screenOrientation=getResources().getConfiguration().orientation;expandedBar=new BrowserViewport.Controls(this,host,()->expandPage(false));expandedBar.setVisibility(View.GONE);
        layout.addView(expandedBar,new LinearLayout.LayoutParams(-1,UiIcons.dp(this,44)));
        layout.addView(host,new LinearLayout.LayoutParams(-1,0,1));web=new WebView(this);host.addView(web,new android.widget.FrameLayout.LayoutParams(-1,-1));
        BrowserViewport.configure(web);activityRoot=new FrameLayout(this);activityRoot.addView(layout,new FrameLayout.LayoutParams(-1,-1));setContentView(activityRoot);layout.requestApplyInsets();
        translation=new PageTranslation(this,web,()->active&&!leaving&&ready&&web!=null&&BrowserSession.safeUrl(lastUrl)&&!BrowserAuthentication.sensitive(lastUrl));
        if(autoTranslate)initializeTranslation();
        translate.setOnClickListener(v->{autoTranslate=!autoTranslate;translate.setText(autoTranslate?"EN":"Original");translation.globalChanged(autoTranslate);if(autoTranslate){initializeTranslation();if(mlkitReady)translation.tick(true);}});
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setMediaPlaybackRequiresUserGesture(true);s.setCacheMode(WebSettings.LOAD_NO_CACHE);s.setSupportMultipleWindows(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSaveFormData(false);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onShowCustomView(View content,CustomViewCallback callback){
                if(!active||leaving||customVideo!=null){callback.onCustomViewHidden();return;}
                landscapeVideo.exit();customVideo=content;customVideoCallback=callback;activityRoot.addView(content,new FrameLayout.LayoutParams(-1,-1));renderFullscreen();
            }
            @Override public void onHideCustomView(){hideCustomVideo();}
        });
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){if(r.isForMainFrame()&&BrowserAuthentication.externalRequired(r.getUrl().toString())){Toast.makeText(PrivateBrowserActivity.this,"Google necesită un browser extern. Deschide site-ul manual într-o fereastră privată a browserului Android.",Toast.LENGTH_LONG).show();return true;}return !BrowserSession.safeUrl(r.getUrl().toString())||AdBlockRules.blocks(r.getUrl().getHost(),true,r.isForMainFrame())||(r.isForMainFrame()&&!r.hasGesture()&&!r.isRedirect()&&!NavigationGuard.sameSite(w.getUrl(),r.getUrl().toString()));}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){return AdBlockRules.blocks(r.getUrl().getHost(),true,r.isForMainFrame())?new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0])):null;}
            @Override public void onPageStarted(WebView w,String url,android.graphics.Bitmap icon){if(w!=web||translation==null)return;landscapeVideo.exit();hideCustomVideo();ready=false;lastUrl=url;translation.navigation();if(BrowserAuthentication.externalRequired(url)){w.stopLoading();Toast.makeText(PrivateBrowserActivity.this,"Conectarea Google nu este disponibilă în WebView privat.",Toast.LENGTH_LONG).show();}}
            @Override public void onPageFinished(WebView w,String url){if(BrowserSession.safeUrl(url)&&w==web&&translation!=null){
                address.setText(url);lastUrl=url;ready=true;if(mlkitReady)translation.tick(autoTranslate);
            }}
            @Override public void doUpdateVisitedHistory(WebView w,String url,boolean reload){if(w==web&&translation!=null&&ready&&BrowserSession.safeUrl(url)&&!java.util.Objects.equals(lastUrl,url)){lastUrl=url;translation.navigation();}}
        });
        String url=getIntent().getStringExtra("url");if(BrowserSession.safeUrl(url)&&!BrowserAuthentication.externalRequired(url))web.loadUrl(url);else address.requestFocus();
    }
    private void navigate(){String u=UrlInput.resolveAddress(address.getText().toString());if(BrowserAuthentication.externalRequired(u)){Toast.makeText(this,"Deschide conectarea Google manual într-un browser privat extern.",Toast.LENGTH_LONG).show();return;}if(BrowserSession.safeUrl(u)){web.loadUrl(u);address.clearFocus();((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);}}
    private void expandPage(boolean enabled){
        if(!enabled)landscapeVideo.exit();expanded=enabled;if(!enabled)host.fit(BrowserViewport.NORMAL);renderFullscreen();
    }
    private void renderFullscreen(){
        LandscapeVideo.Mode mode=landscapeVideo.mode();boolean enabled=expanded||customVideo!=null||mode!=LandscapeVideo.Mode.NONE;
        int visibility=enabled?View.GONE:View.VISIBLE;headerRow.setVisibility(visibility);toolbar.setVisibility(visibility);
        expandedBar.setVisibility(enabled&&customVideo==null&&mode!=LandscapeVideo.Mode.VIDEO?View.VISIBLE:View.GONE);expandedBar.refresh();
        if(enabled){address.clearFocus();((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);}
        BrowserViewport.immersive(this,enabled);
    }
    private void hideCustomVideo(){if(customVideo!=null){activityRoot.removeView(customVideo);customVideo=null;WebChromeClient.CustomViewCallback cb=customVideoCallback;customVideoCallback=null;if(cb!=null)cb.onCustomViewHidden();renderFullscreen();}}
    private boolean mayRotateVideo(){return active&&!leaving&&ready&&screenOrientation==Configuration.ORIENTATION_LANDSCAPE&&web!=null&&customVideo==null&&BrowserSession.safeUrl(lastUrl)&&!BrowserAuthentication.sensitive(lastUrl);}
    @Override public void onConfigurationChanged(Configuration configuration){
        super.onConfigurationChanged(configuration);int old=screenOrientation;screenOrientation=configuration.orientation;if(old==screenOrientation)return;
        if(screenOrientation==Configuration.ORIENTATION_LANDSCAPE){if(mayRotateVideo())landscapeVideo.enter(web,this::mayRotateVideo);if(customVideo!=null)renderFullscreen();}
        else if(screenOrientation==Configuration.ORIENTATION_PORTRAIT){landscapeVideo.exit();hideCustomVideo();}
    }
    @Override public void onBackPressed(){if(customVideo!=null){hideCustomVideo();return;}if(landscapeVideo.pendingOrActive()){landscapeVideo.exit();return;}if(expanded){expandPage(false);return;}if(web!=null&&web.canGoBack())web.goBack();else closeSession();}
    private void closeSession(){if(leaving)return;leaving=true;clean();finish();}
    private void clean(){
        active=false;handler.removeCallbacksAndMessages(null);if(landscapeVideo!=null)landscapeVideo.exit();hideCustomVideo();if(translation!=null){translation.close();translation=null;}
        if(web!=null){web.stopLoading();web.clearHistory();web.clearCache(true);web.clearFormData();if(host!=null)host.removeView(web);web.destroy();web=null;}
        try{WebStorage.getInstance().deleteAllData();CookieManager.getInstance().removeAllCookies(null);CookieManager.getInstance().flush();}catch(RuntimeException ignored){}
    }
    @Override protected void onPause(){active=false;landscapeVideo.exit();handler.removeCallbacks(translateTick);if(web!=null)web.onPause();wasPaused=true;super.onPause();}
    @Override protected void onResume(){super.onResume();if(wasPaused&&AppLock.enabled(this,"app")){closeSession();return;}active=true;if(web!=null)web.onResume();handler.removeCallbacks(translateTick);translateTick.run();}
    @Override protected void onDestroy(){clean();super.onDestroy();if(isFinishing())android.os.Process.killProcess(android.os.Process.myPid());}
    private static void delete(File f){if(f.isDirectory()){File[] a=f.listFiles();if(a!=null)for(File x:a)delete(x);}f.delete();}
}
