package org.shiva.video;

import android.webkit.CookieManager;
import android.graphics.BitmapFactory;
import java.io.*;
import java.net.*;
import java.util.regex.*;

/** Normal HTTPS transfer; a partial file is only appended with a proven Range and validator. */
final class DirectTransfer {
    static boolean retryable(int status){return status==0||status==408||status>=500&&status<=599;}
    static long rangeTotal(String value,long start){
        if(value==null)return -1;
        try{Matcher m=Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matcher(value);
            if(!m.matches())return -1;long a=Long.parseLong(m.group(1)),b=Long.parseLong(m.group(2)),t=Long.parseLong(m.group(3));
            return a==start&&b>=a&&t>b?t:-1;
        }catch(Exception e){return -1;}
    }
    private static HttpURLConnection connect(String requested,String agent,String referer,long offset,String validator,String method)throws IOException{
        String target=StreamManifest.resolve(requested,requested);
        for(int i=0;i<6;i++){
            HttpURLConnection c=(HttpURLConnection)new URL(target).openConnection();
            try{
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(20000);
                c.setRequestMethod(method);c.setRequestProperty("User-Agent",agent);c.setRequestProperty("Accept-Encoding","identity");
                if(referer!=null)c.setRequestProperty("Referer",referer);
                String cookies=CookieManager.getInstance().getCookie(target);if(cookies!=null&&!cookies.isEmpty())c.setRequestProperty("Cookie",cookies);
                if(offset>0&&validator!=null){c.setRequestProperty("Range","bytes="+offset+"-");c.setRequestProperty("If-Range",validator);}
                int code=c.getResponseCode();
                if(code==301||code==302||code==303||code==307||code==308){String next=c.getHeaderField("Location");if(next==null)throw new IOException("Redirecționare fără destinație.");target=StreamManifest.resolve(target,next);c.disconnect();continue;}
                return c;
            }catch(IOException|RuntimeException e){c.disconnect();throw e;}
        }
        throw new IOException("Prea multe redirecționări.");
    }
    static long estimate(String url,String agent,String ref)throws IOException{
        HttpURLConnection c=connect(url,agent,ref,0,null,"HEAD");
        try{return c.getResponseCode()==200?c.getContentLengthLong():-1;}finally{c.disconnect();}
    }
    static void download(String url,String agent,String ref,File output,StreamDownloads.Job job,
                         DirectDownloadCheckpoint checkpoint)throws Exception{
        DirectDownloadCheckpoint.State saved=checkpoint==null?null:checkpoint.load(output);
        String validator=saved==null?null:saved.validator,target=saved==null?null:saved.target;
        long expected=saved==null?-1:saved.length;
        job.progressUnit="%";job.total=100;
        job.directNetworkBytes=0;
        IOException last=null;
        for(int attempt=0;attempt<4;attempt++){
            job.checkpoint();if(attempt>0){job.state="Reîncercare "+attempt;for(int sec=0;sec<(1<<attempt);sec++){job.checkpoint();Thread.sleep(1000);}job.state="Se descarcă";}
            long offset=output.exists()&&validator!=null?output.length():0;
            HttpURLConnection c=null;
            try{
                c=connect(url,agent,ref,offset,validator,"GET");int status=c.getResponseCode();
                if(status==416&&offset>0){
                    if(checkpoint!=null)checkpoint.clear();
                    validator=null;target=null;expected=-1;
                    throw new IOException("Serverul a refuzat octetul de reluare.");
                }
                if(status!=200&&status!=206)throw new StreamManifest.Unsupported("HTTP "+status+" • serverul nu oferă acces la fișier.",status);
                String type=c.getContentType();if(type!=null&&(type.startsWith("text/")||type.contains("json")||type.contains("xml")))throw new StreamManifest.Unsupported("Serverul a returnat o pagină, nu un fișier media.");
                String e=c.getHeaderField("ETag"),modified=c.getHeaderField("Last-Modified");
                String next=e!=null&&!e.startsWith("W/")?e:modified;
                long length=c.getContentLengthLong();
                String finalTarget=MediaLibrary.hash(c.getURL().toExternalForm());
                if(status==206){
                    long all=rangeTotal(c.getHeaderField("Content-Range"),offset);
                    if(offset<=0||all<0||next==null||!next.equals(validator)||!finalTarget.equals(target)||expected>=0&&all!=expected){
                        if(checkpoint!=null)checkpoint.clear();
                        validator=null;target=null;expected=-1;
                        throw new IOException("Sursa s-a schimbat. Descărcarea va porni de la început.");
                    }
                    expected=all;
                }else{offset=0;expected=length;validator=next;target=finalTarget;}
                try(RandomAccessFile out=new RandomAccessFile(output,"rw")){
                    if(offset==0){
                        if(checkpoint!=null)checkpoint.clear();
                        out.setLength(0);
                        if(checkpoint!=null)checkpoint.save(e,target,expected);
                    }
                    out.seek(offset);byte[] b=new byte[65536];int n;job.bytes=offset;
                    job.expectedBytes=expected;
                    try(InputStream in=c.getInputStream()){
                        while((n=in.read(b))!=-1){job.checkpoint();out.write(b,0,n);job.bytes+=n;job.directNetworkBytes+=n;
                            if(expected>0)job.done=(int)Math.min(99,job.bytes*100.0/expected);}
                    }
                }
                if(output.length()==0||expected>=0&&output.length()!=expected)throw new IOException("Transfer incomplet.");
                job.done=99;return;
            }catch(IOException e){
                last=e;if(job.cancelled)throw e;
                if(e instanceof StreamManifest.Unsupported){int status=((StreamManifest.Unsupported)e).httpCode;if(status==0||!retryable(status))throw e;}
            }finally{if(c!=null)c.disconnect();}
        }
        throw last==null?new IOException("Transfer eșuat."):last;
    }
    static void validate(File file,String mime)throws IOException{
        if(mime.startsWith("image/")){
            BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),opts);
            if(opts.outWidth<=0||opts.outHeight<=0)throw new IOException("Fișierul primit nu este o imagine decodabilă.");return;
        }
        android.media.MediaExtractor e=new android.media.MediaExtractor();
        try{e.setDataSource(file.getAbsolutePath());String prefix=mime.startsWith("audio/")?"audio/":"video/";
            for(int i=0;i<e.getTrackCount();i++){
                String type=e.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME);
                if(type!=null&&type.startsWith(prefix)){e.selectTrack(i);
                    if(e.getSampleTime()>=0&&(e.getSampleFlags()&android.media.MediaExtractor.SAMPLE_FLAG_ENCRYPTED)==0)return;
                    e.unselectTrack(i);}
            }
            throw new IOException("Fișier fără pistă media validă sau protejată.");
        }finally{e.release();}
    }
}
