package org.shiva.video;

import android.app.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import android.webkit.CookieManager;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

/** Plays the selected media resource, never an unrelated page thumbnail. */
@UnstableApi
final class MediaPreview {
    private final Activity a;
    private final String url,kind,agent,referer,title,description,youtubeId;
    private final int width,height;
    private final java.util.function.Consumer<Boolean> confirmed;
    private final Runnable reload;
    private final long bitrate,estimatedSize;
    private final BiConsumer<Integer,String> errorReport;
    private AlertDialog dialog;
    private ExoPlayer player;
    private PlayerView playerView;
    private TextView status;
    private ImageView poster;
    private Future<?> imageJob;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private boolean closed,frame,thumbnail,failed;
    MediaPreview(Activity a,String url,String kind,String agent,String referer,String title,String description,
                 String youtubeId,int width,int height,long bitrate,long estimatedSize,java.util.function.Consumer<Boolean> confirmed,Runnable reload,BiConsumer<Integer,String> errorReport){
        this.a=a;this.url=url;this.kind=kind;this.agent=agent;this.referer=referer;this.title=title;
        this.description=description;this.youtubeId=youtubeId;this.width=width;this.height=height;this.bitrate=bitrate;this.estimatedSize=estimatedSize;this.confirmed=confirmed;this.reload=reload;this.errorReport=errorReport;
    }
    private int dp(float v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    void show(){
        LinearLayout body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(16),dp(10),dp(16),dp(6));
        TextView meta=new TextView(a);meta.setText(title+"\n"+description);meta.setTextColor(0xffe6eefb);meta.setTextSize(15);body.addView(meta);
        FrameLayout surface=new FrameLayout(a);surface.setBackgroundColor(Color.BLACK);
        int h=Math.min(dp(245),Math.max(dp(160),(a.getResources().getDisplayMetrics().widthPixels-dp(64))*9/16));
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,h);sp.topMargin=dp(10);body.addView(surface,sp);
        playerView=new PlayerView(a);playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);playerView.setUseController(true);
        surface.addView(playerView,new FrameLayout.LayoutParams(-1,-1));
        poster=new ImageView(a);poster.setScaleType(ImageView.ScaleType.FIT_CENTER);poster.setVisibility(View.GONE);
        surface.addView(poster,new FrameLayout.LayoutParams(-1,-1));
        status=new TextView(a);status.setPadding(0,dp(9),0,dp(3));status.setTextColor(0xffcbd5e1);status.setTextSize(13);
        status.setText("Se încarcă sursa selectată…");body.addView(status);
        TextView hint=new TextView(a);hint.setText("Verifică dacă acesta este clipul dorit. Confirmă doar dacă ai dreptul să-l salvezi.");hint.setTextColor(0xffa5b6cb);hint.setTextSize(12);body.addView(hint);
        CheckBox mp3=new CheckBox(a);mp3.setText("Descarcă doar audio MP3");body.addView(mp3);
        TextView estimate=new TextView(a);estimate.setTextColor(0xffa5b6cb);estimate.setTextSize(12);estimate.setText(estimatedSize>0?"Dimensiune aproximativă: "+sizeLabel(estimatedSize):"Dimensiune: necunoscută");body.addView(estimate);
        if("DIRECT".equals(kind)&&youtubeId==null){
            Button check=new Button(a);check.setText("Estimează dimensiunea");check.setAllCaps(false);body.addView(check);
            check.setOnClickListener(v->{check.setEnabled(false);estimate.setText("Se verifică dimensiunea…");
                worker.execute(()->{long n=-1;try{n=DirectTransfer.estimate(url,agent,referer);}catch(Exception ignored){}long result=n;
                    a.runOnUiThread(()->{if(!closed){estimate.setText(result>0?"Dimensiune aproximativă: "+sizeLabel(result):"Serverul nu indică dimensiunea.");check.setEnabled(true);}});});
            });
        }
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(false);scroll.addView(body);
        dialog=new AlertDialog.Builder(a).setTitle("Preview video").setView(scroll)
            .setNegativeButton("Anulează",null).setNeutralButton("Reîncarcă ↻",null).setPositiveButton("Download",null).create();
        dialog.setOnDismissListener(d->release());dialog.show();
        Button start=dialog.getButton(AlertDialog.BUTTON_POSITIVE);start.setEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{dialog.dismiss();if(reload!=null)reload.run();});
        start.setOnClickListener(v->{if(!frame&&!(failed&&thumbnail))return;boolean onlyAudio=mp3.isChecked();dialog.dismiss();confirmed.accept(onlyAudio);});
        if(youtubeId!=null)loadThumbnail();
        try{
            DataSource.Factory http;
            if(youtubeId!=null){
                http=new DefaultHttpDataSource.Factory().setUserAgent(agent)
                    .setConnectTimeoutMs(10000).setReadTimeoutMs(12000).setAllowCrossProtocolRedirects(false);
            }else{
                // Apply the normal browser cookie store to each actual HTTPS destination,
                // including a redirect hop, rather than forwarding one host's Cookie header.
                OkHttpClient client=new OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS)
                    .readTimeout(12,TimeUnit.SECONDS).followSslRedirects(false)
                    .addNetworkInterceptor(chain->{
                        Request r=chain.request();
                        String target=r.url().toString();
                        if(!BrowserSession.safeUrl(target))throw new IOException("Destinație HTTPS invalidă.");
                        Request.Builder request=r.newBuilder().removeHeader("Cookie");
                        String cookies=CookieManager.getInstance().getCookie(target);
                        if(cookies!=null&&!cookies.isEmpty())request.header("Cookie",cookies);
                        return chain.proceed(request.build());
                    }).build();
                OkHttpDataSource.Factory factory=new OkHttpDataSource.Factory(client).setUserAgent(agent);
                if(referer!=null)factory.setDefaultRequestProperties(Collections.singletonMap("Referer",referer));
                http=factory;
            }
            player=new ExoPlayer.Builder(a).setMediaSourceFactory(new DefaultMediaSourceFactory(http)).build();
            playerView.setPlayer(player);player.setVolume(0f);player.setPlayWhenReady(false);
            if(width>0&&height>0&&"DASH".equals(kind))player.setTrackSelectionParameters(
                player.getTrackSelectionParameters().buildUpon().setMaxVideoSize(width,height).build());
            player.addListener(new Player.Listener(){
                @Override public void onRenderedFirstFrame(){
                    if(closed)return;frame=true;failed=false;poster.setVisibility(View.GONE);playerView.setVisibility(View.VISIBLE);
                    String duration=player.getDuration()>0?String.format(Locale.ROOT," · %.1f s",player.getDuration()/1000.0):"";
                    status.setText("Imagine din sursa selectată"+duration+". Apasă Play pentru a verifica redarea (fără sunet).");
                    if(estimatedSize<=0&&bitrate>0&&player.getDuration()>0)estimate.setText("Dimensiune aproximativă: "+sizeLabel((long)(bitrate*(player.getDuration()/1000.0)/8)));
                    start.setEnabled(true);
                }
                @Override public void onPlayerError(PlaybackException error){
                    if(closed)return;
                    String message="Previzualizarea nu a putut fi redată. Încearcă altă sursă sau reîncarcă pagina.";
                    int code=0;
                    for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof HttpDataSource.InvalidResponseCodeException){
                        code=((HttpDataSource.InvalidResponseCodeException)cause).responseCode;
                        message=MediaHealth.expired(code)?"HTTP "+code+" — sursa a expirat sau nu mai există."+ (youtubeId==null?" A fost eliminată dintre sursele selectabile.":"")+" Reîncarcă pagina (↻).":
                            DownloadError.describe(code)+". "+DownloadError.suggestion(code);break;
                    }
                    failure(message,code);
                }
            });
            MediaItem.Builder item=new MediaItem.Builder().setUri(url);
            if("HLS".equals(kind))item.setMimeType(MimeTypes.APPLICATION_M3U8);
            else if("DASH".equals(kind))item.setMimeType(MimeTypes.APPLICATION_MPD);
            player.setMediaItem(item.build());player.prepare();
            handler.postDelayed(()->{if(!closed&&!frame&&!failed)failure("Preview: timpul de încărcare a expirat. Reîncarcă pagina sau alege altă sursă.");},22000);
        }catch(Exception|LinkageError e){failure("Playerul de previzualizare nu a putut fi pornit.");}
    }
    private static String sizeLabel(long n){return String.format(Locale.ROOT,"%.1f MB",n/1048576.0);}
    private void failure(String message){failure(message,0);}
    private void failure(String message,int httpCode){
        if(closed||failed)return;failed=true;frame=false;
        if(player!=null){playerView.setPlayer(null);player.release();player=null;}playerView.setVisibility(View.GONE);
        status.setText(message);if(errorReport!=null)errorReport.accept(httpCode,message);dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        if(thumbnail&&youtubeId!=null)showThumbnail();
    }
    private void showThumbnail(){
        if(closed||!failed||!thumbnail)return;
        poster.setVisibility(View.VISIBLE);
        status.setText("Miniatură confirmată pentru ID-ul YouTube selectat. Redarea preview nu a pornit; motorul va verifica din nou formatul la download.");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
    }
    private void loadThumbnail(){
        if(!youtubeId.matches("[A-Za-z0-9_-]{11}"))return;
        imageJob=worker.submit(()->{
            Bitmap bitmap=null;HttpURLConnection c=null;
            try{
                c=(HttpURLConnection)new URL("https://i.ytimg.com/vi/"+youtubeId+"/hqdefault.jpg").openConnection();
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(7000);
                if(c.getResponseCode()!=200)return;
                try(InputStream in=c.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(data.size()+n>1000000||Thread.currentThread().isInterrupted())return;data.write(buf,0,n);}
                    byte[] bytes=data.toByteArray();BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
                    BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
                    if(opts.outWidth<=0||opts.outHeight<=0||opts.outWidth>2000||opts.outHeight>2000)return;
                    opts.inJustDecodeBounds=false;bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
                }
            }catch(Exception|OutOfMemoryError ignored){}finally{if(c!=null)c.disconnect();}
            Bitmap result=bitmap;a.runOnUiThread(()->{
                if(closed){if(result!=null)result.recycle();return;}
                if(result!=null){poster.setImageBitmap(result);thumbnail=true;if(failed)showThumbnail();}
            });
        });
    }
    void close(){if(dialog!=null&&dialog.isShowing())dialog.dismiss();else release();}
    private void release(){
        if(closed)return;closed=true;handler.removeCallbacksAndMessages(null);if(imageJob!=null)imageJob.cancel(true);worker.shutdownNow();
        if(player!=null){playerView.setPlayer(null);player.release();player=null;}
        if(poster!=null)poster.setImageDrawable(null);
    }
}
