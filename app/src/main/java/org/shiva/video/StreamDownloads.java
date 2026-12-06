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
        volatile int done,total;
        volatile String progressUnit="segmente";
        volatile long bytes;
        Job(String id,String title){this.id=id;this.title=title;}
        boolean active(){return state.equals("În așteptare")||state.equals("Se descarcă")||state.equals("Se asamblează");}
        String fingerprint(){return id+"|"+state+"|"+done+"|"+total+"|"+bytes+"|"+error;}
    }
    private static StreamDownloads singleton;
    static synchronized StreamDownloads get(Context context){if(singleton==null)singleton=new StreamDownloads(context.getApplicationContext());return singleton;}
    private final Context context;
    private final DiagnosticJournal journal;
    private final SharedPreferences history;
    private final List<Job> jobs=new ArrayList<>();
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(8));
    private StreamDownloads(Context c){
        context=c;journal=new DiagnosticJournal(c);history=c.getSharedPreferences("stream_downloads",Context.MODE_PRIVATE);
        try{
            JSONArray a=new JSONArray(history.getString("history","[]"));
            for(int i=0;i<a.length();i++){
                JSONObject o=a.getJSONObject(i);Job j=new Job(o.getString("id"),o.getString("title"));
                j.state=o.getString("state");j.error=o.optString("error");j.uri=o.optString("uri");j.mime=o.optString("mime","video/mp4");j.bytes=o.optLong("bytes");
                j.done=o.optInt("done");j.total=o.optInt("total");j.progressUnit=o.optString("progressUnit","segmente");
                if(j.active()){j.state="Eșuat";j.error="Aplicația a fost închisă înainte de finalizare. Repornește descărcarea.";}
                jobs.add(j);
            }
        }catch(Exception ignored){}
        File dir=new File(c.getCacheDir(),"stream-work");File[] stale=dir.listFiles();
        if(stale!=null)for(File f:stale)removeTree(f);
        persist();
    }
    synchronized List<Job> snapshot(){return new ArrayList<>(jobs);}
    private synchronized void persist(){
        JSONArray a=new JSONArray();
        for(Job j:jobs)try{JSONObject o=new JSONObject();o.put("id",j.id);o.put("title",j.title);o.put("state",j.state);o.put("error",j.error);
            o.put("uri",j.uri);o.put("mime",j.mime);o.put("bytes",j.bytes);o.put("done",j.done);o.put("total",j.total);o.put("progressUnit",j.progressUnit);a.put(o);}catch(JSONException ignored){}
        history.edit().putString("history",a.toString()).apply();
    }
    synchronized boolean enqueue(StreamManifest.Variant v,String agent){
        if(executor.getQueue().remainingCapacity()==0)return false;
        String id=UUID.randomUUID().toString();
        Job j=new Job(id,v.label+" · "+(v.height>0?v.height+"p · ":"")+id.substring(0,8));
        jobs.add(0,j);
        while(jobs.size()>100){int k=jobs.size()-1;if(jobs.get(k).active())break;jobs.remove(k);}
        persist();executor.execute(()->run(j,v,agent));return true;
    }
    synchronized boolean enqueueYouTube(YouTubeFormats.Choice choice){
        if(executor.getQueue().remainingCapacity()==0)return false;
        String id=UUID.randomUUID().toString();
        Job j=new Job(id,choice.title+" · "+choice.video.height+"p · YouTube");
        j.progressUnit="%";j.total=100;j.mime=choice.ext.equals("webm")?"video/webm":"video/mp4";
        jobs.add(0,j);
        while(jobs.size()>100&&!jobs.get(jobs.size()-1).active())jobs.remove(jobs.size()-1);
        persist();executor.execute(()->runYouTube(j,choice));return true;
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
    private void runYouTube(Job j,YouTubeFormats.Choice selected){
        File dir=new File(new File(context.getCacheDir(),"stream-work"),"youtube-"+j.id);
        Uri published=null;
        try{
            if(!dir.mkdirs())throw new IOException("Cache directory unavailable");
            j.state="Se descarcă";persist();
            // Revalidate public availability and absence of protected formats before transferring.
            YouTubeFormats.Choice choice=null;
            for(YouTubeFormats.Choice c:YouTubeEngine.resolve(context,selected.videoId))if(c.key().equals(selected.key())){choice=c;break;}
            if(choice==null)throw new YouTubeFormats.Failure("Rezoluția s-a schimbat. Reîncarcă pagina și alege din nou.");
            File video=new File(dir,"video."+choice.video.ext);
            File output=video;
            final boolean separate=choice.audio!=null;
            YouTubeEngine.download(context,choice.videoId,choice.video,video,p->{
                j.done=Math.max(j.done,(int)(p*(separate?.70:.97)));j.bytes=sizeOf(dir);
            });
            if(separate){
                File audio=new File(dir,"audio."+choice.audio.ext);
                YouTubeEngine.download(context,choice.videoId,choice.audio,audio,p->{
                    j.done=Math.max(j.done,70+(int)(p*.27));j.bytes=sizeOf(dir);
                });
                j.state="Se asamblează";persist();
                output=new File(dir,"final."+choice.ext);
                mux(video,audio,output,choice.ext.equals("webm")?MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM:MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            }
            validateVideoAudio(output);
            j.state="Se asamblează";j.done=98;persist();
            ContentValues values=new ContentValues();
            String title=choice.title.replaceAll("[^\\p{L}\\p{N}._ -]","_").trim();
            if(title.isEmpty())title="YouTube";if(title.length()>90)title=title.substring(0,90);
            values.put(MediaStore.Downloads.DISPLAY_NAME,title+"_"+j.id.substring(0,8)+"."+choice.ext);
            values.put(MediaStore.Downloads.MIME_TYPE,j.mime);
            values.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING,1);
            ContentResolver cr=context.getContentResolver();
            published=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);if(published==null)throw new IOException();
            try(InputStream in=new FileInputStream(output);OutputStream out=cr.openOutputStream(published)){
                if(out==null)throw new IOException();byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            }
            ContentValues ready=new ContentValues();ready.put(MediaStore.Downloads.IS_PENDING,0);
            if(cr.update(published,ready,null,null)!=1)throw new IOException();
            j.uri=published.toString();j.bytes=output.length();j.done=100;j.state="Finalizat";published=null;
        }catch(Exception|LinkageError e){
            if(published!=null)try{context.getContentResolver().delete(published,null,null);}catch(Exception ignored){}
            j.error=e instanceof StreamManifest.Unsupported?e.getMessage():YouTubeEngine.error(e);
            j.state="Eșuat";journal.event("YouTube",YouTubeFormats.url(selected.videoId),j.error,"Reîncarcă pagina, verifică spațiul liber și folosește un clip public pentru care ai drept de descărcare.");
        }finally{removeTree(dir);persist();}
    }
    private StreamManifest.Track hlsTrack(StreamNetwork network,String url) throws IOException {
        StreamNetwork.Manifest m=network.manifest(url);
        List<StreamManifest.Variant> list=StreamManifest.hls(m.url,m.text);
        if(list.size()!=1||list.get(0).video==null)throw new StreamManifest.Unsupported("Manifest HLS imbricat neacceptat.");
        return list.get(0).video;
    }
    private void run(Job j,StreamManifest.Variant v,String agent){
        File video=null,audio=null,output=null;Uri published=null;
        try{
            j.state="Se descarcă";persist();
            StreamNetwork net=new StreamNetwork(agent);
            StreamManifest.Track vt=v.video!=null?v.video:hlsTrack(net,v.url);
            StreamManifest.Track at=v.audio!=null?v.audio:v.audioUrl==null?null:hlsTrack(net,v.audioUrl);
            j.total=vt.urls.size()+(at==null?0:at.urls.size());
            File dir=new File(context.getCacheDir(),"stream-work");if(!dir.exists()&&!dir.mkdirs())throw new IOException();
            video=File.createTempFile("video-",".tmp",dir);writeTrack(net,vt,video,j);
            if(at!=null){audio=File.createTempFile("audio-",".tmp",dir);writeTrack(net,at,audio,j);}
            j.state="Se asamblează";persist();
            if(audio!=null){output=File.createTempFile("mux-",".mp4",dir);mux(video,audio,output);}
            else{output=video;validateVideo(video);}
            boolean mp4=audio!=null||vt.mp4;
            j.mime=mp4?"video/mp4":"video/mp2t";
            ContentValues values=new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME,"SHIVA_"+System.currentTimeMillis()+"_"+j.id.substring(0,8)+(mp4?".mp4":".ts"));
            values.put(MediaStore.Downloads.MIME_TYPE,j.mime);
            values.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING,1);
            ContentResolver cr=context.getContentResolver();
            published=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);if(published==null)throw new IOException();
            try(InputStream in=new FileInputStream(output);OutputStream out=cr.openOutputStream(published)){
                if(out==null)throw new IOException();byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            }
            ContentValues ready=new ContentValues();ready.put(MediaStore.Downloads.IS_PENDING,0);if(cr.update(published,ready,null,null)!=1)throw new IOException();
            j.uri=published.toString();j.state="Finalizat";j.bytes=output.length();published=null;
        }catch(Exception e){
            if(published!=null)try{context.getContentResolver().delete(published,null,null);}catch(Exception ignored){}
            j.error=e instanceof StreamManifest.Unsupported?e.getMessage():"Transfer sau asamblare eșuată ("+e.getClass().getSimpleName()+").";
            j.state="Eșuat";journal.event(v.label,v.url,j.error,"Verifică sesiunea, spațiul liber și formatul sursei. Nu se ocolesc restricțiile de acces.");
        }finally{if(video!=null)video.delete();if(audio!=null)audio.delete();if(output!=null&&output!=video)output.delete();persist();}
    }
    private void writeTrack(StreamNetwork net,StreamManifest.Track track,File dest,Job j) throws IOException{
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(dest))){
            byte[] buffer=new byte[65536];
            for(String u:track.urls){
                long segment=0;
                try(StreamNetwork.Response r=net.open(u);InputStream in=r.c.getInputStream()){
                    long length=r.c.getContentLengthLong();int n;
                    while((n=in.read(buffer))!=-1){
                        if(Thread.currentThread().isInterrupted())throw new IOException();
                        out.write(buffer,0,n);segment+=n;j.bytes+=n;
                    }
                    if(segment==0||length>=0&&segment!=length)throw new StreamManifest.Unsupported("Segment gol sau incomplet.");
                }
                j.done++;
            }
        }
    }
    private static int findTrack(MediaExtractor e,String type){
        for(int i=0;i<e.getTrackCount();i++){String mime=e.getTrackFormat(i).getString(MediaFormat.KEY_MIME);if(mime!=null&&mime.startsWith(type))return i;}return -1;
    }
    private static void validateVideo(File file) throws IOException {
        MediaExtractor e=new MediaExtractor();
        try{e.setDataSource(file.getAbsolutePath());int index=findTrack(e,"video/");if(index<0)throw new StreamManifest.Unsupported("Rezultatul nu conține o pistă video validă.");e.selectTrack(index);if(e.getSampleTime()<0)throw new StreamManifest.Unsupported("Pista video este goală.");}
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
