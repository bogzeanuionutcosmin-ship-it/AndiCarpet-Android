package org.shiva.video;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;
import android.webkit.WebView;
import java.net.URI;
import java.util.*;

/** Use the platform cookie store, honoring the website's expiry and attributes.
 * Third-party cookies are a separate, explicit exact-host preference. */
final class BrowserCookiePolicy {
    private static final String THIRD_PARTY="third_party_cookie_hosts";
    private final SharedPreferences prefs;
    BrowserCookiePolicy(Context c){prefs=c.getSharedPreferences("browser_cookie_preferences",Context.MODE_PRIVATE);}
    static String host(String url){
        if(!BrowserSession.safeUrl(url))return "";
        String host=URI.create(url).getHost().toLowerCase(Locale.ROOT);
        return host.endsWith(".")?host.substring(0,host.length()-1):host;
    }
    static boolean allowed(Set<String> hosts,String url){
        String h=host(url);return !h.isEmpty()&&hosts.contains(h);
    }
    boolean thirdParty(String url){return allowed(prefs.getStringSet(THIRD_PARTY,Collections.emptySet()),url);}
    void setThirdParty(String url,boolean enabled){
        String h=host(url);if(h.isEmpty())return;
        Set<String> copy=new HashSet<>(prefs.getStringSet(THIRD_PARTY,Collections.emptySet()));
        if(enabled)copy.add(h);else copy.remove(h);
        prefs.edit().putStringSet(THIRD_PARTY,copy).apply();
    }
    void apply(WebView view,String mainUrl){
        CookieManager manager=CookieManager.getInstance();
        manager.setAcceptCookie(true);
        manager.setAcceptThirdPartyCookies(view,thirdParty(mainUrl));
    }
    static void flush(){try{CookieManager.getInstance().flush();}catch(RuntimeException ignored){}}
}
