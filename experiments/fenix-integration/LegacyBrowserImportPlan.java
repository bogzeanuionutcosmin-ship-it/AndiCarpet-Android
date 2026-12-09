package org.shiva.video;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Metadata-only, deterministic plan for a same-package browser upgrade. */
public final class LegacyBrowserImportPlan {
    public static final class Tab {
        public final String id,url,title;
        Tab(String id,String url,String title){this.id=id;this.url=url;this.title=title;}
    }
    public static final class Bookmark {
        public final String url,title;
        Bookmark(String url,String title){this.url=url;this.title=title;}
    }
    public final List<Tab> tabs;
    public final List<Bookmark> bookmarks;
    public final String previousSelection;
    public final int skipped;
    public final boolean blocked,completed;

    private LegacyBrowserImportPlan(List<Tab> tabs,List<Bookmark> bookmarks,String selection,int skipped,boolean blocked,boolean completed){
        this.tabs=Collections.unmodifiableList(tabs);this.bookmarks=Collections.unmodifiableList(bookmarks);
        previousSelection=selection;this.skipped=skipped;this.blocked=blocked;this.completed=completed;
    }
    static LegacyBrowserImportPlan unavailable(boolean blocked,boolean completed){
        return new LegacyBrowserImportPlan(new ArrayList<>(),new ArrayList<>(),"",0,blocked,completed);
    }
    /** Compare the exact reviewed, ordered metadata, not just its counts.
     * A stale consent must not import a different snapshot.
     */
    public boolean sameMetadata(LegacyBrowserImportPlan other){
        if(other==null||blocked!=other.blocked||completed!=other.completed||
            skipped!=other.skipped||!previousSelection.equals(other.previousSelection)||
            tabs.size()!=other.tabs.size()||bookmarks.size()!=other.bookmarks.size())return false;
        for(int i=0;i<tabs.size();i++){
            Tab a=tabs.get(i),b=other.tabs.get(i);
            if(!a.id.equals(b.id)||!a.url.equals(b.url)||!a.title.equals(b.title))return false;
        }
        for(int i=0;i<bookmarks.size();i++){
            Bookmark a=bookmarks.get(i),b=other.bookmarks.get(i);
            if(!a.url.equals(b.url)||!a.title.equals(b.title))return false;
        }
        return true;
    }
    /** Stable IDs allow an interrupted import to retry without cloning tabs. */
    static String targetId(String sourceId){
        return UUID.nameUUIDFromBytes(("shiva-legacy-tab-v1:"+sourceId).getBytes(StandardCharsets.UTF_8)).toString();
    }
    static boolean allowed(String url){
        if(!BrowserSession.safeUrl(url)||BrowserAuthentication.sensitive(url))return false;
        URI uri=URI.create(url);
        // Inspect nested percent encoding as well as ordinary URL parameters.
        // Never modify an eligible URL; this is solely a conservative import filter.
        return safeComponent(uri.getRawPath(),true)&&
            safeComponent(uri.getRawQuery(),false)&&safeComponent(uri.getRawFragment(),false);
    }
    private static boolean safeComponent(String raw,boolean path){
        if(raw==null)return true;
        String decoded=raw.toLowerCase(Locale.ROOT);
        for(int depth=0;depth<=4;depth++){
            if(path){
                if(decoded.matches("(?s).*(?:^|/)(?:callback|oauth2?|authorize|authorization|login|log-in|signin|sign-in|password|reset-password|password-reset|magic-link|verify|verification|captcha|challenge)(?:[./;]|$).*"))return false;
            }else{
                for(String param:decoded.split("[&;/?#]")){
                    String key=param.split("=",2)[0].trim().replace('-','_');
                    if(key.matches("(?:.*token.*|code|state|nonce|session(?:_?id)?|sid|auth(?:orization)?|oauth(?:2)?|password|passwd|passkey|credential|secret|signature|sig|key|api_?key|samlresponse|relaystate|ticket|x_amz_.*|x_goog_.*)"))return false;
                }
            }
            if(!decoded.matches("(?s).*%[0-9a-f]{2}.*"))return true;
            if(depth==4)return false;
            try{decoded=URLDecoder.decode(decoded,"UTF-8").toLowerCase(Locale.ROOT);}catch(Exception e){return false;}
        }
        return false;
    }
    static LegacyBrowserImportPlan from(BrowserSession session){
        List<Tab> tabs=new ArrayList<>();List<Bookmark> marks=new ArrayList<>();String selected="";int skipped=0;
        Set<String> ids=new HashSet<>(),urls=new HashSet<>();
        for(BrowserSession.Page page:session.pages()){
            if(page.url.isEmpty())continue;
            if(!allowed(page.url)||!ids.add(page.id)){skipped++;continue;}
            String id=targetId(page.id);tabs.add(new Tab(id,page.url,page.title));
            if(page==session.selected())selected=id;
        }
        for(BrowserSession.Bookmark mark:session.bookmarks()){
            if(!allowed(mark.url)||!urls.add(mark.url)){skipped++;continue;}
            marks.add(new Bookmark(mark.url,mark.title));
        }
        return new LegacyBrowserImportPlan(tabs,marks,selected,skipped,false,false);
    }
}
