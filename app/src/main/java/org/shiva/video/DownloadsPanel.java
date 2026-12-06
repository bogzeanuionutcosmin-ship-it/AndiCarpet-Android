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
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinearLayout list;
    private final ScrollView scroll;
    private final TextView summary;
    private boolean running,busy,closed;
    private String previous="";
    private final Runnable tick=new Runnable(){
        @Override public void run(){if(!running||closed)return;refresh();handler.postDelayed(this,1200);}
    };
    DownloadsPanel(Activity a){
        super(a);this.a=a;manager=(DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);
        setOrientation(VERTICAL);setBackgroundColor(BG);setPadding(dp(12),dp(10),dp(12),dp(8));
        TextView title=label("Descărcări",21,LIGHT);title.setTypeface(null,Typeface.BOLD);addView(title);
        summary=label("Se încarcă…",12,MUTED);summary.setPadding(0,dp(6),0,dp(10));addView(summary);
        scroll=new ScrollView(a);scroll.setFillViewport(true);addView(scroll,new LayoutParams(-1,0,1));
        list=new LinearLayout(a);list.setOrientation(VERTICAL);scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
    }
    void start(){if(closed)return;running=true;handler.removeCallbacks(tick);tick.run();}
    void stop(){running=false;handler.removeCallbacks(tick);}
    void close(){stop();closed=true;worker.shutdownNow();}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private TextView label(String t,int size,int color){TextView v=new TextView(a);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;}
    private GradientDrawable rounded(int c){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(12));return d;}
    private Button btn(String t){
        Button b=new Button(a);b.setText(t);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setTextSize(12);b.setBackground(rounded(BLUE));return b;
    }
    private static final class Item {
        final long id,bytes,total,time;final String title;final int status,reason;
        Item(long id,String title,int status,int reason,long bytes,long total,long time){
            this.id=id;this.title=title;this.status=status;this.reason=reason;this.bytes=bytes;this.total=total;this.time=time;
        }
        String fingerprint(){return id+"|"+title+"|"+status+"|"+reason+"|"+bytes+"|"+total;}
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
                        time=c.getColumnIndexOrThrow(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP);
                    while(c.moveToNext())items.add(new Item(c.getLong(id),c.getString(title),c.getInt(status),c.getInt(reason),c.getLong(bytes),c.getLong(total),c.getLong(time)));
                }
                items.sort((x,y)->Long.compare(y.time,x.time));
            }catch(Exception e){failure="Lista descărcărilor nu a putut fi citită. Reîncearcă.";}
            final String error=failure;
            handler.post(()->{busy=false;if(closed||!running)return;if(error!=null){summary.setText(error);return;}render(items);});
        });
    }
    private void render(List<Item> items){
        int active=0,done=0,failed=0;StringBuilder fingerprint=new StringBuilder();
        for(Item i:items){if(i.active())active++;else if(i.status==DownloadManager.STATUS_SUCCESSFUL)done++;else if(i.status==DownloadManager.STATUS_FAILED)failed++;fingerprint.append(i.fingerprint()).append('\n');}
        summary.setText(active+" active • "+done+" finalizate • "+failed+" eșuate");
        String next=fingerprint.toString();
        if(next.equals(previous)&&list.getChildCount()>0)return;previous=next;
        int y=scroll.getScrollY();list.removeAllViews();
        if(items.isEmpty()){TextView empty=label("Nicio descărcare. Pornește un video din Browser și apasă DOWNLOAD.",14,MUTED);empty.setPadding(dp(8),dp(20),dp(8),dp(20));list.addView(empty);return;}
        for(Item i:items)renderItem(i);
        scroll.post(()->scroll.scrollTo(0,y));
    }
    private void renderItem(Item i){
        LinearLayout row=new LinearLayout(a);row.setOrientation(VERTICAL);row.setPadding(dp(12),dp(12),dp(12),dp(12));row.setBackground(rounded(PANEL));
        LayoutParams rp=new LayoutParams(-1,-2);rp.bottomMargin=dp(8);list.addView(row,rp);
        TextView name=label(i.title==null||i.title.isEmpty()?"Video":i.title,15,LIGHT);name.setTypeface(null,Typeface.BOLD);name.setMaxLines(2);row.addView(name);
        TextView detail=label(state(i),12,i.status==DownloadManager.STATUS_FAILED?0xfffca5a5:i.status==DownloadManager.STATUS_SUCCESSFUL?0xff86efac:MUTED);
        detail.setPadding(0,dp(6),0,dp(6));row.addView(detail);
        if(i.active()){
            ProgressBar p=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            if(i.total<=0){p.setIndeterminate(true);}else{p.setMax(100);p.setProgress((int)Math.min(100,Math.max(0,i.bytes*100.0/i.total)));p.setProgressTintList(ColorStateList.valueOf(0xff60a5fa));}
            row.addView(p,new LayoutParams(-1,dp(8)));
        }
        TextView size=label(bytes(i.bytes)+(i.total>0?" / "+bytes(i.total)+(i.active()?" · "+(int)Math.min(100,Math.max(0,i.bytes*100.0/i.total))+"%":""):""),12,MUTED);
        size.setPadding(0,dp(6),0,0);row.addView(size);
        if(i.status==DownloadManager.STATUS_SUCCESSFUL){
            Button open=btn("Deschide video");LayoutParams bp=new LayoutParams(-1,dp(40));bp.topMargin=dp(8);row.addView(open,bp);
            open.setOnClickListener(v->open(i.id));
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
            case DownloadManager.STATUS_SUCCESSFUL:return "Finalizat";
            case DownloadManager.STATUS_FAILED:
                switch(i.reason){
                    case DownloadManager.ERROR_INSUFFICIENT_SPACE:return "Eșuat • spațiu insuficient";
                    case DownloadManager.ERROR_CANNOT_RESUME:return "Eșuat • nu se poate relua";
                    case DownloadManager.ERROR_FILE_ERROR:return "Eșuat • eroare de fișier";
                    default:return "Eșuat • cod "+i.reason;
                }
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
    private void open(long id){
        try{
            Uri uri=manager.getUriForDownloadedFile(id);
            if(uri==null)throw new IllegalStateException();
            String mime=manager.getMimeTypeForDownloadedFile(id);
            if(mime==null||!mime.startsWith("video/"))mime="video/*";
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(i,"Deschide video"));
        }catch(Exception e){Toast.makeText(a,"Fișierul nu mai este disponibil sau nu există un player compatibil.",Toast.LENGTH_LONG).show();}
    }
}
