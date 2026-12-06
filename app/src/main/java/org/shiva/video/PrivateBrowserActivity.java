package org.shiva.video;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.os.Bundle;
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
    private boolean leaving,wasPaused;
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
        TextView header=new TextView(this);header.setText("  INCOGNITO • sesiune separată");header.setTextSize(17);header.setTextColor(Color.WHITE);layout.addView(header);
        LinearLayout toolbar=new LinearLayout(this);layout.addView(toolbar,new LinearLayout.LayoutParams(-1,UiIcons.dp(this,48)));
        Button back=new Button(this);back.setText("‹");toolbar.addView(back);back.setOnClickListener(v->onBackPressed());
        address=new EditText(this);address.setSingleLine(true);address.setHint("Adresă sau caută");address.setInputType(17);address.setImeOptions(EditorInfo.IME_ACTION_GO);toolbar.addView(address,new LinearLayout.LayoutParams(0,-1,1));
        Button go=new Button(this);go.setText("GO");toolbar.addView(go);go.setOnClickListener(v->navigate());address.setOnEditorActionListener((v,a,e)->{if(a==EditorInfo.IME_ACTION_GO){navigate();return true;}return false;});
        Button close=new Button(this);close.setText("×");toolbar.addView(close);close.setOnClickListener(v->closeSession());
        web=new WebView(this);layout.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(layout);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setMediaPlaybackRequiresUserGesture(true);s.setCacheMode(WebSettings.LOAD_NO_CACHE);s.setSupportMultipleWindows(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSaveFormData(false);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !BrowserSession.safeUrl(r.getUrl().toString())||AdBlockRules.blocks(r.getUrl().getHost(),true,r.isForMainFrame())||(r.isForMainFrame()&&!r.hasGesture()&&!r.isRedirect()&&!NavigationGuard.sameSite(w.getUrl(),r.getUrl().toString()));}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){return AdBlockRules.blocks(r.getUrl().getHost(),true,r.isForMainFrame())?new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0])):null;}
            @Override public void onPageFinished(WebView w,String url){if(BrowserSession.safeUrl(url))address.setText(url);}
        });
        String url=getIntent().getStringExtra("url");if(BrowserSession.safeUrl(url))web.loadUrl(url);else address.requestFocus();
    }
    private void navigate(){String u=UrlInput.resolveAddress(address.getText().toString());if(BrowserSession.safeUrl(u)){web.loadUrl(u);address.clearFocus();((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);}}
    @Override public void onBackPressed(){if(web!=null&&web.canGoBack())web.goBack();else closeSession();}
    private void closeSession(){if(leaving)return;leaving=true;clean();finish();}
    private void clean(){
        if(web!=null){web.stopLoading();web.clearHistory();web.clearCache(true);web.clearFormData();web.destroy();web=null;}
        try{WebStorage.getInstance().deleteAllData();CookieManager.getInstance().removeAllCookies(null);CookieManager.getInstance().flush();}catch(RuntimeException ignored){}
    }
    @Override protected void onPause(){if(web!=null)web.onPause();wasPaused=true;super.onPause();}
    @Override protected void onResume(){super.onResume();if(wasPaused&&AppLock.enabled(this,"app")){closeSession();return;}if(web!=null)web.onResume();}
    @Override protected void onDestroy(){clean();super.onDestroy();if(isFinishing())android.os.Process.killProcess(android.os.Process.myPid());}
    private static void delete(File f){if(f.isDirectory()){File[] a=f.listFiles();if(a!=null)for(File x:a)delete(x);}f.delete();}
}
