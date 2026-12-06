package org.shiva.video;

import java.util.LinkedHashSet;
import java.util.Set;

/** Native WebView requests corroborate hints from untrusted page scripts.
 * No cookies, authorization headers or request/response bodies are recorded. */
final class ObservedMediaRequests {
    private static final int MAX=4096;
    private final Set<String> urls=new LinkedHashSet<>();
    synchronized void record(String url){
        if(!BrowserSession.safeUrl(url))return;
        urls.remove(url); // move an existing entry to the newest position
        urls.add(url);
        while(urls.size()>MAX)urls.remove(urls.iterator().next());
    }
    synchronized boolean contains(String url){return urls.contains(url);}
    synchronized void clear(){urls.clear();}
}
