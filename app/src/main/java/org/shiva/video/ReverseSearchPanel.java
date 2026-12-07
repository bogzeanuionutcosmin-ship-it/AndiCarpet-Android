package org.shiva.video;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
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
    private final SearchQuotaPause quotaPause;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinearLayout results,checks;
    private final ImageView[] previews=new ImageView[2];
    private final Bitmap[] bitmaps=new Bitmap[2];
    private final TextView photoLabel,status,accountStatus;
    private final Button search,checksToggle,crop;
    private final ImageButton clear,configure,verify;
    private final ProgressBar progress;
    private final Map<String,ResultRow> rows=new LinkedHashMap<>();
    private SearchImage image;
    private Future<?> job,accountJob;
    private int generation,done,succeeded,skipped;
    private boolean checksExpanded;
    private boolean closed,preparing,busy,visible,checkingAccount;
    private AlertDialog dialog;
    private static final class ResultRow {
        final TextView origins;final Set<String> labels=new LinkedHashSet<>();
        ResultRow(TextView origins){this.origins=origins;}
        void add(String value){labels.add(value);origins.setText(String.join(" • ",labels));}
    }
    ReverseSearchPanel(Activity a,Consumer<String> openBrowser){
        super(a);this.a=a;this.openBrowser=openBrowser;secrets=new SearchSecrets(a);quotaPause=new SearchQuotaPause(a);
        setOrientation(VERTICAL);setBackgroundColor(ThemePrefs.color(getContext(),BG));
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);addView(scroll,new LayoutParams(-1,-1));
        LinearLayout form=new LinearLayout(a);form.setOrientation(VERTICAL);form.setPadding(dp(12),dp(10),dp(12),dp(12));scroll.addView(form);
        LinearLayout header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);form.addView(header,new LayoutParams(-1,dp(42)));
        LinearLayout heading=new LinearLayout(a);heading.setOrientation(VERTICAL);header.addView(heading,new LayoutParams(0,-2,1));
        TextView title=label("Căutare imagini",19,LIGHT);title.setTypeface(null,Typeface.BOLD);heading.addView(title);
        heading.addView(label("Copii publice • Lens + Bing",12,MUTED));
        ImageButton help=UiIcons.button(a,R.drawable.ic_info,"Despre căutare și confidențialitate",PANEL);
        header.addView(help,new LayoutParams(dp(42),dp(40)));
        help.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Căutare • informații")
            .setMessage("Căutarea trimite două copii JPEG fără EXIF către SerpApi și serviciile sale. Folosește numai imagini publice/neconfidențiale pentru care ai permisiune. Căutarea nu identifică persoane și nu deblochează conținut privat. Căutările se opresc la limita gratuită; nu utilizează credite suplimentare.")
            .setPositiveButton("Închide",null).show());
        LinearLayout thumbnails=new LinearLayout(a);form.addView(thumbnails,spacing(-1,dp(100),6));
        for(int i=0;i<2;i++){
            LinearLayout col=new LinearLayout(a);col.setOrientation(VERTICAL);col.setGravity(Gravity.CENTER_HORIZONTAL);
            LayoutParams cp=new LayoutParams(0,-1,1);cp.rightMargin=i==0?dp(6):0;thumbnails.addView(col,cp);
            previews[i]=new ImageView(a);previews[i].setScaleType(ImageView.ScaleType.FIT_CENTER);previews[i].setBackground(round(PANEL));
            col.addView(previews[i],new LayoutParams(-1,0,1));
            col.addView(label(ReverseSearchPlan.Variant.values()[i].label,12,MUTED));
        }
        photoLabel=label("Nicio imagine selectată",13,MUTED);form.addView(photoLabel,spacing(-1,-2,6));
        crop=button("Decupează imaginea",PANEL);
        form.addView(crop,spacing(-1,dp(42),6));crop.setOnClickListener(v->chooseCrop());
        LinearLayout actions=new LinearLayout(a);form.addView(actions,spacing(-1,dp(44),6));
        Button pick=button("Alege poză",PANEL);UiIcons.withIcon(pick,R.drawable.ic_image);
        actions.addView(pick,new LayoutParams(0,-1,1));pick.setOnClickListener(v->choose());
        search=button("Caută în toate",BLUE);UiIcons.withIcon(search,R.drawable.ic_search);
        LayoutParams sp=new LayoutParams(0,-1,1.2f);sp.leftMargin=dp(4);actions.addView(search,sp);search.setOnClickListener(v->requestSearch());
        clear=UiIcons.button(a,R.drawable.ic_close,"Elimină imaginea / anulează",PANEL);
        LayoutParams cp=new LayoutParams(dp(44),-1);cp.leftMargin=dp(4);actions.addView(clear,cp);clear.setOnClickListener(v->clear());
        LinearLayout apiActions=new LinearLayout(a);apiActions.setGravity(Gravity.CENTER_VERTICAL);form.addView(apiActions,spacing(-1,-2,6));
        accountStatus=label("Cotă gratuită • verifică API",12,MUTED);apiActions.addView(accountStatus,new LayoutParams(0,-2,1));
        configure=UiIcons.button(a,R.drawable.ic_key,"Configurează cheia API",PANEL);apiActions.addView(configure,new LayoutParams(dp(44),dp(42)));configure.setOnClickListener(v->configure(false));
        verify=UiIcons.button(a,R.drawable.ic_check,"Verifică API / cotă",PANEL);LayoutParams vp=new LayoutParams(dp(44),dp(42));vp.leftMargin=dp(4);apiActions.addView(verify,vp);
        verify.setOnClickListener(v->verifyAccount());
        status=label("Alege o imagine pentru a începe.",14,LIGHT);status.setPadding(0,dp(8),0,dp(5));form.addView(status);
        progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(ReverseSearchPlan.all().size());progress.setVisibility(GONE);form.addView(progress,new LayoutParams(-1,dp(8)));
        checksToggle=button("Detalii căutare",PANEL);UiIcons.withIcon(checksToggle,R.drawable.ic_info);
        form.addView(checksToggle,spacing(-1,dp(38),4));checksToggle.setVisibility(GONE);
        checksToggle.setOnClickListener(v->{checksExpanded=!checksExpanded;updateChecks();});
        checks=new LinearLayout(a);checks.setOrientation(VERTICAL);form.addView(checks);checks.setVisibility(GONE);
        results=new LinearLayout(a);results.setOrientation(VERTICAL);form.addView(results);
        SearchImage.cleanOld(a);refresh();
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private LayoutParams spacing(int w,int h,int top){LayoutParams p=new LayoutParams(w,h);p.topMargin=dp(top);return p;}
    private GradientDrawable round(int c){GradientDrawable b=new GradientDrawable();b.setColor(c);b.setCornerRadius(dp(10));return b;}
    private TextView label(String t,int size,int color){TextView v=new TextView(a);v.setText(t);v.setTextColor(color);v.setTextSize(size);return v;}
    private Button button(String t,int color){Button b=new Button(a);b.setText(t);b.setTextSize(13);b.setAllCaps(false);b.setTextColor(LIGHT);b.setMinimumWidth(0);b.setMinWidth(0);b.setPadding(dp(7),0,dp(7),0);b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);b.setBackground(UiIcons.background(a,color,10));return b;}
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
                showPreparedImages();
                status.setText("Imagine pregătită.");
                if(visible)requestSearch();
            });
        });
    }
    private void showPreparedImages(){
        for(ReverseSearchPlan.Variant variant:ReverseSearchPlan.Variant.values()){
            int i=variant.ordinal();
            previews[i].setImageDrawable(null);
            if(bitmaps[i]!=null)bitmaps[i].recycle();
            bitmaps[i]=image.preview(variant);
            previews[i].setImageBitmap(bitmaps[i]);
        }
        photoLabel.setText(image.width+" × "+image.height+" • două variante pregătite");
        refresh();
    }
    private void chooseCrop(){
        if(image==null||bitmaps[0]==null||preparing||busy||checkingAccount||closed||dialog!=null)return;
        CropView view=new CropView(a,bitmaps[0]);
        dialog=new AlertDialog.Builder(a).setTitle("Decupează imaginea")
            .setMessage("Trasează un dreptunghi pe imagine. Poți redesena selecția.")
            .setView(view).setNegativeButton("Anulează",null).setPositiveButton("Aplică",null).create();
        AlertDialog current=dialog;
        current.setOnDismissListener(d->dialog=null);
        current.show();
        Button apply=current.getButton(AlertDialog.BUTTON_POSITIVE);
        apply.setEnabled(false);
        view.changed=()->apply.setEnabled(view.selection()!=null);
        apply.setOnClickListener(v->{
            RectF selected=view.selection();
            if(selected==null)return;
            current.dismiss();
            applyCrop(selected);
        });
    }
    private void applyCrop(RectF fraction){
        SearchImage source=image;
        if(source==null||closed)return;
        int g=++generation;
        preparing=true;
        status.setText("Decupez imaginea…");refresh();
        job=worker.submit(()->{
            SearchImage cropped=null;
            try{cropped=source.crop(a.getApplicationContext(),fraction);}catch(Exception|OutOfMemoryError ignored){}
            SearchImage value=cropped;
            a.runOnUiThread(()->{
                if(!live(g)){if(value!=null)value.close();return;}
                preparing=false;
                if(value==null){status.setText("Zona aleasă nu a putut fi decupată.");refresh();return;}
                source.close();image=value;
                results.removeAllViews();checks.removeAllViews();rows.clear();checksExpanded=false;updateChecks();
                showPreparedImages();
                status.setText("Decupaj pregătit pentru căutare.");
            });
        });
    }
    private static final class CropView extends View {
        private final Bitmap image;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final RectF displayed=new RectF(),selected=new RectF();
        private float startX,startY;
        Runnable changed=()->{};
        CropView(Context context,Bitmap image){
            super(context);
            this.image=image;
            setContentDescription("Suprafața imaginii pentru decupare");
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int preferred=Math.round(260*getResources().getDisplayMetrics().density);
            setMeasuredDimension(MeasureSpec.getSize(widthSpec),resolveSize(preferred,heightSpec));
        }
        @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight){
            float scale=Math.min((float)width/image.getWidth(),(float)height/image.getHeight());
            float w=image.getWidth()*scale,h=image.getHeight()*scale;
            displayed.set((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2);
            selected.setEmpty();
            changed.run();
        }
        @Override protected void onDraw(Canvas canvas){
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xffffffff);
            if(image.isRecycled())return;
            canvas.drawBitmap(image,null,displayed,paint);
            if(selected.isEmpty())return;
            paint.setColor(0x88000000);
            canvas.drawRect(displayed.left,displayed.top,displayed.right,selected.top,paint);
            canvas.drawRect(displayed.left,selected.bottom,displayed.right,displayed.bottom,paint);
            canvas.drawRect(displayed.left,selected.top,selected.left,selected.bottom,paint);
            canvas.drawRect(selected.right,selected.top,displayed.right,selected.bottom,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);paint.setColor(0xffffffff);
            canvas.drawRect(selected,paint);
        }
        RectF selection(){
            if(selected.width()<8||selected.height()<8||displayed.isEmpty())return null;
            return new RectF((selected.left-displayed.left)/displayed.width(),(selected.top-displayed.top)/displayed.height(),
                (selected.right-displayed.left)/displayed.width(),(selected.bottom-displayed.top)/displayed.height());
        }
        @Override public boolean onTouchEvent(MotionEvent event){
            float x=event.getX(),y=event.getY();
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(!displayed.contains(x,y))return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    startX=x;startY=y;selected.setEmpty();
                    break;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    x=Math.max(displayed.left,Math.min(displayed.right,x));
                    y=Math.max(displayed.top,Math.min(displayed.bottom,y));
                    selected.set(Math.min(startX,x),Math.min(startY,y),Math.max(startX,x),Math.max(startY,y));
                    if(event.getActionMasked()==MotionEvent.ACTION_UP)performClick();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    selected.setEmpty();
                    break;
                default:return false;
            }
            changed.run();invalidate();return true;
        }
        @Override public boolean performClick(){return super.performClick();}
    }
    private void refresh(){
        search.setEnabled(image!=null&&!preparing&&!busy&&!checkingAccount);clear.setEnabled(image!=null||preparing||busy);
        crop.setVisibility(image==null?GONE:VISIBLE);crop.setEnabled(search.isEnabled());
        configure.setEnabled(!preparing&&!busy&&!checkingAccount);
        boolean hasKey=false;
        try{hasKey=!secrets.read().isEmpty();UiIcons.setIcon(configure,R.drawable.ic_key,hasKey?"Modifică API":"Configurează API");}
        catch(Exception e){UiIcons.setIcon(configure,R.drawable.ic_key,"Reconfigurează API");}
        verify.setEnabled(hasKey&&!busy&&!preparing&&!checkingAccount);
        verify.setAlpha(verify.isEnabled()?1f:.45f);configure.setAlpha(configure.isEnabled()?1f:.45f);clear.setAlpha(clear.isEnabled()?1f:.45f);search.setAlpha(search.isEnabled()?1f:.45f);
    }
    private void requestSearch(){
        if(image==null||busy||checkingAccount||closed||dialog!=null)return;
        String key;
        try{key=secrets.read();}catch(Exception e){key="";}
        if(key.isEmpty()){status.setText("Căutarea automată necesită o cheie SerpApi. Configureaz-o o singură dată.");configure(true);return;}
        String pause=quotaPause.reason();
        if(!pause.isEmpty()){accountStatus.setText(pause);status.setText("Furnizorul este oprit temporar. Nicio imagine nu a fost încărcată.");return;}
        final String value=key;
        dialog=new AlertDialog.Builder(a).setTitle("Caută în toate automat")
            .setMessage("Trimite originalul și copia oglindită către SerpApi pentru căutarea de copii publice prin Google Lens și Bing? Se verifică întâi contul; urmează cel mult 4 căutări API și 2 încărcări, exclusiv în limitele gratuite lunare și orare. Creditele suplimentare sunt excluse. Nu trimite imagini private, intime sau confidențiale.")
            .setPositiveButton("Caută",(d,i)->start(value))
            .setNeutralButton("Decupează",(d,i)->post(this::chooseCrop))
            .setNegativeButton("Anulează",null).create();
        dialog.setOnDismissListener(d->dialog=null);dialog.show();
    }
    private void configure(boolean thenSearch){
        if(closed||dialog!=null||busy||checkingAccount)return;
        EditText key=new EditText(a);key.setSingleLine(true);key.setHint("Cheia API SerpApi");
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setSaveEnabled(false);
        dialog=new AlertDialog.Builder(a).setTitle("Căutare automată • configurare")
            .setMessage("Ai nevoie de o cheie personală SerpApi (serpapi.com). Ea se salvează criptat pe telefon; nu în GitHub. Sunt acceptate numai căutări din cota gratuită, fără credite suplimentare. Cheia se trimite numai API-ului. Înlocuiește cheia aici atunci când este necesar.")
            .setView(key).setNeutralButton("Șterge cheia",(d,i)->{try{secrets.save("");}catch(Exception ignored){}accountStatus.setText("Cheia a fost ștearsă.");refresh();})
            .setNegativeButton("Anulează",null).setPositiveButton("Salvează",null).create();
        dialog.setOnDismissListener(d->dialog=null);dialog.show();
        AlertDialog current=dialog;
        current.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=key.getText().toString().trim();
            if(!value.matches("[A-Za-z0-9_-]{20,200}")){key.setError("Introdu cheia API completă.");return;}
            try{
                secrets.save(value);key.setText("");current.dismiss();accountStatus.setText("Cheie salvată • neverificată");refresh();
                if(thenSearch)a.getWindow().getDecorView().post(()->requestSearch());else verifyAccount();
            }
            catch(Exception e){key.setError("Cheia nu a putut fi salvată pe acest dispozitiv.");}
        });
    }
    private void verifyAccount(){
        if(closed||busy||checkingAccount)return;
        String key;
        try{key=secrets.read();}catch(Exception e){key="";}
        if(key.isEmpty()){accountStatus.setText("Configurează cheia SerpApi.");return;}
        final String value=key;
        checkingAccount=true;accountStatus.setText("Verific cheia și cota fără încărcarea imaginii…");refresh();
        accountJob=worker.submit(()->{
            String result;
            try{
                ReverseSearchApi.Account account=new ReverseSearchApi(value).account();
                String pause=quotaPause.reason();result=account.label()+(pause.isEmpty()?"":"\n"+pause);
            }
            catch(Exception e){quotaPause.note(e);result=message(e);}
            final String text=result;
            a.runOnUiThread(()->{
                if(closed||a.isDestroyed())return;
                checkingAccount=false;accountJob=null;accountStatus.setText(text);refresh();
            });
        });
    }
    private void start(String key){
        if(image==null||closed||busy||checkingAccount)return;
        String pause=quotaPause.reason();
        if(!pause.isEmpty()){accountFailed(pause);return;}
        int g=++generation;SearchImage selected=image;busy=true;done=0;succeeded=0;skipped=0;rows.clear();results.removeAllViews();checks.removeAllViews();checksExpanded=false;updateChecks();
        progress.setProgress(0);progress.setVisibility(VISIBLE);status.setText("Verific cheia și cota gratuită…");refresh();
        job=worker.submit(()->{
            ReverseSearchApi api=new ReverseSearchApi(key);
            ReverseSearchApi.Account account;
            try{account=api.account();}
            catch(Exception e){
                quotaPause.note(e);String reason=message(e);
                a.runOnUiThread(()->{if(live(g))accountFailed(reason);});
                return;
            }
            if(Thread.currentThread().isInterrupted())return;
            a.runOnUiThread(()->{if(live(g)){accountStatus.setText(account.label());status.setText("Caut automat • 0/4");}});
            if(account.remaining==0){
                a.runOnUiThread(()->{if(live(g))accountFailed(account.label());});
                return;
            }
            ReverseSearchApi.Budget budget=new ReverseSearchApi.Budget(account);
            String abort=null;
            for(ReverseSearchPlan.Variant variant:ReverseSearchPlan.Variant.values()){
                if(Thread.currentThread().isInterrupted())return;
                String id=null,error=null;
                if(abort==null)abort=checkAllowance(api,budget);
                if(Thread.currentThread().isInterrupted())return;
                if(abort==null){
                    a.runOnUiThread(()->{if(live(g))status.setText("Încărcare imagine • "+variant.label);});
                    try{id=api.upload(selected.uploadBytes(variant));}
                    catch(Exception|OutOfMemoryError e){
                        quotaPause.note(e);error=message(e);
                        if(e instanceof ReverseSearchApi.Failure&&((ReverseSearchApi.Failure)e).stopSearches())abort=error;
                    }
                }
                for(ReverseSearchPlan.Engine engine:ReverseSearchPlan.Engine.values()){
                    if(Thread.currentThread().isInterrupted())return;
                    ReverseSearchPlan.Step step=new ReverseSearchPlan.Step(engine,variant);
                    List<ReverseSearchApi.Match> matches=null;String failure=abort!=null?abort:error;
                    boolean wasSkipped=abort!=null;
                    if(id!=null&&failure==null){
                        String blocked=checkAllowance(api,budget);
                        if(Thread.currentThread().isInterrupted())return;
                        if(blocked!=null){abort=blocked;failure=blocked;wasSkipped=true;}
                        else if(!budget.reserve()){abort="Cota gratuită disponibilă pentru această rundă este epuizată.";failure=abort;wasSkipped=true;}
                        else try{matches=api.search(engine,id);}
                        catch(Exception e){
                            quotaPause.note(e);failure=message(e);
                            if(e instanceof ReverseSearchApi.Failure&&((ReverseSearchApi.Failure)e).stopSearches())abort=failure;
                        }
                    }
                    List<ReverseSearchApi.Match> list=matches;String report=failure;boolean skippedStep=wasSkipped;
                    a.runOnUiThread(()->{if(live(g))complete(step,list,report,skippedStep);});
                }
            }
            if(Thread.currentThread().isInterrupted())return;
            String blocked=quotaPause.reason();
            if(blocked.isEmpty())try{blocked=api.account().label();}catch(Exception e){quotaPause.note(e);blocked=message(e);}
            final String lastStatus=blocked;
            a.runOnUiThread(()->{if(live(g))accountStatus.setText(lastStatus);});
        });
    }
    /** Account checks are free; refresh before upload and every charged search. */
    private String checkAllowance(ReverseSearchApi api,ReverseSearchApi.Budget budget){
        if(Thread.currentThread().isInterrupted())return "Căutare anulată.";
        String pause=quotaPause.reason();if(!pause.isEmpty())return pause;
        if(!budget.available())return "Cota gratuită disponibilă pentru această rundă este epuizată.";
        try{
            ReverseSearchApi.Account current=api.account();budget.tighten(current);
            if(!current.blocked.isEmpty())return current.blocked;
            return budget.available()?null:"Cota gratuită disponibilă pentru această rundă este epuizată.";
        }catch(Exception e){quotaPause.note(e);return "Cota nu poate fi reverificată • "+message(e);}
    }
    private void accountFailed(String reason){
        busy=false;progress.setVisibility(GONE);accountStatus.setText(reason);
        status.setText("Căutarea nu a pornit. Nicio imagine nu a fost încărcată.");refresh();
    }
    private static String message(Throwable t){
        if(t instanceof ReverseSearchApi.Failure)return t.getMessage();
        if(t instanceof java.net.SocketTimeoutException)return "Timp de răspuns depășit.";
        if(t instanceof java.net.UnknownHostException)return "Serviciul API nu este accesibil.";
        return "Eroare de rețea sau imagine ("+t.getClass().getSimpleName()+").";
    }
    private void complete(ReverseSearchPlan.Step step,List<ReverseSearchApi.Match> matches,String failure,boolean wasSkipped){
        done++;if(wasSkipped)skipped++;
        if(matches!=null){
            succeeded++;
            for(ReverseSearchApi.Match m:matches)append(m,step.label());
        }
        checks.addView(label(step.label()+" — "+(matches==null?(wasSkipped?"Omisiune: ":"Eroare: ")+(failure==null?"căutare nereușită":failure):matches.size()+" potriviri"),12,matches==null&&!wasSkipped?0xffffaa9b:MUTED),spacing(-1,-2,4));
        if(matches==null&&!wasSkipped)checksExpanded=true;updateChecks();
        progress.setProgress(done);
        status.setText(rows.size()+" rezultate unice • "+done+"/4 căutări");
        if(done==ReverseSearchPlan.all().size()){
            busy=false;progress.setVisibility(GONE);
            if(succeeded==0)status.setText(skipped==done?"Căutări omise automat • cotă/furnizor indisponibil.":"Căutarea a eșuat. Vezi motivele mai jos.");
            else {
                int errors=done-succeeded-skipped;
                status.setText((rows.isEmpty()?"0 potriviri exacte":rows.size()+" rezultate unice")
                    +" • "+succeeded+"/4 căutări reușite"+(skipped>0?" • "+skipped+" omise":"")
                    +(errors>0?" • "+errors+" eșuate":""));
            }
            refresh();
        }
    }
    private void updateChecks(){
        checksToggle.setVisibility(checks.getChildCount()==0?GONE:VISIBLE);
        checksToggle.setText((checksExpanded?"Ascunde detaliile":"Detalii căutare")+" ("+checks.getChildCount()+")");
        checks.setVisibility(checksExpanded?VISIBLE:GONE);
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
        Button open=button("Deschide rezultatul",BG);UiIcons.withIcon(open,R.drawable.ic_external);card.addView(open,spacing(-1,dp(38),6));open.setOnClickListener(v->openBrowser.accept(m.url));
    }
    private boolean live(int g){return !closed&&g==generation&&!a.isDestroyed();}
    private void clear(){
        generation++;if(job!=null){job.cancel(true);job=null;}
        if(dialog!=null)dialog.dismiss();preparing=false;busy=false;
        for(int i=0;i<2;i++){previews[i].setImageDrawable(null);if(bitmaps[i]!=null){bitmaps[i].recycle();bitmaps[i]=null;}}
        if(image!=null){image.close();image=null;}
        results.removeAllViews();checks.removeAllViews();checksExpanded=false;updateChecks();rows.clear();progress.setVisibility(GONE);
        photoLabel.setText("Nicio imagine selectată");status.setText("Alege o imagine pentru a începe.");refresh();
    }
    void panelVisible(boolean visible){this.visible=visible;}
    boolean back(){return false;}
    void close(){if(closed)return;closed=true;if(accountJob!=null)accountJob.cancel(true);clear();worker.shutdownNow();}
    private void toast(String message){Toast.makeText(a,message,Toast.LENGTH_SHORT).show();}
}

