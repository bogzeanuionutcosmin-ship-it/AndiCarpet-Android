package org.shiva.video;

/** Tracks an explicit reload until fresh main-frame content is committed.
 * An old finish callback alone never constitutes a successful reload. */
final class PageReload {
    final String target;
    private boolean started, retried;
    PageReload(String target){this.target=target;}
    static String target(String approved,String saved,String visible,boolean protectedNavigation){
        if(protectedNavigation&&BrowserSession.safeUrl(approved))return approved;
        if(BrowserSession.safeUrl(saved))return saved;
        return BrowserSession.safeUrl(visible)?visible:null;
    }
    boolean started(){return started;}
    void markStarted(){started=true;}
    boolean mayCommit(){return started;}
    boolean retryIfIdle(){
        if(started||retried)return false;
        retried=true;return true;
    }
    boolean retried(){return retried;}
}
