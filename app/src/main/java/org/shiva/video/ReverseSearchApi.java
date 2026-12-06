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
    enum Stage {
        ACCOUNT("Verificare cont"),UPLOAD("Încărcare imagine"),SEARCH("Căutare");
        final String label;Stage(String label){this.label=label;}
    }
    enum Reason { KEY,QUOTA,ACCESS,IMAGE,IMAGE_ID,PARAMETER,PROVIDER,UNKNOWN }
    static final class Failure extends IOException {
        final Reason reason;
        Failure(String message){this(Reason.UNKNOWN,message);}
        Failure(Reason reason,String message){super(message);this.reason=reason;}
        boolean stopSearches(){return reason==Reason.KEY||reason==Reason.QUOTA||reason==Reason.ACCESS;}
    }
    static final class Account {
        final long remaining,monthly,hourly;
        final String blocked;
        Account(long monthly,long hourly,String blocked){
            this.monthly=monthly;this.hourly=hourly;this.blocked=blocked;
            remaining=blocked.isEmpty()?Math.min(monthly,hourly):0;
        }
        String label(){
            if(!blocked.isEmpty())return "SerpApi oprit • "+blocked;
            return "Plan gratuit verificat • "+monthly+" rămase lunar • "+hourly+" rămase orar";
        }
    }
    /** One conservative budget shared by the two engines in a single batch.
        A dispatched search reserves a slot even if it times out. A fresh quota
        check can only reduce the remaining allowance, not increase it. */
    static final class Budget {
        private long remaining;
        Budget(Account account){remaining=account.remaining;}
        void tighten(Account account){remaining=Math.min(remaining,account.remaining);}
        boolean available(){return remaining>0;}
        boolean reserve(){if(!available())return false;remaining--;return true;}
        long remaining(){return remaining;}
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
    Account account()throws Exception{
        HttpURLConnection c=connect("/account.json?api_key="+enc(key));
        try{return parseAccount(response(c,Stage.ACCOUNT));}finally{c.disconnect();}
    }
    static Account parseAccount(JSONObject j)throws Exception{
        if(j.has("error"))throw failure(Stage.ACCOUNT,200,j.optString("error"));
        String status=j.optString("account_status","");
        if(status.isEmpty())throw new Failure("Verificare cont: format de răspuns neașteptat.");
        if(!"active".equalsIgnoreCase(status))throw new Failure(Reason.ACCESS,"Verificare cont: contul SerpApi nu este activ.");
        // Do not draw on purchased/extra credits. Unknown billing/quota data fails closed.
        double price=j.optDouble("plan_monthly_price",Double.NaN);
        String planId=j.optString("plan_id",""),planName=j.optString("plan_name","");
        boolean namedFree="free".equalsIgnoreCase(planId)||"free".equalsIgnoreCase(planName)||"free plan".equalsIgnoreCase(planName);
        if(!(price==0.0||(Double.isNaN(price)&&namedFree)))
            return new Account(0,0,"Planul gratuit nu este confirmat. Nu se efectuează căutări.");
        long plan=j.optLong("plan_searches_left",-1),total=j.optLong("total_searches_left",-1);
        long limit=j.optLong("account_rate_limit_per_hour",-1),used=j.optLong("this_hour_searches",-1);
        if(plan<0||total<0||limit<=0||used<0)
            return new Account(0,0,"Cota gratuită nu poate fi verificată. Nicio cerere de căutare.");
        long monthly=Math.min(plan,total),hourly=Math.max(0,limit-used);
        String blocked=monthly==0?"Cota lunară gratuită epuizată. Creditele suplimentare nu sunt folosite."
            :hourly==0?"Limita orară atinsă. Reîncearcă după reînnoirea cotei.":"";
        return new Account(monthly,hourly,blocked);
    }
    String upload(byte[] jpg)throws Exception{
        if(jpg.length==0||jpg.length>490000)throw new Failure(Reason.IMAGE,"Încărcare imagine: fișierul depășește limita API sau este gol.");
        if(!key.matches("[A-Za-z0-9_-]{20,200}"))throw new Failure(Reason.KEY,"Cheia API are un format nevalid.");
        String boundary="shiva-"+UUID.randomUUID();
        byte[] head=("--"+boundary+"\r\nContent-Disposition: form-data; name=\"image\"; filename=\"search.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail=("\r\n--"+boundary+"\r\nContent-Disposition: form-data; name=\"api_key\"\r\n\r\n"+key+"\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c=connect("/image");
        try{
            c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            c.setFixedLengthStreamingMode(head.length+jpg.length+tail.length);
            try(OutputStream o=c.getOutputStream()){o.write(head);o.write(jpg);o.write(tail);}
            JSONObject j=response(c,Stage.UPLOAD);String id=j.optString("image_id","");
            if(id.isEmpty()||id.length()>1024)throw new Failure(Reason.IMAGE_ID,"Încărcare imagine: API nu a returnat un ID valid.");
            return id;
        }finally{c.disconnect();}
    }
    List<Match> search(ReverseSearchPlan.Engine engine,String id)throws Exception{
        String path="/search.json?engine="+engine.id+"&image_id="+enc(id)+"&api_key="+enc(key);
        if(engine==ReverseSearchPlan.Engine.GOOGLE)path+="&type=exact_matches&safe=active";
        HttpURLConnection c=connect(path);
        try{return parse(engine,response(c,Stage.SEARCH));}finally{c.disconnect();}
    }
    private static JSONObject response(HttpURLConnection c,Stage stage)throws Exception{
        int code=c.getResponseCode();
        boolean ok=code>=200&&code<300;
        JSONObject j=null;
        InputStream input=ok?c.getInputStream():c.getErrorStream();
        if(input!=null)try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(out.size()+n>MAX_RESPONSE)throw new Failure(stage.label+": răspuns API prea mare.");
                out.write(buf,0,n);
            }
            try{j=new JSONObject(out.toString("UTF-8"));}catch(JSONException ignored){}
        }
        String error=j==null?"":j.optString("error","");
        if(!ok)throw failure(stage,code,error);
        if(j==null)throw new Failure(stage.label+": răspunsul nu este JSON valid.");
        // Search APIs include an error field even when status=Success and the result set is empty.
        // Upload/account have no such successful-empty convention.
        if(j.has("error")&&stage!=Stage.SEARCH)throw failure(stage,code,error);
        return j;
    }
    static Failure failure(Stage stage,int code,String supplied){
        // Classify locally. Never include the arbitrary raw error body, account email,
        // response URI, image_id or API key in UI/logs.
        String m=supplied==null?"":supplied.toLowerCase(Locale.ROOT);
        String prefix=stage.label+" (HTTP "+code+"): ";
        if(code==401||m.contains("invalid api key")||m.contains("bad key")||m.contains("missing api key")||m.contains("invalid api_key"))
            return new Failure(Reason.KEY,prefix+"cheie API invalidă sau absentă.");
        if(code==402||code==429||m.contains("run out of searches")||m.contains("quota")||m.contains("rate limit")||m.contains("throughput")||m.contains("credits")||m.contains("search limit"))
            return new Failure(Reason.QUOTA,prefix+"cotă epuizată, limită orară sau plan insuficient.");
        if(code==403||m.contains("permission")||m.contains("not authorized")||m.contains("not allowed")||m.contains("account has been deleted")||m.contains("subscription"))
            return new Failure(Reason.ACCESS,prefix+"contul sau planul nu permite această cerere.");
        if(m.contains("image_id")||m.contains("image id")||m.contains("image is no longer available")||m.contains("image has expired"))
            return new Failure(Reason.IMAGE_ID,prefix+"ID-ul imaginii a expirat, este invalid sau nu este acceptat de motor.");
        if(m.contains("invalid image format")||m.contains("image size")||m.contains("file size")||m.contains("too large")||m.contains("500 kb")||m.contains("unable to decode")||m.contains("image dimensions"))
            return new Failure(Reason.IMAGE,prefix+"imagine respinsă din cauza formatului sau dimensiunii.");
        if(code==400||m.contains("missing")||m.contains("invalid parameter")||m.contains("unsupported parameter"))
            return new Failure(Reason.PARAMETER,prefix+"parametru invalid sau lipsă; verifică compatibilitatea API.");
        if(code>=500||m.contains("try again later")||m.contains("couldn't get valid results")||m.contains("timeout"))
            return new Failure(Reason.PROVIDER,prefix+"serviciul de căutare nu a putut finaliza cererea. Reîncearcă mai târziu.");
        return new Failure(prefix+"eroare neclasificată a serviciului; verifică starea contului și rezultatul motorului.");
    }
    static List<Match> parse(ReverseSearchPlan.Engine engine,JSONObject j)throws Exception{
        JSONObject meta=j.optJSONObject("search_metadata");
        String state=meta==null?"":meta.optString("status","");
        boolean success="Success".equalsIgnoreCase(state);
        if(j.has("error")){
            Failure error=failure(Stage.SEARCH,200,j.optString("error",""));
            if(!success||error.stopSearches())throw error;
        }
        if(meta!=null&&!success)throw new Failure("Căutare: serviciul nu a finalizat cererea.");
        String field=engine==ReverseSearchPlan.Engine.GOOGLE?"exact_matches":"pages_with_this_image";
        JSONArray matches=j.optJSONArray(field);
        if(matches==null){
            if(success)return Collections.emptyList();
            throw new Failure("Căutare: format de răspuns neașteptat.");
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
