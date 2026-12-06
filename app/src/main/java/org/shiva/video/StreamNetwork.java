package org.shiva.video;

import android.webkit.CookieManager;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Only ordinary HTTPS GETs. Cookies are scoped afresh to each actual destination. */
final class StreamNetwork {
    static final class Response implements Closeable {
        final HttpURLConnection c;final String url;
        Response(HttpURLConnection c,String url){this.c=c;this.url=url;}
        @Override public void close(){c.disconnect();}
    }
    static final class Manifest {
        final String url,text;
        Manifest(String u,String t){url=u;text=t;}
    }
    private final String agent,referer;
    StreamNetwork(String agent,String referer){this.agent=agent;this.referer=MediaSelection.origin(referer);}
    Response open(String requested) throws IOException {
        String url=StreamManifest.resolve(requested,requested);
        for(int i=0;i<6;i++){
            HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
            try{
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent",agent);c.setUseCaches(false);
                if(referer!=null)c.setRequestProperty("Referer",referer);
                String cookies=CookieManager.getInstance().getCookie(url);
                if(cookies!=null&&!cookies.isEmpty())c.setRequestProperty("Cookie",cookies);
                int code=c.getResponseCode();
                if(code==301||code==302||code==303||code==307||code==308){
                    String next=c.getHeaderField("Location");if(next==null)throw new StreamManifest.Unsupported("Redirecționare fără destinație.");
                    url=StreamManifest.resolve(url,next);c.disconnect();continue;
                }
                if(code!=200)throw new StreamManifest.Unsupported(DownloadError.describe(code)+". "+DownloadError.suggestion(code),code);
                String content=c.getContentType();
                if(content!=null&&(content.toLowerCase(Locale.ROOT).startsWith("text/html")||content.toLowerCase(Locale.ROOT).startsWith("application/json")))
                    throw new StreamManifest.Unsupported("Serverul a returnat o pagină web sau JSON, nu media.");
                return new Response(c,url);
            }catch(IOException|RuntimeException e){c.disconnect();throw e;}
        }
        throw new StreamManifest.Unsupported("Prea multe redirecționări.");
    }
    Manifest manifest(String url) throws IOException {
        try(Response r=open(url);InputStream in=r.c.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(data.size()+n>2*1024*1024)throw new StreamManifest.Unsupported("Manifest prea mare.");data.write(buf,0,n);}
            return new Manifest(r.url,new String(data.toByteArray(),StandardCharsets.UTF_8));
        }
    }
}
