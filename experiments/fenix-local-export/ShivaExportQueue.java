package org.shiva.video;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Local-only media conversion queue. No WebView, external downloader or network credentials. */
final class ShivaExportQueue {
    static final class Job {
        final String id,title,mime,key;
        volatile String state="În așteptare",error="",uri="";
        volatile int done;
        volatile long bytes;
        volatile boolean cancelled;
        Future<?> task;
        Job(String id,String title,String mime,String key){this.id=id;this.title=title;this.mime=mime;this.key=key;}
        boolean active(){return state.equals("În așteptare")||state.equals("Se convertește")||state.equals("Se salvează");}
        void checkCancelled()throws IOException{
            if(cancelled||Thread.currentThread().isInterrupted())throw new IOException("Export anulat.");
        }
        String fingerprint(){return id+"|"+state+"|"+done+"|"+bytes+"|"+error+"|"+uri;}
    }
    private static ShivaExportQueue singleton;
    static synchronized ShivaExportQueue get(Context context){
        if(singleton==null)singleton=new ShivaExportQueue(context.getApplicationContext());
        return singleton;
    }
    private final Context context;
    private final SharedPreferences history;
    private final MediaLibrary library;
    private final File work;
    private final List<Job> jobs=new ArrayList<>();
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(8));

    private ShivaExportQueue(Context c){
        context=c;history=c.getSharedPreferences("native_local_exports",Context.MODE_PRIVATE);
        library=new MediaLibrary(c);work=new File(c.getCacheDir(),"shiva-local-export");
        try{
            JSONArray saved=new JSONArray(history.getString("history","[]"));
            for(int i=0;i<saved.length()&&i<100;i++){
                JSONObject o=saved.optJSONObject(i);if(o==null)continue;
                Job j=new Job(o.getString("id"),o.getString("title"),o.getString("mime"),"");
                j.state=o.optString("state","Eșuat");j.error=o.optString("error");j.uri=o.optString("uri");
                j.done=o.optInt("done");j.bytes=o.optLong("bytes");
                if(j.active()){j.state="Eșuat";j.error="Aplicația a fost închisă în timpul exportului. Redeschide fișierul original.";}
                jobs.add(j);
            }
        }catch(Exception ignored){}
        // Only app-owned temporary files, never the originals or public Downloads.
        File[] stale=work.listFiles();if(stale!=null)for(File file:stale)removeTree(file);
        persist(false);
    }
    synchronized List<Job> snapshot(){return new ArrayList<>(jobs);}
    private synchronized boolean persist(boolean sync){
        JSONArray out=new JSONArray();
        for(Job j:jobs)try{out.put(new JSONObject().put("id",j.id).put("title",j.title).put("mime",j.mime)
                .put("state",j.state).put("error",j.error).put("done",j.done).put("uri",j.uri).put("bytes",j.bytes));}
        catch(Exception ignored){}
        SharedPreferences.Editor editor=history.edit().putString("history",out.toString());
        if(sync)return editor.commit();editor.apply();return true;
    }
    synchronized boolean enqueue(Uri uri,String title,String mime,long start,long end,int height,boolean audio){
        if(!ShivaLocalMediaBridge.eligible(context)||uri==null||!"content".equals(uri.getScheme())||
                mime==null||!(mime.startsWith("video/")||audio&&mime.startsWith("audio/"))||
                start<0||end<0||end>0&&end<=start||!(height==0||height==480||height==720)||
                audio&&(start!=0||end!=0||height!=0)||executor.getQueue().remainingCapacity()==0)return false;
        String key=MediaLibrary.hash(uri+"|"+start+"|"+end+"|"+height+"|"+audio);
        for(Job old:jobs)if(old.active()&&old.key.equals(key))return false;
        if(!ShivaExportService.start(context))return false;
        String safe=MediaDestination.safeName(title);
        Job job=new Job(UUID.randomUUID().toString(),safe+(audio?" · MP3":" · Export MP4"),audio?"audio/mpeg":"video/mp4",key);
        String destination=MediaDestination.tree(context);
        jobs.add(0,job);
        if(!persist(true)){jobs.remove(job);persist(false);return false;}
        try{job.task=executor.submit(()->convert(job,uri,safe,start,end,height,audio,destination));}
        catch(RejectedExecutionException full){jobs.remove(job);persist(true);return false;}
        while(jobs.size()>100&&!jobs.get(jobs.size()-1).active())jobs.remove(jobs.size()-1);
        persist(false);return true;
    }
    synchronized void cancel(Job j){cancel(j,"Anulat de utilizator.","Anulat");}
    private void cancel(Job j,String reason,String state){
        if(!jobs.contains(j))return;
        synchronized(j){
            if(!j.active())return;
            j.cancelled=true;j.error=reason;j.state=state;
            if(j.task!=null)j.task.cancel(true);
        }
        executor.purge();persist(false);
    }
    synchronized void cancelAll(String reason){
        for(Job j:jobs)cancel(j,reason,"Eșuat");
    }
    private static void transition(Job job,String state)throws IOException{
        synchronized(job){job.checkCancelled();job.state=state;}
    }
    private void convert(Job job,Uri source,String title,long start,long end,int height,boolean audio,String destination){
        File dir=new File(work,job.id),output=new File(dir,audio?"output.mp3":"output.mp4");
        Uri published=null;boolean committed=false;
        try{
            job.checkCancelled();
            if(!ShivaLocalMediaBridge.eligible(context))throw new IOException("Profil protejat.");
            if(!dir.mkdirs())throw new IOException("Spațiu temporar indisponibil.");
            transition(job,"Se convertește");
            if(audio){
                File input=new File(dir,"source");
                try(InputStream in=context.getContentResolver().openInputStream(source);OutputStream copy=new FileOutputStream(input)){
                    if(in==null)throw new IOException("Fișierul original este indisponibil.");
                    byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1){job.checkCancelled();copy.write(buf,0,n);}
                }
                Mp3Export.convert(input,output,job);
            }else VideoExport.convert(context,source,output,start,end,height,job);
            job.checkCancelled();validate(output,job.mime);transition(job,"Se salvează");job.done=99;
            String hash=MediaLibrary.hash(output);
            job.checkCancelled();
            MediaLibrary.Entry duplicate=library.duplicate(hash,null);
            if(duplicate==null){
                int dot=title.lastIndexOf('.');
                String base=dot>0?title.substring(0,dot):title;
                String name=MediaDestination.safeName(base+"_"+job.id.substring(0,8)+(audio?".mp3":".mp4"));
                published=MediaDestination.publish(context,output,name,job.mime,destination);
                synchronized(job){
                    job.checkCancelled();library.add(published,name,job.mime,output.length(),hash,"");
                    job.uri=published.toString();job.bytes=output.length();job.done=100;job.state="Finalizat";committed=true;
                }
            }else synchronized(job){
                job.checkCancelled();job.uri=duplicate.uri;job.bytes=output.length();job.done=100;
                job.error="Fișierul identic exista deja; originalul a fost păstrat.";job.state="Finalizat";
            }
        }catch(Exception|LinkageError failure){
            synchronized(job){
                if(!job.cancelled){
                    job.error=failure instanceof LinkageError?"Encoderul MP3 nu s-a încărcat.":
                        "Export nereușit ("+failure.getClass().getSimpleName()+"). Verifică formatul, codecul, spațiul și folderul.";
                    job.state="Eșuat";
                }
            }
        }finally{
            // If cancellation follows publication but precedes committing the catalog entry,
            // delete only the newly-created export, never a deduplicated file or the source.
            if(published!=null&&!committed)try{context.getContentResolver().delete(published,null,null);}catch(Exception ignored){}
            removeTree(dir);persist(true);
        }
    }
    private static void validate(File file,String mime)throws IOException{
        if(!file.isFile()||file.length()==0)throw new IOException("Export gol.");
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(file.getAbsolutePath());String prefix=mime.startsWith("audio/")?"audio/":"video/";
            for(int i=0;i<extractor.getTrackCount();i++){
                String actual=extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if(actual==null||!actual.startsWith(prefix)||"audio/mpeg".equals(mime)&&!"audio/mpeg".equals(actual))continue;
                extractor.selectTrack(i);
                if(extractor.getSampleTime()>=0&&(extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)==0)return;
                extractor.unselectTrack(i);
            }
            throw new IOException("Exportul nu conține o pistă media validă.");
        }finally{extractor.release();}
    }
    private static void removeTree(File file){
        if(file.isDirectory()){File[] children=file.listFiles();if(children!=null)for(File c:children)removeTree(c);}
        file.delete();
    }
}
