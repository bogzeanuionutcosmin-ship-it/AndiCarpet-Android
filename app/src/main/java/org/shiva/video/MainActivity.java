package org.shiva.video;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import android.webkit.*;
import android.widget.*;
import androidx.browser.customtabs.CustomTabsClient;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;

public class MainActivity extends Activity {
    private static final int BG=0xff0d1421, PANEL=0xff1a2636, BLUE=0xff2563eb, LIGHT=0xffe6eefb, MUTED=0xffa5b6cb;
    private WebView web;
    private EditText address;
    private ImageButton download, previewButton, menu, browserTab, downloadsTab, searchTab;
    private LinearLayout mediaActions;
    private MediaPreview mediaPreview;
    private String mediaScript="(function(){return {videos:[]}})()",manifestScript="";
    private BrowserViewport.Host pageHost;
    private BrowserViewport.Controls expandedBar;
    private LandscapeVideo landscapeVideo;
    private int screenOrientation;
    private TextView currentTabTitle;
    private Button tabOverview;
    private Dialog tabDialog;
    private GridView tabGrid;
    private TabGridAdapter tabGridAdapter;
    private TextView tabGridTitle;
    private TabPreviewStore tabPreviews;
    private BrowserCookiePolicy cookiePolicy;
    private BrowserStorage browserStorage;
    private BrowserSession browserSession;
    private final Map<BrowserSession.Page,PageRuntime> runtimes=new IdentityHashMap<>();
    private PageRuntime current;
    private LinearLayout browserPanel;
    private DownloadsPanel downloadsPanel;
    private ReverseSearchPanel searchPanel;
    private SharedPreferences settings;
    private volatile boolean adBlockEnabled,serviceWorkerAdBlock;
    private SitePreferences sites;
    private BrowserHistory browsingHistory, smartLinkHistory;
    private FrameLayout activityRoot;
    private View topBar,tabBar,addressBar,bottomBar,lockOverlay,customVideo;
    private android.webkit.WebChromeClient.CustomViewCallback customVideoCallback;
    private boolean fullBrowser,lockNeeded=true,authenticating;
    private final java.util.concurrent.atomic.AtomicInteger serviceAds=new java.util.concurrent.atomic.AtomicInteger();
    private boolean showingDownloads, showingSearch;
    private Spinner quality;
    private TextView status;
    private ProgressBar progress;
    private ArrayAdapter<String> adapter;
    private Updater updater;
    private DiagnosticJournal journal;
    private final ExecutorService streamProbes=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(16),new ThreadPoolExecutor.AbortPolicy());
    private StreamDownloads streamDownloads;
    private final ThreadPoolExecutor youtubeProbes=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(4));
    private final List<Source> shown=new ArrayList<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private boolean active, refreshing;
    private volatile boolean destroying;
    private static final class PageRuntime {
        final BrowserSession.Page state;
        final NavigationGuard navigation;
        final SmartLinkResolver smartLink = new SmartLinkResolver();
        int blockedPopups,blockedRedirects,requestedLinks,approvedLinks;
        boolean linkPrompt;
        PageReload reload;
        String reloadResult;
        volatile WebView view;
        ImageHold hold;
        PageTranslation translation;
        String agent,regularAgent,selectedUrl,fallbackPage,popupOrigin,pendingPopupUrl;
        BrowserSession.Page popupOpener;
        boolean authPrompt;
        long fileErrorGeneration=-1;
        long lastExpiredRefresh=-60000;
        volatile boolean adBlock,guardNavigation;long lastUsed=SystemClock.elapsedRealtime();
        boolean followBest=true,popup;
        volatile long generation;
        volatile boolean closed;
        int progress=100;
        boolean playerObserved,protectedPlayer;int playbackHeight;
        String videoDetails="";
        final Set<String> declaredUrls=new LinkedHashSet<>();
        final Set<String> earlyOrigins=new LinkedHashSet<>();
        final Map<String,String> pendingManifests=new LinkedHashMap<>();
        long lastPreviewCheck;
        String primaryUrl;
        final Set<String> adUrls=new HashSet<>();
        final Set<String> fragments=ConcurrentHashMap.newKeySet();
        final Set<String> manifestUrls=ConcurrentHashMap.newKeySet();
        final ObservedMediaRequests observedRequests=new ObservedMediaRequests();
        final MediaHealth health=new MediaHealth();
        String manifestError;
        boolean manifestObserver;
        String youtubeId,youtubeError;boolean youtubeLoading;Future<?> youtubeProbe;
        final java.util.concurrent.atomic.AtomicInteger blockedAds=new java.util.concurrent.atomic.AtomicInteger();
        final Map<String,Source> sources=new LinkedHashMap<>();
        final Set<String> observedStreams=ConcurrentHashMap.newKeySet();
        final Set<String> seenManifests=ConcurrentHashMap.newKeySet();
        PageRuntime(BrowserSession.Page state){this.state=state;this.navigation=new NavigationGuard(state.url);}
    }
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}

    private static final class Source {
        final String url,key,parentUrl;
        final StreamManifest.Variant stream;
        final YouTubeFormats.Choice youtube;
        String mime,attachmentName,attachmentMime;
        int w,h;
        Source(String url,String mime){this.url=url;this.key=url;this.mime=mime;this.stream=null;this.youtube=null;this.parentUrl=null;}
        Source(String key,StreamManifest.Variant stream,String parent){this.url=stream.url;this.key=key;this.stream=stream;this.parentUrl=parent;this.youtube=null;this.w=stream.width;this.h=stream.height;}
        Source(YouTubeFormats.Choice c){youtube=c;key=c.key();url=YouTubeFormats.url(c.videoId);parentUrl=null;stream=null;w=c.video.width;h=c.video.height;}
        boolean confirmed(PageRuntime page){return youtube!=null||MediaSelection.matches(page.primaryUrl,url,parentUrl);}
        boolean declared(PageRuntime page){return youtube==null&&EarlyMedia.matches(page.declaredUrls,url,parentUrl);}
        boolean related(Set<String> parents){return stream!=null&&MediaSelection.sameManifestGroup(parentUrl,parents);}
        boolean staleDeclaration(PageRuntime page){
            String origin=parentUrl==null?url:parentUrl;
            return page.earlyOrigins.contains(origin)&&!declared(page)&&!confirmed(page)&&!page.observedRequests.contains(origin);
        }
        boolean excluded(PageRuntime page){return youtube==null&&(page.protectedPlayer||staleDeclaration(page)||MediaSelection.excluded(url,parentUrl,page.adUrls)
            ||(stream==null&&(page.fragments.contains(url)||page.manifestUrls.contains(url)))
            ||page.health.unavailable(key,SystemClock.elapsedRealtime())
            ||page.health.unavailable(parentUrl,SystemClock.elapsedRealtime()));}
        long rate(){return youtube!=null?(long)(youtube.video.rate*1000):stream==null?0:stream.bandwidth;}
        long pixels(){return (long)w*h;}
        String label(int index){
            if(youtube!=null)return youtube.label();
            if(attachmentName!=null)return "Fișier direct · "+attachmentName;
            String host=Uri.parse(url).getHost();
            return (h>0?(w>0?w+" × "+h:h+"p")+" · ":"Rezoluție necunoscută · ")+
                (stream==null?"Direct":stream.label)+(rate()>0?" · "+(rate()/1000)+" kbps":"")+" · "+(host==null?"video":host)+" #"+index;
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try(InputStream in=getAssets().open("media_observation.js");ByteArrayOutputStream data=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)data.write(buf,0,n);
            mediaScript=data.toString("UTF-8");
        }catch(IOException ignored){}
        try(InputStream in=getAssets().open("manifest_observation.js");ByteArrayOutputStream data=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)data.write(buf,0,n);
            manifestScript=data.toString("UTF-8");
        }catch(IOException ignored){}
        journal=new DiagnosticJournal(this);
        streamDownloads=StreamDownloads.get(this);
        settings=getSharedPreferences("browser_settings",MODE_PRIVATE);
        smartLinkHistory=new BrowserHistory(this,"smart_link_history");
        adBlockEnabled=settings.getBoolean("adblock",true);serviceWorkerAdBlock=adBlockEnabled;sites=new SitePreferences(this);browsingHistory=new BrowserHistory(this);
        try(InputStream ads=getAssets().open("ad_hosts.txt");InputStream popups=getAssets().open("popup_hosts.txt")){
            AdBlockRules.install(ads,popups);
        }catch(IOException ignored){}
        ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest request){
                if(AdBlockRules.blocks(request.getUrl().getHost(),serviceWorkerAdBlock,request.isForMainFrame())){
                    serviceAds.incrementAndGet();return blockedResponse();
                }
                return null;
            }
        });
        browserStorage=new BrowserStorage(this);browserSession=browserStorage.load();
        cookiePolicy=new BrowserCookiePolicy(this);tabPreviews=new TabPreviewStore(this);tabPreviews.prune(browserSession.pages());
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(ThemePrefs.color(this,BG));
        if(Build.VERSION.SDK_INT>=30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
            });
        }
        activityRoot=new FrameLayout(this);activityRoot.addView(root,new FrameLayout.LayoutParams(-1,-1));setContentView(activityRoot);root.requestApplyInsets();

        // A single compact action bar; every icon has an accessible label and long-press tooltip.
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(8),dp(3),dp(8),dp(3));root.addView(top,new LinearLayout.LayoutParams(-1,dp(52)));topBar=top;
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.shiva_mark);mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);top.addView(mark,new LinearLayout.LayoutParams(dp(30),dp(30)));
        TextView title=label("SHIVA",17,Color.WHITE);title.setTypeface(null,Typeface.BOLD);title.setSingleLine(true);title.setPadding(dp(5),0,0,0);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        browserTab=UiIcons.button(this,R.drawable.ic_browser,"Browser",BLUE);
        downloadsTab=UiIcons.button(this,R.drawable.ic_downloads,"Descărcări",PANEL);
        searchTab=UiIcons.button(this,R.drawable.ic_image_search,"Caută poze",PANEL);
        menu=UiIcons.button(this,R.drawable.ic_menu,"Meniu opțiuni SHIVA",PANEL);
        for(ImageButton action:new ImageButton[]{browserTab,downloadsTab,searchTab,menu}){
            LinearLayout.LayoutParams actionParams=new LinearLayout.LayoutParams(dp(44),dp(44));actionParams.leftMargin=dp(3);top.addView(action,actionParams);
        }
        browserTab.setSelected(true);
        browserTab.setOnClickListener(v->showDownloads(false));
        browserTab.setOnLongClickListener(v->{showPanel(0);setFullscreen(true);return true;});
        downloadsTab.setOnClickListener(v->showDownloads(true));
        searchTab.setOnClickListener(v->showPanel(2));
        menu.setOnClickListener(v->showMenu());

        browserPanel=vertical();root.addView(browserPanel,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout tabLine=new LinearLayout(this);tabLine.setGravity(Gravity.CENTER_VERTICAL);tabLine.setPadding(dp(8),0,dp(8),dp(2));browserPanel.addView(tabLine,new LinearLayout.LayoutParams(-1,dp(42)));tabBar=tabLine;
        currentTabTitle=label("Tab nou",13,LIGHT);currentTabTitle.setSingleLine(true);currentTabTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        currentTabTitle.setGravity(Gravity.CENTER_VERTICAL);currentTabTitle.setPadding(dp(9),0,dp(6),0);
        currentTabTitle.setBackground(UiIcons.background(this,PANEL,10));currentTabTitle.setContentDescription("Afișează taburile");
        tabLine.addView(currentTabTitle,new LinearLayout.LayoutParams(0,dp(38),1));currentTabTitle.setOnClickListener(v->showTabList());
        tabOverview=button("1",PANEL);UiIcons.withIcon(tabOverview,R.drawable.ic_tabs);tabOverview.setContentDescription("Taburi deschise");
        LinearLayout.LayoutParams overviewParams=new LinearLayout.LayoutParams(dp(64),dp(40));overviewParams.leftMargin=dp(4);tabLine.addView(tabOverview,overviewParams);
        tabOverview.setOnClickListener(v->showTabList());
        ImageButton addTab=UiIcons.button(this,R.drawable.ic_add,"Deschide tab nou",BLUE);
        LinearLayout.LayoutParams plus=new LinearLayout.LayoutParams(dp(42),dp(40));plus.leftMargin=dp(4);tabLine.addView(addTab,plus);addTab.setOnClickListener(v->newTab(""));
        LinearLayout nav=new LinearLayout(this);addressBar=nav;nav.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,dp(48));np.setMargins(dp(8),0,dp(8),0);
        browserPanel.addView(nav,np);
        ImageButton back=UiIcons.button(this,R.drawable.ic_back,"Înapoi",PANEL);nav.addView(back,new LinearLayout.LayoutParams(dp(42),dp(42)));
        address=new EditText(this);address.setSingleLine(true);address.setTextSize(13);address.setTextColor(LIGHT);address.setHintTextColor(MUTED);
        address.setHint("Adresă sau căutare");address.setPadding(dp(12),0,dp(12),0);address.setBackground(round(PANEL,12));
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);address.setImeOptions(EditorInfo.IME_ACTION_GO);address.setSelectAllOnFocus(true);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0,dp(42),1);ap.setMargins(dp(4),0,dp(4),0);nav.addView(address,ap);
        ImageButton reload=UiIcons.button(this,R.drawable.ic_reload,"Reîncarcă pagina curentă",PANEL);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(dp(42),dp(42));rp.rightMargin=dp(4);nav.addView(reload,rp);
        reload.setOnClickListener(v->reloadPage());
        ImageButton go=UiIcons.button(this,R.drawable.ic_go,"Deschide adresa sau caută",BLUE);nav.addView(go,new LinearLayout.LayoutParams(dp(42),dp(42)));
        go.setOnClickListener(v->openAddress());back.setOnClickListener(v->backPage());
        address.setOnEditorActionListener((v,action,event)->{if(action==EditorInfo.IME_ACTION_GO){openAddress();return true;}return false;});
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(0xff60a5fa));browserPanel.addView(progress,new LinearLayout.LayoutParams(-1,dp(3)));
        pageHost=new BrowserViewport.Host(this);pageHost.setBackgroundColor(ThemePrefs.color(this,BG));
        landscapeVideo=new LandscapeVideo(this,pageHost,this::renderFullscreen);
        screenOrientation=getResources().getConfiguration().orientation;
        expandedBar=new BrowserViewport.Controls(this,pageHost,()->setFullscreen(false));expandedBar.setVisibility(View.GONE);
        browserPanel.addView(expandedBar,new LinearLayout.LayoutParams(-1,dp(44)));
        browserPanel.addView(pageHost,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout bottom=vertical();bottomBar=bottom;bottom.setBackgroundColor(ThemePrefs.color(this,PANEL));bottom.setPadding(dp(8),dp(2),dp(8),dp(3));browserPanel.addView(bottom);
        LinearLayout statusRow=new LinearLayout(this);statusRow.setGravity(Gravity.CENTER_VERTICAL);bottom.addView(statusRow,new LinearLayout.LayoutParams(-1,dp(36)));
        status=label("Caut automat playerul și sursele…",12,MUTED);
        status.setSingleLine(true);status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setOnClickListener(v->showMediaStatus());statusRow.addView(status,new LinearLayout.LayoutParams(0,-1,1));status.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton expandPage=UiIcons.button(this,R.drawable.ic_fullscreen,"Extinde pagina și ajustează dimensiunea",PANEL);
        expandPage.setPadding(dp(7),dp(7),dp(7),dp(7));statusRow.addView(expandPage,new LinearLayout.LayoutParams(dp(40),dp(36)));expandPage.setOnClickListener(v->setFullscreen(true));
        ImageButton info=UiIcons.button(this,R.drawable.ic_info,"Detalii video și diagnostic",PANEL);
        info.setPadding(dp(8),dp(8),dp(8),dp(8));statusRow.addView(info,new LinearLayout.LayoutParams(dp(36),dp(36)));info.setOnClickListener(v->showMediaStatus());
        mediaActions=new LinearLayout(this);mediaActions.setGravity(Gravity.CENTER_VERTICAL);bottom.addView(mediaActions,new LinearLayout.LayoutParams(-1,dp(46)));
        quality=new Spinner(this,Spinner.MODE_DROPDOWN);quality.setContentDescription("Rezoluție și sursă video");
        quality.setBackground(round(BG,10));quality.setPadding(dp(8),0,dp(4),0);
        adapter=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,new ArrayList<String>()){
            @Override public View getView(int position,View convertView,ViewGroup parent){
                View v=super.getView(position,convertView,parent);
                if(v instanceof TextView){TextView t=(TextView)v;t.setTextSize(12);t.setTextColor(LIGHT);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    android.graphics.drawable.Drawable arrow=getDrawable(R.drawable.ic_expand);
                    if(arrow!=null){arrow.setBounds(0,0,dp(16),dp(16));t.setCompoundDrawablesRelative(null,null,arrow,null);t.setCompoundDrawablePadding(dp(4));}
                }return v;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);quality.setAdapter(adapter);
        LinearLayout.LayoutParams qualityParams=new LinearLayout.LayoutParams(0,dp(42),1);qualityParams.rightMargin=dp(4);mediaActions.addView(quality,qualityParams);
        previewButton=UiIcons.button(this,R.drawable.ic_preview,"Previzualizează sursa selectată",BG);previewButton.setEnabled(false);
        mediaActions.addView(previewButton,new LinearLayout.LayoutParams(dp(44),dp(42)));previewButton.setOnClickListener(v->previewSelected());
        download=UiIcons.button(this,R.drawable.ic_downloads,"Descarcă video",BLUE);download.setEnabled(false);
        LinearLayout.LayoutParams downloadParams=new LinearLayout.LayoutParams(dp(48),dp(42));downloadParams.leftMargin=dp(4);mediaActions.addView(download,downloadParams);
        mediaActions.setVisibility(View.GONE);
        quality.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                if(refreshing||current==null||position<0||position>=shown.size())return;
                String newUrl=shown.get(position).key;
                if(!Objects.equals(current.selectedUrl,newUrl)){current.followBest=position==0;current.selectedUrl=newUrl;}
            }
        });
        download.setOnClickListener(v->previewSelected());
        downloadsPanel=new DownloadsPanel(this,this::recoverFailedDownload);root.addView(downloadsPanel,new LinearLayout.LayoutParams(-1,0,1));
        downloadsPanel.setVisibility(View.GONE);
        searchPanel=new ReverseSearchPanel(this,url->newTab(url));root.addView(searchPanel,new LinearLayout.LayoutParams(-1,0,1));searchPanel.setVisibility(View.GONE);
        activatePage(browserSession.selected(),true);
        updater=new Updater(this,ignored->{if(!destroying){UiIcons.setIcon(menu,updater!=null&&updater.available()?R.drawable.ic_menu_update:R.drawable.ic_menu,updater!=null&&updater.available()?"Meniu, actualizare disponibilă":"Meniu opțiuni SHIVA");}});
        if(state==null){handleSharedIntent(getIntent());if(getIntent().getBooleanExtra("show_downloads",false))showPanel(1);}
        updater.check(false);
    }

    private void showDownloads(boolean show){showPanel(show?1:0);}
    private void showPanel(int tab){
        if(tab!=0){landscapeVideo.exit();hideCustomVideo();if(fullBrowser)setFullscreen(false);captureCurrentPreview();}
        showingDownloads=tab==1;showingSearch=tab==2;
        if(current!=null&&current.hold!=null)current.hold.invalidate();
        if(web!=null){if(tab==0&&active)web.onResume();else if(tab!=0)web.onPause();}
        browserPanel.setVisibility(tab==0?View.VISIBLE:View.GONE);
        downloadsPanel.setVisibility(showingDownloads?View.VISIBLE:View.GONE);
        searchPanel.setVisibility(showingSearch?View.VISIBLE:View.GONE);searchPanel.panelVisible(showingSearch);
        UiIcons.select(browserTab,tab==0,PANEL,BLUE);UiIcons.select(downloadsTab,showingDownloads,PANEL,BLUE);UiIcons.select(searchTab,showingSearch,PANEL,BLUE);
        if(tab!=0){
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);address.clearFocus();
        }
        if(showingDownloads&&active)downloadsPanel.start();else downloadsPanel.stop();
        View visible=tab==0?browserPanel:tab==1?downloadsPanel:searchPanel;
        if(!android.animation.ValueAnimator.areAnimatorsEnabled())visible.setAlpha(1f);
        else{visible.animate().cancel();visible.setAlpha(.85f);visible.animate().alpha(1f).setDuration(120).start();}
    }
    private void handleSharedIntent(Intent intent){
        if(intent==null||!Intent.ACTION_SEND.equals(intent.getAction()))return;
        String mime=intent.getType();
        if(mime!=null&&mime.startsWith("image/")){
            Uri uri=null;try{uri=Build.VERSION.SDK_INT>=33?intent.getParcelableExtra(Intent.EXTRA_STREAM,Uri.class):intent.getParcelableExtra(Intent.EXTRA_STREAM);}catch(Exception ignored){}
            if(uri==null&&intent.getClipData()!=null&&intent.getClipData().getItemCount()>0)uri=intent.getClipData().getItemAt(0).getUri();
            if(uri!=null){showPanel(2);searchPanel.importImage(uri);}
        }else{String shared=intent.getStringExtra(Intent.EXTRA_TEXT);if(shared!=null)open(shared);}
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);handleSharedIntent(intent);if(intent.getBooleanExtra("show_downloads",false))showPanel(1);}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==MediaDestination.PICK_FOLDER&&resultCode==RESULT_OK&&data!=null){MediaDestination.accept(this,data);return;}
        if(requestCode==ReverseSearchPanel.PICK_PHOTO&&resultCode==RESULT_OK&&data!=null&&data.getData()!=null){
            showPanel(2);searchPanel.importImage(data.getData());
        }
    }

    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(ThemePrefs.color(this,color));d.setCornerRadius(dp(radius));return d;}
    private TextView label(String t,int size,int color){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;}
    private Button button(String text,int color){
        Button b=new Button(this);b.setText(text);b.setTextColor(Color.WHITE);b.setTextSize(12);b.setAllCaps(false);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(8),0,dp(8),0);b.setBackground(round(color,12));return b;
    }

    private void saveSession(boolean durable){if(browserSession!=null&&browserStorage!=null)browserStorage.save(browserSession,durable);}
    private void showMenu(){
        PopupMenu popup=new PopupMenu(this,menu);
        android.view.Menu m=popup.getMenu();
        m.add(0,1,0,"AdBlock"+(current!=null&&adBlockEnabled?" ("+(current.blockedAds.get()+current.blockedPopups+current.blockedRedirects)+" blocate)":"")).setIcon(R.drawable.ic_shield).setCheckable(true).setChecked(adBlockEnabled);
        m.add(0,2,1,"Diagnostic / Error log").setIcon(R.drawable.ic_report);
        m.add(0,3,2,updater==null?"Update":updater.label()).setIcon(R.drawable.ic_reload);
        BrowserSession.Page page=browserSession.selected();
        boolean bookmarked=browserSession.findBookmark(page.url)!=null;
        m.add(0,4,3,bookmarked?"Elimină bookmark":"Salvează pagina").setIcon(R.drawable.ic_bookmark).setEnabled(BrowserSession.safeUrl(page.url));
        m.add(0,5,4,"Bookmark-uri ("+browserSession.bookmarks().size()+")").setIcon(R.drawable.ic_bookmark);
        m.add(0,6,5,"Taburi ("+browserSession.pages().size()+")").setIcon(R.drawable.ic_tabs);
        m.add(0,7,6,"Tab nou").setIcon(R.drawable.ic_add);
        m.add(0,9,7,"Copiază adresa").setIcon(R.drawable.ic_copy).setEnabled(BrowserSession.safeUrl(page.url));
        m.add(0,10,8,"Distribuie pagina").setIcon(R.drawable.ic_share).setEnabled(BrowserSession.safeUrl(page.url));
        m.add(0,11,9,"Cookie-uri terțe • site").setIcon(R.drawable.ic_key).setCheckable(true)
            .setChecked(cookiePolicy.thirdParty(page.url)).setEnabled(BrowserSession.safeUrl(page.url));
        m.add(0,12,10,"Galerie multimedia").setIcon(R.drawable.ic_image_search);
        m.add(0,13,11,"Incognito").setIcon(R.drawable.ic_shield);
        m.add(0,14,12,"Istoric").setIcon(R.drawable.ic_clock);
        m.add(0,15,13,"Opțiuni site / browser").setIcon(R.drawable.ic_browser);
        m.add(0,16,14,"Setări SHIVA").setIcon(R.drawable.ic_menu);
        m.add(0,17,15,"Deschide în browser extern").setIcon(R.drawable.ic_external).setEnabled(BrowserSession.safeUrl(page.url));
        m.add(0,18,16,sites.excepted(page.url)?"AdBlock site: pornește":"AdBlock site: oprește")
            .setIcon(R.drawable.ic_shield).setEnabled(BrowserSession.safeUrl(page.url)&&adBlockEnabled);
        m.add(0,21,17,"Smart Link Resolver").setIcon(R.drawable.ic_external).setCheckable(true).setChecked(smartLinksEnabled());
        if(smartLinksEnabled())m.add(0,22,18,"Stare și istoric Smart Link").setIcon(R.drawable.ic_clock);
        m.add(0,19,17,"Urmărește redirecționările").setIcon(R.drawable.ic_external).setEnabled(BrowserSession.safeUrl(page.url));
        m.add(0,20,18,"Navigare autentificată (browser)").setIcon(R.drawable.ic_key).setEnabled(BrowserSession.safeUrl(page.url));
        m.add(0,8,19,"Licențe open-source").setIcon(R.drawable.ic_info);
        if(Build.VERSION.SDK_INT>=29)popup.setForceShowIcon(true);
        popup.setOnMenuItemClickListener(item->{
            switch(item.getItemId()){
                case 1:
                    adBlockEnabled=!adBlockEnabled;settings.edit().putBoolean("adblock",adBlockEnabled).apply();
                    toast(adBlockEnabled?"AdBlock activat":"AdBlock dezactivat");
                    for(PageRuntime p:runtimes.values()){
                        p.navigation.sync(p.state.url);applySite(p,p.state.url);
                    }
                    if(current!=null&&BrowserSession.safeUrl(current.state.url))reloadPage();return true;
                case 2:diagnosePage();return true;
                case 3:if(updater!=null)updater.click();return true;
                case 4:toggleBookmark();return true;
                case 5:showBookmarks();return true;
                case 6:showTabList();return true;
                case 7:newTab("");return true;
                case 8:showLicenses();return true;
                case 9:copyPage();return true;
                case 10:sharePage();return true;
                case 11:toggleSiteCookies();return true;
                case 12:startActivity(new Intent(this,GalleryActivity.class));return true;
                case 13:startActivity(new Intent(this,PrivateBrowserActivity.class).putExtra(PageTranslation.PREFERENCE,autoTranslate()));return true;
                case 14:showHistory();return true;
                case 15:showBrowserOptions();return true;
                case 16:showSettings();return true;
                case 17:if(BrowserAuthentication.externalRequired(page.url))offerAuthentication(current,page.url);else openExternalBrowser(page.url);return true;
                case 18:toggleAdBlockForSite(current);return true;
                case 19:offerRedirectChain(current,page.url);return true;
                case 21:
                    boolean enabled=!smartLinksEnabled();settings.edit().putBoolean(SmartLinkResolver.ENABLED,enabled).apply();
                    if(!enabled)for(PageRuntime tab:runtimes.values()){
                        if(tab.smartLink.resolving())tab.navigation.stopRedirectChain();
                        tab.smartLink.clear();
                    }
                    toast(enabled?"Smart Link Resolver activat.":"Smart Link Resolver dezactivat.");return true;
                case 22:showSmartLink(current);return true;
                case 20:
                    if(BrowserAuthentication.externalRequired(page.url))offerAuthentication(current,page.url);
                    else offerAuthenticatedBrowsing(page.url);
                    return true;
            }
            return false;
        });
        popup.show();
    }
    private void applySite(PageRuntime page,String url){
        page.adBlock=sites.adBlock(url,adBlockEnabled);page.guardNavigation=adBlockEnabled;refreshServiceWorkerFilter();
        page.view.getSettings().setSupportMultipleWindows(true);
        cookiePolicy.apply(page.view,url);
        if(page.regularAgent!=null){sites.apply(page.view,url,page.regularAgent);page.agent=page.view.getSettings().getUserAgentString();}
    }
    private void refreshServiceWorkerFilter(){serviceWorkerAdBlock=adBlockEnabled&&runtimes.values().stream().allMatch(p->p.closed||p.adBlock);}
    private void showHistory(){
        List<BrowserHistory.Entry> entries=browsingHistory.list();
        String[] items=new String[entries.size()];for(int i=0;i<items.length;i++){
            BrowserHistory.Entry e=entries.get(i);items[i]=e.title+"\n"+BrowserCookiePolicy.host(e.url)+" • "+new java.text.SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(e.time));
        }
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Istoric • "+items.length).setNegativeButton("Închide",null)
            .setNeutralButton("Șterge tot",(d,w)->new AlertDialog.Builder(this).setTitle("Ștergi istoricul?").setMessage("Taburile, bookmark-urile și conectările rămân.").setPositiveButton("Șterge",(x,y)->browsingHistory.clear()).setNegativeButton("Anulează",null).show());
        if(items.length==0)b.setMessage("Nicio pagină salvată.");else b.setItems(items,(d,i)->{
            BrowserHistory.Entry e=entries.get(i);new AlertDialog.Builder(this).setTitle(e.title).setItems(new String[]{"Deschide","Tab nou","Elimină din istoric"},(x,k)->{
                if(k==0)open(e.url);else if(k==1)newTab(e.url);else browsingHistory.remove(e.url);
            }).show();
        });b.show();
    }
    private void showBrowserOptions(){
        PageRuntime p=current;if(p==null)return;
        String u=p.state.url;
        String[] labels={sites.desktop(u)?"Mod mobil":"Mod desktop",sites.excepted(u)?"AdBlock site: pornește":"AdBlock site: oprește",
            "Extinde / potrivește pagina","Traducere pagină • "+(autoTranslate()?"EN automat":"manual"),"Caută în pagină","Suspendă celelalte taburi"};
        new AlertDialog.Builder(this).setTitle("Browser • opțiuni").setItems(labels,(d,i)->{
            if(i==0||i==1){if(!BrowserSession.safeUrl(u)){toast("Deschide întâi un site.");return;}
                if(i==1){toggleAdBlockForSite(p);return;}
                sites.toggleDesktop(u);applySite(p,u);p.navigation.sync(u);reloadPage();
            }else if(i==2){showPanel(0);setFullscreen(true);}
            else if(i==3){showPanel(0);if(p.translation!=null)p.translation.choose(autoTranslate());}
            else if(i==4){EditText q=new EditText(this);new AlertDialog.Builder(this).setTitle("Caută în pagină").setView(q).setPositiveButton("Caută",(x,y)->p.view.findAllAsync(q.getText().toString())).setNeutralButton("Următor",(x,y)->p.view.findNext(true)).setNegativeButton("Curăță",(x,y)->p.view.clearMatches()).show();}
            else{suspendInactive(true);toast("Taburile inactive au fost suspendate.");}
        }).setNegativeButton("Închide",null).show();
    }
    private void toggleAdBlockForSite(PageRuntime p){
        if(p==null||p.closed||p!=current||!BrowserSession.safeUrl(p.state.url))return;
        if(!adBlockEnabled){toast("AdBlock global este dezactivat.");return;}
        String url=p.state.url,host=BrowserCookiePolicy.host(url);
        if(sites.excepted(url)){
            sites.toggleAds(url);applySite(p,url);p.navigation.sync(url);reloadPage();return;
        }
        new AlertDialog.Builder(this).setTitle("Permiți reclame pe acest site?")
            .setMessage(host+" cere uneori dezactivarea AdBlock. Excepția se aplică numai acestui domeniu. Protecția împotriva redirecționărilor nesolicitate rămâne activă. Nu instala aplicații și nu introduce date pe destinații necunoscute.")
            .setPositiveButton("Permite pe site",(d,w)->{
                if(p!=current||p.closed||!BrowserCookiePolicy.host(p.state.url).equals(host)||sites.excepted(url))return;
                sites.toggleAds(url);applySite(p,url);p.navigation.sync(url);reloadPage();
            }).setNegativeButton("Anulează",null).show();
    }
    private boolean smartLinksEnabled(){return settings.getBoolean(SmartLinkResolver.ENABLED,false);}
    private boolean smartLinkPageVisible(PageRuntime tab,WebView view,String url){
        return tab==current&&!tab.closed&&tab.view==view&&view!=null&&Objects.equals(view.getUrl(),url)&&
            Objects.equals(tab.state.url,url)&&smartLinksEnabled()&&active&&!showingSearch&&!showingDownloads&&lockOverlay==null;
    }
    private void showSmartLink(PageRuntime tab){
        if(tab==null||tab.closed||!smartLinksEnabled())return;
        String url=tab.state.url;
        WebView view=tab.view;
        if(SmartLinkResolver.Provider.detect(url)!=null&&smartLinkPageVisible(tab,view,url)){
            try(InputStream asset=getAssets().open("smart_link_status.js");ByteArrayOutputStream data=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int read;
                while((read=asset.read(buffer))!=-1)data.write(buffer,0,read);
                String script="(function(){"+data.toString("UTF-8")+"\nreturn shivaShortLinkStatus("+JSONObject.quote(url)+");})()";
                view.evaluateJavascript(script,result->{
                    if(smartLinkPageVisible(tab,view,url))showSmartLinkDetails(tab,url,view,script,result);
                });
                return;
            }catch(IOException ignored){}
        }
        showSmartLinkDetails(tab,url,view,null,null);
    }
    private void showSmartLinkDetails(PageRuntime tab,String url,WebView view,String script,String inspection){
        String destination=tab.smartLink.destination(url);
        AlertDialog.Builder details=new AlertDialog.Builder(this).setTitle("Smart Link Resolver")
            .setMessage(tab.smartLink.status(url)).setNegativeButton("Închide",null)
            .setNeutralButton("Istoric",(dialog,which)->showSmartLinkHistory());
        if(destination!=null)details.setPositiveButton("Copiază linkul",(dialog,which)->{
            if(tab==current&&tab.smartLink.destination(tab.state.url)!=null)copyPage();
        });
        else if(tab.guardNavigation&&SmartLinkResolver.Provider.detect(url)!=null&&!tab.smartLink.resolving())
            details.setPositiveButton("Urmărește linkul",(dialog,which)->{
                if(tab==current&&Objects.equals(tab.state.url,url))offerRedirectChain(tab,url);
            });
        AlertDialog dialog=details.show();
        if(script!=null)updateSmartLinkDetails(tab,url,view,script,dialog,inspection,SystemClock.uptimeMillis()+600000);
    }
    private void updateSmartLinkDetails(PageRuntime tab,String url,WebView view,String script,AlertDialog dialog,
                                        String inspection,long deadline){
        if(!dialog.isShowing()||!smartLinkPageVisible(tab,view,url))return;
        String message=tab.smartLink.status(url);
        boolean waiting=false,timing=false;
        if(inspection!=null){
            try{
                JSONObject hints=new JSONObject(inspection);
                int seconds=hints.optInt("seconds",-1);
                String action=hints.optString("action");
                if(hints.optBoolean("challenge")){
                    waiting=true;
                    message+="\nFinalizează verificarea CAPTCHA pe pagina serviciului.";
                }else if(seconds>0&&seconds<=600){
                    waiting=true;
                    timing=true;
                    message+="\nTimp afișat de pagină: "+seconds+" s.";
                }else if(Arrays.asList("continue","next","get link","proceed").contains(action)){
                    waiting=true;
                    message+="\nButon găsit pe pagină: "+action+".";
                }
            }catch(JSONException ignored){}
        }
        dialog.setMessage(message);
        Button follow=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if(follow!=null&&tab.smartLink.destination(url)==null)follow.setEnabled(!waiting);
        if(timing&&SystemClock.uptimeMillis()<deadline)handler.postDelayed(()->{
            if(dialog.isShowing()&&smartLinkPageVisible(tab,view,url))
                view.evaluateJavascript(script,result->updateSmartLinkDetails(tab,url,view,script,dialog,result,deadline));
        },1000);
    }
    private void handleSmartLinkConnectionError(PageRuntime tab,WebView view,WebResourceRequest request,int error){
        String url=request.getUrl().toString();
        boolean transientError=error==WebViewClient.ERROR_CONNECT||error==WebViewClient.ERROR_TIMEOUT||
            error==WebViewClient.ERROR_IO||error==WebViewClient.ERROR_HOST_LOOKUP;
        Object retryTicket=transientError&&"GET".equals(request.getMethod()) ?
            tab.smartLink.deferTransientFailure(url) : null;
        if(retryTicket==null){
            tab.smartLink.failed(url,"Conexiunea a eșuat. Redeschide linkul pentru a reîncerca.");
            return;
        }
        handler.postDelayed(()->{
            if(tab!=current||tab.closed||view!=tab.view||!active||showingSearch||showingDownloads||
                    lockOverlay!=null||!smartLinksEnabled()||!tab.guardNavigation||
                    !Objects.equals(tab.state.url,url)||!Objects.equals(tab.navigation.approved(),url)){
                tab.smartLink.cancelRetry(retryTicket);
                return;
            }
            if(!tab.smartLink.retry(retryTicket))return;
            tab.navigation.begin(url,false);
            if(tab.navigation.startRedirectChain(url,SystemClock.uptimeMillis()))loadApproved(tab,url);
            else tab.smartLink.failed(url,"Redirecționarea necesită o nouă confirmare.");
        },3000);
    }
    private void showSmartLinkHistory(){
        List<BrowserHistory.Entry> entries=smartLinkHistory.list();
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Istoric Smart Link")
            .setNegativeButton("Închide",null);
        if(entries.isEmpty())dialog.setMessage("Nicio destinație salvată.");
        else{
            String[] labels=new String[entries.size()];for(int i=0;i<entries.size();i++)labels[i]=entries.get(i).url;
            dialog.setItems(labels,(d,i)->open(entries.get(i).url))
                .setNeutralButton("Șterge istoricul",(d,w)->smartLinkHistory.clear());
        }
        dialog.show();
    }
    private void offerRedirectChain(PageRuntime p,String url){
        if(p==null||p.closed||p!=current||!BrowserSession.safeUrl(url))return;
        final String target=DirectFileLink.downloadUrl(url);
        if(!p.guardNavigation){toast("Redirecționările normale sunt deja permise cu AdBlock global oprit.");return;}
        if(!NavigationGuard.chainTarget(target)){toast("Această adresă necesită verificare individuală.");return;}
        new AlertDialog.Builder(this).setTitle("Urmărești redirecționările?")
            .setMessage("Pornește de la "+BrowserCookiePolicy.host(target)+". SHIVA poate urma cel mult 8 redirecționări HTTPS consecutive, timp de 60 de secunde. Nu apasă reclame, nu rezolvă CAPTCHA și nu ocolește verificări.")
            .setPositiveButton("Continuă",(d,w)->{
                if(p!=current||p.closed||!p.guardNavigation)return;
                p.navigation.begin(target,true);
                if(!p.navigation.startRedirectChain(target,SystemClock.uptimeMillis())){toast("Această adresă nu permite urmărire automată.");return;}
                if(smartLinksEnabled())p.smartLink.begin(url,target);
                loadApproved(p,target);
            }).setNegativeButton("Anulează",null).show();
    }
    private boolean autoTranslate(){return settings.getBoolean(PageTranslation.PREFERENCE,true);}
    private void toggleAutomaticTranslation(){
        boolean enabled=!autoTranslate();settings.edit().putBoolean(PageTranslation.PREFERENCE,enabled).apply();
        for(PageRuntime p:runtimes.values())if(p.translation!=null)p.translation.globalChanged(enabled);
        if(enabled&&current!=null&&current.translation!=null&&current.progress>=100)current.translation.tick(true);
        toast(enabled?"Traducere automată în engleză activată.":"Traducere automată oprită. Textul original a fost restaurat.");
    }
    private void showSettings(){
        String[] options={"Temă • "+ThemePrefs.NAMES[ThemePrefs.index(this)],"Folder de salvare • "+MediaDestination.label(this),
            "Curăță cache browser","Blocare aplicație • "+(AppLock.enabled(this,"app")?"ON":"OFF"),
            "Blocare galerie • "+(AppLock.enabled(this,"gallery")?"ON":"OFF"),"Suspendare automată • "+(settings.getBoolean("suspend_tabs",true)?"ON":"OFF"),"Traducere automată → English • "+(autoTranslate()?"ON":"OFF")};
        new AlertDialog.Builder(this).setTitle("Setări SHIVA").setItems(options,(d,i)->{
            if(i==0)new AlertDialog.Builder(this).setTitle("Temă și culori").setSingleChoiceItems(ThemePrefs.NAMES,ThemePrefs.index(this),(x,k)->{x.dismiss();ThemePrefs.set(this,k);saveSession(true);recreate();}).setNegativeButton("Anulează",null).show();
            else if(i==1)MediaDestination.choose(this);
            else if(i==2)new AlertDialog.Builder(this).setTitle("Curăță cache?").setMessage("Elimină miniaturile și cache-ul WebView, nu cookie-urile, istoricul sau descărcările.").setPositiveButton("Curăță",(x,y)->{tabPreviews.clear();if(web!=null)web.clearCache(true);toast("Cache curățat.");}).setNegativeButton("Anulează",null).show();
            else if(i==3||i==4){
                String key=i==3?"app":"gallery";boolean enabled=AppLock.enabled(this,key);
                authenticating=true;AppLock.authenticate(this,enabled?"Dezactivează blocarea":"Activează blocarea",()->{
                    authenticating=false;AppLock.set(this,key,!enabled);
                    if(key.equals("app")){lockNeeded=false;if(lockOverlay!=null){activityRoot.removeView(lockOverlay);lockOverlay=null;}if(enabled)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);}
                    toast(enabled?"Blocare oprită":"Blocare activată");
                },()->{authenticating=false;});
            }else if(i==6)toggleAutomaticTranslation();else{boolean on=!settings.getBoolean("suspend_tabs",true);settings.edit().putBoolean("suspend_tabs",on).apply();toast(on?"Suspendare automată activată":"Suspendare automată oprită");}
        }).setNegativeButton("Închide",null).show();
    }
    private void suspendInactive(boolean force){
        if(!force&&!settings.getBoolean("suspend_tabs",true))return;
        if(!force&&runtimes.size()<=4)return;
        long now=SystemClock.elapsedRealtime();List<PageRuntime> sorted=new ArrayList<>(runtimes.values());sorted.sort(Comparator.comparingLong(p->p.lastUsed));
        for(PageRuntime p:sorted){
            if(p==current||p.reload!=null||(!force&&(now-p.lastUsed<120000||runtimes.size()<=4)))continue;
            runtimes.remove(p.state);destroyPage(p);
        }
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW&&settings!=null&&settings.getBoolean("suspend_tabs",true))suspendInactive(true);}
    private void setFullscreen(boolean enabled){
        if(!enabled)landscapeVideo.exit();
        fullBrowser=enabled;if(!enabled&&pageHost!=null)pageHost.fit(BrowserViewport.NORMAL);
        renderFullscreen();
    }
    private void renderFullscreen(){
        LandscapeVideo.Mode mode=landscapeVideo==null?LandscapeVideo.Mode.NONE:landscapeVideo.mode();
        boolean enabled=fullBrowser||customVideo!=null||mode!=LandscapeVideo.Mode.NONE;
        int visibility=enabled?View.GONE:View.VISIBLE;
        for(View v:new View[]{topBar,tabBar,addressBar,bottomBar})if(v!=null)v.setVisibility(visibility);
        boolean expanded=enabled&&customVideo==null&&mode!=LandscapeVideo.Mode.VIDEO;
        if(progress!=null&&current!=null)renderProgress(current);
        if(expandedBar!=null){expandedBar.setVisibility(expanded?View.VISIBLE:View.GONE);expandedBar.refresh();}
        if(enabled&&address!=null){address.clearFocus();((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);}
        BrowserViewport.immersive(this,enabled);
    }
    private void hideCustomVideo(){
        if(customVideo!=null){activityRoot.removeView(customVideo);customVideo=null;WebChromeClient.CustomViewCallback cb=customVideoCallback;customVideoCallback=null;if(cb!=null)cb.onCustomViewHidden();renderFullscreen();}
    }
    private boolean mayRotateVideo(PageRuntime page){
        return active&&!destroying&&screenOrientation==Configuration.ORIENTATION_LANDSCAPE&&page!=null&&page==current&&!page.closed&&page.reload==null&&page.view==web&&customVideo==null&&lockOverlay==null&&tabDialog==null&&!page.authPrompt&&!showingDownloads&&!showingSearch&&mediaPreview==null&&BrowserSession.safeUrl(page.state.url)&&!BrowserAuthentication.sensitive(page.state.url);
    }
    @Override public void onConfigurationChanged(Configuration configuration){
        super.onConfigurationChanged(configuration);
        int old=screenOrientation;screenOrientation=configuration.orientation;
        if(old==screenOrientation)return;
        if(current!=null&&current.hold!=null)current.hold.invalidate();
        if(screenOrientation==Configuration.ORIENTATION_LANDSCAPE){
            PageRuntime page=current;
            if(mayRotateVideo(page))landscapeVideo.enter(page.view,()->mayRotateVideo(page));
            if(customVideo!=null)renderFullscreen();
        }else if(screenOrientation==Configuration.ORIENTATION_PORTRAIT){
            landscapeVideo.exit();hideCustomVideo();
        }
    }
    private void coverLock(){
        if(activityRoot==null||lockOverlay!=null)return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout l=vertical();l.setBackgroundColor(ThemePrefs.color(this,BG));l.setGravity(Gravity.CENTER);
        TextView t=label("SHIVA • blocat",21,LIGHT);l.addView(t);
        Button unlock=button("Deblochează",BLUE);l.addView(unlock,new LinearLayout.LayoutParams(dp(160),dp(48)));unlock.setOnClickListener(v->requestUnlock());
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(activityRoot.getWindowToken(),0);l.setClickable(true);lockOverlay=l;activityRoot.addView(l,new FrameLayout.LayoutParams(-1,-1));
    }
    private void requestUnlock(){
        if(authenticating||!AppLock.enabled(this,"app"))return;
        coverLock();authenticating=true;
        AppLock.authenticate(this,"Deblochează SHIVA",()->{
            authenticating=false;lockNeeded=false;
            if(lockOverlay!=null){activityRoot.removeView(lockOverlay);lockOverlay=null;}
            resumeInterruptedDownloads();
        },()->{authenticating=false;lockNeeded=true;});
    }
    private void toggleSiteCookies(){
        PageRuntime page=current;if(page==null||!BrowserSession.safeUrl(page.state.url))return;
        String url=page.state.url;boolean enabled=cookiePolicy.thirdParty(url);
        if(enabled){cookiePolicy.setThirdParty(url,false);cookiePolicy.apply(page.view,url);reloadPage();toast("Cookie-uri terțe dezactivate pentru acest site.");return;}
        new AlertDialog.Builder(this).setTitle("Cookie-uri terțe")
            .setMessage("Permiți cookie-uri de la servicii integrate doar pe "+BrowserCookiePolicy.host(url)+"? Pot fi necesare pentru conectarea printr-un furnizor extern, dar pot permite și urmărirea. Nu prelungesc sesiunile expirate.")
            .setPositiveButton("Permite",(d,w)->{
                if(page==current&&!page.closed&&Objects.equals(url,page.state.url)){
                    cookiePolicy.setThirdParty(url,true);cookiePolicy.apply(page.view,url);reloadPage();
                }
            }).setNegativeButton("Anulează",null).show();
    }
    private void copyPage(){
        String url=browserSession.selected().url;if(!BrowserSession.safeUrl(url))return;
        ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Adresă",url));toast("Adresă copiată.");
    }
    private void sharePage(){
        String url=browserSession.selected().url;if(!BrowserSession.safeUrl(url))return;
        Intent intent=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url);
        try{startActivity(Intent.createChooser(intent,"Distribuie pagina"));}catch(Exception e){toast("Distribuirea nu este disponibilă.");}
    }
    private void showLicenses(){
        new AlertDialog.Builder(this).setTitle("Licențe open-source")
            .setMessage("SHIVA • GPLv3. Motor: youtubedl-android 0.18.1 și yt-dlp "+YouTubeEngine.VERSION+". Codul sursă, licențele și instrucțiunile de compilare sunt în depozitul GitHub public.")
            .setPositiveButton("Cod și licențe",(d,w)->newTab("https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android"))
            .setNegativeButton("Închide",null).show();
    }
    private void toggleBookmark(){
        BrowserSession.Page p=browserSession.selected();
        if(!BrowserSession.safeUrl(p.url)){toast("Deschide mai întâi o pagină.");return;}
        BrowserSession.Bookmark saved=browserSession.findBookmark(p.url);
        if(saved!=null){browserSession.removeBookmark(saved);saveSession(true);toast("Bookmark eliminat.");}
        else if(browserSession.bookmark(p.url,p.label())){saveSession(true);toast("Pagina a fost salvată.");}
        else toast("Lista de bookmark-uri este plină.");
    }
    private void showBookmarks(){
        List<BrowserSession.Bookmark> items=new ArrayList<>(browserSession.bookmarks());
        if(items.isEmpty()){new AlertDialog.Builder(this).setTitle("Bookmark-uri").setMessage("Nu ai pagini salvate. Deschide o pagină și alege Salvează pagina din meniu.").setPositiveButton("OK",null).show();return;}
        String[] names=new String[items.size()];
        for(int i=0;i<items.size();i++){BrowserSession.Bookmark b=items.get(i);names[i]=b.label()+"\n"+b.url;}
        new AlertDialog.Builder(this).setTitle("Bookmark-uri").setItems(names,(d,which)->{
            BrowserSession.Bookmark b=items.get(which);
            new AlertDialog.Builder(this).setTitle(b.label()).setMessage(b.url)
                .setPositiveButton("Tab nou",(x,y)->newTab(b.url))
                .setNeutralButton("Deschide aici",(x,y)->open(b.url))
                .setNegativeButton("Șterge",(x,y)->{
                    new AlertDialog.Builder(this).setTitle("Șterge bookmark?").setMessage(b.label())
                        .setPositiveButton("Șterge",(c,n)->{browserSession.removeBookmark(b);saveSession(true);toast("Bookmark eliminat.");}).setNegativeButton("Anulează",null).show();
                }).show();
        }).setNegativeButton("Închide",null).show();
    }
    private void showTabList(){
        if(tabDialog!=null&&tabDialog.isShowing())return;
        captureCurrentPreview();
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);
        address.clearFocus();
        Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);tabDialog=dialog;
        LinearLayout body=vertical();body.setPadding(dp(10),dp(8),dp(10),dp(6));body.setBackgroundColor(ThemePrefs.color(this,BG));
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);body.addView(bar,new LinearLayout.LayoutParams(-1,dp(48)));
        tabGridTitle=label("Taburi",20,LIGHT);tabGridTitle.setTypeface(null,Typeface.BOLD);bar.addView(tabGridTitle,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton erase=UiIcons.button(this,R.drawable.ic_trash,"Șterge miniaturile locale",PANEL);
        bar.addView(erase,new LinearLayout.LayoutParams(dp(44),dp(44)));
        erase.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Șterge previzualizările?")
            .setMessage("Taburile, autentificările și bookmark-urile rămân. Miniaturile se vor genera la următoarea vizitare.")
            .setPositiveButton("Șterge",(d,w)->{tabPreviews.clear();renderTabGrid();}).setNegativeButton("Anulează",null).show());
        ImageButton add=UiIcons.button(this,R.drawable.ic_add,"Tab nou",BLUE);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(44),dp(44));ap.leftMargin=dp(4);bar.addView(add,ap);
        add.setOnClickListener(v->newTab(""));
        ImageButton close=UiIcons.button(this,R.drawable.ic_close,"Închide grila",PANEL);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(44),dp(44));cp.leftMargin=dp(4);bar.addView(close,cp);close.setOnClickListener(v->dialog.dismiss());
        // The adapter creates only visible rows, even with hundreds of saved tabs.
        tabGrid=new GridView(this);tabGrid.setNumColumns(getResources().getConfiguration().screenWidthDp>=600?3:2);
        tabGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);tabGrid.setHorizontalSpacing(dp(8));tabGrid.setVerticalSpacing(dp(8));
        tabGrid.setPadding(0,dp(8),0,dp(4));tabGrid.setClipToPadding(false);
        tabGridAdapter=new TabGridAdapter();tabGrid.setAdapter(tabGridAdapter);
        body.addView(tabGrid,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(body);
        dialog.setOnDismissListener(d->{if(tabDialog==dialog){tabDialog=null;tabGrid=null;tabGridAdapter=null;tabGridTitle=null;}});
        renderTabGrid();dialog.show();
        Window win=dialog.getWindow();if(win!=null){win.setLayout(-1,-1);win.setStatusBarColor(BG);win.setNavigationBarColor(BG);}
    }
    private void renderTabGrid(){
        if(tabGridAdapter==null)return;
        List<BrowserSession.Page> pages=new ArrayList<>(browserSession.pages());
        tabGridTitle.setText("Taburi · "+pages.size());
        tabGridAdapter.pages=pages;tabGridAdapter.notifyDataSetChanged();
    }
    private final class TabGridAdapter extends BaseAdapter {
        private List<BrowserSession.Page> pages=Collections.emptyList();
        @Override public int getCount(){return pages.size();}
        @Override public BrowserSession.Page getItem(int position){return pages.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public View getView(int position,View convertView,ViewGroup parent){
            BrowserSession.Page page=getItem(position);boolean selected=page==browserSession.selected();
            LinearLayout card=vertical();card.setPadding(dp(5),dp(5),dp(5),dp(5));
            GradientDrawable outline=round(PANEL,12);outline.setStroke(dp(selected?2:1),selected?0xff60a5fa:0xff2a384c);card.setBackground(outline);
            card.setLayoutParams(new AbsListView.LayoutParams(-1,-2));
            LinearLayout head=new LinearLayout(MainActivity.this);head.setGravity(Gravity.CENTER_VERTICAL);card.addView(head,new LinearLayout.LayoutParams(-1,dp(36)));
            TextView name=label(page.label(),12,selected?0xff93c5fd:LIGHT);name.setTypeface(null,Typeface.BOLD);name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setPadding(dp(4),0,0,0);
            head.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            ImageButton x=UiIcons.button(MainActivity.this,R.drawable.ic_close,"Închide tab "+page.label(),PANEL);x.setPadding(dp(8),dp(8),dp(8),dp(8));head.addView(x,new LinearLayout.LayoutParams(dp(36),dp(36)));
            x.setOnClickListener(v->closePage(page));
            FrameLayout preview=new FrameLayout(MainActivity.this);preview.setBackground(round(BG,8));preview.setClipToOutline(true);
            card.addView(preview,new LinearLayout.LayoutParams(-1,dp(150)));
            android.graphics.Bitmap thumb=tabPreviews.get(page);
            if(thumb!=null){
                ImageView image=new ImageView(MainActivity.this);image.setImageBitmap(thumb);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                preview.addView(image,new FrameLayout.LayoutParams(-1,-1));
            }else{
                LinearLayout placeholder=vertical();placeholder.setGravity(Gravity.CENTER);placeholder.setPadding(dp(6),0,dp(6),0);
                ImageView glyph=new ImageView(MainActivity.this);glyph.setImageResource(R.drawable.ic_browser);glyph.setAlpha(.6f);placeholder.addView(glyph,new LinearLayout.LayoutParams(dp(32),dp(32)));
                TextView hint=label(page.url.isEmpty()?"Tab nou":TabPreviewStore.previewable(page.url)?"Deschide pentru preview":"Previzualizare ascunsă",11,MUTED);hint.setGravity(Gravity.CENTER);placeholder.addView(hint);
                preview.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
            }
            PageRuntime runtime=runtimes.get(page);
            boolean pending=runtime!=null&&runtime.pendingPopupUrl!=null;
            String host=BrowserCookiePolicy.host(pending?runtime.pendingPopupUrl:page.url);
            TextView domain=label(host.isEmpty()?"Pagină goală":pending?"Confirmă • "+host:host,11,MUTED);domain.setSingleLine(true);domain.setEllipsize(android.text.TextUtils.TruncateAt.END);domain.setPadding(dp(4),dp(5),dp(4),dp(1));card.addView(domain);
            View.OnClickListener select=v->{if(tabDialog!=null)tabDialog.dismiss();showPanel(0);activatePage(page,true);};
            preview.setOnClickListener(select);name.setOnClickListener(select);domain.setOnClickListener(select);
            preview.setContentDescription("Deschide tab "+page.label());preview.setFocusable(true);
            return card;
        }
    }
    private void captureCurrentPreview(){
        PageRuntime page=current;
        if(page==null||page.closed||!active||showingDownloads||showingSearch||page.reload!=null||
                tabPreviews==null||page.progress<70||!NavigationGuard.sameDocument(page.state.url,page.view.getUrl()))return;
        checkPreview(page,page.view,page.state.url);
    }
    private void checkPreview(PageRuntime page,WebView view,String url){
        // No thumbnails of known sign-in routes or pages exposing password/OTP/payment fields.
        page.lastPreviewCheck=SystemClock.elapsedRealtime();
        if(BrowserAuthentication.sensitive(url)||!TabPreviewStore.previewable(url)){
            tabPreviews.remove(page.state.id);return;
        }
        if(page!=current||!active||showingDownloads||showingSearch||page.closed||view!=page.view)return;
        long gen=page.generation;
        try{
            view.evaluateJavascript("(function(){try{return !document.querySelector('input[type=password],input[autocomplete=one-time-code],input[autocomplete=current-password],input[autocomplete=new-password],input[autocomplete^=cc-]')}catch(e){return false}})()",safe->{
                if(page.closed||page.view!=view||page.generation!=gen||!Objects.equals(page.state.url,url))return;
                if(!"true".equals(safe)){tabPreviews.remove(page.state.id);if(tabGrid!=null)renderTabGrid();return;}
                if(page==current&&active&&!showingDownloads&&!showingSearch&&NavigationGuard.sameDocument(url,view.getUrl())){
                    tabPreviews.capture(page.state,view);
                    if(tabGrid!=null)renderTabGrid();
                }
            });
        }catch(RuntimeException ignored){}
    }
    private void linkOptions(PageRuntime page,String url){
        if(page!=current||!BrowserSession.safeUrl(url)||showingDownloads||showingSearch)return;
        new AlertDialog.Builder(this).setTitle("Link")
            .setItems(new String[]{"Deschide în tab nou","Deschide aici","Copiază linkul","Urmărește redirecționările"},(d,i)->{
                if(i==0)newTab(url);else if(i==1)open(url);else if(i==3)offerRedirectChain(page,url);else{
                    ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Link",url));toast("Link copiat.");
                }
            }).setNegativeButton("Anulează",null).show();
    }
    private BrowserSession.Page newTab(String url){
        BrowserSession.Page p=browserSession.add(DirectFileLink.downloadUrl(url));
        if(p==null){toast("Adresa tabului nu este validă.");return null;}
        // Lazy background tab: no WebView, panel change, keyboard or playback until selected.
        renderTabs(false);saveSession(true);toast("Tab nou în fundal");
        return p;
    }
    private PageRuntime createPageRuntime(BrowserSession.Page page){
        PageRuntime runtime=new PageRuntime(page);runtimes.put(page,runtime);
        runtime.view=new WebView(this);runtime.view.setBackgroundColor(ThemePrefs.color(this,BG));
        runtime.view.setVisibility(View.GONE);
        pageHost.addView(runtime.view,new FrameLayout.LayoutParams(-1,-1));configureBrowser(runtime);
        return runtime;
    }
    private void activatePage(BrowserSession.Page page,boolean load){
        if(page==null||!browserSession.select(page))return;
        if(current!=null&&current.state!=page){
            landscapeVideo.exit();hideCustomVideo();
            current.lastUsed=SystemClock.elapsedRealtime();
            captureCurrentPreview();
            if(current.hold!=null)current.hold.invalidate();
            current.view.onPause();current.view.setVisibility(View.GONE);
        }
        PageRuntime runtime=runtimes.get(page);boolean create=runtime==null;
        if(create)runtime=createPageRuntime(page);
        current=runtime;runtime.lastUsed=SystemClock.elapsedRealtime();web=runtime.view;web.setVisibility(View.VISIBLE);
        if(active&&!showingDownloads&&!showingSearch)web.onResume();else web.onPause();
        address.setText(page.url);address.clearFocus();downloadReady();
        renderTabs(true);refreshSources();renderProgress(runtime);saveSession(false);
        if(runtime.pendingPopupUrl!=null){
            PageRuntime pending=runtime;handler.post(()->promptPendingPopup(pending));
        }
        if(create&&load&&!page.url.isEmpty()){
            if(BrowserAuthentication.externalRequired(page.url)){PageRuntime auth=runtime;handler.post(()->{if(auth==current&&!auth.closed)offerAuthentication(auth,page.url);});}
            else{runtime.navigation.begin(page.url,false);applySite(runtime,page.url);web.loadUrl(page.url);}
        }
    }
    private void destroyPage(PageRuntime runtime){
        if(runtime==null||runtime.closed)return;
        if(runtime==current){landscapeVideo.exit();hideCustomVideo();closePreview();}runtime.reload=null;runtime.closed=true;refreshServiceWorkerFilter();runtime.generation++;cancelYouTubeProbe(runtime);if(runtime.hold!=null)runtime.hold.close();
        if(runtime.translation!=null)runtime.translation.close();pageHost.removeView(runtime.view);runtime.view.destroy();
    }
    private void closePage(BrowserSession.Page page){
        boolean selected=page==browserSession.selected();
        PageRuntime runtime=runtimes.remove(page);destroyPage(runtime);
        if(!browserSession.close(page))return;
        tabPreviews.remove(page.id);
        if(selected){current=null;web=null;activatePage(browserSession.selected(),true);}
        else renderTabs(false);
        saveSession(true);
    }
    private void renderTabs(boolean scroll){
        if(currentTabTitle==null||tabOverview==null||browserSession==null)return;
        BrowserSession.Page page=browserSession.selected();int count=browserSession.pages().size();
        currentTabTitle.setText(page.label());currentTabTitle.setContentDescription("Tab curent: "+page.label()+". Afișează taburile.");
        tabOverview.setText(String.valueOf(count));tabOverview.setContentDescription("Afișează "+count+" taburi");tabOverview.setTooltipText("Taburi deschise");
        if(tabGrid!=null)renderTabGrid();
    }
    private void renderProgress(PageRuntime p){
        if(current!=p)return;
        progress.setProgress(p.progress);progress.setVisibility(customVideo!=null||landscapeVideo.mode()==LandscapeVideo.Mode.VIDEO?View.GONE:p.progress<100?View.VISIBLE:View.INVISIBLE);
    }
    private void reloadPage(){
        PageRuntime p=current;if(p==null||p.closed||web==null)return;
        String target=PageReload.target(p.navigation.approved(),p.state.url,p.view.getUrl(),p.guardNavigation);
        if(target==null){toast("Deschide mai întâi o pagină.");return;}
        if(BrowserAuthentication.externalRequired(target)){offerAuthentication(p,target);return;}
        cancelReload(p);
        p.view.stopLoading();
        PageReload request=new PageReload(target);
        p.reload=request;
        p.reloadResult="Reîncărcare solicitată";
        p.fallbackPage=null;
        p.navigation.begin(target,false);
        resetPage(p);p.progress=0;renderProgress(p);
        startReload(p,request);
        handler.postDelayed(()->{
            if(p.closed||p.reload!=request||!request.retryIfIdle())return;
            p.reloadResult="WebView nu a început încărcarea; se reinițializează tabul.";
            // Recreate only the stalled tab. Cookies, bookmarks and trusted history stay intact.
            replaceBrowserView(p);
            p.navigation.begin(request.target,false);
            resetPage(p);p.progress=0;renderProgress(p);
            startReload(p,request);
        },4500);
        handler.postDelayed(()->{
            if(!p.closed&&p.reload==request){
                String reason=request.started()?"Pagina nu a afișat conținut nou în 25 secunde.":"WebView nu a pornit încărcarea, nici după reîncercare.";
                finishReload(p,reason,true);
            }
        },25000);
    }
    private void startReload(PageRuntime p,PageReload request){
        p.view.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
        if(p==current){if(active&&!showingDownloads&&!showingSearch)p.view.onResume();address.setText(request.target);refreshSources();}
        applySite(p,request.target);p.view.loadUrl(request.target);
    }
    private void replaceBrowserView(PageRuntime p){
        WebView previous=p.view;
        if(p.translation!=null)p.translation.close();
        if(p.hold!=null){p.hold.close();p.hold=null;}
        p.view=new WebView(this);p.view.setBackgroundColor(ThemePrefs.color(this,BG));
        pageHost.removeView(previous);
        previous.stopLoading();previous.destroy();
        pageHost.addView(p.view,new FrameLayout.LayoutParams(-1,-1));
        configureBrowser(p);
        if(p==current){
            web=p.view;web.setVisibility(View.VISIBLE);
            if(active&&!showingDownloads&&!showingSearch)web.onResume();else web.onPause();
        }else{p.view.setVisibility(View.GONE);p.view.onPause();}
    }
    private void cancelReload(PageRuntime p){
        if(p.reload!=null){p.reload=null;p.view.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);}
        p.reloadResult=null;
    }
    private void finishReload(PageRuntime p,String result,boolean error){
        PageReload request=p.reload;if(request==null)return;
        p.reload=null;p.reloadResult=result;
        p.view.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
        if(error){
            p.progress=100;renderProgress(p);
            journal.event("Reîncărcare pagină",request.target,result,
                "Verifică conexiunea, adresa și Error log. Poți încerca din nou cu ↻.");
        }
        if(p==current){refreshSources();if(active&&!showingDownloads&&!showingSearch)toast(result);}
    }
    private boolean backPage(){
        PageRuntime p=current;if(p==null||p.closed)return false;
        if(!p.guardNavigation){if(web.canGoBack()){cancelReload(p);web.goBack();return true;}return false;}
        String target=p.navigation.back();
        if(target==null){toast("Nu există o pagină anterioară în acest tab.");return true;}
        loadApproved(p,target);return true;
    }
    private void loadApproved(PageRuntime p,String url){
        if(p.closed)return;
        if(BrowserAuthentication.externalRequired(url)){offerAuthentication(p,url);return;}
        cancelReload(p);p.view.stopLoading();p.fallbackPage=null;
        if(browserSession.navigate(p.state,url,true)){resetPage(p);renderTabs(false);saveSession(false);}
        if(p==current)address.setText(url);
        applySite(p,url);p.view.loadUrl(url);
    }
    private void recoverNavigation(PageRuntime p,WebView w,String url){
        p.blockedRedirects++;w.stopLoading();
        String target=p.navigation.recover();
        if(target!=null)handler.post(()->{if(!p.closed&&w==p.view&&p.guardNavigation&&Objects.equals(target,p.navigation.approved())){applySite(p,target);w.loadUrl(target);}});
    }
    private void openExternalBrowser(String url){
        if(!BrowserSession.safeUrl(url))return;
        try{
            Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(url));i.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(i);
        }catch(ActivityNotFoundException e){toast("Nu este disponibil un browser extern.");}
    }
    // A real browser-owned tab is intentionally separate from SHIVA's WebViews.
    // No browser cookies or OAuth tokens are read, imported or exposed to media probes.
    private void openAuthenticatedBrowser(String url){
        if(!BrowserSession.safeUrl(url))return;
        try{
            String provider=CustomTabsClient.getPackageName(this,null);
            if(provider!=null){
                CustomTabsIntent tab=new CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .setShareState(CustomTabsIntent.SHARE_STATE_ON)
                    .build();
                tab.intent.setPackage(provider);
                tab.launchUrl(this,Uri.parse(url));
                return;
            }
        }catch(ActivityNotFoundException|SecurityException ignored){}
        openExternalBrowser(url);
    }
    private void offerAuthenticatedBrowsing(String url){
        if(!BrowserSession.safeUrl(url))return;
        new AlertDialog.Builder(this).setTitle("Navigare autentificată")
            .setMessage("Pagina se deschide într-un tab al browserului Android, cu sesiunea acelui browser. Conectarea rămâne acolo. Detecția video și AdBlock-ul SHIVA nu funcționează în acest tab. Poți distribui un link public în SHIVA din meniul browserului; cookie-urile și sesiunile private nu se transferă.")
            .setPositiveButton("Deschide tabul",(dialog,which)->openAuthenticatedBrowser(url))
            .setNegativeButton("Anulează",null).show();
    }
    private boolean canPromptPopup(PageRuntime p){
        return p!=null&&!p.closed&&p.popup&&p.state.url.isEmpty()&&p.pendingPopupUrl!=null&&current!=null&&
            (p==current||current.state==p.popupOpener)&&active&&!showingDownloads&&!showingSearch&&lockOverlay==null&&!isFinishing();
    }
    private boolean queuePopupTarget(PageRuntime p,String url,boolean get){
        if(!p.popup||!p.state.url.isEmpty()||!BrowserSession.safeUrl(url))return false;
        if(p.pendingPopupUrl!=null)return true;
        NavigationGuard.Decision decision=NavigationGuard.newWindowDestination(url,p.guardNavigation,get);
        if(decision==NavigationGuard.Decision.ALLOW)return false;
        if(decision==NavigationGuard.Decision.BLOCK){
            p.blockedRedirects++;
            handler.post(()->{if(!p.closed&&p.state.url.isEmpty()&&p.pendingPopupUrl==null)closePage(p.state);});
            return true;
        }
        // Keep only the first unapproved destination in memory; no hidden loading or token persistence.
        p.pendingPopupUrl=url;
        renderTabs(false);
        handler.post(()->promptPendingPopup(p));
        return true;
    }
    private void promptPendingPopup(PageRuntime p){
        if(!canPromptPopup(p)||p.linkPrompt||p.authPrompt)return;
        String raw=p.pendingPopupUrl;
        if(BrowserAuthentication.externalRequired(raw)){offerAuthentication(p,raw);return;}
        String target=DirectFileLink.downloadUrl(raw);
        p.requestedLinks++;p.linkPrompt=true;
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Deschizi această pagină în tab nou?")
            .setMessage("Destinație: "+Uri.parse(raw).getHost()+"\nTabul curent rămâne selectat.")
            .setPositiveButton("Deschide",(dialog,which)->{
                if(p.closed)return;
                p.pendingPopupUrl=null;p.popupOpener=null;
                p.approvedLinks++;p.navigation.confirm(target,false);loadApproved(p,target);
            }).setNegativeButton("Anulează",null).create();
        d.setOnDismissListener(dialog->{
            p.linkPrompt=false;
            if(!p.closed&&p.pendingPopupUrl!=null)closePage(p.state);
        });
        d.show();
    }
    private void offerAuthentication(PageRuntime p,String url){offerAuthentication(p,url,false);}
    private void offerAuthentication(PageRuntime p,String url,boolean manuallyEntered){
        if(p==null||p.closed||p.authPrompt||(p!=current&&!canPromptPopup(p))||isFinishing()||lockOverlay!=null)return;
        String origin=manuallyEntered?null:p.popupOrigin!=null?p.popupOrigin:p.state.url;
        String handoff=BrowserAuthentication.handoff(origin,url);
        p.authPrompt=true;BrowserCookiePolicy.flush();
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Conectare Google")
            .setMessage("Google nu permite autentificarea OAuth în WebView. Continuă pe site în tabul browserului Android și pornește conectarea de acolo. Poți rămâne în acel tab pentru navigarea autentificată. Sesiunea nu se copiază în SHIVA, iar detecția video și AdBlock-ul SHIVA nu funcționează în tabul browserului.")
            .setPositiveButton("Tab autentificat",(dialog,which)->{
                if(p.popup&&!p.closed)closePage(p.state);
                openAuthenticatedBrowser(handoff);
            }).setNeutralButton("Browser extern",(dialog,which)->{
                if(p.popup&&!p.closed)closePage(p.state);
                openExternalBrowser(handoff);
            }).setNegativeButton("Rămâi aici",(dialog,which)->{if(p.popup&&!p.closed)closePage(p.state);}).create();
        d.setOnDismissListener(dialog->{
            p.authPrompt=false;
            if(!p.closed&&p.pendingPopupUrl!=null)closePage(p.state);
        });d.show();
    }
    private void confirmExternalLink(PageRuntime p,String url,boolean continuation){
        if(p.linkPrompt||p!=current||!active||showingDownloads||showingSearch||!BrowserSession.safeUrl(url))return;
        if(AdBlockRules.blocksNavigation(Uri.parse(url).getHost()))return;
        p.requestedLinks++;p.linkPrompt=true;p.navigation.clearTap();
        String host=Uri.parse(url).getHost();
        String target=DirectFileLink.downloadUrl(url);
        String origin=p.state.url;
        boolean smartLink=smartLinksEnabled()&&SmartLinkResolver.Provider.detect(origin)!=null;
        boolean chain=(continuation||smartLink)&&NavigationGuard.chainTarget(target);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Deschizi această pagină?")
            .setMessage("Destinație: "+host+"\nProtecția navigării rămâne activă."+(chain?"\nUrmărirea automată permite maximum 8 redirecționări HTTPS în 60 de secunde.":""))
            .setPositiveButton("Deschide aici",(dialog,which)->{
                if(p==current&&!p.closed){
                    p.approvedLinks++;p.navigation.confirm(target,continuation);
                    if(smartLink&&smartLinksEnabled()&&Objects.equals(p.state.url,origin))p.smartLink.begin(origin,target);
                    loadApproved(p,target);
                }
            })
            .setNeutralButton(chain?"Urmărește lanțul":"Tab nou",(dialog,which)->{
                if(p!=current||p.closed)return;
                p.approvedLinks++;
                if(!chain){newTab(target);return;}
                p.navigation.confirm(target,true);
                if(!p.navigation.startRedirectChain(target,SystemClock.uptimeMillis())){toast("Redirecționarea necesită confirmare individuală.");return;}
                if(smartLink&&smartLinksEnabled()&&Objects.equals(p.state.url,origin))p.smartLink.begin(origin,target);
                loadApproved(p,target);
            })
            .setNegativeButton("Rămâi aici",null).create();
        d.setOnDismissListener(dialog->p.linkPrompt=false);d.show();
    }
    private void cosmetic(PageRuntime p){
        if(p.closed||BrowserAuthentication.sensitive(p.state.url))return;
        String css="ins.adsbygoogle,[data-ad-slot],[data-ad-unit],.ad-banner,.ad-overlay,.ad-popup,.advertisement,.advertising-banner,#ad-container,#ad-banner,#ad-overlay,iframe[src*='//pagead2.googlesyndication.com/'],iframe[src*='//googleads.g.doubleclick.net/']{display:none!important}";
        String script="(function(){let s=document.getElementById('shiva-ad-slots');"
            +(p.adBlock?"if(!s&&document.head){s=document.createElement('style');s.id='shiva-ad-slots';s.textContent="+JSONObject.quote(css)+";document.head.appendChild(s)}":"if(s)s.remove()")
            +"})()";
        p.view.evaluateJavascript(script,null);
    }
    private void closePreview(){if(mediaPreview!=null){mediaPreview.close();mediaPreview=null;}}
    private void resetPage(PageRuntime p){
        if(p.translation!=null)p.translation.navigation();
        if(p==current){landscapeVideo.exit();hideCustomVideo();closePreview();}p.primaryUrl=null;p.adUrls.clear();p.fragments.clear();p.manifestUrls.clear();p.observedRequests.clear();p.manifestError=null;
        cancelYouTubeProbe(p);p.youtubeId=null;p.youtubeError=null;p.youtubeLoading=false;
        p.generation++;p.sources.clear();p.observedStreams.clear();p.seenManifests.clear();p.selectedUrl=null;p.followBest=true;p.playerObserved=false;p.protectedPlayer=false;p.videoDetails="";p.declaredUrls.clear();p.earlyOrigins.clear();p.pendingManifests.clear();p.playbackHeight=0;p.blockedAds.set(0);
        if(p.hold!=null)p.hold.invalidate();if(current==p){downloadReady();refreshSources();}
    }
    private boolean alive(PageRuntime page,long gen){return !destroying&&!page.closed&&page.generation==gen;}
    private void configureBrowser(PageRuntime page){
        WebView view=page.view;
        BrowserViewport.configure(view);
        page.translation=new PageTranslation(this,view,()->active&&!destroying&&!page.closed&&page==current&&page.view==view&&!showingDownloads&&!showingSearch&&lockOverlay==null&&page.reload==null&&BrowserSession.safeUrl(page.state.url)&&!BrowserAuthentication.sensitive(page.state.url));
        WebSettings s=view.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        // Only gesture-created popups are admitted; the first destination still
        // goes through the navigation guard or explicit external auth handoff.
        s.setMediaPlaybackRequiresUserGesture(true);s.setSupportMultipleWindows(true);s.setJavaScriptCanOpenWindowsAutomatically(false);
        page.regularAgent=s.getUserAgentString();page.agent=page.regularAgent;
        applySite(page,page.state.url);
        view.setWebChromeClient(new WebChromeClient(){
            @Override public void onShowCustomView(View content,CustomViewCallback callback){
                if(page!=current||!active||customVideo!=null||lockOverlay!=null||showingDownloads||showingSearch){callback.onCustomViewHidden();return;}
                landscapeVideo.exit();customVideo=content;customVideoCallback=callback;activityRoot.addView(content,new FrameLayout.LayoutParams(-1,-1));renderFullscreen();
            }
            @Override public void onHideCustomView(){if(page==current)hideCustomVideo();}
            @Override public void onProgressChanged(WebView w,int n){if(page.closed||w!=page.view)return;page.progress=n;renderProgress(page);}
            @Override public void onReceivedTitle(WebView w,String title){
                if(!page.closed&&w==page.view&&BrowserSession.safeUrl(page.state.url)&&browserSession.rename(page.state,title)){renderTabs(page==current);saveSession(false);}
            }
            @Override public boolean onCreateWindow(WebView w,boolean dialog,boolean gesture,Message msg){
                if(page.closed||w!=page.view)return false;
                if(!gesture||page!=current||!active||lockOverlay!=null||page.closed||showingDownloads||showingSearch||!(msg.obj instanceof WebView.WebViewTransport)){page.blockedPopups++;return false;}
                BrowserSession.Page p=browserSession.add("");
                if(p==null)return false;
                // WebView needs a real transport for window.open/target=_blank, but it stays hidden.
                PageRuntime child=createPageRuntime(p);
                child.popup=true;child.popupOrigin=page.state.url;child.popupOpener=page.state;
                child.view.onPause();
                ((WebView.WebViewTransport)msg.obj).setWebView(child.view);msg.sendToTarget();
                renderTabs(false);saveSession(true);toast("Tab nou în fundal");return true;
            }
            @Override public void onCloseWindow(WebView window){if(!page.closed&&window==page.view&&page.popup)closePage(page.state);}
        });
        installManifestObserver(page,view);
        view.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){
                if(page.closed||w!=page.view)return true;
                Uri uri=req.getUrl();String targetUrl=uri.toString();
                if(BrowserSession.safeUrl(targetUrl)){
                    if(!req.isForMainFrame())return false;
                    if(queuePopupTarget(page,targetUrl,"GET".equals(req.getMethod())))return true;
                    if(BrowserAuthentication.externalRequired(targetUrl)){
                        boolean intentional=req.hasGesture()||req.isRedirect()&&page.navigation.loading()||page.popup&&page.state.url.isEmpty()||page.navigation.recentTap(SystemClock.uptimeMillis());
                        if(intentional&&page==current)offerAuthentication(page,targetUrl);else page.blockedRedirects++;
                        return true;
                    }
                    if(page==current&&active&&!showingDownloads&&!showingSearch&&page.guardNavigation&&page.navigation.followingRedirects()){
                        if(page.navigation.followRedirect(targetUrl,req.isRedirect(),"GET".equals(req.getMethod()),SystemClock.uptimeMillis())){
                            page.smartLink.redirected(targetUrl);applySite(page,targetUrl);return false;
                        }
                        if(req.isRedirect()&&page.smartLink.resolving()){
                            page.smartLink.failed(page.navigation.approved(),
                                "Lanțul s-a oprit. Verifică destinația sau redeschide pagina serviciului.");
                            return true;
                        }
                    }
                    if(!page.guardNavigation){
                        if(req.hasGesture()&&!req.isRedirect()&&page.reload!=null&&!NavigationGuard.sameDocument(page.reload.target,targetUrl))cancelReload(page);
                        applySite(page,targetUrl);return false;
                    }
                    boolean tapped=page==current&&page.navigation.recentTap(SystemClock.uptimeMillis());
                    boolean continuation=req.isRedirect()&&page.navigation.loading();
                    NavigationGuard.Decision decision=page.navigation.decide(targetUrl,req.hasGesture(),req.isRedirect(),tapped);
                    if(decision==NavigationGuard.Decision.ALLOW){
                        String directTarget=DirectFileLink.downloadUrl(targetUrl);
                        if(page==current&&!req.isRedirect()&&req.hasGesture()&&"GET".equals(req.getMethod())&&!targetUrl.equals(directTarget)){
                            page.navigation.begin(directTarget,true);loadApproved(page,directTarget);return true;
                        }
                        if((req.hasGesture()||tapped)&&!req.isRedirect()&&!NavigationGuard.sameDocument(page.navigation.approved(),targetUrl)){
                            cancelReload(page);page.navigation.begin(targetUrl,true);
                        }
                        applySite(page,targetUrl);return false;
                    }
                    if(decision==NavigationGuard.Decision.USER_LINK&&page==current&&active&&!showingDownloads&&!showingSearch){
                        confirmExternalLink(page,targetUrl,continuation);
                    }else page.blockedRedirects++;
                    return true;
                }
                if(req.isForMainFrame() && "fb".equalsIgnoreCase(uri.getScheme()) && "fullscreen_video".equals(uri.getHost())){
                    String id=uri.getLastPathSegment();
                    if(id!=null&&id.matches("[0-9]+")){
                        String target="https://www.facebook.com/reel/"+id+"/";
                        if(!target.equals(page.fallbackPage)&&(!page.guardNavigation||NavigationGuard.sameSite(page.state.url,target))){
                            page.fallbackPage=target;page.navigation.begin(target,true);w.loadUrl(target);
                        }
                    }
                }
                return true;
            }
            @Override public void onPageStarted(WebView w,String url,android.graphics.Bitmap icon){
                if(page.closed||w!=page.view)return;
                if(page.pendingPopupUrl!=null){w.stopLoading();return;}
                if(BrowserAuthentication.externalRequired(url)){
                    w.stopLoading();
                    if(!queuePopupTarget(page,url,false)&&page==current)offerAuthentication(page,url);
                    return;
                }
                if(page.guardNavigation&&!page.navigation.acceptStarted(url)){
                    if(!BrowserSession.safeUrl(url)){w.stopLoading();return;}
                    boolean tapped=page==current&&page.navigation.recentTap(SystemClock.uptimeMillis());
                    // Some navigations (for example form submissions) skip shouldOverrideUrlLoading.
                    NavigationGuard.Decision decision=page.navigation.decide(url,false,false,tapped);
                    if(decision==NavigationGuard.Decision.ALLOW&&tapped){
                        cancelReload(page);page.navigation.begin(url,true);
                    }else{
                        recoverNavigation(page,w,url);
                        if(decision==NavigationGuard.Decision.USER_LINK)confirmExternalLink(page,url,false);
                        return;
                    }
                }
                if(!page.guardNavigation)page.navigation.history(url);
                applySite(page,url);page.lastPreviewCheck=0;
                tabPreviews.remove(page.state.id);
                if(page.reload!=null&&BrowserSession.safeUrl(url)){page.reload.markStarted();page.reloadResult="Reîncărcare în curs";}
                else if(page.reload==null)page.reloadResult=null;
                resetPage(page);page.progress=0;renderProgress(page);
                if(BrowserSession.safeUrl(url)){
                    if(browserSession.navigate(page.state,url,true)){renderTabs(false);saveSession(false);}
                    if(page==current)address.setText(url);
                    long gen=page.generation;observeStream(page,url,null,gen);detect(page,url,null,0,0,gen);
                }
            }
            @Override public void doUpdateVisitedHistory(WebView w,String url,boolean reload){
                if(page.closed||w!=page.view||!BrowserSession.safeUrl(url)||BrowserAuthentication.externalRequired(url))return;
                if(page.guardNavigation&&!page.navigation.acceptHistory(url)){recoverNavigation(page,w,url);return;}
                page.navigation.history(url);
                if(browserSession.navigate(page.state,url,true)){
                    applySite(page,url);page.lastPreviewCheck=0;tabPreviews.remove(page.state.id);
                    resetPage(page);if(page==current)address.setText(url);renderTabs(false);saveSession(false);
                    long gen=page.generation;observeStream(page,url,null,gen);detect(page,url,null,0,0,gen);
                }
            }
            @Override public void onPageCommitVisible(WebView w,String url){
                if(page.closed||w!=page.view)return;
                if(BrowserSession.safeUrl(url)&&(!page.guardNavigation||NavigationGuard.sameDocument(page.navigation.approved(),url))){BrowserCookiePolicy.flush();checkPreview(page,w,url);}
                if(page.reload!=null&&page.reload.mayCommit()&&BrowserSession.safeUrl(url)
                        &&(!page.guardNavigation||NavigationGuard.sameDocument(page.navigation.approved(),url))){
                    finishReload(page,"Pagina a fost reîncărcată.",false);
                }
                if(BrowserSession.safeUrl(url)&&(!page.guardNavigation||NavigationGuard.sameDocument(page.navigation.approved(),url)))scanMedia(page);
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest request,WebResourceError error){
                if(!page.closed&&w==page.view&&request.isForMainFrame()&&page.smartLink.resolving())
                    handleSmartLinkConnectionError(page,w,request,error.getErrorCode());
                if(!page.closed&&w==page.view&&request.isForMainFrame()&&page.reload!=null&&page.reload.started()){
                    finishReload(page,"Reîncărcare eșuată: eroare WebView "+error.getErrorCode()+".",true);
                }
            }
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest request,WebResourceResponse response){
                if(!page.closed&&w==page.view&&request.isForMainFrame())page.smartLink.failed(request.getUrl().toString(),"Serverul a răspuns cu HTTP "+response.getStatusCode()+".");
                if(!page.closed&&w==page.view&&request.isForMainFrame()&&page==current&&active)
                    showDirectFileError(page,request.getUrl().toString(),response.getStatusCode());
                if(!page.closed&&w==page.view&&request.isForMainFrame()&&page.reload!=null&&page.reload.started()){
                    finishReload(page,"Reîncărcare eșuată: HTTP "+response.getStatusCode()+".",true);
                }
            }
            @Override public void onPageFinished(WebView w,String url){
                if(page.closed||w!=page.view||BrowserAuthentication.externalRequired(url)||
                        (page.guardNavigation&&!Objects.equals(page.navigation.approved(),url)))return;
                page.navigation.finished(url);
                browsingHistory.visit(url,page.state.label());
                if(NavigationGuard.sameDocument(w.getUrl(),url)){
                    String history=SmartLinkResolver.historyUrl(page.smartLink.finished(url));
                    if(history!=null)smartLinkHistory.visit(history,page.state.label());
                }
                cosmetic(page);BrowserCookiePolicy.flush();checkPreview(page,w,url);scanMedia(page);saveSession(false);
                if(page.translation!=null&&BrowserSession.safeUrl(url))page.translation.tick(autoTranslate());
            }
            @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail detail){
                if(page.closed||w!=page.view)return true;
                if(page.reload!=null)journal.event("Reîncărcare pagină",page.reload.target,"Procesul WebView s-a oprit în timpul reîncărcării.","Apasă ↻ pentru a încărca din nou adresa tabului.");
                boolean selected=page==current;runtimes.remove(page.state);destroyPage(page);
                if(selected){current=null;web=null;refreshSources();
                    handler.post(()->{if(!destroying&&current==null&&browserSession.selected()==page.state){
                        activatePage(page.state,false);toast("Pagina a fost oprită de WebView. Apasă ↻ pentru a o reîncărca.");
                    }});
                }
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
                if(page.closed||w!=page.view)return blockedResponse();
                Uri requestUrl=req.getUrl();
                if(AdBlockRules.blocks(requestUrl.getHost(),page.adBlock,req.isForMainFrame())){
                    page.blockedAds.incrementAndGet();return blockedResponse();
                }
                if(!page.closed&&!BrowserAuthentication.sensitive(page.state.url)&&!BrowserAuthentication.sensitive(requestUrl.toString())&&"GET".equals(req.getMethod())){
                    String url=requestUrl.toString();
                    long gen=page.generation;
                    page.observedRequests.record(url);
                    String accept=null;
                    for(Map.Entry<String,String> header:req.getRequestHeaders().entrySet())if("Accept".equalsIgnoreCase(header.getKey())){accept=header.getValue();break;}
                    observeStream(page,url,accept,gen);detect(page,url,null,0,0,gen);
                }
                return null;
            }
        });
        view.setDownloadListener((u,a,c,m,l)->{
            if(page.closed||view!=page.view)return;
            long gen=page.generation;
            observeStream(page,u,m,gen);detect(page,u,m,0,0,gen);
            if(page!=current||!active||!BrowserSession.safeUrl(u)||BrowserAuthentication.sensitive(page.state.url))return;
            if(!NavigationGuard.sameDocument(page.navigation.approved(),u)&&!NavigationGuard.sameDocument(page.state.url,u)&&!page.navigation.recentTap(SystemClock.uptimeMillis()))return;
            // Preserve explicit Content-Disposition names even for generic octet-stream.
            String name=android.webkit.URLUtil.guessFileName(u,c,null);
            String videoMime=DirectFileLink.videoAttachmentMime(name,m);
            if(videoMime==null){
                name=android.webkit.URLUtil.guessFileName(u,c,m);
                videoMime=DirectFileLink.videoAttachmentMime(name,m);
            }
            if(videoMime==null)return;
            detect(page,u,videoMime,0,0,gen);
            Source source=page.sources.get(u);
            if(source!=null&&alive(page,gen)&&!source.excluded(page)){
                source.attachmentName=MediaDestination.safeName(name);source.attachmentMime=videoMime;
                refreshSources();toast("Fișier video disponibil • verifică Preview.");
            }
        });
        page.hold=new ImageHold(view,image->{if(page==current&&!page.closed)downloadImage(image);},url->linkOptions(page,url),
            ()->{if(page==current&&!page.closed&&view==page.view)page.navigation.noteTap(SystemClock.uptimeMillis());});
    }

    private void installManifestObserver(PageRuntime page,WebView view){
        page.manifestObserver=false;
        if(manifestScript.isEmpty()||!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                ||!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))return;
        try{
            Set<String> origins=Collections.singleton("*");
            // Metadata only; a page cannot cause native requests for arbitrary URLs.
            // Every hint must match a GET actually observed in this same WebView.
            WebViewCompat.addWebMessageListener(view,"ShivaManifestObserver",origins,(w,message,sourceOrigin,isMainFrame,reply)->{
                if(page.closed||w!=page.view||sourceOrigin==null||!"https".equalsIgnoreCase(sourceOrigin.getScheme()))return;
                try{
                    String raw=message.getData();
                    if(raw==null||raw.length()>18000)return;
                    JSONObject hint=new JSONObject(raw);
                    String url=hint.optString("url"),mime=hint.optString("mime");
                    if(!mime.matches("(?i)(?:application/(?:vnd\\.apple\\.mpegurl|x-mpegurl|mpegurl|dash\\+xml)|audio/(?:mpegurl|x-mpegurl))"))return;
                    if(!page.observedRequests.contains(url)||!BrowserSession.safeUrl(url))return;
                    observeStream(page,url,mime,page.generation);
                }catch(Exception ignored){}
            });
            WebViewCompat.addDocumentStartJavaScript(view,manifestScript,origins);
            page.manifestObserver=true;
        }catch(RuntimeException ignored){}
    }

    private static WebResourceResponse blockedResponse(){
        return new WebResourceResponse("text/plain","UTF-8",204,"No Content",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
    }

    private void openAddress(){
        String resolved=UrlInput.resolveAddress(address.getText().toString());
        if(resolved==null){toast("Introdu o adresă HTTPS sau un termen de căutare.");return;}
        open(resolved);
    }
    private void open(String text){
        String url=DirectFileLink.downloadUrl(UrlInput.normalize(text));
        if(url==null||!BrowserSession.safeUrl(url)){toast("Introdu un domeniu sau link valid.");return;}
        if(showingDownloads||showingSearch)showDownloads(false);
        if(current==null)return;
        if(BrowserAuthentication.externalRequired(url)){offerAuthentication(current,url,true);return;}
        cancelReload(current);current.navigation.begin(url,true);current.fallbackPage=null;address.setText(url);
        current.smartLink.clear();
        if(browserSession.navigate(current.state,url,true)){resetPage(current);renderTabs(false);saveSession(false);}
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);
        address.clearFocus();web.stopLoading();applySite(current,url);web.loadUrl(url);
    }
    private void showDirectFileError(PageRuntime page,String url,int code){
        String viewer=DirectFileLink.viewer(url);
        if(viewer==null||!DirectFileLink.viewerNeeded(code)||page.fileErrorGeneration==page.generation||
                !NavigationGuard.sameDocument(page.state.url,url)&&!NavigationGuard.sameDocument(page.navigation.approved(),url))return;
        page.fileErrorGeneration=page.generation;
        new AlertDialog.Builder(this).setTitle("Pixeldrain • HTTP "+code)
            .setMessage("Serverul a refuzat accesul direct sau cere o verificare. Deschide pagina oficială a fișierului și urmează instrucțiunile serviciului.")
            .setPositiveButton("Pagina fișierului",(d,w)->{if(page==current&&!page.closed)open(viewer);})
            .setNegativeButton("Închide",null).show();
    }
    private static boolean isHttps(String value){return BrowserSession.safeUrl(value);}
    private static boolean direct(String url,String mime){
        if(!isHttps(url)||!StreamManifest.kind(url,mime).isEmpty())return false;
        String p=Uri.parse(url).getPath();if(p==null)return false;p=p.toLowerCase(Locale.ROOT);
        if(p.endsWith(".m3u8")||p.endsWith(".mpd")||p.endsWith(".m4s")||p.endsWith(".ts"))return false;
        return p.endsWith(".mp4")||p.endsWith(".webm")||p.endsWith(".mkv")||p.endsWith(".mov")||
            (mime!=null&&mime.startsWith("video/")&&!mime.contains("mpegurl")&&!mime.contains("mp2t"));
    }
    private void detect(PageRuntime page,String url,String mime,int width,int height,long gen){
        if(!alive(page,gen)||BrowserAuthentication.sensitive(page.state.url)||MediaObservation.youtube(page.state.url)||MediaSelection.advertising(url)||page.fragments.contains(url)||page.manifestUrls.contains(url)||page.health.unavailable(url,SystemClock.elapsedRealtime())||!direct(url,mime))return;
        runOnUiThread(()->{
            if(!alive(page,gen)||isDestroyed()||MediaObservation.youtube(page.state.url)||page.adUrls.contains(url)||page.fragments.contains(url)||page.manifestUrls.contains(url)||page.health.unavailable(url,SystemClock.elapsedRealtime()))return;
            Source item=page.sources.get(url);boolean changed=false;
            if(item==null){if(page.sources.size()>=60){
                if(!Objects.equals(page.primaryUrl,url)&&!page.declaredUrls.contains(url))return;
                Iterator<Map.Entry<String,Source>> it=page.sources.entrySet().iterator();
                while(it.hasNext()){Map.Entry<String,Source> e=it.next();if(!e.getValue().confirmed(page)){it.remove();break;}}
                if(page.sources.size()>=60)return;
            }item=new Source(url,mime);page.sources.put(url,item);changed=true;}
            if(mime!=null)item.mime=mime;
            if(height>0&&(item.h!=height||width>0&&item.w!=width)){item.w=width;item.h=height;changed=true;}
            if(changed&&page==current)refreshSources();
            // Do not consume a potentially short-lived URL just to probe unknown dimensions.
            // Actual playback supplies its dimensions; preview verifies network-only candidates.
        });
    }
    private void cancelYouTubeProbe(PageRuntime p){
        if(p.youtubeProbe!=null){p.youtubeProbe.cancel(true);p.youtubeProbe=null;youtubeProbes.purge();}
    }
    private void probeYouTube(PageRuntime p){
        String id=YouTubeFormats.videoId(p.state.url);
        if(id==null||p.closed||id.equals(p.youtubeId))return;
        cancelYouTubeProbe(p);
        p.youtubeId=id;p.youtubeError=null;p.youtubeLoading=true;p.sources.clear();p.followBest=true;
        if(current==p)refreshSources();
        long gen=p.generation;
        try{
            p.youtubeProbe=youtubeProbes.submit(()->{
                List<YouTubeFormats.Choice> choices=null;String error=null;
                try{choices=YouTubeEngine.resolve(getApplicationContext(),id);}
                catch(Exception|LinkageError e){error=YouTubeEngine.error(e);}
                List<YouTubeFormats.Choice> found=choices;String reason=error;
                runOnUiThread(()->{
                    if(!alive(p,gen)||!id.equals(p.youtubeId))return;
                    p.youtubeLoading=false;p.youtubeProbe=null;p.youtubeError=reason;
                    if(found!=null){
                        for(YouTubeFormats.Choice c:found)p.sources.put(c.key(),new Source(c));
                    }else journal.event("YouTube",YouTubeFormats.url(id),reason==null?"Rezolvare fără rezultate.":reason,
                        "Reîncarcă pagina pentru a reîncerca. Sunt acceptate numai clipuri publice neprotejate.");
                    if(current==p)refreshSources();
                });
            });
        }catch(RejectedExecutionException e){p.youtubeLoading=false;p.youtubeError="Motorul este ocupat. Reîncarcă pagina.";if(current==p)refreshSources();}
    }
    private String sourceStatus(PageRuntime p){
        if(p==null)return "Deschide o pagină cu video";
        if(BrowserAuthentication.sensitive(p.state.url))return "Pagină de autentificare • traducere și detecție video suspendate";
        if(p.reload!=null)return "Pagina se reîncarcă…";
        if(p.reloadResult!=null&&!p.reloadResult.equals("Pagina a fost reîncărcată."))return p.reloadResult;
        if(p.youtubeLoading)return "YouTube: caut rezoluțiile disponibile…";
        if(p.youtubeError!=null)return p.youtubeError;
        if(p.protectedPlayer)return "Player protejat • descărcarea nu este disponibilă";
        if(p.manifestError!=null)return p.manifestError;
        if(p.health.count(SystemClock.elapsedRealtime())>0)return "Sursele expirate au fost eliminate. Pornește clipul sau reîncarcă pagina.";
        if(!p.pendingManifests.isEmpty())return "Manifest declarat • atinge ⓘ pentru verificare";
        if(p.observedStreams.contains("HLS / M3U8"))return "Flux HLS detectat. Caut un manifest compatibil…";
        return MediaObservation.status(p.playerObserved,!p.observedStreams.isEmpty(),MediaObservation.youtube(p.state.url),p.playbackHeight);
    }
    private final Runnable scan=new Runnable(){
        @Override public void run(){
            if(!active)return;
            suspendInactive(false);
            PageRuntime page=current;
            if(showingDownloads||showingSearch||page==null||page.closed||page.reload!=null){handler.postDelayed(this,2500);return;}
            if(tabDialog==null&&page.progress>=100&&SystemClock.elapsedRealtime()-page.lastPreviewCheck>=15000)captureCurrentPreview();
            if(!BrowserAuthentication.sensitive(page.state.url))probeYouTube(page);
            scanMedia(page);
            if(page.translation!=null&&page.progress>=100)page.translation.tick(autoTranslate());
            handler.postDelayed(this,2500);
        }
    };
    /** Passive inspection only: no click, play(), preload change or hidden navigation. */
    private void scanMedia(PageRuntime page){
        if(!active||lockOverlay!=null||page!=current||page.closed||page.reload!=null||showingDownloads||showingSearch||page.view==null||BrowserAuthentication.sensitive(page.state.url))return;
        long gen=page.generation;
        WebView view=page.view;
        cosmetic(page);
        view.evaluateJavascript(mediaScript,result->{
            if(!alive(page,gen)||view!=page.view||result==null||page!=current)return;
            try{
                JSONObject observed=new JSONObject(result);
                if(!NavigationGuard.sameDocument(page.state.url,observed.optString("documentUrl")))return;
                EarlyMedia.Snapshot snapshot=EarlyMedia.parse(observed);
                boolean previousPlayer=page.playerObserved,previousProtected=page.protectedPlayer;
                int previousHeight=page.playbackHeight,previousAds=page.adUrls.size(),previousFormats=page.observedStreams.size(),previousCount=page.sources.size();
                String previousPrimary=page.primaryUrl;
                Set<String> previousDeclared=new HashSet<>(page.declaredUrls);
                int previousPending=page.pendingManifests.size();
                for(String ad:snapshot.ads)if(page.adUrls.size()<400)page.adUrls.add(ad);
                if(snapshot.player){
                    page.playerObserved=true;
                    page.protectedPlayer=snapshot.protectedPlayer;
                    page.primaryUrl=snapshot.primary==null?null:snapshot.primary.url;
                    page.playbackHeight=snapshot.primary==null?0:snapshot.primary.height;
                    StringBuilder meta=new StringBuilder();
                    if(!snapshot.title.isEmpty())meta.append("\nTitlu declarat de pagină: ").append(snapshot.title);
                    if(snapshot.duration>0&&Double.isFinite(snapshot.duration))meta.append("\nDurată player: ").append(Math.round(snapshot.duration)).append(" s");
                    else if(!snapshot.declaredDuration.isEmpty())meta.append("\nDurată declarată: ").append(snapshot.declaredDuration);
                    if(snapshot.poster)meta.append("\nMiniatură declarată (nu confirmă clipul).");
                    page.videoDetails=meta.toString();
                    page.declaredUrls.clear();page.pendingManifests.clear();
                    if(!page.protectedPlayer&&!MediaObservation.youtube(page.state.url)){
                        for(EarlyMedia.Hint hint:snapshot.hints){
                            if(page.adUrls.contains(hint.url)||page.health.unavailable(hint.url,SystemClock.elapsedRealtime()))continue;
                            if(page.earlyOrigins.size()>=256&&!page.earlyOrigins.contains(hint.url)&&!page.observedRequests.contains(hint.url))continue;
                            page.declaredUrls.add(hint.url);
                            if(!page.observedRequests.contains(hint.url))page.earlyOrigins.add(hint.url);
                        }
                        if(snapshot.primary!=null){
                            MediaSelection.Observation primary=snapshot.primary;
                            observeStream(page,primary.url,null,gen);
                            detect(page,primary.url,"video/mp4",primary.width,primary.height,gen);
                        }
                        for(EarlyMedia.Hint hint:snapshot.hints)if(page.declaredUrls.contains(hint.url)){
                            String kind=StreamManifest.kind(hint.url,hint.mime);
                            // Do not initiate new authenticated GETs from arbitrary page metadata.
                            // The user can explicitly verify a declared but not yet requested manifest.
                            if(!kind.isEmpty()&&!page.observedRequests.contains(hint.url)){
                                if(!page.seenManifests.contains(kind+"\n"+hint.url))page.pendingManifests.put(hint.url,hint.mime);
                            }else{
                                observeStream(page,hint.url,hint.mime,gen);
                                detect(page,hint.url,hint.mime,Objects.equals(page.primaryUrl,hint.url)?0:hint.width,Objects.equals(page.primaryUrl,hint.url)?0:hint.height,gen);
                            }
                        }
                    }
                    // Release departed declaration-only manifests so a later valid declaration may retry.
                    for(String old:previousDeclared)if(!page.declaredUrls.contains(old)&&page.earlyOrigins.contains(old)
                            &&!page.observedRequests.contains(old)&&!Objects.equals(page.primaryUrl,old)){
                        page.seenManifests.remove("HLS\n"+old);page.seenManifests.remove("DASH\n"+old);
                    }
                }
                page.sources.values().removeIf(x->x.excluded(page));
                String playback=sourceStatus(page);
                if(previousPlayer!=page.playerObserved||previousProtected!=page.protectedPlayer||
                    previousHeight!=page.playbackHeight||previousAds!=page.adUrls.size()||!Objects.equals(previousPrimary,page.primaryUrl)||
                    !previousDeclared.equals(page.declaredUrls)||previousPending!=page.pendingManifests.size()||previousCount!=page.sources.size()||previousFormats!=page.observedStreams.size()||
                    page.sources.isEmpty()&&!status.getText().toString().equals(playback))refreshSources();
            }catch(Exception ignored){}
        });
    }
    private void refreshSources(){
        if(adapter==null||download==null)return;
        PageRuntime page=current;
        refreshing=true;
        shown.clear();boolean hasConfirmed=false,hasDeclared=false;
        Set<String> associatedParents=new HashSet<>();
        final boolean hlsObserved=page!=null&&page.observedStreams.contains("HLS / M3U8");
        if(page!=null&&page.reload==null&&!BrowserAuthentication.sensitive(page.state.url)){
            for(Source item:page.sources.values())if(!item.excluded(page)&&(item.confirmed(page)||item.declared(page))){
                if(item.confirmed(page))hasConfirmed=true;
                if(item.stream!=null&&item.parentUrl!=null)associatedParents.add(item.parentUrl);
            }
            hasDeclared=!page.declaredUrls.isEmpty();
            for(Source item:page.sources.values())if(!item.excluded(page)&&
                    (hasConfirmed||hasDeclared?item.confirmed(page)||item.declared(page)||item.related(associatedParents):
                     MediaSelection.selectable(false,false,hlsObserved,item.stream!=null)))shown.add(item);
        }
        shown.sort((a,b)->MediaSelection.compareQuality(a.w,a.h,a.rate(),b.w,b.h,b.rate()));
        adapter.setNotifyOnChange(false);adapter.clear();
        boolean player=page!=null&&page.playerObserved,stream=page!=null&&!page.observedStreams.isEmpty();
        if(shown.isEmpty()){adapter.add(page!=null&&page.youtubeLoading?"Caut rezoluții…":page!=null&&page.youtubeError!=null?"YouTube · indisponibil":MediaObservation.emptyLabel(player,stream));if(page!=null)page.selectedUrl=null;}
        else for(int i=0;i<shown.size();i++)adapter.add((shown.get(i).confirmed(page)?"✓ ":shown.get(i).declared(page)||shown.get(i).related(associatedParents)?"○ ":"? ")+(i==0&&shown.get(i).h>0?"MAX · ":"")+shown.get(i).label(i+1));
        int pos=0;
        if(page!=null&&!page.followBest&&page.selectedUrl!=null){
            boolean found=false;
            for(int i=0;i<shown.size();i++)if(shown.get(i).key.equals(page.selectedUrl)){pos=i;found=true;break;}
            if(!found&&!shown.isEmpty()){page.followBest=true;toast("Sursa aleasă nu mai este disponibilă; verifică noua selecție înainte de descărcare.");}
        }
        if(page!=null&&!shown.isEmpty())page.selectedUrl=shown.get(pos).key;
        adapter.notifyDataSetChanged();quality.setSelection(pos,false);
        mediaActions.setVisibility(shown.isEmpty()?View.GONE:View.VISIBLE);quality.setEnabled(!shown.isEmpty());download.setEnabled(!shown.isEmpty());download.setAlpha(shown.isEmpty()?.45f:1f);previewButton.setEnabled(!shown.isEmpty());previewButton.setAlpha(shown.isEmpty()?.45f:1f);
        status.setText(shown.isEmpty()?sourceStatus(page):shown.size()+" surse • "+(shown.get(pos).confirmed(page)?"asociată":"verifică")+" • Preview");
        boolean unavailable=page!=null&&(page.protectedPlayer||page.manifestError!=null||page.youtubeError!=null||page.health.count(SystemClock.elapsedRealtime())>0);
        status.setTextColor(!shown.isEmpty()&&shown.get(pos).confirmed(page)?0xff86efac:!shown.isEmpty()?0xfffcd34d:unavailable?0xfffca5a5:player||stream?0xfffcd34d:MUTED);
        refreshing=false;
    }
    private void showMediaStatus(){
        PageRuntime page=current;
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Video • stare")
            .setMessage(status.getText()+(page==null?"":page.videoDetails)+
                (page!=null&&!page.pendingManifests.isEmpty()?"\nManifest HLS/DASH declarat, încă nesolicitat de player. Poți verifica manifestul fără Play.":""))
            .setPositiveButton("Diagnostic",(d,w)->diagnosePage()).setNegativeButton("Închide",null);
        if(page!=null&&!page.pendingManifests.isEmpty()){
            long gen=page.generation;
            dialog.setNeutralButton("Verifică manifest",(d,w)->{
                if(current!=page||!alive(page,gen)||page.protectedPlayer)return;
                Map<String,String> pending=new LinkedHashMap<>(page.pendingManifests);page.pendingManifests.clear();
                for(Map.Entry<String,String> hint:pending.entrySet())if(page.declaredUrls.contains(hint.getKey())&&!page.adUrls.contains(hint.getKey()))
                    observeStream(page,hint.getKey(),hint.getValue(),gen);
                refreshSources();
            });
        }
        dialog.show();
    }
    private void downloadReady(){UiIcons.setIcon(download,R.drawable.ic_downloads,"Descarcă video");}
    private void downloadQueued(){UiIcons.setIcon(download,R.drawable.ic_clock,"Descărcare pornită");}
    private void previewSelected(){
        int pos=quality.getSelectedItemPosition();PageRuntime page=current;
        if(page==null||page.authPrompt||BrowserAuthentication.sensitive(page.state.url)||pos<0||pos>=shown.size())return;
        Source source=shown.get(pos);
        if(source.excluded(page)||!page.sources.containsValue(source)){refreshSources();return;}
        closePreview();
        long gen=page.generation;
        String url=source.youtube!=null?source.youtube.video.previewUrl:source.url;
        String kind=source.stream==null?"DIRECT":source.stream.label;
        String title=source.youtube!=null?source.youtube.title:source.confirmed(page)?"Sursă asociată playerului":source.declared(page)?"Sursă declarată înainte de redare":"Sursă neconfirmată";
        String detail=source.label(pos+1);
        if("DASH".equals(kind))detail+=" • preview adaptiv al manifestului";
        mediaPreview=new MediaPreview(this,url,kind,page.agent,source.youtube!=null?null:MediaSelection.origin(page.state.url),
            title,detail,source.youtube==null?null:source.youtube.videoId,source.w,source.h,source.rate(),source.youtube==null?-1:source.youtube.estimatedSize(),audioOnly->{
                if(current!=page||!alive(page,gen)||source.excluded(page)||!page.sources.containsValue(source)){
                    toast("Sursa s-a schimbat. Selectează din nou și verifică Preview.");return;
                }
                startDownload(source,audioOnly);
            },()->{if(current==page&&alive(page,gen))reloadPage();},
            (code,error)->{
                journal.event("Preview",source.url,error,"Verifică sursa și folosește butonul ↻ pentru a reîmprospăta pagina.");
                if(source.youtube==null&&alive(page,gen)&&page.health.retire(source.key,code,SystemClock.elapsedRealtime())){
                    page.sources.values().removeIf(x->x.excluded(page));
                    page.selectedUrl=null;page.followBest=true;
                    if(page==current){
                        refreshSources();
                        long now=SystemClock.elapsedRealtime();
                        if(MediaHealth.expired(code)&&now-page.lastExpiredRefresh>=60000){
                            page.lastExpiredRefresh=now;
                            handler.post(()->{if(page==current&&alive(page,gen)&&active){
                                toast("Sursa a expirat. Reîncarc pagina o singură dată; verifică noua sursă.");
                                reloadPage();
                            }});
                        }
                    }
                }
            });
        mediaPreview.show();
    }
    private void startDownload(Source source,boolean audioOnly){
        PageRuntime page=current;if(page==null||page.closed||source.excluded(page)||!page.sources.containsValue(source))return;
        boolean queued;
        if(source.youtube!=null)queued=streamDownloads.enqueueYouTube(source.youtube,audioOnly,page.state.url);
        else if(source.stream!=null)queued=streamDownloads.enqueue(source.stream,page.agent,MediaSelection.origin(page.state.url),audioOnly,page.state.id,MediaLibrary.hash(page.state.url),page.state.url);
        else{
            String name=source.attachmentName!=null?source.attachmentName:android.webkit.URLUtil.guessFileName(source.url,null,source.mime);
            String lower=name.toLowerCase(Locale.ROOT);String mime=source.attachmentMime!=null?source.attachmentMime:"video/mp4";
            if(source.attachmentMime==null){
                if(lower.endsWith(".webm"))mime="video/webm";else if(lower.endsWith(".mkv"))mime="video/x-matroska";else if(lower.endsWith(".mov"))mime="video/quicktime";
                else if(!lower.endsWith(".mp4"))name="video.mp4";
            }
            queued=streamDownloads.enqueueDirect(source.url,page.agent,MediaSelection.origin(page.state.url),name,mime,audioOnly,page.state.id,MediaLibrary.hash(page.state.url),page.state.url);
        }
        if(queued){downloadQueued();status.setText("În coadă • Descărcări în fundal");handler.postDelayed(()->{if(!isDestroyed()&&current==page)downloadReady();},2800);notifyPermission();toast("Descărcare pornită. Vezi progresul în Descărcări.");}
        else toast("Coada este plină, sursa este deja în coadă sau Android nu a pornit serviciul.");
    }
    private void recoverFailedDownload(StreamDownloads.Job job){
        for(BrowserSession.Page p:browserSession.pages()){
            if(p.id.equals(job.pageId)&&MediaLibrary.hash(p.url).equals(job.pageKey)){
                showPanel(0);activatePage(p,true);
                toast("Se reîncarcă pagina sursă. Verifică din nou rezoluția și preview-ul.");
                reloadPage();return;
            }
        }
        DownloadRetrySource recipe=job.retrySource;
        if(recipe!=null&&!recipe.page.isEmpty()){
            BrowserSession.Page page=newTab(recipe.page);
            if(page!=null){showPanel(0);activatePage(page,true);toast("Pagina sursă a fost redeschisă. Verifică rezoluția și preview-ul.");return;}
        }
        toast("Adresa originală nu este disponibilă pentru această descărcare veche.");
    }
    private void notifyPermission(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},763);
    }
    private void observeStream(PageRuntime page,String url,String mime,long gen){
        if(!alive(page,gen)||url==null||url.isEmpty()||BrowserAuthentication.sensitive(page.state.url)||MediaSelection.advertising(url)||page.health.unavailable(url,SystemClock.elapsedRealtime()))return;
        if(url.startsWith("blob:")){page.observedStreams.add("Blob / MediaSource");return;}
        if(!isHttps(url))return;
        String p=Uri.parse(url).getPath();if(p==null)return;p=p.toLowerCase(Locale.ROOT);
        String kind=StreamManifest.kind(url,mime);
        if(!kind.isEmpty()){
            if(page.manifestUrls.size()<64)page.manifestUrls.add(url);
            boolean added=page.observedStreams.add(kind.equals("HLS")?"HLS / M3U8":"DASH / MPD");
            if(added)runOnUiThread(()->{if(alive(page,gen)&&current==page)refreshSources();});
            if(!MediaObservation.youtube(page.state.url)&&page.seenManifests.size()<32&&page.seenManifests.add(kind+"\n"+url))inspectManifest(page,url,kind,gen);
        }
        else if(p.endsWith(".m4s")||p.endsWith(".ts"))page.observedStreams.add("Flux video fragmentat");
    }
    private void inspectManifest(PageRuntime page,String url,String kind,long gen){
        final String ref=MediaSelection.origin(page.state.url);
        try{streamProbes.execute(()->{
            if(!alive(page,gen)||Thread.currentThread().isInterrupted())return;
            try{
                StreamNetwork.Manifest manifest=new StreamNetwork(page.agent,ref).manifest(url);
                List<StreamManifest.Variant> list=kind.equals("HLS")?StreamManifest.hls(manifest.url,manifest.text):StreamManifest.dash(manifest.url,manifest.text);
                runOnUiThread(()->{
                    if(isDestroyed()||!alive(page,gen)||MediaObservation.youtube(page.state.url))return;
                    page.manifestError=null;
                    int i=0;
                    for(StreamManifest.Variant variant:list){
                        observeFragments(page,variant.video);observeFragments(page,variant.audio);
                        String key=kind.equals("HLS")?variant.url:variant.url+"#dash-"+i;
                        i++;
                        Source old=page.sources.get(key);
                        if(old!=null&&old.stream!=null&&((old.parentUrl!=null&&!old.parentUrl.equals(old.url)&&variant.url.equals(url))||old.h>=variant.height&&old.stream.audioUrl!=null))continue;
                        if(old!=null&&old.stream!=null&&old.h>variant.height)continue;
                        if(old==null&&page.sources.size()>=60)break;
                        Source candidate=new Source(key,variant,url);
                        if(!candidate.excluded(page))page.sources.put(key,candidate);
                    }
                    page.sources.values().removeIf(x->x.excluded(page));
                    if(current==page)refreshSources();
                });
            }catch(Exception e){
                if(alive(page,gen)){
                    String reason=e instanceof StreamManifest.Unsupported?e.getMessage():"Citirea manifestului a eșuat ("+e.getClass().getSimpleName()+").";
                    int code=e instanceof StreamManifest.Unsupported?((StreamManifest.Unsupported)e).httpCode:0;
                    journal.event(kind,url,reason,"Verifică Error log, accesul normal la sursă și formatul fluxului.");
                    runOnUiThread(()->{
                        if(!alive(page,gen))return;
                        page.manifestError=kind+": "+reason;
                        if(page.health.retire(url,code,SystemClock.elapsedRealtime()))page.sources.values().removeIf(x->x.excluded(page));
                        if(page==current)refreshSources();
                    });
                }
            }
        });}catch(RejectedExecutionException e){page.seenManifests.remove(kind+"\n"+url);}
    }
    private void observeFragments(PageRuntime page,StreamManifest.Track track){
        if(track==null)return;
        for(String url:track.urls){if(page.fragments.size()>=20000)break;page.fragments.add(url);}
    }
    private void diagnosePage(){
        PageRuntime page=current;
        String details=page==null||page.sources.isEmpty()?sourceStatus(page):"Surse video compatibile detectate: "+page.sources.size();
        if(page!=null){
            long matching=page.sources.values().stream().filter(x->x.confirmed(page)&&!x.excluded(page)).count();
            details+="\nDetectare înainte de Play: activă. Player: "+(page.playerObserved?"detectat":"nedetectat")+"; surse declarate: "+page.declaredUrls.size()+".";
            details+="\nAsociate playerului: "+matching+"; surse de reclamă indicate de pagină: "+page.adUrls.size()+". Sursele neconfirmate necesită preview.";
            details+="\nSurse expirate excluse: "+page.health.count(SystemClock.elapsedRealtime())+"; segmente de flux excluse din fișiere directe: "+page.fragments.size()+"; observare MIME player: "+(page.manifestObserver?"activă":"indisponibilă")+".";
            if(page.manifestError!=null)details+="\nManifest: "+page.manifestError;
            if(page.reloadResult!=null)details+="\nReîncărcare: "+page.reloadResult+".";
            details+="\nAdBlock: "+(page.adBlock?"activ":"oprit")+"; "+page.blockedAds.get()+" cereri blocate pe pagina curentă; "+serviceAds.get()+" din Service Worker (toate taburile, sesiunea curentă).";
            details+="\nFiltre domenii: "+AdBlockRules.hostCount()+"; filtre pop-up: "+AdBlockRules.popupCount()+". Ferestre separate blocate: "+page.blockedPopups+"; navigări respinse: "+page.blockedRedirects+"; confirmări solicitate: "+page.requestedLinks+"; linkuri aprobate: "+page.approvedLinks+" (acest tab).";
            if(MediaObservation.youtube(page.state.url))details+="\nMotor video: yt-dlp "+YouTubeEngine.VERSION+". Reclamele integrate în redare pot rămâne.";
            if(!page.observedStreams.isEmpty())details+="\nFormate observate: "+String.join(", ",new TreeSet<>(page.observedStreams))+".";
            if(page.sources.isEmpty())journal.event("Diagnostic video",page.state.url,details,
                page.observedStreams.isEmpty()?"Pornește videoclipul și reîncarcă pagina dacă este necesar. Verifică dacă AdBlock interferează.":"Verifică erorile de manifest. Sunt acceptate fluxuri HLS VOD și DASH statice neprotejate, în structurile suportate; blob fără manifest și fluxurile protejate nu sunt acceptate.");
        }
        String report=details+"\n\n"+journal.report();
        new AlertDialog.Builder(this).setTitle("Diagnostic / Error log").setMessage(report)
            .setPositiveButton("Copiază",(d,w)->{journal.copy(this,report);toast("Log copiat.");}).setNegativeButton("Închide",null).show();
    }
    private void downloadImage(ImageSource.Candidate image){
        if(!active||showingDownloads||showingSearch||web==null||!ImageSource.valid(image.url))return;
        try{
            String path=Uri.parse(image.url).getPath();String ext="";
            if(path!=null&&path.lastIndexOf('.')>path.lastIndexOf('/'))ext=path.substring(path.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
            String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if(mime==null||!mime.startsWith("image/"))mime="image/*";
            String name=android.webkit.URLUtil.guessFileName(image.url,null,mime);
            if(streamDownloads.enqueueDirect(image.url,web.getSettings().getUserAgentString(),MediaSelection.origin(current.state.url),name,mime,false,current.state.id,MediaLibrary.hash(current.state.url),current.state.url)){
                notifyPermission();toast(image.kind.contains("original")?"Imagine originală în coada de descărcări.":"Imagine în coada de descărcări.");
            }else toast("Sursa este deja în coadă sau coada este plină.");
        }catch(Exception e){toast("Imaginea nu a putut fi adăugată.");}
    }
    private void resumeInterruptedDownloads(){
        if(active&&!destroying&&lockOverlay==null&&(!AppLock.enabled(this,"app")||!lockNeeded))
            streamDownloads.resumeInterruptedDirect();
    }
    @Override protected void onResume(){
        super.onResume();active=true;if(AppLock.enabled(this,"app")&&lockNeeded&&!authenticating)requestUnlock();
        handler.post(this::resumeInterruptedDownloads);
        if(web!=null&&!showingDownloads&&!showingSearch)web.onResume();
        handler.removeCallbacks(scan);scan.run();if(updater!=null)updater.resume();if(showingDownloads&&downloadsPanel!=null)downloadsPanel.start();
    }
    @Override protected void onPause(){
        landscapeVideo.exit();captureCurrentPreview();if(AppLock.enabled(this,"app")&&!authenticating){lockNeeded=true;coverLock();}active=false;closePreview();saveSession(true);BrowserCookiePolicy.flush();
        if(current!=null&&current.hold!=null)current.hold.invalidate();if(web!=null)web.onPause();
        handler.removeCallbacks(scan);if(updater!=null)updater.pause();if(downloadsPanel!=null)downloadsPanel.stop();super.onPause();
    }
    @Override protected void onStop(){saveSession(true);BrowserCookiePolicy.flush();super.onStop();}
    @Override protected void onSaveInstanceState(Bundle out){saveSession(true);BrowserCookiePolicy.flush();super.onSaveInstanceState(out);}
    @Override protected void onDestroy(){
        landscapeVideo.exit();hideCustomVideo();closePreview();saveSession(true);BrowserCookiePolicy.flush();if(tabDialog!=null)tabDialog.dismiss();if(tabPreviews!=null)tabPreviews.close();destroying=true;ServiceWorkerController.getInstance().setServiceWorkerClient(null);handler.removeCallbacksAndMessages(null);streamProbes.shutdownNow();youtubeProbes.shutdownNow();
        if(downloadsPanel!=null)downloadsPanel.close();if(searchPanel!=null)searchPanel.close();
        for(PageRuntime page:new ArrayList<>(runtimes.values()))destroyPage(page);runtimes.clear();current=null;web=null;super.onDestroy();
    }
    @Override public void onBackPressed(){if(lockOverlay!=null){finish();return;}if(customVideo!=null){hideCustomVideo();return;}if(landscapeVideo.pendingOrActive()){landscapeVideo.exit();return;}if(fullBrowser){setFullscreen(false);return;}if(showingSearch){if(!searchPanel.back())showPanel(0);}else if(showingDownloads)showPanel(0);else if(!backPage())super.onBackPressed();}
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
}



