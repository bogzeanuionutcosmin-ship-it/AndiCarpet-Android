package org.shiva.video;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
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
    private static final long CHAIN_WINDOW_MS=60000;
    private static final int MAX_CHAIN_HOPS=8;
    private long chainStarted=-1;
    private final Set<String> chainVisited=new HashSet<>();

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
    /** A new window is not permission to visit a different host or replay a POST. */
    static Decision newWindowDestination(String url,boolean guard,boolean get){
        if(!BrowserSession.safeUrl(url))return Decision.BLOCK;
        boolean auth=BrowserAuthentication.externalRequired(url);
        if(!guard&&!auth)return Decision.ALLOW;
        if((!get&&!auth)||AdBlockRules.blocksNavigation(host(url)))return Decision.BLOCK;
        return Decision.USER_LINK;
    }
    /** A one-shot, user-authorized chain of HTTPS server redirects only. */
    static boolean chainTarget(String url){
        if(!BrowserSession.safeUrl(url)||BrowserAuthentication.sensitive(url))return false;
        URI u=URI.create(url);String h=host(url);
        return (u.getPort()==-1||u.getPort()==443)&&h.contains(".")&&!h.matches("[0-9.]+")&&
            !h.contains(":")&&!h.endsWith(".local")&&!h.endsWith(".localhost")&&!h.endsWith(".internal")&&
            !AdBlockRules.blocksNavigation(h);
    }
    boolean startRedirectChain(String url,long now){
        stopRedirectChain();
        if(!loading||!Objects.equals(approved,url)||!chainTarget(url))return false;
        chainStarted=now;chainVisited.add(withoutFragment(url));return true;
    }
    boolean followRedirect(String url,boolean redirect,boolean get,long now){
        if(chainStarted<0)return false;
        if(!loading||now<chainStarted||now-chainStarted>CHAIN_WINDOW_MS||!redirect||!get||
                !chainTarget(url)||chainVisited.size()>MAX_CHAIN_HOPS||!chainVisited.add(withoutFragment(url))){
            stopRedirectChain();return false;
        }
        approved=url;clearTap();return true;
    }
    boolean followingRedirects(){return chainStarted>=0;}
    void stopRedirectChain(){chainStarted=-1;chainVisited.clear();}
    void begin(String url,boolean remember){
        stopRedirectChain();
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
    void finished(String url){if(Objects.equals(url,approved)){loading=false;recovering=false;stopRedirectChain();}}
    void sync(String url){approved=url;loading=false;recovering=false;previous.clear();clearTap();stopRedirectChain();}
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
        recovering=true;loading=true;stopRedirectChain();return approved;
    }
}
