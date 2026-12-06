package org.shiva.video.migrationfixture;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;

/** Only separately signed with the disposable emulator preview key. Never shipped in SHIVA. */
public final class FixtureInstrumentation extends Instrumentation {
    private String phase;
    @Override public void onCreate(Bundle args){super.onCreate(args);phase=args.getString("phase","");start();}
    private static String snapshot() throws Exception {
        JSONArray tabs=new JSONArray();
        tabs.put(new JSONObject().put("id","00000000-0000-4000-8000-000000000001").put("url","https://shiva-migration.invalid/one").put("title","SHIVA migration first"));
        tabs.put(new JSONObject().put("id","00000000-0000-4000-8000-000000000002").put("url","https://shiva-migration.invalid/two").put("title","SHIVA migration second"));
        tabs.put(new JSONObject().put("id","00000000-0000-4000-8000-000000000003").put("url","https://shiva-migration.invalid/oauth?state=synthetic").put("title","SHIVA migration excluded"));
        JSONArray marks=new JSONArray().put(new JSONObject().put("url","https://shiva-migration.invalid/bookmark").put("title","SHIVA migration bookmark"));
        return new JSONObject().put("tabs",tabs).put("active","00000000-0000-4000-8000-000000000002").put("bookmarks",marks).toString();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context context=getTargetContext();
            if(!"org.shiva.video.browserpreview".equals(context.getPackageName()))throw new IllegalStateException("Not the disposable browser package");
            if("seed".equals(phase)){
                if(!context.getSharedPreferences("browser_session",0).edit().putString("snapshot",snapshot()).commit())throw new IllegalStateException("Fixture seed failed");
            }else if("verify".equals(phase)){
                if(!context.getSharedPreferences("shiva_engine_migration",0).getBoolean("normal_metadata_v1_complete",false))throw new IllegalStateException("Import completion marker missing");
                if(!snapshot().equals(context.getSharedPreferences("browser_session",0).getString("snapshot","")))throw new IllegalStateException("Legacy fixture changed");
            }else if("lock".equals(phase)){
                if(!context.getSharedPreferences("device_lock",0).edit().putBoolean("app",true).commit())throw new IllegalStateException("Unable to seed legacy lock preference");
            }else throw new IllegalStateException("Unsupported fixture phase");
            result.putString("stream","\nPASS: SHIVA migration fixture "+phase+"\n");finish(Activity.RESULT_OK,result);
        }catch(Exception e){result.putString("stream","\nFAIL: "+e.getClass().getSimpleName()+"\n");finish(Activity.RESULT_CANCELED,result);}
    }
}
