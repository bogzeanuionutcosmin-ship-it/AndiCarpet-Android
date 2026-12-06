package org.shiva.video;

import android.app.DownloadManager;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import org.json.*;
import java.util.*;
import java.io.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

final class MediaLibrary {
    static final class Entry {
        final String uri,name,mime,hash,source;
        final long size,date;
        String category;boolean favorite;
        long duration;int width,height;
        Entry(String u,String n,String m,long s,long d,String h,String source,String category,boolean fav){
            uri=u;name=n;mime=m;size=s;date=d;hash=h;this.source=source;this.category=category;favorite=fav;
        }
        boolean video(){return mime.startsWith("video/");}
        boolean audio(){return mime.startsWith("audio/");}
        boolean image(){return mime.startsWith("image/");}
    }
    private static final Object LOCK=new Object();
    private final Context c;
    private final SharedPreferences prefs;
    MediaLibrary(Context context){c=context.getApplicationContext();prefs=c.getSharedPreferences("media_library",0);}
    private List<Entry> read(){
        List<Entry> out=new ArrayList<>();
        try{JSONArray a=new JSONArray(prefs.getString("entries","[]"));for(int i=0;i<a.length();i++){
            JSONObject o=a.optJSONObject(i);if(o==null)continue;String u=o.optString("uri"),m=o.optString("mime");
            if(u.startsWith("content:")&&(m.startsWith("video/")||m.startsWith("audio/")||m.startsWith("image/")))
                out.add(new Entry(u,o.optString("name"),m,o.optLong("size"),o.optLong("date"),o.optString("hash"),o.optString("source"),o.optString("category"),o.optBoolean("favorite")));
        }}catch(Exception ignored){}
        return out;
    }
    private void save(List<Entry> entries){
        JSONArray a=new JSONArray();for(Entry e:entries)try{a.put(new JSONObject().put("uri",e.uri).put("name",e.name).put("mime",e.mime).put("size",e.size).put("date",e.date)
            .put("hash",e.hash).put("source",e.source).put("favorite",e.favorite).put("category",e.category));}catch(JSONException ignored){}
        prefs.edit().putString("entries",a.toString()).commit();
    }
    List<Entry> list(){
        synchronized(LOCK){return read();}
    }
    void add(Uri uri,String name,String mime,long size,String hash,String source){
        if(uri==null||!"content".equals(uri.getScheme()))return;
        synchronized(LOCK){List<Entry> entries=read();for(Entry e:entries)if(e.uri.equals(uri.toString()))return;
            entries.add(0,new Entry(uri.toString(),name,mime,size,System.currentTimeMillis(),hash,source,"",false));save(entries);}
    }
    void update(Collection<String> uris,Boolean fav,String category){
        synchronized(LOCK){List<Entry> entries=read();for(Entry e:entries)if(uris.contains(e.uri)){if(fav!=null)e.favorite=fav;if(category!=null)e.category=category;}save(entries);}
    }
    void remove(String uri){synchronized(LOCK){List<Entry> entries=read();entries.removeIf(e->e.uri.equals(uri));save(entries);}}
    boolean accessible(String uri){
        try(AssetFileDescriptor fd=c.getContentResolver().openAssetFileDescriptor(Uri.parse(uri),"r")){return fd!=null;}
        catch(Exception e){return false;}
    }
    Entry duplicate(String hash,String source){
        if((hash==null||hash.isEmpty())&&(source==null||source.isEmpty()))return null;
        for(Entry e:list())if((hash!=null&&!hash.isEmpty()&&hash.equals(e.hash)||source!=null&&!source.isEmpty()&&source.equals(e.source))&&accessible(e.uri))return e;
        return null;
    }
    /** Integrate completed items from older SHIVA versions, while retaining favorites and categories. */
    void importPrevious(){
        try{
            DownloadManager manager=(DownloadManager)c.getSystemService(Context.DOWNLOAD_SERVICE);
            try(Cursor cur=manager.query(new DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL))){
                if(cur!=null)while(cur.moveToNext()){
                    long id=cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_ID));
                    Uri uri=manager.getUriForDownloadedFile(id);String mime=manager.getMimeTypeForDownloadedFile(id);
                    if(mime!=null&&(mime.startsWith("video/")||mime.startsWith("image/")||mime.startsWith("audio/")))
                        add(uri,cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)),mime,cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),"","");
                }
            }
        }catch(Exception ignored){}
        for(StreamDownloads.Job j:StreamDownloads.get(c).snapshot())if(j.state.equals("Finalizat")&&!j.uri.isEmpty())add(Uri.parse(j.uri),j.title,j.mime,j.bytes,"","");
    }
    void importDocument(Uri uri){
        String mime=c.getContentResolver().getType(uri);if(mime==null||!(mime.startsWith("video/")||mime.startsWith("image/")||mime.startsWith("audio/")))return;
        String name="Fișier media";long size=0;
        try(Cursor row=c.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(row!=null&&row.moveToFirst()){name=row.getString(0);size=row.getLong(1);}
        }catch(Exception ignored){}
        add(uri,name,mime,size,"","");
    }
    static String hash(String source){try{return hex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){return "";}}
    static String hash(File file)throws IOException{
        try{MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)digest.update(b,0,n);}return hex(digest.digest());}catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
    }
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
}
