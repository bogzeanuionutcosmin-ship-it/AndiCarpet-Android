package org.shiva.video;

import java.io.*;
import java.util.*;

/** Minimal retry recipe; no cookie, password, authorization header, or segment list is serialized. */
final class DownloadRetrySource {
    final String kind,url,page,agent,name,mime,audioUrl,formatKey;
    final boolean audioOnly;
    final int width,height;
    final long bandwidth;

    private DownloadRetrySource(String kind,String url,String page,String agent,String name,String mime,
                                String audioUrl,String formatKey,boolean audioOnly,int width,int height,long bandwidth){
        this.kind=kind;this.url=url;this.page=page;this.agent=agent;this.name=name;this.mime=mime;
        this.audioUrl=audioUrl;this.formatKey=formatKey;this.audioOnly=audioOnly;
        this.width=width;this.height=height;this.bandwidth=bandwidth;
    }
    private static String text(String value,int limit){
        if(value==null)return "";
        if(value.length()>limit||value.indexOf('\r')>=0||value.indexOf('\n')>=0||value.indexOf(0)>=0)
            throw new IllegalArgumentException("Invalid retry metadata");
        return value;
    }
    private static String media(String url){
        try{
            if(!BrowserSession.safeUrl(url)||BrowserAuthentication.sensitive(url))throw new IOException();
            return StreamManifest.resolve(url,url);
        }catch(IOException|RuntimeException e){throw new IllegalArgumentException("Invalid retry source");}
    }
    private static String page(String url){
        if(BrowserAuthentication.sensitive(url))throw new IllegalArgumentException("Authentication page");
        return BrowserSession.safeUrl(url)?url:"";
    }
    static DownloadRetrySource direct(String url,String page,String agent,String name,String mime,boolean audioOnly){
        return new DownloadRetrySource("DIRECT",media(url),page(page),text(agent,4096),text(name,512),text(mime,128),"","",audioOnly,0,0,0);
    }
    static DownloadRetrySource stream(StreamManifest.Variant v,String page,String agent,boolean audioOnly){
        if(!"HLS".equals(v.label)&&!"DASH".equals(v.label))throw new IllegalArgumentException("Unsupported stream");
        return new DownloadRetrySource(v.label,media(v.url),page(page),text(agent,4096),"","",
                v.audioUrl==null?"":media(v.audioUrl),"",audioOnly,v.width,v.height,v.bandwidth);
    }
    static DownloadRetrySource youtube(String id,String key,String page,boolean audioOnly){
        if(id==null||!id.matches("[A-Za-z0-9_-]{11}")||key==null||
                !key.matches("yt:"+id+":[A-Za-z0-9_.-]{1,60}(:[A-Za-z0-9_.-]{1,60})?"))
            throw new IllegalArgumentException("Invalid video format");
        return new DownloadRetrySource("YOUTUBE","https://www.youtube.com/watch?v="+id,page(page),"","","","",key,audioOnly,0,0,0);
    }
    boolean canRetry(int http){
        // Authentication and expired/removed resources require the ordinary source page,
        // never repeating or circumventing a refusal.
        return http!=401&&http!=403&&http!=404&&http!=410&&http!=451;
    }
    StreamManifest.Variant hls(){
        if(!"HLS".equals(kind))throw new IllegalStateException();
        return new StreamManifest.Variant(url,audioUrl.isEmpty()?null:audioUrl,"HLS",width,height,bandwidth,null,null);
    }
    StreamManifest.Variant dash(List<StreamManifest.Variant> variants)throws IOException{
        if(!"DASH".equals(kind))throw new IllegalStateException();
        StreamManifest.Variant match=null;
        for(StreamManifest.Variant v:variants){
            if(!"DASH".equals(v.label)||v.width!=width||v.height!=height||v.bandwidth!=bandwidth||v.video==null)continue;
            if(match!=null)throw new StreamManifest.Unsupported("Rezoluție ambiguă. Deschide pagina sursă și alege din nou.");
            match=v;
        }
        if(match==null)throw new StreamManifest.Unsupported("Rezoluția s-a schimbat. Deschide pagina sursă și alege din nou.");
        return match;
    }
    byte[] encode()throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(data)){
            out.writeInt(1);
            for(String s:new String[]{kind,url,page,agent,name,mime,audioUrl,formatKey})out.writeUTF(s);
            out.writeBoolean(audioOnly);out.writeInt(width);out.writeInt(height);out.writeLong(bandwidth);
        }
        return data.toByteArray();
    }
    static DownloadRetrySource decode(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>260000)throw new IOException("Invalid retry data");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes))){
            if(in.readInt()!=1)throw new IOException("Invalid retry version");
            String kind=in.readUTF(),url=in.readUTF(),page=in.readUTF(),agent=in.readUTF(),name=in.readUTF(),mime=in.readUTF(),audio=in.readUTF(),key=in.readUTF();
            boolean mp3=in.readBoolean();int w=in.readInt(),h=in.readInt();long rate=in.readLong();
            if(in.read()!=-1||w<0||h<0||rate<0)throw new IOException("Invalid retry data");
            switch(kind){
                case "DIRECT":return direct(url,page,agent,name,mime,mp3);
                case "HLS":case "DASH":return stream(new StreamManifest.Variant(url,audio.isEmpty()?null:audio,kind,w,h,rate,null,null),page,agent,mp3);
                case "YOUTUBE":
                    String prefix="https://www.youtube.com/watch?v=";
                    if(!url.startsWith(prefix))throw new IOException("Invalid video source");
                    return youtube(url.substring(prefix.length()),key,page,mp3);
                default:throw new IOException("Unknown retry kind");
            }
        }catch(IllegalArgumentException ex){throw new IOException("Invalid retry metadata");}
    }
}
