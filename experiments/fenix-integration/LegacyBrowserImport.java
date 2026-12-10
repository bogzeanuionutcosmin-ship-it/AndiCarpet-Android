package org.shiva.video;

import android.content.Context;

/** Reads only the existing normal-tab snapshot; never old WebView cookies or credentials. */
public final class LegacyBrowserImport {
    private static final String PREFERENCES="shiva_engine_migration";
    private static final String COMPLETE="normal_metadata_v1_complete";
    private LegacyBrowserImport(){}

    public static LegacyBrowserImportPlan read(Context context,boolean activityAuthorized){
        if(AppLock.enabled(context,"app")&&!activityAuthorized)
            return LegacyBrowserImportPlan.unavailable(true,false);
        if(context.getSharedPreferences(PREFERENCES,0).getBoolean(COMPLETE,false))
            return LegacyBrowserImportPlan.unavailable(false,true);
        return LegacyBrowserImportPlan.from(new BrowserStorage(context).load());
    }
    public static boolean complete(Context context){
        return context.getSharedPreferences(PREFERENCES,0).edit().putBoolean(COMPLETE,true).commit();
    }
}
