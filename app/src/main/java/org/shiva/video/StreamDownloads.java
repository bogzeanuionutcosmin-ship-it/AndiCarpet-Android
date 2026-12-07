package org.shiva.video;

import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import org.json.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;

/** In-process bounded queue. No partially downloaded files are published to shared Downloads. */
final class StreamDownloads {
    static final class Job {
        final String id,title;
        volatile String state="În așteptare",error="",uri="",mime="video/mp4";
        volatile int done,total,httpStatus;
        // Tab identity is in-memory only; source recipes are persisted as authenticated ciphertext.
        String pageId="",pageKey="";
        volatile DownloadRetrySource retrySource;
        String retryBlob="",directWorkId="";
        volatile boolean directWorkInUse;
        boolean resumeOnLaunch;
        boolean retryable(){return !directWorkInUse&&"Eșuat".equals(state)&&retrySource!=null&&retrySource.canRetry(httpStatus);}
        boolean hasSourcePage(){return retrySource!=null&&!retrySource.page.isEmpty();}
        volatile String progressUnit="segmente";
        volatile long bytes;
        volatile long directNetworkBytes=-1,expectedBytes=-1;
        volatile boolean paused,cancelled;
        boolean pauseAllowed,audioOnly;
        String sourceKey="",destination="";
        Future<?> task;
        Job(String id,String title){this.id=id;this.title=title;}
        boolean active(){return state.equals("În așteptare")||state.equals("Se descarcă")||state.equals("Se asamblează")||
            state.equals("În pauză")||state.equals("Se convertește")||state.startsWith("Reîncercare");}
        synchronized void checkCancelled()throws IOException{if(cancelled||Thread.currentThread().isInterrupted())throw new IOException("Operațiune anulată.");}
        synchronized void checkpoint()throws IOException{
            checkCancelled();while(paused&&!cancelled){state="În pauză";try{wait();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Operațiune întreruptă.");}}
            checkCancelled();if(state.equals("În pauză"))state="Se descarcă";
        }
        synchronized void togglePause(){if(!pauseAllowed||!active()||state.equals("Se asamblează")||state.equals("Se convertește"))return;paused=!paused;state=paused?"În pauză":"Se descarcă";notifyAll();}
        synchronized void cancel(){cancelled=true;paused=false;notifyAll();}
        String fingerprint(){return id+"|"+state+"|"+done+"|"+total+"|"+bytes+"|"+error+"|"+paused+"|"+httpStatus;}
    }
    private static StreamDownloads singleton;
    static synchronized StreamDownloads get(Context context){if(singleton==null)singleton=new StreamDownloads(context.getApplicationContext());return singleton;}
    private final Context context;
    private final DiagnosticJournal journal;
    private final SharedPreferences history;
    private final MediaLibrary library;
    private final List<Job> jobs=new ArrayList<>();
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(8));
    private StreamDownloads(Context c){
        context=c;journal=new DiagnosticJournal(c);library=new MediaLibrary(c);history=c.getSharedPreferences("stream_downloads",Context.MODE_PRIVATE);
        try{
            JSONArray a=new JSONArray(history.getString("history","[]"));
            for(int i=0;i<a.length();i++){
                JSONObject o=a.getJSONObject(i);Job j=new Job(o.getString("id"),o.getString("title"));
                j.state=o.getString("state");j.error=o.optString("error");j.uri=o.optString("uri");j.mime=o.optString("mime","video/mp4");j.bytes=o.optLong("bytes");
                j.sourceKey=o.optString("sourceKey");j.done=o.optInt("done");j.total=o.optInt("total");j.progressUnit=o.optString("progressUnit","segmente");
                j.httpStatus=o.optInt("httpStatus",0);
                String directId=o.optString("directWorkId");
                if(DirectDownloadCheckpoint.validId(directId))j.directWorkId=directId;
                // The queue is persisted before I/O, so a held partial can still have
                // the queued state when the process stopped without a shutdown callback.
                j.resumeOnLaunch=o.optBoolean("resumeOnLaunch")||j.state.equals("În așteptare")||
                    j.state.equals("Se descarcă")||j.state.startsWith("Reîncercare");
                if(j.active()){j.state="Eșuat";j.error="Aplicația a fost închisă înainte de finalizare. Reîncearcă descărcarea.";}
                if(!"Finalizat".equals(j.state)){
                    j.retryBlob=o.optString("retrySource","");
                    if(!j.retryBlob.isEmpty())try{j.retrySource=RetrySourceVault.open(j.id,j.retryBlob);}
                    catch(Exception unavailable){/* Keep ciphertext for a later unlocked process. */}
                }
                jobs.add(j);
            }
        }catch(Exception ignored){}
        Set<String> retained=new HashSet<>();
        for(Job job:jobs){
            if(!"Eșuat".equals(job.state)||job.retryBlob.isEmpty()||job.directWorkId.isEmpty()||
                    !DirectTransfer.retryable(job.httpStatus)){
                job.resumeOnLaunch=false;
                continue;
            }
            File work=directWork(job);
            if(DirectDownloadCheckpoint.visiblePartial(work,new File(work,"input")))retained.add(job.directWorkId);
            else job.resumeOnLaunch=false;
        }
        File dir=new File(c.getCacheDir(),"stream-work");File[] stale=dir.listFiles();
        if(stale!=null)for(File f:stale)if(!retained.contains(f.getName()))removeTree(f);
        persist();
    }
    synchronized List<Job> snapshot(){return new ArrayList<>(jobs);}
    private synchronized void persist(){persist(false);}
    private synchronized boolean persist(boolean sync){
        JSONArray a=new JSONArray();
        for(Job j:jobs)try{JSONObject o=new JSONObject();o.put("id",j.id);o.put("title",j.title);o.put("state",j.state);o.put("error",j.error);
            o.put("uri",j.uri);o.put("mime",j.mime);o.put("bytes",j.bytes);o.put("done",j.done);o.put("total",j.total);o.put("progressUnit",j.progressUnit);o.put("sourceKey",j.sourceKey);
            o.put("httpStatus",j.httpStatus);
            if("Finalizat".equals(j.state)){j.retrySource=null;j.retryBlob="";}
            if(!j.retryBlob.isEmpty()){
                o.put("retrySource",j.retryBlob);
                if(!j.directWorkId.isEmpty())o.put("directWorkId",j.directWorkId);
                if(j.resumeOnLaunch)o.put("resumeOnLaunch",true);
            }
            a.put(o);}catch(JSONException ignored){}
        SharedPreferences.Editor editor=history.edit().putString("history",a.toString());
        if(sync)return editor.commit();editor.apply();return true;
    }
    private void attachRetry(Job job,java.util.function.Supplier<DownloadRetrySource> source){
        try{
            DownloadRetrySource recipe=source.get();
            job.retrySource=recipe;
            job.retryBlob=RetrySourceVault.seal(job.id,recipe);
        }catch(Exception unavailable){
            // A transfer can still run if the device's Keystore is unavailable.
            // Never fall back to writing the original URL in plaintext.
        }
    }
    private synchronized boolean submit(Job j,Runnable operation){return submit(j,operation,null);}
    private synchronized boolean submit(Job j,Runnable operation,Job replacing){
        if(executor.getQueue().remainingCapacity()==0)return false;
        int previousIndex=replacing==null?-1:jobs.indexOf(replacing);
        if(replacing!=null&&(previousIndex<0||replacing.active()||!"Eșuat".equals(replacing.state)))return false;
        for(Job old:jobs)if(old.active()&&!j.sourceKey.isEmpty()&&j.sourceKey.equals(old.sourceKey))return false;
        if(!TransferService.start(context))return false;
        j.destination=MediaDestination.tree(context);
        if(replacing!=null)jobs.remove(replacing);
        jobs.add(0,j);
        // Persist the source before the first network request, including abrupt process death.
        if(!persist(true)){
            jobs.remove(j);if(replacing!=null)jobs.add(previousIndex,replacing);persist();return false;
        }
        try{j.task=executor.submit(operation);}
        catch(RejectedExecutionException full){
            jobs.remove(j);if(replacing!=null)jobs.add(previousIndex,replacing);persist(true);return false;
        }
        while(jobs.size()>500){
            Job tail=jobs.get(jobs.size()-1);
            if(tail.active()||tail.directWorkInUse)break;
            jobs.remove(jobs.size()-1);
            if(!tail.directWorkId.isEmpty())removeTree(directWork(tail));
        }
        persist();return true;
    }
    synchronized boolean enqueue(StreamManifest.Variant v,String agent,String ref,boolean audioOnly,String pageId,String pageKey){
        return enqueue(v,agent,ref,audioOnly,pageId,pageKey,"");
    }
    synchronized boolean enqueue(StreamManifest.Variant v,String agent,String ref,boolean audioOnly,String pageId,String pageKey,String pageUrl){
        String id=UUID.randomUUID().toString();
        Job j=new Job(id,(audioOnly?"MP3 · ":v.label+" · ")+(v.height>0?v.height+"p · ":"")+id.substring(0,8));
        j.pauseAllowed=true;j.audioOnly=audioOnly;j.sourceKey=MediaLibrary.hash(v.url+"|"+v.height+"|"+audioOnly);j.pageId=pageId;j.pageKey=pageKey;
        attachRetry(j,()->DownloadRetrySource.stream(v,pageUrl,agent,audioOnly));
        return submit(j,()->run(j,v,agent,ref));
    }
    synchronized boolean enqueueYouTube(YouTubeFormats.Choice choice,boolean audioOnly){
        return enqueueYouTube(choice,audioOnly,YouTubeFormats.url(choice.videoId));
    }
    synchronized boolean enqueueYouTube(YouTubeFormats.Choice choice,boolean audioOnly,String pageUrl){
        String id=UUID.randomUUID().toString();Job j=new Job(id,choice.title+(audioOnly?" · MP3":" · "+choice.video.height+"p · YouTube"));
        j.progressUnit="%";j.total=100;j.mime=audioOnly?"audio/mpeg":choice.ext.equals("webm")?"video/webm":"video/mp4";
        j.audioOnly=audioOnly;j.sourceKey=MediaLibrary.hash(choice.key()+"|"+audioOnly);
        attachRetry(j,()->DownloadRetrySource.youtube(choice.videoId,choice.key(),pageUrl,audioOnly));
        return submit(j,()->runYouTube(j,choice.videoId,choice.key()));
    }
    synchronized boolean enqueueDirect(String url,String agent,String ref,String title,String mime,boolean audioOnly){
        return enqueueDirect(url,agent,ref,title,mime,audioOnly,"","","");
    }
    synchronized boolean enqueueDirect(String url,String agent,String ref,String title,String mime,boolean audioOnly,String pageId,String pageKey){
        return enqueueDirect(url,agent,ref,title,mime,audioOnly,pageId,pageKey,"");
    }
    synchronized boolean enqueueDirect(String url,String agent,String ref,String title,String mime,boolean audioOnly,String pageId,String pageKey,String pageUrl){
        if(!BrowserSession.safeUrl(url))return false;
        String id=UUID.randomUUID().toString();Job j=new Job(id,title+(audioOnly?" · MP3":""));
        j.progressUnit="%";j.total=100;j.pauseAllowed=true;j.audioOnly=audioOnly;j.mime=mime;
        j.sourceKey=MediaLibrary.hash(url+"|"+audioOnly);j.pageId=pageId;j.pageKey=pageKey;
        attachRetry(j,()->DownloadRetrySource.direct(url,pageUrl,agent,title,mime,audioOnly));
        if(!j.retryBlob.isEmpty())j.directWorkId=j.id;
        return submit(j,()->runDirect(j,url,agent,ref,title,mime));
    }
    synchronized boolean retry(Job old){
        if(!jobs.contains(old)||!old.retryable())return false;
        DownloadRetrySource source=old.retrySource;
        Job job=new Job(UUID.randomUUID().toString(),old.title);
        job.sourceKey=old.sourceKey;job.pageId=old.pageId;job.pageKey=old.pageKey;
        job.audioOnly=source.audioOnly;job.mime=old.mime;
        job.pauseAllowed=!"YOUTUBE".equals(source.kind);
        if("DIRECT".equals(source.kind)||"YOUTUBE".equals(source.kind)){job.progressUnit="%";job.total=100;}
        attachRetry(job,()->source);
        if(!old.retryBlob.isEmpty()&&job.retryBlob.isEmpty())return false;
        if("DIRECT".equals(source.kind)&&!job.retryBlob.isEmpty()){
            job.directWorkId=old.cancelled||old.directWorkId.isEmpty()?job.id:old.directWorkId;
        }
        return submit(job,()->runRetry(job,source),old);
    }
    synchronized void resumeInterruptedDirect(){
        for(Job job:new ArrayList<>(jobs)){
            if(!job.resumeOnLaunch||!job.retryable()||!"DIRECT".equals(job.retrySource.kind))continue;
            File work=directWork(job);
            DirectDownloadCheckpoint checkpoint=new DirectDownloadCheckpoint(work,job.directWorkId,job.sourceKey);
            if(checkpoint.load(new File(work,"input"))!=null)retry(job);
            else job.resumeOnLaunch=false;
        }
    }
    private void runRetry(Job job,DownloadRetrySource source){
        String ref=MediaSelection.origin(source.page);
        switch(source.kind){
            case "DIRECT":runDirect(job,source.url,source.agent,ref,source.name,source.mime);return;
            case "HLS":run(job,source.hls(),source.agent,ref);return;
            case "YOUTUBE":
                runYouTube(job,YouTubeFormats.videoId(source.url),source.formatKey);return;
            case "DASH":
                try{
                    job.checkpoint();job.state="Se descarcă";
                    StreamNetwork.Manifest manifest=new StreamNetwork(source.agent,ref).manifest(source.url);
                    StreamManifest.Variant variant=source.dash(StreamManifest.dash(manifest.url,manifest.text));
                    run(job,variant,source.agent,ref);
                }catch(Exception|LinkageError failure){fail(job,"DASH",source.url,failure);persist();}
                return;
            default:fail(job,"Fișier",null,new IOException("Sursă de reîncercare indisponibilă."));persist();
        }
    }
    synchronized boolean enqueueExport(Uri uri,String title,String mime,long start,long end,int height,boolean audioOnly){
        if(uri==null||!"content".equals(uri.getScheme()))return false;
        Job j=new Job(UUID.randomUUID().toString(),title+(audioOnly?" · MP3":" · Export"));
        j.progressUnit="%";j.total=100;j.audioOnly=audioOnly;j.mime=audioOnly?"audio/mpeg":"video/mp4";
        j.sourceKey=MediaLibrary.hash(uri+"|"+start+"|"+end+"|"+height+"|"+audioOnly);
        return submit(j,()->runExport(j,uri,title,start,end,height));
    }
    synchronized void pause(Job j){if(jobs.contains(j)){j.togglePause();persist(true);}}
    synchronized void cancel(Job j){
        if(!jobs.contains(j)||!j.active())return;j.cancel();if(j.task!=null)j.task.cancel(true);
        if(!j.directWorkInUse&&!j.directWorkId.isEmpty())removeTree(directWork(j));
        j.error="Anulat de utilizator.";j.state="Eșuat";executor.purge();persist();
    }
    synchronized void cancelAll(String reason){
        for(Job j:jobs)if(j.active()){j.cancel();if(j.task!=null)j.task.cancel(true);j.error=reason;j.state="Eșuat";}
        executor.purge();persist();
    }
    private void publish(Job j,File file,String name,String mime)throws Exception{
        j.checkCancelled();j.pauseAllowed=false;j.state="Se asamblează";persist();
        String hash=MediaLibrary.hash(file);
        synchronized(libraryPublishLock){
            j.checkCancelled();MediaLibrary.Entry duplicate=library.duplicate(hash,null);
            if(duplicate!=null){j.uri=duplicate.uri;j.mime=duplicate.mime;j.bytes=file.length();j.done=j.total;j.error="Duplicat detectat • fișierul existent a fost păstrat.";j.state="Finalizat";return;}
            Uri u=MediaDestination.publish(context,file,name,mime,j.destination);
            if(j.cancelled){try{context.getContentResolver().delete(u,null,null);}catch(Exception ignored){}j.checkCancelled();}
            library.add(u,MediaDestination.safeName(name),mime,file.length(),hash,j.sourceKey);
            j.uri=u.toString();j.mime=mime;j.bytes=file.length();j.done=j.total;j.state="Finalizat";
        }
    }
    private static final Object libraryPublishLock=new Object();
    private File work(Job j)throws IOException{
        File dir=new File(new File(context.getCacheDir(),"stream-work"),j.id);
        if(!dir.mkdirs()&&!dir.isDirectory())throw new IOException("Nu există spațiu pentru fișiere temporare.");return dir;
    }
    private File directWork(Job j){
        return new File(new File(context.getCacheDir(),"stream-work"),j.directWorkId);
    }
    private void runDirect(Job j,String url,String agent,String ref,String name,String mime){
        File dir=null;
        DirectDownloadCheckpoint checkpoint=null;
        boolean downloaded=false;
        j.directWorkInUse=true;
        try{
            j.checkpoint();
            if(j.directWorkId.isEmpty())dir=work(j);
            else{
                dir=directWork(j);
                if(!dir.mkdirs()&&!dir.isDirectory())throw new IOException("Nu există spațiu pentru fișiere temporare.");
                checkpoint=new DirectDownloadCheckpoint(dir,j.directWorkId,j.sourceKey);
            }
            File video=new File(dir,"input");
            j.state="Se descarcă";
            DirectTransfer.download(url,agent,ref,video,j,checkpoint);
            downloaded=true;
            DirectTransfer.validate(video,mime);
            j.checkpoint();File output=video;
            if(mime.startsWith("image/")){
                android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();opts.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeFile(video.getPath(),opts);
                if(opts.outMimeType!=null&&opts.outMimeType.startsWith("image/")){mime=opts.outMimeType;String ext=android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);if(ext!=null)name=baseName(name)+"."+ext;}
            }
            if(j.audioOnly){j.pauseAllowed=false;j.state="Se convertește";output=new File(dir,"audio.mp3");Mp3Export.convert(video,output,j);DirectTransfer.validate(output,"audio/mpeg");name=baseName(name)+".mp3";mime="audio/mpeg";}
            publish(j,output,name,mime);
        }catch(Exception|LinkageError e){fail(j,"Fișier",url,e);}
        finally{
            boolean retain=checkpoint!=null&&!downloaded&&!j.cancelled&&DirectTransfer.retryable(j.httpStatus)&&
                checkpoint.load(new File(dir,"input"))!=null;
            if(dir!=null&&!retain)removeTree(dir);
            j.directWorkInUse=false;
            persist();
        }
    }
    private void runExport(Job j,Uri uri,String name,long start,long end,int height){
        File dir=null;try{
            j.checkCancelled();dir=work(j);j.state="Se convertește";File out=new File(dir,j.audioOnly?"output.mp3":"output.mp4");
            if(j.audioOnly){
                File in=new File(dir,"source");try(InputStream src=context.getContentResolver().openInputStream(uri);OutputStream copy=new FileOutputStream(in)){
                    if(src==null)throw new IOException("Fișier inaccesibil.");byte[] b=new byte[65536];int n;while((n=src.read(b))!=-1){j.checkCancelled();copy.write(b,0,n);}
                }
                Mp3Export.convert(in,out,j);
            }else VideoExport.convert(context,uri,out,start,end,height,j);
            DirectTransfer.validate(out,j.mime);publish(j,out,baseName(name)+"_"+j.id.substring(0,8)+(j.audioOnly?".mp3":".mp4"),j.mime);
        }catch(Exception|LinkageError e){fail(j,"Export media",null,e);}finally{if(dir!=null)removeTree(dir);persist();}
    }
    private static String baseName(String name){int k=name.lastIndexOf('.');return k>0?name.substring(0,k):name;}
    private void fail(Job j,String kind,String url,Throwable error){
        if(j.cancelled){j.state="Eșuat";return;}
        String reason=error instanceof StreamManifest.Unsupported?error.getMessage():error instanceof IOException?redactError(error):"Transfer sau conversie eșuată ("+error.getClass().getSimpleName()+").";
        if(error instanceof StreamManifest.Unsupported){int code=((StreamManifest.Unsupported)error).httpCode;j.httpStatus=code;if(code>0)reason=DownloadError.describe(code)+". "+DownloadError.suggestion(code);}
        j.error=reason;j.state="Eșuat";journal.event(kind,url,reason,"Verifică sesiunea, spațiul liber, folderul și compatibilitatea media. Reîncarcă pagina dacă sursa a expirat.");
    }
    private static String redactError(Throwable e){
        String message=e.getMessage();if(message==null||message.contains("://")||message.startsWith("/")||message.length()>180)return "Eroare de transfer sau stocare.";
        return message;
    }
    private static void removeTree(File f){
        if(f.isDirectory()){File[] children=f.listFiles();if(children!=null)for(File c:children)removeTree(c);}
        f.delete();
    }
    private static long sizeOf(File dir){
        File[] items=dir.listFiles();long size=0;
        if(items!=null)for(File f:items)if(f.isFile())size+=f.length();
        return size;
    }
    private void runYouTube(Job j,String videoId,String selectedKey){
        File dir=new File(new File(context.getCacheDir(),"stream-work"),"youtube-"+j.id);
        Uri published=null;
        try{
            j.checkCancelled();if(!dir.mkdirs())throw new IOException("Cache directory unavailable");
            j.state="Se descarcă";persist();
            // Revalidate public availability and absence of protected formats before transferring.
            YouTubeFormats.Choice choice=null;
            for(YouTubeFormats.Choice c:YouTubeEngine.resolve(context,videoId))if(c.key().equals(selectedKey)){choice=c;break;}
            if(choice==null)throw new YouTubeFormats.Failure("Rezoluția s-a schimbat. Reîncarcă pagina și alege din nou.");
            File video=new File(dir,"video."+choice.video.ext),output=video;
            if(j.audioOnly){
                YouTubeFormats.Track track=choice.audio!=null?choice.audio:choice.video;
                File input=new File(dir,"source."+track.ext);
                YouTubeEngine.download(context,choice.videoId,track,input,p->{j.done=Math.max(j.done,(int)(p*.85));j.bytes=sizeOf(dir);});
                j.checkCancelled();j.state="Se convertește";output=new File(dir,"output.mp3");Mp3Export.convert(input,output,j);DirectTransfer.validate(output,"audio/mpeg");
            }else{
                final boolean separate=choice.audio!=null;
                YouTubeEngine.download(context,choice.videoId,choice.video,video,p->{j.done=Math.max(j.done,(int)(p*(separate?.70:.97)));j.bytes=sizeOf(dir);});
                j.checkCancelled();
                if(separate){
                    File audio=new File(dir,"audio."+choice.audio.ext);
                    YouTubeEngine.download(context,choice.videoId,choice.audio,audio,p->{j.done=Math.max(j.done,70+(int)(p*.27));j.bytes=sizeOf(dir);});
                    j.checkCancelled();j.state="Se asamblează";persist();output=new File(dir,"final."+choice.ext);
                    mux(video,audio,output,choice.ext.equals("webm")?MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM:MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                }
                validateVideoAudio(output);
            }
            String name=MediaDestination.safeName(choice.title)+"_"+j.id.substring(0,8)+(j.audioOnly?".mp3":"."+choice.ext);
            publish(j,output,name,j.audioOnly?"audio/mpeg":j.mime);
        }catch(Exception|LinkageError e){
            if(published!=null)try{context.getContentResolver().delete(published,null,null);}catch(Exception ignored){}
            if(j.cancelled){j.state="Eșuat";return;}
            j.error=j.audioOnly&&e instanceof IOException?redactError(e):e instanceof StreamManifest.Unsupported?e.getMessage():YouTubeEngine.error(e);
            j.state="Eșuat";journal.event("YouTube",YouTubeFormats.url(videoId),j.error,"Reîncarcă pagina, verifică spațiul liber și folosește un clip public pentru care ai drept de descărcare.");
        }finally{removeTree(dir);persist();}
    }
    private StreamManifest.Track hlsTrack(StreamNetwork network,String url) throws IOException {
        StreamNetwork.Manifest m=network.manifest(url);
        List<StreamManifest.Variant> list=StreamManifest.hls(m.url,m.text);
        if(list.size()!=1||list.get(0).video==null)throw new StreamManifest.Unsupported("Manifest HLS imbricat neacceptat.");
        return list.get(0).video;
    }
    private void run(Job j,StreamManifest.Variant v,String agent,String ref){
        File video=null,audio=null,output=null;Uri published=null;
        try{
            j.checkpoint();j.state="Se descarcă";persist();
            StreamNetwork net=new StreamNetwork(agent,ref);
            StreamManifest.Track vt="HLS".equals(v.label)?hlsTrack(net,v.url):v.video;
            if(vt==null)throw new StreamManifest.Unsupported("Flux video indisponibil.");
            StreamManifest.Track at=v.audio!=null?v.audio:v.audioUrl==null?null:hlsTrack(net,v.audioUrl);
            j.total=vt.urls.size()+(at==null?0:at.urls.size());
            File dir=new File(context.getCacheDir(),"stream-work");if(!dir.exists()&&!dir.mkdirs())throw new IOException();
            video=File.createTempFile("video-",".tmp",dir);writeTrack(net,vt,video,j);
            if(at!=null){audio=File.createTempFile("audio-",".tmp",dir);writeTrack(net,at,audio,j);}
            j.checkpoint();j.pauseAllowed=false;j.state="Se asamblează";persist();
            if(audio!=null){output=File.createTempFile("mux-",".mp4",dir);mux(video,audio,output);}
            else{output=video;validateVideo(video);}
            boolean mp4=audio!=null||vt.mp4;
            if(j.audioOnly){
                j.state="Se convertește";File mp3=File.createTempFile("audio-",".mp3",dir);
                try{Mp3Export.convert(audio!=null?audio:output,mp3,j);DirectTransfer.validate(mp3,"audio/mpeg");publish(j,mp3,"SHIVA_"+j.id.substring(0,8)+".mp3","audio/mpeg");}finally{mp3.delete();}
            }else publish(j,output,"SHIVA_"+System.currentTimeMillis()+"_"+j.id.substring(0,8)+(mp4?".mp4":".ts"),mp4?"video/mp4":"video/mp2t");
        }catch(Exception|LinkageError e){
            fail(j,v.label,v.url,e);
        }finally{if(video!=null)video.delete();if(audio!=null)audio.delete();if(output!=null&&output!=video)output.delete();persist();}
    }
    private void writeTrack(StreamNetwork net,StreamManifest.Track track,File dest,Job j)throws IOException{
        try(RandomAccessFile out=new RandomAccessFile(dest,"rw")){
            byte[] buffer=new byte[65536];
            for(String u:track.urls){
                j.checkpoint();long begin=out.length();long bytesBefore=j.bytes;
                IOException last=null;boolean success=false;
                for(int attempt=0;attempt<4;attempt++){
                    j.checkpoint();out.setLength(begin);out.seek(begin);j.bytes=bytesBefore;
                    if(attempt>0){j.state="Reîncercare "+attempt;try{Thread.sleep(1000L*(1<<attempt));}catch(InterruptedException e){throw new IOException("Întrerupt.",e);}j.checkpoint();j.state="Se descarcă";}
                    try(StreamNetwork.Response r=net.open(u);InputStream in=r.c.getInputStream()){
                        long length=r.c.getContentLengthLong(),segment=0;int n;
                        while((n=in.read(buffer))!=-1){j.checkpoint();out.write(buffer,0,n);segment+=n;j.bytes+=n;}
                        if(segment==0||length>=0&&segment!=length)throw new IOException("Segment incomplet.");
                        success=true;break;
                    }catch(IOException e){last=e;if(e instanceof StreamManifest.Unsupported){int code=((StreamManifest.Unsupported)e).httpCode;if(code==0||!DirectTransfer.retryable(code))throw e;}j.checkCancelled();}
                }
                if(!success)throw last==null?new IOException("Segment indisponibil."):last;
                j.done++;
            }
        }
    }
    private static int findTrack(MediaExtractor e,String type){
        for(int i=0;i<e.getTrackCount();i++){String mime=e.getTrackFormat(i).getString(MediaFormat.KEY_MIME);if(mime!=null&&mime.startsWith(type))return i;}return -1;
    }
    private static void validateVideo(File file) throws IOException {
        MediaExtractor e=new MediaExtractor();
        try{e.setDataSource(file.getAbsolutePath());int index=findTrack(e,"video/");if(index<0)throw new StreamManifest.Unsupported("Rezultatul nu conține o pistă video validă.");e.selectTrack(index);if(e.getSampleTime()<0||(e.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new StreamManifest.Unsupported("Pista video este goală sau protejată.");}
        finally{e.release();}
    }
    private static void validateVideoAudio(File file)throws IOException{
        MediaExtractor e=new MediaExtractor();
        try{
            e.setDataSource(file.getAbsolutePath());int vi=findTrack(e,"video/"),ai=findTrack(e,"audio/");
            if(vi<0||ai<0)throw new StreamManifest.Unsupported("Fișierul final nu are ambele piste, video și audio.");
            for(int i:new int[]{vi,ai}){
                e.selectTrack(i);
                if(e.getSampleTime()<0||(e.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)
                    throw new StreamManifest.Unsupported("Pistă goală sau protejată.");
                e.unselectTrack(i);
            }
        }finally{e.release();}
    }
    private static void mux(File video,File audio,File output) throws IOException{
        mux(video,audio,output,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
    }
    private static void mux(File video,File audio,File output,int container) throws IOException{
        MediaExtractor v=new MediaExtractor(),a=new MediaExtractor();MediaMuxer mux=null;boolean success=false;
        try{
            v.setDataSource(video.getAbsolutePath());a.setDataSource(audio.getAbsolutePath());
            int vi=findTrack(v,"video/"),ai=findTrack(a,"audio/");if(vi<0||ai<0)throw new StreamManifest.Unsupported("Piste video/audio incompatibile cu MP4.");
            v.selectTrack(vi);a.selectTrack(ai);
            mux=new MediaMuxer(output.getAbsolutePath(),container);
            int vo=mux.addTrack(v.getTrackFormat(vi)),ao=mux.addTrack(a.getTrackFormat(ai));mux.start();
            long v0=v.getSampleTime(),a0=a.getSampleTime();if(v0<0||a0<0)throw new StreamManifest.Unsupported("Pistă video/audio goală.");
            long origin=Math.min(v0,a0);
            ByteBuffer buffer=ByteBuffer.allocate(16*1024*1024);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(v.getSampleTime()>=0||a.getSampleTime()>=0){
                boolean isVideo=a.getSampleTime()<0||(v.getSampleTime()>=0&&v.getSampleTime()<=a.getSampleTime());
                MediaExtractor e=isVideo?v:a;long count=e.getSampleSize();
                if(count<0||count>buffer.capacity()||(e.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new StreamManifest.Unsupported("Eșantion incompatibil sau protejat.");
                buffer.clear();int read=e.readSampleData(buffer,0);if(read<0)throw new IOException();
                info.set(0,read,e.getSampleTime()-origin,(e.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
                mux.writeSampleData(isVideo?vo:ao,buffer,info);e.advance();
            }
            mux.stop();success=true;
        }finally{
            v.release();a.release();if(mux!=null)try{mux.release();}catch(Exception ignored){}
            if(!success)output.delete();
        }
    }
}
