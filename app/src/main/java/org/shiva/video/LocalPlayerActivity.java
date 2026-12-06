package org.shiva.video;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.util.Rational;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.*;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Offline player for content URIs selected by the user or produced by SHIVA. */
@UnstableApi
public final class LocalPlayerActivity extends Activity {
    private static final int BG=0xff0d1421,PANEL=0xff1a2636,BLUE=0xff2563eb,LIGHT=0xffe6eefb;
    private Uri uri;private String name,mime;
    private ExoPlayer player;private PlayerView view;
    private LinearLayout bars,controls,rootLayout;private FrameLayout root,surface;
    private ImageView image,frame;
    private TextView meta;
    private ScaleGestureDetector scale;
    private float zoom=1f;
    private volatile long duration,frameCount;private volatile double fps=30;
    private long index=-1,stepEpoch;
    private Bitmap indexedFrame;
    private boolean closed,authenticating,locked=true,stepping;
    private View cover;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    static void open(Activity a,Uri uri,String name,String mime){
        if(uri==null||!"content".equals(uri.getScheme())){Toast.makeText(a,"Fișier indisponibil.",Toast.LENGTH_LONG).show();return;}
        a.startActivity(new Intent(a,LocalPlayerActivity.class).setDataAndType(uri,mime).putExtra("title",name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }
    private int dp(float x){return UiIcons.dp(this,x);}
    private Button btn(String t){Button b=new Button(this);b.setText(t);b.setAllCaps(false);b.setTextSize(12);b.setTextColor(LIGHT);b.setMinWidth(0);b.setPadding(dp(4),0,dp(4),0);b.setBackground(UiIcons.background(this,PANEL,8));return b;}
    private TextView text(String t,int size){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(LIGHT);return v;}
    private boolean video(){return mime!=null&&mime.startsWith("video/");}
    private boolean photo(){return mime!=null&&mime.startsWith("image/");}
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);uri=getIntent().getData();name=getIntent().getStringExtra("title");mime=getIntent().getType();
        if(uri==null||!"content".equals(uri.getScheme())||mime==null||!(video()||photo()||mime.startsWith("audio/"))){finish();return;}
        if(name==null||name.isEmpty())name="Media SHIVA";
        root=new FrameLayout(this);rootLayout=new LinearLayout(this);rootLayout.setOrientation(1);rootLayout.setBackgroundColor(Color.BLACK);root.addView(rootLayout,new FrameLayout.LayoutParams(-1,-1));setContentView(root);
        rootLayout.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);}return insets;});
        bars=new LinearLayout(this);bars.setGravity(Gravity.CENTER_VERTICAL);bars.setBackgroundColor(ThemePrefs.color(this,BG));rootLayout.addView(bars,new LinearLayout.LayoutParams(-1,dp(50)));
        Button back=btn("‹");bars.addView(back,new LinearLayout.LayoutParams(dp(42),dp(42)));back.setOnClickListener(v->finish());
        TextView title=text(name,15);title.setMaxLines(2);bars.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Button fav=btn("★");bars.addView(fav,new LinearLayout.LayoutParams(dp(42),dp(42)));fav.setOnClickListener(v->toggleFavorite(fav));
        Button share=btn("↗");bars.addView(share,new LinearLayout.LayoutParams(dp(42),dp(42)));share.setOnClickListener(v->share());
        surface=new FrameLayout(this);surface.setClipChildren(true);rootLayout.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
        meta=text("",12);meta.setPadding(dp(8),dp(4),0,dp(4));rootLayout.addView(meta);
        controls=new LinearLayout(this);controls.setOrientation(1);controls.setBackgroundColor(ThemePrefs.color(this,BG));rootLayout.addView(controls);
        scale=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){@Override public boolean onScale(ScaleGestureDetector d){setZoom(zoom*d.getScaleFactor());return true;}});
        if(photo()){image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);surface.addView(image,new FrameLayout.LayoutParams(-1,-1));worker.execute(this::loadImage);row("Zoom −",()->setZoom(zoom/1.3f),"Zoom +",()->setZoom(zoom*1.3f),"Reset",()->setZoom(1));return;}
        view=(PlayerView)getLayoutInflater().inflate(R.layout.shiva_player,surface,false);surface.addView(view,new FrameLayout.LayoutParams(-1,-1));
        frame=new ImageView(this);frame.setScaleType(ImageView.ScaleType.FIT_CENTER);frame.setVisibility(View.GONE);surface.addView(frame,new FrameLayout.LayoutParams(-1,-1));
        player=new ExoPlayer.Builder(this).build();player.setSeekParameters(SeekParameters.EXACT);view.setPlayer(player);
        player.setMediaItem(MediaItem.fromUri(uri));player.prepare();
        long resume=getPreferences(0).getLong("position."+MediaLibrary.hash(uri.toString()),0);if(resume>0)player.seekTo(resume);
        player.addListener(new Player.Listener(){
            @Override public void onPlayerError(PlaybackException error){toast("Fișierul nu poate fi redat cu codecurile telefonului.");}
            @Override public void onIsPlayingChanged(boolean playing){if(playing&&stepping){stepping=false;frame.setVisibility(View.GONE);index=-1;stepEpoch++;}}
            @Override public void onPlaybackStateChanged(int state){if(state==Player.STATE_READY&&player!=null&&player.getDuration()>0)duration=player.getDuration();}
        });
        row("Viteză",this::speed,"− Zoom",()->setZoom(zoom/1.3f),"+ Zoom",()->setZoom(zoom*1.3f));
        if(video()){
            row("◀ Cadru",()->step(-1),"Cadru ▶",()->step(1),"Captură",this::capture);
            row("PiP",this::pip,"Editează",this::edit,"MP3",this::audio);
            row("Redă / pauză",()->{if(player.isPlaying())player.pause();else{stepping=false;frame.setVisibility(View.GONE);stepEpoch++;player.play();}},"Reset zoom",()->setZoom(1),"−10 s",()->player.seekTo(Math.max(0,player.getCurrentPosition()-10000)));
        }else row("MP3",this::audio,"−10 s",()->player.seekTo(Math.max(0,player.getCurrentPosition()-10000)),"+10 s",()->player.seekTo(Math.min(duration,player.getCurrentPosition()+10000)));
        worker.execute(this::inspect);
    }
    private void row(String a,Runnable ra,String b,Runnable rb,String c,Runnable rc){
        LinearLayout r=new LinearLayout(this);controls.addView(r,new LinearLayout.LayoutParams(-1,dp(45)));
        String[] t={a,b,c};Runnable[] actions={ra,rb,rc};
        for(int i=0;i<3;i++){Button button=btn(t[i]);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);p.setMargins(dp(2),dp(2),dp(2),dp(2));r.addView(button,p);Runnable run=actions[i];button.setOnClickListener(v->run.run());}
    }
    private void inspect(){
        MediaMetadataRetriever r=new MediaMetadataRetriever();try{
            r.setDataSource(this,uri);duration=MediaInfo.number(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            frameCount=MediaInfo.number(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT));
            double rate=0;try{rate=Double.parseDouble(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE));}catch(Exception ignored){}
            if(rate<=0&&frameCount>0&&duration>0)rate=frameCount*1000.0/duration;
            if(rate>0&&Double.isFinite(rate))fps=rate;
            String size=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)+"×"+r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            runOnUiThread(()->{if(!closed)meta.setText(MediaInfo.duration(duration)+(video()?" · "+size+" · "+String.format(Locale.ROOT,"%.1f fps",fps):""));});
        }catch(Exception ignored){}finally{try{r.release();}catch(Exception ignored){}}
    }
    private void loadImage(){
        try{
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,o);}
            int factor=1;while(Math.max(o.outWidth,o.outHeight)/factor>4096)factor*=2;o.inSampleSize=factor;o.inJustDecodeBounds=false;
            Bitmap b;try(InputStream in=getContentResolver().openInputStream(uri)){b=BitmapFactory.decodeStream(in,null,o);}
            runOnUiThread(()->{if(!closed&&image!=null){image.setImageBitmap(b);meta.setText(o.outWidth+"×"+o.outHeight);}});
        }catch(Exception|OutOfMemoryError e){runOnUiThread(()->toast("Imagine indisponibilă."));}
    }
    private void setZoom(float z){zoom=Math.max(1f,Math.min(5f,z));View target=photo()?image:frame!=null&&frame.getVisibility()==View.VISIBLE?frame:view==null?null:view.getVideoSurfaceView();if(target!=null){target.setScaleX(zoom);target.setScaleY(zoom);}}
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e){if(scale!=null){boolean multi=e.getPointerCount()>1||scale.isInProgress();scale.onTouchEvent(e);if(multi)return true;}return super.dispatchTouchEvent(e);}
    private void speed(){
        if(player==null)return;float[] rates={.1f,.25f,.5f,.75f,1f,1.25f,1.5f,2f,3f,4f};
        String[] labels=new String[rates.length];for(int i=0;i<rates.length;i++)labels[i]=rates[i]+"×";
        new AlertDialog.Builder(this).setTitle("Viteză redare").setItems(labels,(d,i)->{player.setPlaybackSpeed(rates[i]);toast(labels[i]);}).show();
    }
    private void step(int direction){
        if(player==null||!video())return;player.pause();
        if(frameCount<=0||duration<=0){
            player.seekTo(Math.max(0,Math.min(Math.max(0,duration-1),player.getCurrentPosition()+Math.round(direction*1000.0/fps))));
            meta.setText("Pas temporal aproximativ (index cadre indisponibil)");return;
        }
        if(index<0)index=Math.min(frameCount-1,Math.max(0,Math.round(player.getCurrentPosition()*frameCount/(double)duration)));
        index=Math.max(0,Math.min(frameCount-1,index+direction));long target=index,epoch=++stepEpoch;
        worker.execute(()->{
            MediaMetadataRetriever r=new MediaMetadataRetriever();Bitmap result=null;
            try{r.setDataSource(this,uri);if(target<=Integer.MAX_VALUE)result=r.getFrameAtIndex((int)target);}
            catch(Exception|OutOfMemoryError ignored){}finally{try{r.release();}catch(Exception ignored){}}
            Bitmap b=result;runOnUiThread(()->{
                if(closed||epoch!=stepEpoch){if(b!=null)b.recycle();return;}
                if(b==null){index=-1;player.seekTo(Math.max(0,Math.min(duration-1,player.getCurrentPosition()+Math.round(direction*1000.0/fps))));meta.setText("Index indisponibil • pas aproximativ");return;}
                indexedFrame=b;stepping=true;frame.setImageBitmap(b);frame.setVisibility(View.VISIBLE);setZoom(zoom);
                player.seekTo(Math.min(duration-1,Math.round(target*duration/(double)frameCount)));
                meta.setText("Cadru "+(target+1)+"/"+frameCount+" • poziție estimată pentru reluare");
            });
        });
    }
    private void capture(){
        if(player==null||!video())return;long time=player.getCurrentPosition()*1000;Bitmap current=stepping?indexedFrame:null;
        worker.execute(()->{
            File file=null;Bitmap b=current;MediaMetadataRetriever r=new MediaMetadataRetriever();
            try{
                if(b==null){r.setDataSource(this,uri);b=r.getFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST);}
                if(b==null)throw new IOException("Cadru indisponibil.");
                file=File.createTempFile("capture-",".jpg",getCacheDir());
                try(OutputStream out=new FileOutputStream(file)){if(!b.compress(Bitmap.CompressFormat.JPEG,95,out))throw new IOException();}
                String n="SHIVA_capture_"+System.currentTimeMillis()+".jpg";Uri u=MediaDestination.publish(this,file,n,"image/jpeg",MediaDestination.tree(this));
                new MediaLibrary(this).add(u,n,"image/jpeg",file.length(),MediaLibrary.hash(file),"");
                runOnUiThread(()->toast("Captură salvată în galerie."));
            }catch(Exception|OutOfMemoryError e){runOnUiThread(()->toast("Captura nu a putut fi salvată."));}
            finally{try{r.release();}catch(Exception ignored){}if(file!=null)file.delete();if(b!=null&&b!=current)b.recycle();}
        });
    }
    private void pip(){
        if(!video()||player==null||!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)){toast("PiP nu este disponibil.");return;}
        if(stepping){stepping=false;frame.setVisibility(View.GONE);stepEpoch++;}
        try{enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16,9)).build());}catch(Exception e){toast("PiP indisponibil.");}
    }
    @Override public void onPictureInPictureModeChanged(boolean pip,Configuration newConfig){super.onPictureInPictureModeChanged(pip,newConfig);for(View v:new View[]{bars,controls,meta})if(v!=null)v.setVisibility(pip?View.GONE:View.VISIBLE);if(view!=null)view.setUseController(!pip);}
    private void edit(){
        if(player==null||!video())return;
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(16),dp(8),dp(16),dp(8));
        EditText from=new EditText(this);from.setHint("Început (secunde)");from.setInputType(8194);from.setText("0");l.addView(from);
        EditText to=new EditText(this);to.setHint("Sfârșit (secunde, gol = până la final)");to.setInputType(8194);if(duration>0)to.setText(String.format(Locale.ROOT,"%.3f",duration/1000.0));l.addView(to);
        Spinner resolution=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Păstrează dimensiunile","Comprimă la max. 720p","Comprimă la max. 480p"});resolution.setAdapter(a);l.addView(resolution);
        TextView info=text("Exportă o copie MP4, nu modifică originalul.",12);l.addView(info);
        new AlertDialog.Builder(this).setTitle("Decupează / comprimă").setView(l).setPositiveButton("Exportă",(d,w)->{
            try{long start=Math.round(Double.parseDouble(from.getText().toString())*1000);String endText=to.getText().toString().trim();long end=endText.isEmpty()?0:Math.round(Double.parseDouble(endText)*1000);
                if(start<0||end>0&&end<=start||duration>0&&(start>=duration||end>duration+100))throw new IllegalArgumentException();
                int height=resolution.getSelectedItemPosition()==1?720:resolution.getSelectedItemPosition()==2?480:0;
                enqueue(start,end,height,false);
            }catch(Exception e){toast("Interval de decupare invalid.");}
        }).setNegativeButton("Renunță",null).show();
    }
    private void audio(){new AlertDialog.Builder(this).setTitle("Exportă audio MP3").setMessage("Creează un MP3 din pista audio a fișierului. Originalul rămâne neschimbat.").setPositiveButton("Exportă",(d,w)->enqueue(0,0,0,true)).setNegativeButton("Renunță",null).show();}
    private void enqueue(long start,long end,int size,boolean audio){
        if(StreamDownloads.get(this).enqueueExport(uri,name,mime,start,end,size,audio))toast("Export în fundal. Vezi Descărcări.");
        else toast("Coada este plină sau exportul este deja în curs.");
    }
    private void share(){try{startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Distribuie"));}catch(Exception e){toast("Distribuire indisponibilă.");}}
    private void toggleFavorite(Button b){
        MediaLibrary l=new MediaLibrary(this);l.importDocument(uri);boolean fav=false;
        for(MediaLibrary.Entry e:l.list())if(e.uri.equals(uri.toString())){fav=!e.favorite;break;}
        l.update(Collections.singleton(uri.toString()),fav,null);b.setText(fav?"★":"☆");toast(fav?"Adăugat la favorite.":"Eliminat din favorite.");
    }
    private void savePosition(){if(player!=null&&uri!=null){long p=player.getCurrentPosition();if(duration>0&&p>=duration-1000)p=0;getPreferences(0).edit().putLong("position."+MediaLibrary.hash(uri.toString()),p).apply();}}
    private void lock(){
        if(cover!=null||root==null)return;locked=true;getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setGravity(Gravity.CENTER);l.setBackgroundColor(ThemePrefs.color(this,BG));l.setClickable(true);
        Button b=btn("Deblochează SHIVA");l.addView(b,new LinearLayout.LayoutParams(dp(180),dp(48)));b.setOnClickListener(v->unlock());cover=l;root.addView(l,new FrameLayout.LayoutParams(-1,-1));
    }
    private void unlock(){if(authenticating)return;lock();authenticating=true;AppLock.authenticate(this,"Deblochează playerul",()->{authenticating=false;locked=false;if(cover!=null){root.removeView(cover);cover=null;}},()->authenticating=false);}
    @Override protected void onResume(){super.onResume();if((AppLock.enabled(this,"app")||AppLock.enabled(this,"gallery"))&&!authenticating&&locked&&!isInPictureInPictureMode())unlock();}
    @Override protected void onPause(){savePosition();if(!isInPictureInPictureMode()&&(AppLock.enabled(this,"app")||AppLock.enabled(this,"gallery"))&&!authenticating){if(player!=null)player.pause();lock();}super.onPause();}
    @Override protected void onStop(){if(player!=null&&!isInPictureInPictureMode())player.pause();super.onStop();}
    @Override protected void onDestroy(){closed=true;savePosition();worker.shutdownNow();if(player!=null){view.setPlayer(null);player.release();player=null;}super.onDestroy();}
    private void toast(String t){if(!isDestroyed())Toast.makeText(this,t,Toast.LENGTH_LONG).show();}
}
