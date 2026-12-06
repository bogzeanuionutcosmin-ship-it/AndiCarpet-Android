package org.shiva.video;

import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Documented SerpApi local image upload + exact-match search. No provider WebViews. */
final class ReverseSearchApi {
    static final class Match {
        final String url,title;
        Match(String url,String title){this.url=url;this.title=title;}
    }
    static final class Failure extends IOException {
        Failure(String message){super(message);}
    }
    private final String key;
    ReverseSearchApi(String key){this.key=key;}
    private static final int MAX_RESPONSE=4*1024*1024;
    private static String enc(String s)throws UnsupportedEncodingException{return URLEncoder.encode(s,"UTF-8");}
    private static HttpURLConnection connect(String path)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL("https://serpapi.com"+path).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(35000);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept","application/json");c.setUseCaches(false);
        return c;
    }
    private static void write(OutputStream o,String s)throws IOException{o.write(s.getBytes(StandardCharsets.UTF_8));}
    String upload(byte[] jpg)throws Exception{
        if(jpg.length==0||jpg.length>490000)throw new Failure("Imaginea depășește limita API.");
        String boundary="shiva-"+UUID.randomUUID();
        HttpURLConnection c=connect("/image");
        try{
            c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            try(OutputStream o=c.getOutputStream()){
                write(o,"--"+boundary+"\r\nContent-Disposition: form-data; name=\"api_key\"\r\n\r\n"+key+"\r\n");
                write(o,"--"+boundary+"\r\nContent-Disposition: form-data; name=\"image\"; filename=\"search.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n");
                o.write(jpg);write(o,"\r\n--"+boundary+"--\r\n");
            }
            JSONObject j=response(c);String id=j.optString("image_id","");
            if(id.isEmpty()||id.length()>1024)throw new Failure("API nu a returnat un ID de imagine.");
            return id;
        }finally{c.disconnect();}
    }
    List<Match> search(ReverseSearchPlan.Engine engine,String id)throws Exception{
        String path="/search.json?engine="+engine.id+"&image_id="+enc(id)+"&api_key="+enc(key);
        if(engine==ReverseSearchPlan.Engine.GOOGLE)path+="&type=exact_matches&safe=active";
        HttpURLConnection c=connect(path);
        try{return parse(engine,response(c));}finally{c.disconnect();}
    }
    private static JSONObject response(HttpURLConnection c)throws Exception{
        int code=c.getResponseCode();
        if(code==401||code==403)throw new Failure("Cheie API invalidă sau acces refuzat (HTTP "+code+").");
        if(code==429||code==402)throw new Failure("Limită, cotă sau plată API (HTTP "+code+").");
        if(code<200||code>=300)throw new Failure("Serviciul API a răspuns HTTP "+code+".");
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(out.size()+n>MAX_RESPONSE)throw new Failure("Răspuns API prea mare.");
                out.write(buf,0,n);
            }
            JSONObject j=new JSONObject(out.toString("UTF-8"));
            // Never expose arbitrary provider error content, which may contain a request URL or API key.
            if(j.has("error"))throw new Failure("Serviciul API a semnalat o eroare. Verifică cheia și cota.");
            return j;
        }
    }
    static List<Match> parse(ReverseSearchPlan.Engine engine,JSONObject j)throws Exception{
        if(j.has("error"))throw new Failure("Serviciul API a semnalat o eroare.");
        JSONObject meta=j.optJSONObject("search_metadata");
        if(meta!=null&&!meta.optString("status","Success").equalsIgnoreCase("Success"))throw new Failure("Căutarea nu a fost finalizată de serviciu.");
        String field=engine==ReverseSearchPlan.Engine.GOOGLE?"exact_matches":"pages_with_this_image";
        JSONArray matches=j.optJSONArray(field);
        if(matches==null){
            if(meta!=null&&"Success".equalsIgnoreCase(meta.optString("status")))return Collections.emptyList();
            throw new Failure("Format de răspuns neașteptat.");
        }
        List<Match> out=new ArrayList<>();
        for(int i=0;i<Math.min(matches.length(),100);i++){
            JSONObject row=matches.optJSONObject(i);if(row==null)continue;
            String candidate=row.optString(engine==ReverseSearchPlan.Engine.GOOGLE?"link":"source","");
            String url=ReverseSearchPlan.publicLink(candidate);if(url==null)continue;
            String title=row.optString("title","").trim();
            if(title.isEmpty())title=URI.create(url).getHost();
            out.add(new Match(url,title.length()>220?title.substring(0,220):title));
        }
        return out;
    }
}
