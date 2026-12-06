package org.shiva.video;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.ByteArrayInputStream;

public class MainActivity extends Activity {
    private static final int BG=0xff0d1421, PANEL=0xff1a2636, BLUE=0xff2563eb, LIGHT=0xffe6eefb, MUTED=0xffa5b6cb;
    private WebView web;
    private EditText address;
    private Button download, update, browserTab, downloadsTab, searchTab;
    private LinearLayout browserPanel;
    private DownloadsPanel downloadsPanel;
    private ReverseSearchPanel searchPanel;
    private SharedPreferences settings;
    private volatile boolean adBlockEnabled;
    private boolean showingDownloads, showingSearch;
    private Spinner quality;
    private TextView status;
    private ProgressBar progress;
    private ArrayAdapter<String> adapter;
    private Updater updater;
    private DiagnosticJournal journal;
    private ImageHold imageHold;
    private final Set<String> observedStreams=ConcurrentHashMap.newKeySet();
    private final Set<String> seenManifests=ConcurrentHashMap.newKeySet();
    private final ExecutorService streamProbes=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(16),new ThreadPoolExecutor.DiscardPolicy());
    private String browserAgent;
    private StreamDownloads streamDownloads;
    private final Map<String,Source> sources=new LinkedHashMap<>();
    private final List<Source> shown=new ArrayList<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService probes=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(8),new ThreadPoolExecutor.DiscardPolicy());
    private final Set<String> probed=new HashSet<>();
    private volatile long generation;
    private boolean active, refreshing, followBest=true;
    private String selectedUrl, fallbackPage;
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}

    private static final class Source {
        final String url,key;
        final StreamManifest.Variant stream;
        String mime;
        int w,h;
        Source(String url,String mime){this.url=url;this.key=url;this.mime=mime;this.stream=null;}
        Source(String key,StreamManifest.Variant stream){this.url=stream.url;this.key=key;this.stream=stream;this.w=stream.width;this.h=stream.height;}
        long rate(){return stream==null?0:stream.bandwidth;}
        long pixels(){return (long)w*h;}
        String label(int index){
            String host=Uri.parse(url).getHost();
            return (h>0?w+" × "+h+" · ":"Rezoluție necunoscută · ")+
                (stream==null?"Direct":stream.label)+(rate()>0?" · "+(rate()/1000)+" kbps":"")+" · "+(host==null?"video":host)+" #"+index;
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        journal=new DiagnosticJournal(this);
        streamDownloads=StreamDownloads.get(this);
        settings=getSharedPreferences("browser_settings",MODE_PRIVATE);
        adBlockEnabled=settings.getBoolean("adblock",true);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
            });
        }
        setContentView(root);root.requestApplyInsets();

        LinearLayout top=vertical();top.setPadding(dp(12),dp(8),dp(12),dp(8));root.addView(top);
        LinearLayout titleRow=new LinearLayout(this);titleRow.setGravity(Gravity.CENTER_VERTICAL);top.addView(titleRow);
        TextView title=label("SHIVA",23,Color.WHITE);title.setTypeface(null,Typeface.BOLD);
        titleRow.addView(title,new LinearLayout.LayoutParams(0,dp(46),1));
        Switch adBlock=new Switch(this);
        adBlock.setText("AdBlock");adBlock.setTextColor(LIGHT);adBlock.setTextSize(12);adBlock.setChecked(adBlockEnabled);
        adBlock.setContentDescription("Activare sau dezactivare AdBlock");
        LinearLayout.LayoutParams ab=new LinearLayout.LayoutParams(-2,dp(44));ab.rightMargin=dp(8);titleRow.addView(adBlock,ab);
        adBlock.setOnCheckedChangeListener((control,enabled)->{
            adBlockEnabled=enabled;settings.edit().putBoolean("adblock",enabled).apply();
            toast(enabled?"AdBlock activat":"AdBlock dezactivat");
            if(web!=null&&isHttps(web.getUrl()))web.reload();
        });
        update=button("Update",PANEL);titleRow.addView(update,new LinearLayout.LayoutParams(-2,dp(44)));
        TextView subtitle=label("VIDEO DOWNLOADER",10,MUTED);top.addView(subtitle);

        LinearLayout tabs=new LinearLayout(this);tabs.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,dp(44));tp.topMargin=dp(8);top.addView(tabs,tp);
        browserTab=button("Browser",BLUE);downloadsTab=button("Descărcări",PANEL);searchTab=button("Caută poze",PANEL);
        LinearLayout.LayoutParams firstTab=new LinearLayout.LayoutParams(0,-1,1);firstTab.rightMargin=dp(6);
        tabs.addView(browserTab,firstTab);
        LinearLayout.LayoutParams middleTab=new LinearLayout.LayoutParams(0,-1,1);middleTab.rightMargin=dp(6);
        tabs.addView(downloadsTab,middleTab);tabs.addView(searchTab,new LinearLayout.LayoutParams(0,-1,1));
        browserTab.setOnClickListener(v->showDownloads(false));downloadsTab.setOnClickListener(v->showDownloads(true));searchTab.setOnClickListener(v->showPanel(2));

        browserPanel=vertical();root.addView(browserPanel,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=new LinearLayout(this);nav.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,dp(54));np.setMargins(dp(12),0,dp(12),0);
        browserPanel.addView(nav,np);
        Button back=button("‹",PANEL);back.setContentDescription("Înapoi");nav.addView(back,new LinearLayout.LayoutParams(dp(42),dp(46)));
        address=new EditText(this);address.setSingleLine(true);address.setTextSize(13);address.setTextColor(LIGHT);address.setHintTextColor(MUTED);
        address.setHint("exemplu.ro sau un link video");address.setPadding(dp(12),0,dp(12),0);address.setBackground(round(PANEL,12));
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);address.setImeOptions(EditorInfo.IME_ACTION_GO);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0,dp(46),1);ap.setMargins(dp(6),0,dp(6),0);nav.addView(address,ap);
        Button go=button("GO",BLUE);nav.addView(go,new LinearLayout.LayoutParams(dp(56),dp(46)));
        go.setOnClickListener(v->open(address.getText().toString()));back.setOnClickListener(v->{if(web.canGoBack())web.goBack();});
        address.setOnEditorActionListener((v,action,event)->{if(action==EditorInfo.IME_ACTION_GO){open(address.getText().toString());return true;}return false;});
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(0xff60a5fa));browserPanel.addView(progress,new LinearLayout.LayoutParams(-1,dp(3)));
        web=new WebView(this);web.setBackgroundColor(BG);browserPanel.addView(web,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout bottom=vertical();bottom.setBackgroundColor(PANEL);bottom.setPadding(dp(12),dp(10),dp(12),dp(10));browserPanel.addView(bottom);
        LinearLayout statusRow=new LinearLayout(this);statusRow.setGravity(Gravity.CENTER_VERTICAL);bottom.addView(statusRow);
        status=label("Pornește un videoclip pentru detectare",12,MUTED);statusRow.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        Button diagnostic=button("Diagnostic",BG);statusRow.addView(diagnostic,new LinearLayout.LayoutParams(dp(93),dp(34)));
        diagnostic.setOnClickListener(v->diagnosePage());
        LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.CENTER_VERTICAL);bottom.addView(actions);
        LinearLayout select=vertical();select.setPadding(0,dp(6),dp(8),0);actions.addView(select,new LinearLayout.LayoutParams(0,-2,1));
        TextView resolutionTitle=label("REZOLUȚIE / SURSĂ",10,MUTED);select.addView(resolutionTitle);
        quality=new Spinner(this,Spinner.MODE_DROPDOWN);quality.setBackground(round(BG,10));
        adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new ArrayList<String>());
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);quality.setAdapter(adapter);
        select.addView(quality,new LinearLayout.LayoutParams(-1,dp(46)));
        download=button("↓ DOWNLOAD",BLUE);download.setEnabled(false);actions.addView(download,new LinearLayout.LayoutParams(dp(130),dp(52)));
        quality.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                if(refreshing||position<0||position>=shown.size())return;
                String newUrl=shown.get(position).key;
                if(!Objects.equals(selectedUrl,newUrl)){followBest=position==0;selectedUrl=newUrl;}
            }
        });
        download.setOnClickListener(v->{int pos=quality.getSelectedItemPosition();if(pos>=0&&pos<shown.size())download(shown.get(pos));});
        downloadsPanel=new DownloadsPanel(this);root.addView(downloadsPanel,new LinearLayout.LayoutParams(-1,0,1));
        downloadsPanel.setVisibility(View.GONE);
        searchPanel=new ReverseSearchPanel(this,this::open);root.addView(searchPanel,new LinearLayout.LayoutParams(-1,0,1));searchPanel.setVisibility(View.GONE);
        refreshSources();
        configureBrowser();
        imageHold=new ImageHold(web,this::downloadImage);
        updater=new Updater(this,update);
        handleSharedIntent(getIntent());
        updater.check(false);
    }

    private void showDownloads(boolean show){showPanel(show?1:0);}
    private void showPanel(int tab){
        showingDownloads=tab==1;showingSearch=tab==2;
        if(tab!=0&&imageHold!=null)imageHold.cancel();
        browserPanel.setVisibility(tab==0?View.VISIBLE:View.GONE);
        downloadsPanel.setVisibility(showingDownloads?View.VISIBLE:View.GONE);
        searchPanel.setVisibility(showingSearch?View.VISIBLE:View.GONE);searchPanel.panelVisible(showingSearch);
        browserTab.setBackground(round(tab==0?BLUE:PANEL,12));downloadsTab.setBackground(round(showingDownloads?BLUE:PANEL,12));searchTab.setBackground(round(showingSearch?BLUE:PANEL,12));
        browserTab.setSelected(tab==0);downloadsTab.setSelected(showingDownloads);searchTab.setSelected(showingSearch);
        if(tab!=0){
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);address.clearFocus();
        }
        if(showingDownloads&&active)downloadsPanel.start();else downloadsPanel.stop();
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
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);handleSharedIntent(intent);}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==ReverseSearchPanel.PICK_PHOTO&&resultCode==RESULT_OK&&data!=null&&data.getData()!=null){
            showPanel(2);searchPanel.importImage(data.getData());
        }
    }

    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView label(String t,int size,int color){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;}
    private Button button(String text,int color){
        Button b=new Button(this);b.setText(text);b.setTextColor(Color.WHITE);b.setTextSize(12);b.setAllCaps(false);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(8),0,dp(8),0);b.setBackground(round(color,12));return b;
    }

    private void configureBrowser(){
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setMediaPlaybackRequiresUserGesture(true);s.setSupportMultipleWindows(false);
        browserAgent=s.getUserAgentString();
        CookieManager cookies=CookieManager.getInstance();cookies.setAcceptCookie(true);
        // Keep site sessions in the normal app-local WebView cookie/DOM storage.
        // Do not enable cross-site third-party cookies solely to download content.
        cookies.setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView view,int n){progress.setProgress(n);progress.setVisibility(n<100?View.VISIBLE:View.INVISIBLE);}
        });
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                Uri uri=req.getUrl(); if("https".equalsIgnoreCase(uri.getScheme()))return false;
                if(req.isForMainFrame() && "fb".equalsIgnoreCase(uri.getScheme()) && "fullscreen_video".equals(uri.getHost())){
                    String id=uri.getLastPathSegment();
                    if(id!=null&&id.matches("[0-9]+")){
                        String target="https://www.facebook.com/reel/"+id+"/";
                        if(!target.equals(fallbackPage)){fallbackPage=target;view.loadUrl(target);}
                    }
                }
                return true;
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon){
                generation++;sources.clear();probed.clear();observedStreams.clear();seenManifests.clear();selectedUrl=null;followBest=true;refreshSources();
                if(isHttps(url)){address.setText(url);observeStream(url,null);detect(url,null,0,0,generation);}
            }
            @Override public void onPageFinished(WebView view,String url){CookieManager.getInstance().flush();}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
                Uri requestUrl=req.getUrl();
                if(AdBlockRules.blocks(requestUrl.getHost(),adBlockEnabled,req.isForMainFrame()))
                    return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                if("GET".equals(req.getMethod())){
                    observeStream(requestUrl.toString(),null);
                    detect(requestUrl.toString(),null,0,0,generation);
                }
                return null;
            }
        });
        web.setDownloadListener((u,a,c,m,l)->{observeStream(u,m);detect(u,m,0,0,generation);});
    }

    private void open(String text){
        String url=UrlInput.normalize(text);
        if(url==null||!isHttps(url)){toast("Introdu un domeniu sau link valid.");return;}
        if(showingDownloads||showingSearch)showDownloads(false);
        fallbackPage=null;address.setText(url);
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);
        address.clearFocus();web.loadUrl(url);
    }
    private static boolean isHttps(String value){if(value==null)return false;Uri u=Uri.parse(value);return "https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null;}
    private static boolean direct(String url,String mime){
        if(!isHttps(url))return false;
        String p=Uri.parse(url).getPath();if(p==null)return false;p=p.toLowerCase(Locale.ROOT);
        if(p.endsWith(".m3u8")||p.endsWith(".mpd")||p.endsWith(".m4s")||p.endsWith(".ts"))return false;
        return p.endsWith(".mp4")||p.endsWith(".webm")||p.endsWith(".mkv")||p.endsWith(".mov")||
            (mime!=null&&mime.startsWith("video/")&&!mime.contains("mpegurl")&&!mime.contains("mp2t"));
    }
    private void detect(String url,String mime,int width,int height,long pageGeneration){
        if(!direct(url,mime))return;
        runOnUiThread(()->{
            if(isDestroyed()||generation!=pageGeneration)return;
            Source item=sources.get(url);boolean changed=false;
            if(item==null){if(sources.size()>=60)return;item=new Source(url,mime);sources.put(url,item);changed=true;}
            if(mime!=null)item.mime=mime;
            if(width>0&&height>0&&(item.w!=width||item.h!=height)){item.w=width;item.h=height;changed=true;}
            if(changed)refreshSources();
            if(item.h==0&&probed.size()<12&&probed.add(url))probe(item,pageGeneration);
        });
    }
    private void probe(Source source,long gen){
        String url=source.url;String ua=web.getSettings().getUserAgentString();
        Map<String,String> headers=new HashMap<>();headers.put("User-Agent",ua);
        
        probes.execute(()->{
            if(gen!=generation)return;
            MediaMetadataRetriever mmr=new MediaMetadataRetriever();
            try{
                mmr.setDataSource(url,headers);
                String w=mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                String h=mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                String rot=mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                if(w!=null&&h!=null){int width=Integer.parseInt(w),height=Integer.parseInt(h);
                    if("90".equals(rot)||"270".equals(rot)){int tmp=width;width=height;height=tmp;}
                    detect(url,null,width,height,gen);}
            }catch(Exception ignored){}finally{try{mmr.release();}catch(Exception ignored){}}
        });
    }
    private final Runnable scan=new Runnable(){
        @Override public void run(){
            if(!active)return;
            if(showingDownloads||showingSearch){handler.postDelayed(this,2500);return;}
            long gen=generation;
            web.evaluateJavascript("(function(){return Array.from(document.querySelectorAll('video')).map(v=>({url:v.currentSrc||v.src,w:v.videoWidth,h:v.videoHeight}));})()",result->{
                if(gen!=generation||result==null)return;
                try{JSONArray videos=new JSONArray(result);for(int i=0;i<videos.length();i++){
                    JSONObject v=videos.getJSONObject(i);
                    observeStream(v.optString("url"),null);
                    detect(v.optString("url"),"video/mp4",v.optInt("w"),v.optInt("h"),gen);
                }}catch(Exception ignored){}
            });
            handler.postDelayed(this,2500);
        }
    };
    private void refreshSources(){
        if(adapter==null||download==null)return;
        refreshing=true;
        shown.clear();shown.addAll(sources.values());
        shown.sort((a,b)->{int cmp=Long.compare(b.pixels(),a.pixels());return cmp!=0?cmp:Long.compare(b.rate(),a.rate());});
        adapter.setNotifyOnChange(false);adapter.clear();
        if(shown.isEmpty()){adapter.add("Niciun video detectat");selectedUrl=null;}
        else for(int i=0;i<shown.size();i++)adapter.add(shown.get(i).label(i+1));
        int pos=0;
        if(!followBest&&selectedUrl!=null)for(int i=0;i<shown.size();i++)if(shown.get(i).key.equals(selectedUrl)){pos=i;break;}
        if(!shown.isEmpty())selectedUrl=shown.get(pos).key;
        adapter.notifyDataSetChanged();quality.setSelection(pos,false);
        quality.setEnabled(!shown.isEmpty());download.setEnabled(!shown.isEmpty());download.setAlpha(shown.isEmpty()?.45f:1f);
        status.setText(shown.isEmpty()?"Pornește un videoclip pentru detectare":shown.size()+" surse media • max. rezoluție cunoscută implicit");
        refreshing=false;
    }
    private void download(Source source){
        if(source.stream!=null){
            if(streamDownloads.enqueue(source.stream,browserAgent)){
                download.setText("Downloading…");status.setText("Flux în coadă • vezi Descărcări");
                handler.postDelayed(()->{if(!isDestroyed())download.setText("↓ DOWNLOAD");},2800);
                toast("Flux pornit. Păstrează SHIVA deschisă până se finalizează.");
            }else toast("Coada este plină. Așteaptă finalizarea unui flux.");
            return;
        }
        try{
            String name=URLUtil.guessFileName(source.url,null,source.mime);
            name=name.replaceAll("[^a-zA-Z0-9._-]","_");
            String lower=name.toLowerCase(Locale.ROOT);
            if(!(lower.endsWith(".mp4")||lower.endsWith(".webm")||lower.endsWith(".mkv")||lower.endsWith(".mov")))name="video.mp4";
            DownloadManager.Request r=new DownloadManager.Request(Uri.parse(source.url));
            r.setTitle(name);r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,System.currentTimeMillis()+"_"+name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.addRequestHeader("User-Agent",web.getSettings().getUserAgentString());
            String cookies=CookieManager.getInstance().getCookie(source.url);if(cookies!=null)r.addRequestHeader("Cookie",cookies);
            long id=((DownloadManager)getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            journal.attempt(id,"Video",source.url,web.getUrl(),source.w,source.h);
            download.setText("Downloading…");status.setText("Descărcare pornită • Downloads");
            handler.postDelayed(()->{if(!isDestroyed()){download.setText("↓ DOWNLOAD");}},2800);
        }catch(Exception e){journal.event("Video",source.url,"Pornirea descărcării a eșuat: "+e.getClass().getSimpleName(),"Verifică linkul și stocarea, apoi încearcă din nou.");toast("Descărcarea nu a putut fi pornită. Vezi Error log.");}
    }
    private void observeStream(String url,String mime){
        if(url==null||url.isEmpty())return;
        if(url.startsWith("blob:")){observedStreams.add("Blob / MediaSource");return;}
        if(!isHttps(url))return;
        String p=Uri.parse(url).getPath();if(p==null)return;p=p.toLowerCase(Locale.ROOT);
        String m=mime==null?"":mime.toLowerCase(Locale.ROOT);
        String kind=StreamManifest.kind(url,mime);
        if(!kind.isEmpty()){
            observedStreams.add(kind.equals("HLS")?"HLS / M3U8":"DASH / MPD");
            long gen=generation;
            if(seenManifests.size()<12&&seenManifests.add(url))inspectManifest(url,kind,gen);
        }
        else if(p.endsWith(".m4s")||p.endsWith(".ts"))observedStreams.add("Flux video fragmentat");
    }
    private void inspectManifest(String url,String kind,long gen){
        streamProbes.execute(()->{
            if(gen!=generation||Thread.currentThread().isInterrupted())return;
            try{
                StreamNetwork.Manifest manifest=new StreamNetwork(browserAgent).manifest(url);
                List<StreamManifest.Variant> list=kind.equals("HLS")?StreamManifest.hls(manifest.url,manifest.text):StreamManifest.dash(manifest.url,manifest.text);
                runOnUiThread(()->{
                    if(isDestroyed()||gen!=generation)return;
                    int i=0;
                    for(StreamManifest.Variant variant:list){
                        String key=kind.equals("HLS")?variant.url:variant.url+"#dash-"+i;
                        i++;
                        Source old=sources.get(key);
                        if(old!=null&&old.stream!=null&&old.h>=variant.height&&old.stream.audioUrl!=null)continue;
                        if(old!=null&&old.stream!=null&&old.h>variant.height)continue;
                        if(old==null&&sources.size()>=60)break;
                        sources.put(key,new Source(key,variant));
                    }
                    refreshSources();
                });
            }catch(Exception e){
                if(gen==generation)journal.event(kind,url,e instanceof StreamManifest.Unsupported?e.getMessage():"Citirea manifestului a eșuat ("+e.getClass().getSimpleName()+").","Verifică Error log, accesul normal la sursă și formatul fluxului.");
            }
        });
    }
    private void diagnosePage(){
        String details=sources.isEmpty()?"Nu există o sursă video compatibilă detectată.":"Surse video compatibile detectate: "+sources.size();
        if(!observedStreams.isEmpty())details+="\nFormate observate: "+String.join(", ",new TreeSet<>(observedStreams))+".";
        if(sources.isEmpty())journal.event("Diagnostic video",web.getUrl(),details,
            observedStreams.isEmpty()?"Pornește videoclipul și reîncarcă pagina dacă este necesar. Verifică dacă AdBlock interferează.":"Verifică erorile de manifest. Sunt acceptate fluxuri HLS VOD și DASH statice neprotejate, în structurile suportate; blob fără manifest și fluxurile protejate nu sunt acceptate.");
        String report=details+"\n\n"+journal.report();
        new AlertDialog.Builder(this).setTitle("Diagnostic / Error log").setMessage(report)
            .setPositiveButton("Copiază",(d,w)->{journal.copy(this,report);toast("Log copiat.");}).setNegativeButton("Închide",null).show();
    }
    private void downloadImage(ImageSource.Candidate image){
        if(!active||showingDownloads||showingSearch||!ImageSource.valid(image.url))return;
        try{
            String path=Uri.parse(image.url).getPath();String ext="";
            if(path!=null&&path.lastIndexOf('.')>path.lastIndexOf('/'))ext=path.substring(path.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
            String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if(mime!=null&&!mime.startsWith("image/"))mime=null;
            if(mime==null)ext="img";
            String name=URLUtil.guessFileName(image.url,null,mime).replaceAll("[^a-zA-Z0-9._-]","_");
            if(name.length()>100)name=name.substring(0,100);
            if(mime==null||!name.toLowerCase(Locale.ROOT).endsWith("."+ext))name="imagine."+ext;
            DownloadManager.Request r=new DownloadManager.Request(Uri.parse(image.url));
            r.setTitle(name);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,System.currentTimeMillis()+"_"+name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.addRequestHeader("User-Agent",web.getSettings().getUserAgentString());
            String cookies=CookieManager.getInstance().getCookie(image.url);if(cookies!=null&&!cookies.isEmpty())r.addRequestHeader("Cookie",cookies);
            long id=((DownloadManager)getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            journal.attempt(id,"Imagine",image.url,web.getUrl(),0,0);
            toast(image.kind.contains("original")?"Imagine: sursă originală indicată de pagină.":image.kind.equals("variante")?"Imagine: cea mai mare variantă declarată.":"Imagine: sursa disponibilă (originalul neconfirmat).");
        }catch(Exception e){journal.event("Imagine",image.url,"Pornirea descărcării a eșuat: "+e.getClass().getSimpleName(),"Reîncarcă pagina și încearcă din nou.");toast("Imaginea nu a putut fi descărcată. Vezi Error log.");}
    }
    @Override protected void onResume(){super.onResume();active=true;handler.removeCallbacks(scan);scan.run();if(updater!=null)updater.resume();if(showingDownloads&&downloadsPanel!=null)downloadsPanel.start();}
    @Override protected void onPause(){CookieManager.getInstance().flush();active=false;if(imageHold!=null)imageHold.cancel();handler.removeCallbacks(scan);if(updater!=null)updater.pause();if(downloadsPanel!=null)downloadsPanel.stop();super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);if(imageHold!=null)imageHold.close();probes.shutdownNow();streamProbes.shutdownNow();if(downloadsPanel!=null)downloadsPanel.close();if(searchPanel!=null)searchPanel.close();web.destroy();super.onDestroy();}
    @Override public void onBackPressed(){if(showingSearch){if(!searchPanel.back())showPanel(0);}else if(showingDownloads)showPanel(0);else if(web.canGoBack())web.goBack();else super.onBackPressed();}
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
}


