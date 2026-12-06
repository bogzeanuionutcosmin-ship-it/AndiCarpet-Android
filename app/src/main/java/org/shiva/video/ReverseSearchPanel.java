package org.shiva.video;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.net.URI;

/** One native results view. All configured engines and both orientations run automatically. */
final class ReverseSearchPanel extends LinearLayout {
    static final int PICK_PHOTO=240;
    private static final int BG=0xff0d1421,PANEL=0xff1a2636,BLUE=0xff2563eb,LIGHT=0xffe6eefb,MUTED=0xffa5b6cb;
    private final Activity a;
    private final Consumer<String> openBrowser;
    private final SearchSecrets secrets;
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private final LinearLayout results,checks;
    private final ImageView[] previews=new ImageView[2];
    private final Bitmap[] bitmaps=new Bitmap[2];
    private final TextView photoLabel,status;
    private final Button search,clear,configure;
    private final ProgressBar progress;
    private final Map<String,ResultRow> rows=new LinkedHashMap<>();
    private SearchImage image;
    private Future<?> job;
    private int generation,done,succeeded;
    private boolean closed,preparing,busy,visible;
    private AlertDialog dialog;
    private static final class ResultRow {
        final TextView origins;final Set<String> labels=new LinkedHashSet<>();
        ResultRow(TextView origins){this.origins=origins;}
        void add(String value){labels.add(value);origins.setText(String.join(" • ",labels));}
    }
    ReverseSearchPanel(Activity a,Consumer<String> openBrowser){
        super(a);this.a=a;this.openBrowser=openBrowser;secrets=new SearchSecrets(a);
        setOrientation(VERTICAL);setBackgroundColor(BG);
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);addView(scroll,new LayoutParams(-1,-1));
        LinearLayout form=new LinearLayout(a);form.setOrientation(VERTICAL);form.setPadding(dp(12),dp(10),dp(12),dp(12));scroll.addView(form);
        TextView title=label("Căutare după imagini",21,LIGHT);title.setTypeface(null,Typeface.BOLD);form.addView(title);
        form.addView(label("Potriviri ale aceleiași imagini din pagini publice • Google Lens + Bing • originală și oglindită",13,MUTED),spacing(-1,-2,6));
        LinearLayout thumbnails=new LinearLayout(a);form.addView(thumbnails,spacing(-1,dp(110),10));
        for(int i=0;i<2;i++){
            LinearLayout col=new LinearLayout(a);col.setOrientation(VERTICAL);col.setGravity(Gravity.CENTER_HORIZONTAL);
            LayoutParams cp=new LayoutParams(0,-1,1);cp.rightMargin=i==0?dp(6):0;thumbnails.addView(col,cp);
            previews[i]=new ImageView(a);previews[i].setScaleType(ImageView.ScaleType.FIT_CENTER);previews[i].setBackground(round(PANEL));
            col.addView(previews[i],new LayoutParams(-1,0,1));
            col.addView(label(ReverseSearchPlan.Variant.values()[i].label,12,MUTED));
        }
        photoLabel=label("Nicio imagine selectată",13,MUTED);form.addView(photoLabel,spacing(-1,-2,6));
        LinearLayout actions=new LinearLayout(a);form.addView(actions,spacing(-1,dp(44),6));
        Button pick=button("Alege o poză",BLUE);actions.addView(pick,new LayoutParams(0,-1,1));pick.setOnClickListener(v->choose());
        clear=button("Elimină / anulează",PANEL);LayoutParams cp=new LayoutParams(0,-1,1);cp.leftMargin=dp(6);actions.addView(clear,cp);clear.setOnClickListener(v->clear());
        search=button("Caută automat în toate",BLUE);form.addView(search,spacing(-1,dp(48),8));search.setOnClickListener(v->requestSearch());
        configure=button("Configurează cheia API",PANEL);form.addView(configure,spacing(-1,dp(40),6));configure.setOnClickListener(v->configure(false));
        status=label("Alege o imagine pentru a începe.",14,LIGHT);status.setPadding(0,dp(8),0,dp(5));form.addView(status);
        progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(ReverseSearchPlan.all().size());progress.setVisibility(GONE);form.addView(progress,new LayoutParams(-1,dp(8)));
        checks=new LinearLayout(a);checks.setOrientation(VERTICAL);form.addView(checks);
        results=new LinearLayout(a);results.setOrientation(VERTICAL);form.addView(results);
        TextView privacy=label("Căutarea trimite două copii JPEG fără EXIF către SerpApi și serviciile sale. Folosește numai imagini publice/neconfidențiale pentru care ai permisiune. Căutarea nu identifică persoane și nu deblochează conținut privat. Pot exista limite sau costuri API.",12,MUTED);
        form.addView(privacy,spacing(-1,-2,14));
        SearchImage.cleanOld(a);refresh();
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private LayoutParams spacing(int w,int h,int top){LayoutParams p=new LayoutParams(w,h);p.topMargin=dp(top);return p;}
    private GradientDrawable round(int c){GradientDrawable b=new GradientDrawable();b.setColor(c);b.setCornerRadius(dp(10));return b;}
    private TextView label(String t,int size,int color){TextView v=new TextView(a);v.setText(t);v.setTextColor(color);v.setTextSize(size);return v;}
    private Button button(String t,int color){Button b=new Button(a);b.setText(t);b.setTextSize(13);b.setAllCaps(false);b.setTextColor(LIGHT);b.setMinimumWidth(0);b.setMinWidth(0);b.setBackground(round(color));return b;}
    private void choose(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);
        try{a.startActivityForResult(i,PICK_PHOTO);}catch(Exception e){toast("Nu există un selector de imagini.");}
    }
    void importImage(Uri uri){
        if(closed)return;
        clear();int g=++generation;preparing=true;status.setText("Pregătesc imaginea și copia oglindită…");refresh();
        job=worker.submit(()->{
            SearchImage prepared=null;
            try{prepared=SearchImage.prepare(a.getApplicationContext(),uri);}catch(Exception|OutOfMemoryError ignored){}
            SearchImage value=prepared;
            a.runOnUiThread(()->{
                if(!live(g)){if(value!=null)value.close();return;}
                preparing=false;image=value;
                if(image==null){status.setText("Imaginea nu a putut fi citită.");refresh();return;}
                for(ReverseSearchPlan.Variant variant:ReverseSearchPlan.Variant.values()){
                    int i=variant.ordinal();bitmaps[i]=image.preview(variant);previews[i].setImageBitmap(bitmaps[i]);
                }
                photoLabel.setText(image.width+" × "+image.height+" • două variante pregătite");
                refresh();status.setText("Imagine pregătită.");
                if(visible)requestSearch();
            });
        });
    }
    private void refresh(){
        search.setEnabled(image!=null&&!preparing&&!busy);clear.setEnabled(image!=null||preparing||busy);
        configure.setEnabled(!preparing&&!busy);
        try{configure.setText(secrets.read().isEmpty()?"Configurează cheia API":"Cheie API configurată • modifică");}
        catch(Exception e){configure.setText("Reconfigurează cheia API");}
    }
    private void requestSearch(){
        if(image==null||busy||closed||dialog!=null)return;
        String key;
        try{key=secrets.read();}catch(Exception e){key="";}
        if(key.isEmpty()){status.setText("Căutarea automată necesită o cheie SerpApi. Configureaz-o o singură dată.");configure(true);return;}
        final String value=key;
        dialog=new AlertDialog.Builder(a).setTitle("Caută în toate automat")
            .setMessage("Trimite originalul și copia oglindită către SerpApi pentru căutarea de copii publice prin Google Lens și Bing? Sunt 4 căutări API și 2 încărcări; acestea pot consuma cota planului tău. Nu trimite imagini private, intime sau confidențiale.")
            .setPositiveButton("Caută",(d,i)->start(value)).setNegativeButton("Anulează",null).create();
        dialog.setOnDismissListener(d->dialog=null);dialog.show();
    }
    private void configure(boolean thenSearch){
        if(closed||dialog!=null||busy)return;
        EditText key=new EditText(a);key.setSingleLine(true);key.setHint("Cheia API SerpApi");
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setSaveEnabled(false);
        dialog=new AlertDialog.Builder(a).setTitle("Căutare automată • configurare")
            .setMessage("Ai nevoie de o cheie personală SerpApi (serpapi.com). Ea se salvează criptat pe telefon; nu în GitHub. Planul gratuit are o cotă limitată. Cheia se trimite numai API-ului. Înlocuiește cheia aici atunci când este necesar.")
            .setView(key).setNeutralButton("Șterge cheia",(d,i)->{try{secrets.save("");}catch(Exception ignored){}refresh();})
            .setNegativeButton("Anulează",null).setPositiveButton("Salvează",null).create();
        dialog.setOnDismissListener(d->dialog=null);dialog.show();
        AlertDialog current=dialog;
        current.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=key.getText().toString().trim();
            if(!value.matches("[A-Za-z0-9_-]{20,200}")){key.setError("Introdu cheia API completă.");return;}
            try{secrets.save(value);key.setText("");current.dismiss();refresh();if(thenSearch)a.getWindow().getDecorView().post(()->requestSearch());}
            catch(Exception e){key.setError("Cheia nu a putut fi salvată pe acest dispozitiv.");}
        });
    }
    private void start(String key){
        if(image==null||closed||busy)return;
        int g=++generation;SearchImage selected=image;busy=true;done=0;succeeded=0;rows.clear();results.removeAllViews();checks.removeAllViews();
        progress.setProgress(0);progress.setVisibility(VISIBLE);status.setText("Caut automat • 0/4");refresh();
        job=worker.submit(()->{
            ReverseSearchApi api=new ReverseSearchApi(key);
            for(ReverseSearchPlan.Variant variant:ReverseSearchPlan.Variant.values()){
                if(Thread.currentThread().isInterrupted())return;
                String id=null,error=null;
                try{id=api.upload(selected.uploadBytes(variant));}
                catch(Exception|OutOfMemoryError e){error=message(e);}
                for(ReverseSearchPlan.Engine engine:ReverseSearchPlan.Engine.values()){
                    if(Thread.currentThread().isInterrupted())return;
                    ReverseSearchPlan.Step step=new ReverseSearchPlan.Step(engine,variant);
                    List<ReverseSearchApi.Match> matches=null;String failure=error;
                    if(id!=null)try{matches=api.search(engine,id);}catch(Exception e){failure=message(e);}
                    List<ReverseSearchApi.Match> list=matches;String report=failure;
                    a.runOnUiThread(()->{if(live(g))complete(step,list,report);});
                }
            }
        });
    }
    private static String message(Throwable t){
        if(t instanceof ReverseSearchApi.Failure)return t.getMessage();
        if(t instanceof java.net.SocketTimeoutException)return "Timp de răspuns depășit.";
        if(t instanceof java.net.UnknownHostException)return "Serviciul API nu este accesibil.";
        return "Eroare de rețea sau imagine ("+t.getClass().getSimpleName()+").";
    }
    private void complete(ReverseSearchPlan.Step step,List<ReverseSearchApi.Match> matches,String failure){
        done++;
        if(matches!=null){
            succeeded++;
            for(ReverseSearchApi.Match m:matches)append(m,step.label());
        }
        checks.addView(label(step.label()+" — "+(matches==null?"Eroare: "+(failure==null?"căutare nereușită":failure):matches.size()+" potriviri"),12,matches==null?0xffffaa9b:MUTED),spacing(-1,-2,4));
        progress.setProgress(done);
        status.setText(rows.size()+" rezultate unice • "+done+"/4 căutări");
        if(done==ReverseSearchPlan.all().size()){
            busy=false;progress.setVisibility(GONE);
            if(succeeded==0)status.setText("Căutarea a eșuat. Vezi motivele mai jos.");
            else status.setText(rows.size()+" rezultate unice • "+succeeded+"/4 căutări reușite"+(succeeded<done?" (rezultate parțiale)":""));
            refresh();
        }
    }
    private void append(ReverseSearchApi.Match m,String origin){
        String key=ReverseSearchPlan.resultKey(m.url);
        ResultRow existing=rows.get(key);if(existing!=null){existing.add(origin);return;}
        if(rows.size()>=200)return;
        LinearLayout card=new LinearLayout(a);card.setOrientation(VERTICAL);card.setPadding(dp(12),dp(9),dp(12),dp(9));card.setBackground(round(PANEL));results.addView(card,spacing(-1,-2,7));
        TextView title=label(m.title,16,LIGHT);title.setTypeface(null,Typeface.BOLD);card.addView(title);
        TextView url=label(m.url,11,MUTED);url.setMaxLines(2);card.addView(url);
        TextView origins=label("",11,0xff91b7ff);card.addView(origins);
        ResultRow r=new ResultRow(origins);r.add(origin);rows.put(key,r);
        Button open=button("Deschide rezultatul ↗",BG);card.addView(open,spacing(-1,dp(38),6));open.setOnClickListener(v->openBrowser.accept(m.url));
    }
    private boolean live(int g){return !closed&&g==generation&&!a.isDestroyed();}
    private void clear(){
        generation++;if(job!=null){job.cancel(true);job=null;}
        if(dialog!=null)dialog.dismiss();preparing=false;busy=false;
        for(int i=0;i<2;i++){previews[i].setImageDrawable(null);if(bitmaps[i]!=null){bitmaps[i].recycle();bitmaps[i]=null;}}
        if(image!=null){image.close();image=null;}
        results.removeAllViews();checks.removeAllViews();rows.clear();progress.setVisibility(GONE);
        photoLabel.setText("Nicio imagine selectată");status.setText("Alege o imagine pentru a începe.");refresh();
    }
    void panelVisible(boolean visible){this.visible=visible;}
    boolean back(){return false;}
    void close(){if(closed)return;closed=true;clear();worker.shutdownNow();}
    private void toast(String message){Toast.makeText(a,message,Toast.LENGTH_SHORT).show();}
}
