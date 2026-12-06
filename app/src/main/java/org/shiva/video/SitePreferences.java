package org.shiva.video;

import android.content.*;
import android.webkit.*;
import java.util.*;
import java.util.regex.*;

final class SitePreferences {
    private final SharedPreferences prefs;
    private volatile Set<String> noAds,desktop;
    SitePreferences(Context c){prefs=c.getSharedPreferences("site_options",0);noAds=new HashSet<>(prefs.getStringSet("ad_exceptions",Collections.emptySet()));desktop=new HashSet<>(prefs.getStringSet("desktop",Collections.emptySet()));}
    boolean adBlock(String url,boolean global){return global&&!noAds.contains(BrowserCookiePolicy.host(url));}
    boolean excepted(String url){return noAds.contains(BrowserCookiePolicy.host(url));}
    boolean hasExceptions(){return !noAds.isEmpty();}
    boolean desktop(String url){return desktop.contains(BrowserCookiePolicy.host(url));}
    void toggleAds(String url){noAds=toggle(noAds,url,"ad_exceptions");}
    void toggleDesktop(String url){desktop=toggle(desktop,url,"desktop");}
    private Set<String> toggle(Set<String> old,String url,String key){
        String host=BrowserCookiePolicy.host(url);if(host.isEmpty())return old;
        Set<String> next=new HashSet<>(old);if(!next.remove(host))next.add(host);prefs.edit().putStringSet(key,next).apply();return next;
    }
    static String desktopAgent(String regular){
        Matcher m=Pattern.compile("Chrome/([0-9.]+)").matcher(regular);String version=m.find()?m.group(1):"";
        return version.isEmpty()?regular:"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"+version+" Safari/537.36";
    }
    void apply(WebView view,String url,String regular){
        WebSettings s=view.getSettings();boolean pc=desktop(url);
        String desired=pc?desktopAgent(regular):regular;
        if(!desired.equals(s.getUserAgentString()))s.setUserAgentString(desired);
        // Viewport behavior is configured once by BrowserViewport, independent of user agent.
    }
}
