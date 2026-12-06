package org.shiva.video;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Reverse-image search using provider-owned web pages, with explicit per-upload consent. */
final class ReverseSearchPanel extends LinearLayout {
    static final int PICK_PHOTO=240;
    private static final int BG=0xff0d1421,PANEL=0xff1a2636,BLUE=0xff2563eb,LIGHT=0xffe6eefb,MUTED=0xffa5b6cb;
    private final Activity a;
    private final Consumer<String> openBrowser;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ScrollView setup;
    private final LinearLayout results;
    private final ImageView preview;
    private final TextView photoLabel,stepLabel,instructions;
    private final Button original,mirror,all,next,clear,save,desktop;
    private final ArrayList<Button> engineButtons=new ArrayList<>();
    private WebView web;
    private String mobileAgent;
    private SearchImage image;
    private Bitmap previewBitmap;
    private ReverseSearchPlan.Variant variant=ReverseSearchPlan.Variant.ORIGINAL;
    private ReverseSearchPlan.Step current;
    private List<ReverseSearchPlan.Step> queue=Collections.emptyList();
    private int index=-1,importGeneration;
    private boolean closed,preparing,desktopMode=true,visible,resetHistory;
    private ValueCallback<Uri[]> pending;
    private AlertDialog uploadDialog;

    ReverseSearchPanel(Activity a,Consumer<String> openBrowser){
        super(a);this.a=a;this.openBrowser=openBrowser;setOrientation(VERTICAL);setBackgroundColor(BG);
        setup=new ScrollView(a);setup.setFillViewport(true);addView(setup,new LayoutParams(-1,-1));
        LinearLayout form=new LinearLayout(a);form.setOrientation(VERTICAL);form.setPadding(dp(12),dp(10),dp(12),dp(12));
        setup.addView(form,new ScrollView.LayoutParams(-1,-2));
        TextView title=label("Căutare după imagini",21,LIGHT);title.setTypeface(null,Typeface.BOLD);form.addView(title);
        TextView intro=label("Compară copii și imagini similare din indexurile publice ale mai multor motoare.",13,MUTED);intro.setPadding(0,dp(6),0,dp(10));form.addView(intro);
        LinearLayout photo=new LinearLayout(a);photo.setPadding(dp(10),dp(10),dp(10),dp(10));photo.setGravity(Gravity.CENTER_VERTICAL);photo.setBackground(round(PANEL));form.addView(photo);
        preview=new ImageView(a);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);preview.setBackground(round(BG));photo.addView(preview,new LayoutParams(dp(88),dp(88)));
        LinearLayout info=new LinearLayout(a);info.setOrientation(VERTICAL);info.setPadding(dp(10),0,0,0);photo.addView(info,new LayoutParams(0,-2,1));
        photoLabel=label("Nicio imagine selectată",14,LIGHT);info.addView(photoLabel);
        Button pick=button("Alege o poză",BLUE);info.addView(pick,new LayoutParams(-1,dp(40)));pick.setOnClickListener(v->choose());
        clear=button("Elimină poza",BG);info.addView(clear,new LayoutParams(-1,dp(37)));clear.setOnClickListener(v->clear());
        form.addView(label("VARIANTA DE CĂUTARE",11,MUTED),spacing(-1,-2,12));
        LinearLayout variants=line(form);
        original=button("Originală",BLUE);mirror=button("↔ Oglindită",PANEL);
        addPair(variants,original,mirror);original.setOnClickListener(v->select(ReverseSearchPlan.Variant.ORIGINAL));mirror.setOnClickListener(v->select(ReverseSearchPlan.Variant.MIRROR));
        all=button("Caută în toate (8 pași)",BLUE);form.addView(all,spacing(-1,dp(48),10));all.setOnClickListener(v->{queue=ReverseSearchPlan.all();index=0;show(queue.get(0));});
        form.addView(label("MOTOARE INDIVIDUALE",11,MUTED),spacing(-1,-2,12));
        ReverseSearchPlan.Engine[] engines=ReverseSearchPlan.Engine.values();
        for(int i=0;i<engines.length;i+=2){
            LinearLayout row=line(form);Button first=engineButton(engines[i]),second=engineButton(engines[i+1]);addPair(row,first,second);
        }
        TextView privacy=label("Poza rămâne locală până confirmi încărcarea la motorul ales. Copiile de căutare nu conțin metadate EXIF. Nu sunt identificate persoane și nu sunt căutate materiale private.",12,MUTED);
        privacy.setPadding(0,dp(12),0,0);form.addView(privacy);

        results=new LinearLayout(a);results.setOrientation(VERTICAL);results.setVisibility(GONE);addView(results,new LayoutParams(-1,-1));
        LinearLayout toolbar=new LinearLayout(a);toolbar.setOrientation(VERTICAL);toolbar.setPadding(dp(10),dp(6),dp(10),dp(6));toolbar.setBackgroundColor(PANEL);results.addView(toolbar);
        stepLabel=label("",15,LIGHT);stepLabel.setTypeface(null,Typeface.BOLD);toolbar.addView(stepLabel);
        LinearLayout navigation=line(toolbar);
        Button options=button("‹ Motoare",BG);navigation.addView(options,new LayoutParams(0,dp(39),1));options.setOnClickListener(v->backToSetup());
        next=button("Următoarea →",BLUE);navigation.addView(next,new LayoutParams(0,dp(39),1));next.setOnClickListener(v->{if(index>=0&&index+1<queue.size()){index++;show(queue.get(index));}else backToSetup();});
        LinearLayout tools=line(toolbar);
        desktop=button("Desktop",BG);tools.addView(desktop,new LayoutParams(0,dp(38),1));desktop.setOnClickListener(v->toggleDesktop());
        save=button("Salvează copie",BG);tools.addView(save,new LayoutParams(0,dp(38),1));save.setOnClickListener(v->saveCopy());
        Button external=button("Extern ↗",BG);tools.addView(external,new LayoutParams(0,dp(38),1));external.setOnClickListener(v->external());
        instructions=label("",12,MUTED);instructions.setPadding(0,dp(5),0,dp(3));toolbar.addView(instructions);
        Button browser=button("Deschide pagina în Browser",BG);toolbar.addView(browser,new LayoutParams(-1,dp(35)));
        browser.setOnClickListener(v->{String url=webUrl();if(validHttps(url))openBrowser.accept(url);});
        SearchImage.cleanOld(a);refreshPhoto();
    }
    private void initializeWeb(){
        if(web!=null||closed)return;
        web=new WebView(a);web.setBackgroundColor(BG);results.addView(web,new LayoutParams(-1,0,1));
        WebSettings s=web.getSettings();mobileAgent=s.getUserAgentString();
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setSupportMultipleWindows(false);
        s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest request){
                Uri u=request.getUrl();return !"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null;
            }
            @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail detail){
                if(w!=web)return true;
                cancelUpload();results.removeView(w);w.destroy();web=null;
                current=null;resetHistory=false;queue=Collections.emptyList();index=-1;
                results.setVisibility(GONE);setup.setVisibility(VISIBLE);refreshPhoto();toast("Căutarea a fost oprită de WebView. Alege din nou motorul.");
                return true;
            }
            @Override public void onPageStarted(WebView w,String url,Bitmap favicon){cancelUpload();}
            @Override public void onPageFinished(WebView w,String url){
                if(resetHistory&&current!=null&&current.engine.accepts(url)){resetHistory=false;w.clearHistory();}
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest req,WebResourceError error){
                if(req.isForMainFrame())instructions.setText("Pagina nu s-a încărcat. Încearcă Extern sau alt motor.");
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> callback,FileChooserParams params){
                return chooseUpload(callback,params);
            }
        });
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private LayoutParams spacing(int w,int h,int top){LayoutParams p=new LayoutParams(w,h);p.topMargin=dp(top);return p;}
    private GradientDrawable round(int c){GradientDrawable b=new GradientDrawable();b.setColor(c);b.setCornerRadius(dp(10));return b;}
    private TextView label(String t,int size,int color){TextView v=new TextView(a);v.setText(t);v.setTextColor(color);v.setTextSize(size);return v;}
    private Button button(String t,int color){Button b=new Button(a);b.setText(t);b.setTextSize(12);b.setAllCaps(false);b.setTextColor(LIGHT);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(4),0,dp(4),0);b.setBackground(round(color));return b;}
    private LinearLayout line(LinearLayout parent){LinearLayout row=new LinearLayout(a);parent.addView(row,spacing(-1,-2,6));return row;}
    private void addPair(LinearLayout row,Button a,Button b){
        LayoutParams p=new LayoutParams(0,dp(45),1);p.rightMargin=dp(6);row.addView(a,p);row.addView(b,new LayoutParams(0,dp(45),1));
    }
    private Button engineButton(ReverseSearchPlan.Engine e){
        Button b=button(e.label,PANEL);engineButtons.add(b);
        b.setOnClickListener(v->{queue=Collections.emptyList();index=-1;show(new ReverseSearchPlan.Step(e,variant));});return b;
    }
    private void choose(){
        if(closed||preparing)return;
        try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            a.startActivityForResult(i,PICK_PHOTO);}
        catch(Exception e){toast("Selectorul de imagini nu este disponibil.");}
    }
    void importImage(Uri uri){
        if(closed||uri==null||!"content".equals(uri.getScheme())||Objects.equals(uri.getAuthority(),a.getPackageName()+".searchimages")){toast("Alege o imagine din telefon.");return;}
        backToSetup();int token=++importGeneration;preparing=true;refreshPhoto();
        worker.execute(()->{
            SearchImage prepared=null;
            try{prepared=SearchImage.prepare(a.getApplicationContext(),uri);}catch(Exception|OutOfMemoryError ignored){}
            SearchImage result=prepared;
            a.runOnUiThread(()->{
                if(closed||token!=importGeneration){if(result!=null)result.close();return;}
                preparing=false;
                if(result==null){refreshPhoto();toast("Imaginea nu a putut fi deschisă.");return;}
                if(image!=null)image.close();image=result;variant=ReverseSearchPlan.Variant.ORIGINAL;refreshPhoto();
            });
        });
    }
    private void clear(){
        importGeneration++;preparing=false;backToSetup();if(image!=null){image.close();image=null;}refreshPhoto();
    }
    private void select(ReverseSearchPlan.Variant v){variant=v;refreshPhoto();}
    private void refreshPhoto(){
        if(previewBitmap!=null){preview.setImageDrawable(null);previewBitmap.recycle();previewBitmap=null;}
        if(image!=null){previewBitmap=image.preview(variant);preview.setImageBitmap(previewBitmap);}
        photoLabel.setText(preparing?"Se pregătește poza…":image==null?"Nicio imagine selectată":image.width+" × "+image.height+" · "+variant.label);
        boolean ready=image!=null&&!preparing;original.setEnabled(ready);mirror.setEnabled(ready);all.setEnabled(ready);clear.setEnabled(image!=null||preparing);
        original.setBackground(round(variant==ReverseSearchPlan.Variant.ORIGINAL?BLUE:PANEL));mirror.setBackground(round(variant==ReverseSearchPlan.Variant.MIRROR?BLUE:PANEL));
        for(Button b:engineButtons)b.setEnabled(ready);
    }
    private void show(ReverseSearchPlan.Step step){
        if(closed||image==null||preparing)return;
        initializeWeb();if(web==null)return;cancelUpload();current=step;variant=step.variant;web.stopLoading();
        setup.setVisibility(GONE);results.setVisibility(VISIBLE);
        stepLabel.setText((index>=0?"Pas "+(index+1)+"/"+queue.size()+" · ":"")+step.label());
        next.setText(index>=0&&index+1<queue.size()?"Următoarea →":"Motoare");
        instructions.setText("Apasă pictograma foto / Upload de pe site. SHIVA îți oferă varianta "+step.variant.label.toLowerCase(Locale.ROOT)+".");
        applyAgent();resetHistory=true;web.loadUrl(step.engine.entry);
    }
    private void applyAgent(){web.getSettings().setUserAgentString(desktopMode?ReverseSearchPlan.desktopAgent(mobileAgent):mobileAgent);desktop.setText(desktopMode?"Desktop ✓":"Mobil ✓");}
    private void toggleDesktop(){if(current==null)return;desktopMode=!desktopMode;applyAgent();resetHistory=true;web.loadUrl(current.engine.entry);}
    private String webUrl(){return web==null?null:web.getUrl();}
    private static boolean validHttps(String u){try{Uri x=Uri.parse(u);return "https".equalsIgnoreCase(x.getScheme())&&x.getHost()!=null&&x.getUserInfo()==null;}catch(Exception e){return false;}}
    private boolean chooseUpload(ValueCallback<Uri[]> callback,WebChromeClient.FileChooserParams params){
        cancelUpload();
        ReverseSearchPlan.Step step=current;SearchImage selected=image;
        String requested=webUrl();
        if(closed||!visible||step==null||selected==null||!step.engine.accepts(requested)||!accepted(params)){
            callback.onReceiveValue(null);toast("Încărcarea nu este disponibilă pe această pagină.");return true;
        }
        pending=callback;
        uploadDialog=new AlertDialog.Builder(a).setTitle("Caută cu "+step.engine.label)
            .setMessage("Trimiți copia "+step.variant.label.toLowerCase(Locale.ROOT)+" către "+Uri.parse(requested).getHost()+"? Motorul extern poate procesa și păstra imaginea conform propriilor reguli.")
            .setPositiveButton("Încarcă",(d,w)->{
                if(pending!=callback)return;pending=null;uploadDialog=null;
                if(closed||!visible||current!=step||image!=selected||!step.engine.accepts(webUrl())){callback.onReceiveValue(null);return;}
                callback.onReceiveValue(new Uri[]{selected.uri(a,step.variant)});
                instructions.setText("Copia a fost selectată pentru încărcare. Rezultatele depind de motorul de căutare.");
            }).setNegativeButton("Anulează",(d,w)->cancelUpload()).setOnCancelListener(d->cancelUpload()).create();
        uploadDialog.show();return true;
    }
    private boolean accepted(WebChromeClient.FileChooserParams p){
        if(p==null||p.isCaptureEnabled()||p.getMode()!=WebChromeClient.FileChooserParams.MODE_OPEN&&p.getMode()!=WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)return false;
        String[] types=p.getAcceptTypes();if(types==null||types.length==0)return true;
        for(String t:types)if(t==null||t.trim().isEmpty())return true;else for(String entry:t.toLowerCase(Locale.ROOT).split(",")){
            String x=entry.trim();if(x.equals("*/*")||x.equals("image/*")||x.equals("image/jpeg")||x.equals("image/jpg")||x.equals(".jpg")||x.equals(".jpeg"))return true;
        }
        return false;
    }
    private void cancelUpload(){
        ValueCallback<Uri[]> cb=pending;pending=null;AlertDialog dialog=uploadDialog;uploadDialog=null;
        if(dialog!=null)dialog.dismiss();if(cb!=null)cb.onReceiveValue(null);
    }
    private void backToSetup(){
        cancelUpload();current=null;resetHistory=false;queue=Collections.emptyList();index=-1;if(web!=null){web.stopLoading();web.loadUrl("about:blank");}results.setVisibility(GONE);setup.setVisibility(VISIBLE);refreshPhoto();
    }
    boolean back(){
        if(results.getVisibility()!=VISIBLE)return false;
        if(web!=null&&!resetHistory&&web.canGoBack()){web.goBack();return true;}backToSetup();return true;
    }
    void panelVisible(boolean show){visible=show;if(!show)cancelUpload();}
    private void saveCopy(){
        if(image==null||current==null)return;
        File source=image.file(current.variant);String name="SHIVA-search-"+current.variant.name().toLowerCase(Locale.ROOT)+"-"+System.currentTimeMillis()+".jpg";
        save.setEnabled(false);
        worker.execute(()->{
            Uri item=null;boolean success=false;ContentResolver cr=a.getApplicationContext().getContentResolver();
            try{
                ContentValues values=new ContentValues();values.put(MediaStore.Downloads.DISPLAY_NAME,name);values.put(MediaStore.Downloads.MIME_TYPE,"image/jpeg");values.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);values.put(MediaStore.Downloads.IS_PENDING,1);
                item=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);if(item==null)throw new IOException();
                try(InputStream in=new FileInputStream(source);OutputStream out=cr.openOutputStream(item)){if(out==null)throw new IOException();byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}
                ContentValues ready=new ContentValues();ready.put(MediaStore.Downloads.IS_PENDING,0);success=cr.update(item,ready,null,null)==1;
            }catch(Exception ignored){}finally{if(!success&&item!=null)try{cr.delete(item,null,null);}catch(Exception ignored){}}
            final boolean ok=success;
            a.runOnUiThread(()->{if(!closed){save.setEnabled(true);toast(ok?"Copia este în Downloads: "+name:"Copia nu a putut fi salvată.");}});
        });
    }
    private void external(){
        if(current==null)return;try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(current.engine.entry)).addCategory(Intent.CATEGORY_BROWSABLE));}catch(Exception e){toast("Nu există un browser extern.");}
    }
    private void toast(String message){if(!closed)Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
    void close(){
        closed=true;importGeneration++;cancelUpload();worker.shutdown();if(image!=null){image.close();image=null;}if(previewBitmap!=null){preview.setImageDrawable(null);previewBitmap.recycle();previewBitmap=null;}if(web!=null){web.destroy();web=null;}
    }
}
