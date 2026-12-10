package org.shiva.video;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.List;

/** The local export queue is in the same internal browser, gated like its gallery. */
public final class ShivaExportActivity extends Activity implements ShivaAppProtection.LocalMediaScreen {
    private static final int BG=0xff0d1421,PANEL=0xff1a2636,BLUE=0xff2563eb,LIGHT=0xffe6eefb,MUTED=0xffa5b6cb;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private TextView summary;
    private ScrollView scroll;
    private ShivaExportQueue queue;
    private String previous="";
    static void open(Context context){
        if(!ShivaLocalMediaBridge.eligible(context)||context instanceof Activity&&
                !ShivaAppProtection.authorized((Activity)context))return;
        Intent intent=new Intent(context,ShivaExportActivity.class);
        if(!(context instanceof Activity))intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
    private int dp(int n){return UiIcons.dp(this,n);}
    private TextView label(String t,int size,int color){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;
    }
    private Button btn(String t){
        Button b=new Button(this);b.setText(t);b.setAllCaps(false);b.setTextColor(Color.WHITE);
        b.setBackground(UiIcons.background(this,BLUE,10));return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);if(!ShivaLocalMediaBridge.eligible(this)){finish();return;}
        queue=ShivaExportQueue.get(this);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(12),dp(10),dp(12),dp(8));
        root.setBackgroundColor(ThemePrefs.color(this,BG));setContentView(root);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                root.setPadding(b.left+dp(12),b.top+dp(10),b.right+dp(12),b.bottom+dp(8));
            }return insets;
        });root.requestApplyInsets();
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);root.addView(bar);
        Button back=btn("‹");bar.addView(back,new LinearLayout.LayoutParams(dp(42),dp(44)));back.setOnClickListener(v->finish());
        bar.addView(label("  Exporturi SHIVA",19,LIGHT),new LinearLayout.LayoutParams(0,-2,1));
        summary=label("",13,MUTED);summary.setPadding(0,dp(8),0,dp(8));root.addView(summary);
        scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        list=new LinearLayout(this);list.setOrientation(1);scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
    }
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(!ShivaAppProtection.authorized(ShivaExportActivity.this))return;
            if(list!=null)render();handler.postDelayed(this,850);
        }
    };
    @Override public void onShivaUnlocked(){
        handler.removeCallbacks(tick);tick.run();
    }
    @Override protected void onPause(){handler.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacks(tick);super.onDestroy();}
    private void render(){
        List<ShivaExportQueue.Job> jobs=queue.snapshot();StringBuilder fp=new StringBuilder();int active=0;
        for(ShivaExportQueue.Job j:jobs){if(j.active())active++;fp.append(j.fingerprint()).append('\n');}
        summary.setText(active+" active · "+jobs.size()+" exporturi");
        if(fp.toString().equals(previous)&&list.getChildCount()>0)return;
        previous=fp.toString();int y=scroll.getScrollY();list.removeAllViews();
        if(jobs.isEmpty()){list.addView(label("Niciun export. Deschide un video sau audio din galerie.",14,MUTED));return;}
        for(ShivaExportQueue.Job j:jobs){
            LinearLayout row=new LinearLayout(this);row.setOrientation(1);row.setPadding(dp(10),dp(10),dp(10),dp(10));
            row.setBackground(UiIcons.background(this,PANEL,12));LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=dp(8);list.addView(row,params);
            row.addView(label(j.title,15,LIGHT));
            row.addView(label(j.state,13,j.state.equals("Finalizat")?0xff86efac:j.active()?MUTED:0xfffca5a5));
            if(!j.error.isEmpty())row.addView(label(j.error,12,MUTED));
            if(j.active()){
                ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                p.setMax(100);p.setProgress(j.done);p.setIndeterminate(j.done==0);row.addView(p,new LinearLayout.LayoutParams(-1,dp(8)));
                Button cancel=btn("Anulează");row.addView(cancel);cancel.setOnClickListener(v->ShivaAppProtection.showLocalDialog(this,new AlertDialog.Builder(this)
                        .setTitle("Anulezi exportul?").setMessage("Originalul rămâne neschimbat.")
                        .setPositiveButton("Anulează",(dialog,which)->{queue.cancel(j);render();}).setNegativeButton("Continuă",null)));
            }else if(j.state.equals("Finalizat")&&!j.uri.isEmpty()){
                Button open=btn("Deschide fișier");row.addView(open);open.setOnClickListener(v->LocalPlayerActivity.open(this,Uri.parse(j.uri),j.title,j.mime));
            }
        }
        scroll.post(()->scroll.scrollTo(0,y));
    }
}
