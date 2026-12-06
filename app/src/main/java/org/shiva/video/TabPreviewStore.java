package org.shiva.video;

import android.content.Context;
import android.graphics.*;
import android.webkit.WebView;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Low-resolution snapshots of the visible tab, kept only in the app-private
 * cache. No background page loading, no external storage, no network export. */
final class TabPreviewStore {
    private static final int WIDTH=320,HEIGHT=420;
    private static final long MAX_FILE=512*1024;
    private final File directory;
    private final ExecutorService writer=Executors.newSingleThreadExecutor();
    // Bound decoded previews, not tabs. Older previews can be decoded from disk
    // when their cards become visible again; this cache never removes a tab.
    private static final int MEMORY_PREVIEWS=24;
    private final Map<String,Entry> memory=new LinkedHashMap<String,Entry>(MEMORY_PREVIEWS,0.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,TabPreviewStore.Entry> eldest){return size()>MEMORY_PREVIEWS;}
    };
    private boolean closed;
    private static final class Entry{
        final String key;final Bitmap bitmap;
        Entry(String key,Bitmap bitmap){this.key=key;this.bitmap=bitmap;}
    }
    TabPreviewStore(Context context){
        directory=new File(context.getCacheDir(),"tab_previews");directory.mkdirs();
    }
    static boolean previewable(String url){
        if(!BrowserSession.safeUrl(url))return false;
        URI uri=URI.create(url);
        String host=uri.getHost().toLowerCase(Locale.ROOT),path=String.valueOf(uri.getPath()).toLowerCase(Locale.ROOT);
        String query=(String.valueOf(uri.getRawQuery())+"&"+String.valueOf(uri.getRawFragment())).toLowerCase(Locale.ROOT);
        // Best-effort exclusion of authentication, payment and verification routes;
        // the page's password/OTP controls are also checked by the activity.
        return !host.matches("^(auth|login|accounts|sso|secure|checkout)\\..*")
            &&!path.matches(".*(?:^|[/_.-])(login|log-in|signin|sign-in|oauth[0-9]*|auth|authenticate|sso|password|verify|checkout|payment|2fa|mfa|account)(?:$|[/_.-]).*")
            &&!query.matches(".*(?:^|&)(code|access_token|id_token|token|password|session|sessionid|otp|state|signature|sig)=.*");
    }
    static String cacheKey(String id,String url){
        if(id==null||!id.matches("[a-f0-9-]{36}")||!previewable(url))return null;
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder();for(int i=0;i<16;i++)hex.append(String.format(Locale.ROOT,"%02x",digest[i]&255));
            return id+"-"+hex+".jpg";
        }catch(Exception e){return null;}
    }
    private void deleteFor(String id,String keep){
        if(id==null||!id.matches("[a-f0-9-]{36}"))return;
        File[] files=directory.listFiles();if(files==null)return;
        for(File f:files)if(f.getName().startsWith(id+"-")&&!f.getName().equals(keep))f.delete();
    }
    synchronized void prune(List<BrowserSession.Page> pages){
        Set<String> allowed=new HashSet<>();for(BrowserSession.Page p:pages){String key=cacheKey(p.id,p.url);if(key!=null)allowed.add(key);}
        File[] files=directory.listFiles();if(files!=null)for(File f:files)if(!allowed.contains(f.getName()))f.delete();
    }
    void capture(BrowserSession.Page page,WebView view){
        String key=cacheKey(page.id,page.url);if(key==null){remove(page.id);return;}
        if(view==null||view.getVisibility()!=android.view.View.VISIBLE||view.getWidth()<1||view.getHeight()<1)return;
        Bitmap image;
        try{
            float scale=Math.min(1f,(float)WIDTH/view.getWidth());
            int w=Math.max(1,Math.round(view.getWidth()*scale)),h=Math.max(1,Math.min(HEIGHT,Math.round(view.getHeight()*scale)));
            image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(image);canvas.drawColor(0xff0d1421);canvas.scale(scale,scale);view.draw(canvas);
        }catch(RuntimeException|OutOfMemoryError e){return;}
        Entry entry=new Entry(key,image);
        synchronized(this){
            if(closed)return;
            memory.put(page.id,entry);
            final String id=page.id;
            try{writer.execute(()->write(id,entry));}catch(RejectedExecutionException ignored){}
        }
    }
    private void write(String id,Entry entry){
        synchronized(this){if(closed||memory.get(id)!=entry)return;}
        File target=new File(directory,entry.key),temp=new File(directory,entry.key+".tmp");
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){if(!entry.bitmap.compress(Bitmap.CompressFormat.JPEG,78,out))throw new IOException();}
            synchronized(this){
                if(closed||memory.get(id)!=entry)return;
                deleteFor(id,temp.getName());if(!temp.renameTo(target))temp.delete();
            }
        }catch(IOException|RuntimeException ignored){}finally{temp.delete();}
    }
    synchronized Bitmap get(BrowserSession.Page page){
        String key=cacheKey(page.id,page.url);if(key==null)return null;
        Entry e=memory.get(page.id);if(e!=null&&key.equals(e.key))return e.bitmap;
        File file=new File(directory,key);
        if(!file.isFile()||file.length()>MAX_FILE)return null;
        try{
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),bounds);
            if(bounds.outWidth<=0||bounds.outWidth>WIDTH||bounds.outHeight<=0||bounds.outHeight>HEIGHT){file.delete();return null;}
            Bitmap image=BitmapFactory.decodeFile(file.getPath());
            if(image!=null)memory.put(page.id,new Entry(key,image));return image;
        }catch(RuntimeException|OutOfMemoryError e2){return null;}
    }
    synchronized void remove(String id){memory.remove(id);deleteFor(id,null);}
    synchronized void clear(){memory.clear();File[] files=directory.listFiles();if(files!=null)for(File f:files)f.delete();}
    synchronized void close(){closed=true;writer.shutdown();}
}
