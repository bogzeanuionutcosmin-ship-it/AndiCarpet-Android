package org.shiva.video;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Objects;

/** Per-tab approved navigation and history. Redirects never create back entries. */
final class NavigationGuard {
    enum Decision { ALLOW, USER_LINK, BLOCK }
    private final ArrayDeque<String> previous=new ArrayDeque<>();
    private String approved;
    private boolean loading, recovering;
    private long lastTap=-1;
    private static final long TAP_WINDOW_MS=2500;

    NavigationGuard(String initial) { approved=initial; }
    String approved(){ return approved; }
    boolean loading(){return loading;}
    void noteTap(long now){lastTap=now;}
    boolean recentTap(long now){return lastTap>=0&&now>=lastTap&&now-lastTap<=TAP_WINDOW_MS;}
    void clearTap(){lastTap=-1;}
    private static String host(String url){
        if(!BrowserSession.safeUrl(url))return "";
        String h=URI.create(url).getHost().toLowerCase(Locale.ROOT);
        if(h.endsWith("."))h=h.substring(0,h.length()-1);
        return h;
    }
    private static String site(String url){
        String h=host(url);
        if(h.startsWith("www."))h=h.substring(4);
        else if(h.startsWith("m."))h=h.substring(2);
        if(h.equals("youtu.be"))return "youtube.com";
        if(h.equals("fb.watch"))return "facebook.com";
        return h;
    }
    static boolean sameSite(String a,String b){
        String x=site(a);return !x.isEmpty()&&x.equals(site(b));
    }
    private static String withoutFragment(String value){
        if(value==null)return "";
        int at=value.indexOf('#');return at<0?value:value.substring(0,at);
    }
    static boolean sameDocument(String a,String b){
        return BrowserSession.safeUrl(a)&&BrowserSession.safeUrl(b)&&withoutFragment(a).equals(withoutFragment(b));
    }
    Decision decide(String url,boolean gesture,boolean redirect,boolean recentTap){
        if(!BrowserSession.safeUrl(url))return Decision.BLOCK;
        if(Objects.equals(approved,url)||sameDocument(approved,url))return Decision.ALLOW;
        if(AdBlockRules.blocksNavigation(host(url)))return Decision.BLOCK;
        boolean intentional=gesture||recentTap;
        if(sameSite(approved,url))return intentional||loading?Decision.ALLOW:Decision.BLOCK;
        // A legitimate clicked player can use JavaScript, an iframe or an HTTP redirect.
        // None of those grants an unknown domain automatic navigation permission.
        return intentional||(redirect&&loading)?Decision.USER_LINK:Decision.BLOCK;
    }
    void begin(String url,boolean remember){
        if(!BrowserSession.safeUrl(url))return;
        if(remember&&BrowserSession.safeUrl(approved)&&!Objects.equals(approved,url)){
            if(!Objects.equals(previous.peekLast(),approved))previous.addLast(approved);
            if(previous.size()>100)previous.removeFirst();
        }
        approved=url;loading=true;recovering=false;clearTap();
    }
    void confirm(String url,boolean continuation){begin(url,!continuation);}
    boolean acceptStarted(String url){
        if(!BrowserSession.safeUrl(url))return false;
        if(Objects.equals(url,approved)||sameDocument(approved,url)||
                (loading&&sameSite(approved,url)&&!AdBlockRules.blocksNavigation(host(url)))){
            approved=url;return true;
        }
        return false;
    }
    boolean acceptHistory(String url){
        return BrowserSession.safeUrl(url)&&(Objects.equals(url,approved)||sameDocument(approved,url)||
                (sameSite(approved,url)&&!AdBlockRules.blocksNavigation(host(url))));
    }
    void history(String url){
        // Same-site SPA pushState: retain the previous visible page, not redirect hops.
        if(!loading&&sameSite(approved,url)&&!sameDocument(approved,url)){
            if(!Objects.equals(previous.peekLast(),approved))previous.addLast(approved);
            if(previous.size()>100)previous.removeFirst();
        }
        approved=url;
    }
    void finished(String url){if(Objects.equals(url,approved)){loading=false;recovering=false;}}
    void sync(String url){approved=url;loading=false;recovering=false;previous.clear();clearTap();}
    String back(){
        while(!previous.isEmpty()){
            String url=previous.removeLast();
            if(!Objects.equals(url,approved)){begin(url,false);return url;}
        }
        return null;
    }
    /** One recovery per interrupted load prevents an endless redirect/reload loop. */
    String recover(){
        if(recovering||!BrowserSession.safeUrl(approved))return null;
        recovering=true;loading=true;return approved;
    }
}
