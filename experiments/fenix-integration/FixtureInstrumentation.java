package org.shiva.video.migrationfixture;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;

/** Only separately signed with the disposable emulator preview key. Never shipped in SHIVA. */
public final class FixtureInstrumentation extends Instrumentation {
    private String phase;
    @Override public void onCreate(Bundle args){super.onCreate(args);phase=args.getString("phase","");start();}
    private static String snapshot(boolean protectedProfile) throws Exception {
        String base=protectedProfile?"https://shiva-migration-protected.invalid":"https://shiva-migration.invalid";
        String first=protectedProfile?"00000000-0000-4000-8000-000000000011":"00000000-0000-4000-8000-000000000001";
        String second=protectedProfile?"00000000-0000-4000-8000-000000000012":"00000000-0000-4000-8000-000000000002";
        JSONArray tabs=new JSONArray();
        tabs.put(new JSONObject().put("id",first).put("url",base+"/one").put("title","SHIVA migration first"));
        tabs.put(new JSONObject().put("id",second).put("url",base+"/two").put("title","SHIVA migration second"));
        tabs.put(new JSONObject().put("id","00000000-0000-4000-8000-000000000003").put("url",base+"/oauth?state=synthetic").put("title","SHIVA migration excluded"));
        JSONArray marks=new JSONArray().put(new JSONObject().put("url",base+"/bookmark").put("title","SHIVA migration bookmark"));
        return new JSONObject().put("tabs",tabs).put("active",second).put("bookmarks",marks).toString();
    }
    /** A synthetic public-domain test pattern, not a real user's file. */
    private static void seedGallery(Context context) throws Exception {
        Bitmap bitmap=Bitmap.createBitmap(64,48,Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xff2563eb);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try { if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes))throw new IllegalStateException("PNG encode failed"); }
        finally { bitmap.recycle(); }
        ContentValues values=new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME,"SHIVA-local-fixture.png");
        values.put(MediaStore.Downloads.MIME_TYPE,"image/png");
        values.put(MediaStore.Downloads.RELATIVE_PATH,"Download/SHIVA-fixture/");
        values.put(MediaStore.Downloads.IS_PENDING,1);
        Uri uri=context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(uri==null)throw new IllegalStateException("Fixture file unavailable");
        try {
            try(OutputStream out=context.getContentResolver().openOutputStream(uri,"w")){
                if(out==null)throw new IllegalStateException("Fixture stream unavailable");
                bytes.writeTo(out);
            }
            ContentValues ready=new ContentValues();ready.put(MediaStore.Downloads.IS_PENDING,0);
            if(context.getContentResolver().update(uri,ready,null,null)!=1)throw new IllegalStateException("Fixture publication failed");
            JSONArray history=new JSONArray().put(new JSONObject().put("id","shiva-local-fixture").put("state","Finalizat")
                    .put("uri",uri.toString()).put("title","SHIVA-local-fixture.png").put("mime","image/png").put("bytes",bytes.size()));
            if(!context.getSharedPreferences("stream_downloads",0).edit().putString("history",history.toString()).commit())
                throw new IllegalStateException("Fixture history seed failed");
        }catch(Exception e){context.getContentResolver().delete(uri,null,null);throw e;}
    }
    private static void verifyGallery(Context context)throws Exception{
        JSONArray history=new JSONArray(context.getSharedPreferences("stream_downloads",0).getString("history","[]"));
        if(history.length()!=1||!"shiva-local-fixture".equals(history.getJSONObject(0).getString("id"))||
                !"Finalizat".equals(history.getJSONObject(0).getString("state")))throw new IllegalStateException("Legacy history was modified");
        String uri=history.getJSONObject(0).getString("uri");
        JSONArray library=new JSONArray(context.getSharedPreferences("media_library",0).getString("entries","[]"));
        for(int i=0;i<library.length();i++){
            JSONObject row=library.getJSONObject(i);
            if(uri.equals(row.optString("uri"))&&row.optBoolean("favorite"))return;
        }
        throw new IllegalStateException("Gallery favorite not persisted");
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context context=getTargetContext();
            if(!"org.shiva.video.browserpreview".equals(context.getPackageName()))throw new IllegalStateException("Not the disposable browser package");
            if("seed".equals(phase)||"protected-seed".equals(phase)){
                boolean protectedProfile="protected-seed".equals(phase);
                if(protectedProfile&&(!context.getSharedPreferences("device_lock",0).getBoolean("app",false)||
                        !context.getSharedPreferences("shiva_engine_migration",0).edit().remove("normal_metadata_v1_complete").commit()))
                    throw new IllegalStateException("Protected migration precondition failed");
                if(!context.getSharedPreferences("browser_session",0).edit().putString("snapshot",snapshot(protectedProfile)).commit())throw new IllegalStateException("Fixture seed failed");
            }else if("verify".equals(phase)||"protected-verify".equals(phase)){
                if(!context.getSharedPreferences("shiva_engine_migration",0).getBoolean("normal_metadata_v1_complete",false))throw new IllegalStateException("Import completion marker missing");
                if(!snapshot("protected-verify".equals(phase)).equals(context.getSharedPreferences("browser_session",0).getString("snapshot","")))throw new IllegalStateException("Legacy fixture changed");
            }else if("gallery-seed".equals(phase)){
                seedGallery(context);
            }else if("gallery-verify".equals(phase)){
                verifyGallery(context);
            }else if("lock".equals(phase)){
                if(!context.getSharedPreferences("device_lock",0).edit().putBoolean("app",true).commit())throw new IllegalStateException("Unable to seed legacy lock preference");
            }else if("gallery-lock".equals(phase)){
                if(!context.getSharedPreferences("device_lock",0).edit()
                        .putBoolean("app",false).putBoolean("gallery",true).commit())
                    throw new IllegalStateException("Unable to seed gallery-only lock preference");
            }else throw new IllegalStateException("Unsupported fixture phase");
            result.putString("stream","\nPASS: SHIVA migration fixture "+phase+"\n");finish(Activity.RESULT_OK,result);
        }catch(Exception e){result.putString("stream","\nFAIL: "+e.getClass().getSimpleName()+"\n");finish(Activity.RESULT_CANCELED,result);}
    }
}
