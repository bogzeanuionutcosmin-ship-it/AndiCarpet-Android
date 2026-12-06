package org.shiva.video;

/** Activity-local authorization. A pause revokes access; expired/stale prompt results cannot unlock. */
final class LockSession {
    private static final long RETURN_WINDOW_MS=5000L;
    private boolean resumed,authorized,prompt,destroyed;
    private long generation,grantUntil=-1;

    void resume(long now){resumed=true;if(grantUntil>=now&&grantUntil>=0){authorized=true;}grantUntil=-1;}
    void pause(){resumed=false;authorized=false;grantUntil=-1;}
    long begin(){if(destroyed||!resumed||authorized||prompt)return -1;prompt=true;return ++generation;}
    boolean authenticating(){return prompt;}
    boolean unlocked(){return !destroyed&&resumed&&authorized;}
    boolean complete(long token,boolean success,long now){
        if(destroyed||!prompt||token!=generation)return false;
        prompt=false;
        if(success){if(resumed)authorized=true;else grantUntil=now+RETURN_WINDOW_MS;}
        return true;
    }
    void destroy(){destroyed=true;prompt=false;authorized=false;resumed=false;grantUntil=-1;generation++;}
}
