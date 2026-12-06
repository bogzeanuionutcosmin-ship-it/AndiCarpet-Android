package org.shiva.video;

import java.net.URI;
import java.util.*;

/** UI-independent model of tab ordering, selection, and bookmarks. */
final class BrowserSession {
    static final int MAX_TABS=16,MAX_BOOKMARKS=300;
    static final String BLANK="";
    static final class Page {
        final String id;
        String url,title;
        Page(String id,String url,String title){this.id=id;this.url=url;this.title=title;}
        String label(){return display(url,title);}
    }
    static final class Bookmark {
        final String url;
        String title;
        Bookmark(String url,String title){this.url=url;this.title=title;}
        String label(){return display(url,title);}
    }
    private final ArrayList<Page> pages=new ArrayList<>();
    private final ArrayList<Bookmark> bookmarks=new ArrayList<>();
    private Page selected;
    BrowserSession(){add("");}
    static boolean safeUrl(String raw){
        if(raw==null||raw.length()>16384)return false;
        try{
            URI u=URI.create(raw);
            return "https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null&&u.getPort()!=0&&u.getPort()<=65535;
        }catch(Exception e){return false;}
    }
    private static String title(String s){
        if(s==null)return "";
        String t=s.trim();return t.length()>200?t.substring(0,200):t;
    }
    private static String display(String url,String title){
        if(!title.isEmpty())return title;
        if(!url.isEmpty())try{String host=URI.create(url).getHost();if(host!=null)return host;}catch(Exception ignored){}
        return "Tab nou";
    }
    List<Page> pages(){return Collections.unmodifiableList(pages);}
    List<Bookmark> bookmarks(){return Collections.unmodifiableList(bookmarks);}
    Page selected(){return selected;}
    Page add(String url){
        if(pages.size()>=MAX_TABS||!(BLANK.equals(url)||safeUrl(url)))return null;
        Page page=new Page(UUID.randomUUID().toString(),url,"");pages.add(page);
        // Creating a tab never steals selection; only an explicit select does.
        if(selected==null)selected=page;
        return page;
    }
    boolean select(Page page){if(!pages.contains(page))return false;selected=page;return true;}
    boolean close(Page page){
        int index=pages.indexOf(page);if(index<0)return false;
        pages.remove(index);
        if(pages.isEmpty()){selected=null;add("");return true;}
        if(page==selected)selected=pages.get(Math.min(index,pages.size()-1));
        return true;
    }
    boolean navigate(Page page,String url,boolean resetTitle){
        if(!pages.contains(page)||!safeUrl(url))return false;
        if(Objects.equals(page.url,url))return false;
        page.url=url;if(resetTitle)page.title="";return true;
    }
    boolean rename(Page page,String name){
        if(!pages.contains(page))return false;
        String next=title(name);if(next.isEmpty()||next.equals(page.title))return false;
        page.title=next;return true;
    }
    Bookmark findBookmark(String url){for(Bookmark b:bookmarks)if(b.url.equals(url))return b;return null;}
    boolean bookmark(String url,String name){
        if(!safeUrl(url))return false;
        Bookmark existing=findBookmark(url);
        if(existing!=null){existing.title=title(name);return true;}
        if(bookmarks.size()>=MAX_BOOKMARKS)return false;
        bookmarks.add(0,new Bookmark(url,title(name)));return true;
    }
    boolean removeBookmark(Bookmark b){return bookmarks.remove(b);}
    void restore(List<Page> saved,String active,List<Bookmark> savedBookmarks){
        pages.clear();bookmarks.clear();selected=null;
        Set<String> ids=new HashSet<>();
        if(saved!=null)for(Page p:saved){
            if(p==null||p.id==null||!p.id.matches("[a-f0-9-]{36}")||!(BLANK.equals(p.url)||safeUrl(p.url))||!ids.add(p.id))continue;
            Page clean=new Page(p.id,p.url,title(p.title));pages.add(clean);
            if(clean.id.equals(active))selected=clean;
            if(pages.size()>=MAX_TABS)break;
        }
        if(pages.isEmpty())add("");
        else if(selected==null)selected=pages.get(0);
        if(savedBookmarks!=null)for(Bookmark b:savedBookmarks){
            if(b!=null&&safeUrl(b.url)&&findBookmark(b.url)==null)bookmarks.add(new Bookmark(b.url,title(b.title)));
            if(bookmarks.size()>=MAX_BOOKMARKS)break;
        }
    }
}
