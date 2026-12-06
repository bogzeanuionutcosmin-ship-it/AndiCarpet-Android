package org.shiva.video;

import android.content.Context;
import android.os.Build;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLResponse;
import kotlin.Unit;
import org.json.JSONObject;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.DoubleConsumer;

/** Pinned, on-device engine. No runtime engine downloads, custom extractor arguments or exported cookies. */
final class YouTubeEngine {
    static final String VERSION="2026.12.06";
    static final String SHA256="72dc239eb5d7706361f166198753981d5353ef2d44672d0a5034a57ce595b26d";
    private static boolean ready;
    private static synchronized void initialize(Context context)throws Exception{
        if(ready)return;
        Context c=context.getApplicationContext();
        File dir=new File(c.getNoBackupFilesDir(),"youtubedl-android/yt-dlp");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Engine directory unavailable");
        File target=new File(dir,"yt-dlp"),temp=new File(dir,"yt-dlp.pending");
        // Adapt library's canonical install directory to our signed APK's verified zip.
        if(!target.isFile()||!SHA256.equals(hash(target))){
            try{
                try(InputStream in=c.getResources().openRawResource(R.raw.shiva_ytdlp);OutputStream out=new FileOutputStream(temp)){
                    byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
                }
                if(!SHA256.equals(hash(temp)))throw new IOException("Engine integrity check failed");
                if(!temp.renameTo(target))throw new IOException("Engine install failed");
            }finally{temp.delete();}
        }
        YoutubeDL.getInstance().init(c);
        ready=true;
    }
    private static String hash(File file)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}
        StringBuilder s=new StringBuilder();for(byte b:md.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
    }
    private static YoutubeDLRequest request(String id){
        return new YoutubeDLRequest(YouTubeFormats.url(id))
            .addOption("--ignore-config").addOption("--no-playlist")
            .addOption("--no-cookies").addOption("--no-cookies-from-browser")
            .addOption("--no-geo-bypass").addOption("--age-limit",17)
            .addOption("--match-filters","availability = public & age_limit < 18 & !is_live")
            .addOption("--socket-timeout",20).addOption("--retries",2)
            .addOption("--fragment-retries",2).addOption("--extractor-retries",1)
            .addOption("--no-warnings");
    }
    static List<YouTubeFormats.Choice> resolve(Context c,String id)throws Exception{
        initialize(c);
        YoutubeDLRequest req=request(id).addOption("--dump-single-json").addOption("--skip-download");
        YoutubeDLResponse response=YoutubeDL.getInstance().execute(req,UUID.randomUUID().toString(),false,null);
        String out=response.getOut().trim();
        if(out.isEmpty()||out.equals("null"))throw new YouTubeFormats.Failure("Clipul nu este disponibil public pentru descărcare compatibilă.");
        return YouTubeFormats.parse(id,new JSONObject(out),Build.VERSION.SDK_INT);
    }
    static void download(Context c,String id,YouTubeFormats.Track track,File dest,DoubleConsumer progress)throws Exception{
        initialize(c);
        YoutubeDLRequest request=request(id)
            .addOption("-f",track.selector())
            .addOption("-o",dest.getAbsolutePath())
            .addOption("--no-mtime").addOption("--no-overwrites").addOption("--fixup","never")
            .addOption("--newline").addOption("--progress");
        YoutubeDL.getInstance().execute(request,UUID.randomUUID().toString(),false,(percentage,eta,line)->{
            if(percentage!=null&&Float.isFinite(percentage)&&percentage>=0)progress.accept(Math.min(100.0,percentage));
            return Unit.INSTANCE;
        });
        if(!dest.isFile()||dest.length()<512)throw new YouTubeFormats.Failure("Motorul nu a produs o pistă media completă.");
    }
    static String error(Throwable e){
        if(e instanceof YouTubeFormats.Failure)return e.getMessage();
        if(e instanceof InterruptedException)return "Operațiune întreruptă.";
        String raw=String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        // Never log a complete command, signed media URL, cookie or raw extractor output.
        if(raw.contains("sign in")||raw.contains("login")||raw.contains("private")||raw.contains("members-only")||raw.contains("age-restrict")||raw.contains("not a bot"))
            return "YouTube solicită autentificare/verificare sau restricționează accesul; operațiunea a fost oprită.";
        if(raw.contains("403")||raw.contains("forbidden")||raw.contains("429"))return "YouTube a refuzat cererea (HTTP 403/429). Nu se ocolește restricția.";
        if(raw.contains("requested format")||raw.contains("no video formats"))return "Formatul selectat nu mai este disponibil.";
        if(raw.contains("timed out")||raw.contains("timeout"))return "Timeout de rețea la YouTube.";
        if(raw.contains("quickjs")||raw.contains("javascript")||raw.contains("permission denied")||raw.contains("cannot execute")||raw.contains("initialize")||raw.contains("engine"))
            return "Motorul video nu a putut fi inițializat sau rulat.";
        if(raw.contains("no space"))return "Spațiu de stocare insuficient.";
        return "Motor video: "+e.getClass().getSimpleName()+". Actualizează aplicația sau încearcă alt clip public.";
    }
}
