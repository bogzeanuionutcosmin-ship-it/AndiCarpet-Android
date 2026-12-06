package org.shiva.video;

import android.content.Context;
import android.content.SharedPreferences;

/** Durable provider-wide pause; no API secrets or image data stored here. */
final class SearchQuotaPause {
    static final long HOUR_MS=60L*60*1000;
    private static final String UNTIL="serpapi_until";
    private final SharedPreferences prefs;
    SearchQuotaPause(Context context){prefs=context.getSharedPreferences("search_quota",Context.MODE_PRIVATE);}
    static long remainingMillis(long now,long until){return Math.max(0,Math.min(HOUR_MS,until-now));}
    String reason(){
        long left=remainingMillis(System.currentTimeMillis(),prefs.getLong(UNTIL,0));
        return left>0?"SerpApi în pauză de cotă • aprox. "+((left+59999)/60000)+" min.":"";
    }
    void pause(){prefs.edit().putLong(UNTIL,System.currentTimeMillis()+HOUR_MS).commit();}
    void note(Throwable error){
        if(error instanceof ReverseSearchApi.Failure&&((ReverseSearchApi.Failure)error).reason==ReverseSearchApi.Reason.QUOTA)pause();
    }
}
