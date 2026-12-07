package org.shiva.video;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

final class DownloadsPanel extends LinearLayout {
    private static final int BG=0xff0d1421, PANEL=0xff1a2636, BLUE=0xff2563eb, LIGHT=0xffe6eefb, MUTED=0xffa5b6cb;
    private final Activity a;
    private final DownloadManager manager;
    private final DiagnosticJournal journal;
    private final StreamDownloads streams;
    private final java.util.function.Consumer<StreamDownloads.Job> recover;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinearLayout list;
    private final ScrollView scroll;
    private final TextView summary;
    private final Map<String,TransferRate> rates=new HashMap<>();
    private boolean running,busy,closed;
    private String previous="";
    private final Runnable tick=new Runnable(){
        @Override public void run(){if(!running||closed)return;refresh();handler.postDelayed(this,1200);}
    };
    DownloadsPanel(Activity a,java.util.function.Consumer<StreamDownloads.Job> recover){
        super(a);this.a=a;this.recover=recover;manager=(DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);journal=new DiagnosticJournal(a);streams=StreamDownloads.get(a);
        setOrientation(VERTICAL);setBackgroundColor(ThemePrefs.color(getContext(),BG));setPadding(dp(12),dp(10),dp(12),dp(8));
        LinearLayout header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);addView(header);
        TextView title=label("Descărcări",19,LIGHT);title.setTypeface(null,Typeface.BOLD);header.addView(title,new LayoutParams(0,-2,1));
        ImageButton errorLog=UiIcons.button(a,R.drawable.ic_report,"Diagnostic / Error log",PANEL);header.addView(errorLog,new LayoutParams(dp(44),dp(42)));
        errorLog.setOnClickListener(v->showLog("Error log",journal.report()));
        Button gallery=btn("Galerie");header.addView(gallery,new LayoutParams(dp(82),dp(42)));gallery.setOnClickListener(v->a.startActivity(new Intent(a,GalleryActivity.class)));
        summary=label("Se încarcă…",12,MUTED);summary.setPadding(0,dp(6),0,dp(10));addView(summary);
        scroll=new ScrollView(a);scroll.setFillViewport(true);addView(scroll,new LayoutParams(-1,0,1));
        list=new LinearLayout(a);list.setOrientation(VERTICAL);scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
    }
    void start(){if(closed)return;running=true;handler.removeCallbacks(tick);tick.run();}
    void stop(){running=false;handler.removeCallbacks(tick);rates.clear();}
    void close(){stop();closed=true;worker.shutdownNow();}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private TextView label(String t,int size,int color){TextView v=new TextView(a);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;}
    private GradientDrawable rounded(int c){GradientDrawable d=new GradientDrawable();d.setColor(ThemePrefs.color(getContext(),c));d.setCornerRadius(dp(12));return d;}
    private Button btn(String t){
        Button b=new Button(a);b.setText(t);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setTextSize(12);b.setMinWidth(0);b.setPadding(dp(10),0,dp(10),0);b.setBackground(UiIcons.background(a,BLUE,10));return b;
    }
    private static final class Item {
        final long id,bytes,total,time;final String title,url,mime;final int status,reason;
        Item(long id,String title,String url,String mime,int status,int reason,long bytes,long total,long time){
            this.id=id;this.title=title;this.url=url;this.mime=mime;this.status=status;this.reason=reason;this.bytes=bytes;this.total=total;this.time=time;
        }
        String fingerprint(){return id+"|"+title+"|"+status+"|"+reason+"|"+bytes+"|"+total+"|"+mime;}
        boolean invalidContent(){return status==DownloadManager.STATUS_SUCCESSFUL&&mime!=null&&(
            mime.equalsIgnoreCase("text/html")||mime.equalsIgnoreCase("text/plain")||mime.equalsIgnoreCase("application/json")||mime.equalsIgnoreCase("application/xml"));}
        boolean active(){return status==DownloadManager.STATUS_RUNNING||status==DownloadManager.STATUS_PENDING||status==DownloadManager.STATUS_PAUSED;}
    }
    private void refresh(){
        if(busy||closed)return;busy=true;
        worker.execute(()->{
            List<Item> items=new ArrayList<>();String failure=null;
            try(Cursor c=manager.query(new DownloadManager.Query())){
                if(c!=null){
                    int id=c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID),title=c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE),
                        status=c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS),reason=c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON),
                        bytes=c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),total=c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                        time=c.getColumnIndexOrThrow(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP),
                        url=c.getColumnIndexOrThrow(DownloadManager.COLUMN_URI),mime=c.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE);
                    while(c.moveToNext())items.add(new Item(c.getLong(id),c.getString(title),c.getString(url),c.getString(mime),c.getInt(status),c.getInt(reason),c.getLong(bytes),c.getLong(total),c.getLong(time)));
                }
                items.sort((x,y)->Long.compare(x.time,y.time));
                int floor=Math.max(0,items.size()-100);
                for(int idx=floor;idx<items.size();idx++){Item item=items.get(idx);if(item.status==DownloadManager.STATUS_FAILED)journal.failed(item.id,item.url,item.reason,item.bytes,item.total,item.time);else if(item.invalidContent())journal.invalidContent(item.id,item.url,item.mime,item.time);}
                Collections.reverse(items);
            }catch(Exception e){failure="Lista descărcărilor nu a putut fi citită. Reîncearcă.";}
            final String error=failure;
            handler.post(()->{busy=false;if(closed||!running)return;if(error!=null){summary.setText(error);return;}render(items);});
        });
    }
    private void render(List<Item> items){
        int active=0,done=0,failed=0;StringBuilder fingerprint=new StringBuilder();
        for(Item i:items){if(i.active())active++;else if(i.invalidContent()||i.status==DownloadManager.STATUS_FAILED)failed++;else if(i.status==DownloadManager.STATUS_SUCCESSFUL)done++;fingerprint.append(i.fingerprint()).append('\n');}
        List<StreamDownloads.Job> streamJobs=streams.snapshot();
        for(StreamDownloads.Job j:streamJobs){if(j.active())active++;else if(j.state.equals("Finalizat"))done++;else failed++;fingerprint.append(j.fingerprint()).append('\n');}
        long now=SystemClock.elapsedRealtime();
        Map<String,String> metrics=new LinkedHashMap<>();
        for(Item i:items)if(i.status==DownloadManager.STATUS_RUNNING)
            addMetrics("system:"+i.id,i.bytes,i.bytes,i.total,now,metrics);
        for(StreamDownloads.Job j:streamJobs)if(j.state.equals("Se descarcă"))
            addMetrics(j.id,j.directNetworkBytes<0?j.bytes:j.directNetworkBytes,j.bytes,j.expectedBytes,now,metrics);
        rates.keySet().retainAll(metrics.keySet());
        metrics.forEach((key,value)->fingerprint.append(key).append('|').append(value).append('\n'));
        summary.setText(active+" active • "+done+" finalizate • "+failed+" eșuate");
        String next=fingerprint.toString();
        if(next.equals(previous)&&list.getChildCount()>0)return;previous=next;
        int y=scroll.getScrollY();list.removeAllViews();
        if(items.isEmpty()&&streamJobs.isEmpty()){TextView empty=label("Nicio descărcare. Pornește un video sau ține apăsat pe o imagine timp de 2 secunde.",14,MUTED);empty.setPadding(dp(8),dp(20),dp(8),dp(20));list.addView(empty);return;}
        for(StreamDownloads.Job j:streamJobs)renderStream(j,metrics.getOrDefault(j.id,""));
        for(Item i:items)renderItem(i,metrics.getOrDefault("system:"+i.id,""));
        scroll.post(()->scroll.scrollTo(0,y));
    }
    private void addMetrics(String key,long transferred,long progress,long total,long now,
            Map<String,String> metrics){
        long speed=rates.computeIfAbsent(key,unused->new TransferRate()).measure(transferred,now);
        if(speed<=0){metrics.put(key,"");return;}
        long remaining=TransferRate.remainingSeconds(progress,total,speed);
        String eta=remaining<0?"":remaining<60?remaining+" s":(1+(remaining-1)/60)+" min";
        metrics.put(key," · "+bytes(speed)+"/s"+(eta.isEmpty()?"":" · ~"+eta+" rămas"));
    }
    private void renderStream(StreamDownloads.Job j,String metrics){
        LinearLayout row=new LinearLayout(a);row.setOrientation(VERTICAL);row.setPadding(dp(12),dp(12),dp(12),dp(12));row.setBackground(rounded(PANEL));
        LayoutParams rp=new LayoutParams(-1,-2);rp.bottomMargin=dp(8);list.addView(row,rp);
        TextView name=label(j.title,15,LIGHT);name.setTypeface(null,Typeface.BOLD);row.addView(name);
        TextView state=label(j.state+" · "+bytes(j.bytes)+metrics,12,j.state.equals("Eșuat")?0xfffca5a5:j.state.equals("Finalizat")?0xff86efac:MUTED);row.addView(state);
        if(j.active()){
            ProgressBar p=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            if(j.total<=0||j.state.equals("Se asamblează"))p.setIndeterminate(true);
            else{p.setMax(j.total);p.setProgress(j.done);}
            row.addView(p,new LayoutParams(-1,dp(8)));
            if(j.total>0)row.addView(label(j.progressUnit.equals("%")?j.done+"%":j.done+" / "+j.total+" segmente",12,MUTED));
            LinearLayout actions=new LinearLayout(a);row.addView(actions);
            if(j.pauseAllowed&&!j.state.equals("Se asamblează")&&!j.state.equals("Se convertește")){
                Button pause=btn(j.paused?"Reia":"Pauză");actions.addView(pause,new LayoutParams(0,dp(40),1));pause.setOnClickListener(v->{streams.pause(j);previous="";refresh();});
            }
            Button stop=btn("Anulează");actions.addView(stop,new LayoutParams(0,dp(40),1));stop.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Anulezi transferul?").setPositiveButton("Anulează",(d,w)->{streams.cancel(j);previous="";refresh();}).setNegativeButton("Continuă",null).show());
        }else{
            if(j.state.equals("Finalizat")&&!j.error.isEmpty())row.addView(label(j.error,12,MUTED));
            Button action=btn(j.state.equals("Finalizat")?"Deschide fișier":"Detalii eroare");UiIcons.withIcon(action,j.state.equals("Finalizat")?R.drawable.ic_external:R.drawable.ic_report);
            LayoutParams bp=new LayoutParams(-1,dp(40));bp.topMargin=dp(8);row.addView(action,bp);
            action.setOnClickListener(v->{
                if(!j.state.equals("Finalizat")){showLog("Eroare flux",j.error);return;}
                try{LocalPlayerActivity.open(a,Uri.parse(j.uri),j.title,j.mime);}
                catch(Exception e){Toast.makeText(a,"Fișier indisponibil sau player incompatibil.",Toast.LENGTH_LONG).show();}
            });
            if(j.retryable()){
                Button retry=btn("Reîncearcă descărcarea");UiIcons.withIcon(retry,R.drawable.ic_reload);
                LayoutParams params=new LayoutParams(-1,dp(40));params.topMargin=dp(6);row.addView(retry,params);
                retry.setOnClickListener(v->{
                    if(streams.retry(j)){
                        Toast.makeText(a,"Descărcarea a fost repornită din sursa salvată.",Toast.LENGTH_SHORT).show();
                        previous="";refresh();
                    }else Toast.makeText(a,"Coada este plină sau sursa nu mai este disponibilă.",Toast.LENGTH_SHORT).show();
                });
            }
            if(j.state.equals("Eșuat")&&(j.hasSourcePage()||!j.pageId.isEmpty())){
                Button refreshSource=btn("Deschide pagina sursă");UiIcons.withIcon(refreshSource,R.drawable.ic_reload);
                LayoutParams refreshParams=new LayoutParams(-1,dp(40));refreshParams.topMargin=dp(6);
                row.addView(refreshSource,refreshParams);
                refreshSource.setOnClickListener(v->recover.accept(j));
            }
        }
    }
    private void renderItem(Item i,String metrics){
        LinearLayout row=new LinearLayout(a);row.setOrientation(VERTICAL);row.setPadding(dp(12),dp(12),dp(12),dp(12));row.setBackground(rounded(PANEL));
        LayoutParams rp=new LayoutParams(-1,-2);rp.bottomMargin=dp(8);list.addView(row,rp);
        boolean image=(i.mime!=null&&i.mime.startsWith("image/"))||journal.kind(i.id).equals("Imagine");
        TextView name=label(i.title==null||i.title.isEmpty()?(image?"Imagine":"Video"):i.title,15,LIGHT);name.setTypeface(null,Typeface.BOLD);name.setMaxLines(2);row.addView(name);
        TextView detail=label(state(i)+metrics,12,(i.status==DownloadManager.STATUS_FAILED||i.invalidContent())?0xfffca5a5:i.status==DownloadManager.STATUS_SUCCESSFUL?0xff86efac:MUTED);
        detail.setPadding(0,dp(6),0,dp(6));row.addView(detail);
        if(i.active()){
            ProgressBar p=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            if(i.total<=0){p.setIndeterminate(true);}else{p.setMax(100);p.setProgress((int)Math.min(100,Math.max(0,i.bytes*100.0/i.total)));p.setProgressTintList(ColorStateList.valueOf(0xff60a5fa));}
            row.addView(p,new LayoutParams(-1,dp(8)));
        }
        TextView size=label(bytes(i.bytes)+(i.total>0?" / "+bytes(i.total)+(i.active()?" · "+(int)Math.min(100,Math.max(0,i.bytes*100.0/i.total))+"%":""):""),12,MUTED);
        size.setPadding(0,dp(6),0,0);row.addView(size);
        if(i.status==DownloadManager.STATUS_SUCCESSFUL&&!i.invalidContent()){
            Button open=btn(image?"Deschide imagine":"Deschide video");UiIcons.withIcon(open,R.drawable.ic_external);LayoutParams bp=new LayoutParams(-1,dp(40));bp.topMargin=dp(8);row.addView(open,bp);
            open.setOnClickListener(v->open(i.id,image));
        }else if(i.status==DownloadManager.STATUS_FAILED||i.invalidContent()){
            Button details=btn("Detalii eroare");UiIcons.withIcon(details,R.drawable.ic_report);
            LayoutParams bp=new LayoutParams(-1,dp(40));bp.topMargin=dp(8);row.addView(details,bp);
            details.setOnClickListener(v->{if(i.invalidContent())journal.invalidContent(i.id,i.url,i.mime,i.time);else journal.failed(i.id,i.url,i.reason,i.bytes,i.total,i.time);showLog("Eroare descărcare",journal.detail(i.id));});
            if(i.status==DownloadManager.STATUS_FAILED&&i.mime!=null&&
                    (i.mime.startsWith("image/")||i.mime.startsWith("video/")||i.mime.startsWith("audio/"))&&
                    BrowserSession.safeUrl(i.url)&&!BrowserAuthentication.sensitive(i.url)&&
                    i.reason!=401&&i.reason!=403&&i.reason!=404&&i.reason!=410&&i.reason!=451){
                Button retry=btn("Reîncearcă descărcarea");UiIcons.withIcon(retry,R.drawable.ic_reload);
                LayoutParams params=new LayoutParams(-1,dp(40));params.topMargin=dp(6);row.addView(retry,params);
                retry.setOnClickListener(v->{
                    String title=MediaDestination.safeName(i.title);
                    boolean queued=streams.enqueueDirect(i.url,android.webkit.WebSettings.getDefaultUserAgent(a),null,title,i.mime,false);
                    Toast.makeText(a,queued?"Descărcare repornită.":"Coada este plină sau transferul nu a pornit.",Toast.LENGTH_SHORT).show();
                    previous="";refresh();
                });
            }
        }
    }
    private String state(Item i){
        switch(i.status){
            case DownloadManager.STATUS_PENDING:return "În așteptare";
            case DownloadManager.STATUS_RUNNING:return "Se descarcă";
            case DownloadManager.STATUS_PAUSED:
                switch(i.reason){
                    case DownloadManager.PAUSED_WAITING_FOR_NETWORK:return "Pauză • așteaptă rețeaua";
                    case DownloadManager.PAUSED_WAITING_TO_RETRY:return "Pauză • reîncearcă automat";
                    case DownloadManager.PAUSED_QUEUED_FOR_WIFI:return "Pauză • așteaptă Wi-Fi";
                    default:return "În pauză";
                }
            case DownloadManager.STATUS_SUCCESSFUL:return i.invalidContent()?"Eșuat • conținut non-media primit":"Finalizat";
            case DownloadManager.STATUS_FAILED:return DownloadError.describe(i.reason);
            default:return "Necunoscut";
        }
    }
    private static String bytes(long n){
        if(n<0)return "Necunoscut";
        if(n<1024)return n+" B";
        double v=n;String[] units={"B","KB","MB","GB","TB"};int k=0;
        while(v>=1024&&k<units.length-1){v/=1024;k++;}
        return String.format(Locale.ROOT,"%.1f %s",v,units[k]);
    }
    private void showLog(String title,String report){
        new AlertDialog.Builder(a).setTitle(title).setMessage(report).setPositiveButton("Copiază",(d,w)->{
            journal.copy(a,report);Toast.makeText(a,"Log copiat.",Toast.LENGTH_SHORT).show();
        }).setNegativeButton("Închide",null).show();
    }
    private void open(long id,boolean image){
        try{
            Uri uri=manager.getUriForDownloadedFile(id);
            if(uri==null)throw new IllegalStateException();
            String mime=manager.getMimeTypeForDownloadedFile(id);
            if(mime==null||(!mime.startsWith("video/")&&!mime.startsWith("image/")))mime=image?"image/*":"video/*";
            LocalPlayerActivity.open(a,uri,"Fișier descărcat",mime);
        }catch(Exception e){Toast.makeText(a,"Fișierul nu mai este disponibil sau nu există un player compatibil.",Toast.LENGTH_LONG).show();}
    }
}


