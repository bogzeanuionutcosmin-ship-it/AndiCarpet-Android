package org.shiva.video;

import android.content.Context;

/** Reads only the existing normal-tab snapshot; never old WebView cookies or credentials. */
public final class LegacyBrowserImport {
    private static final String PREFERENCES="shiva_engine_migration";
    private static final String COMPLETE="normal_metadata_v1_complete";
    private LegacyBrowserImport(){}

    public static LegacyBrowserImportPlan read(Context context){
        // Fail closed until the complete legacy app-lock behavior has been ported.
        if(context.getSharedPreferences("device_lock",0).getBoolean("app",false))
            return LegacyBrowserImportPlan.unavailable(true,false);
        if(context.getSharedPreferences(PREFERENCES,0).getBoolean(COMPLETE,false))
            return LegacyBrowserImportPlan.unavailable(false,true);
        return LegacyBrowserImportPlan.from(new BrowserStorage(context).load());
    }
    public static boolean complete(Context context){
        return context.getSharedPreferences(PREFERENCES,0).edit().putBoolean(COMPLETE,true).commit();
    }
}
