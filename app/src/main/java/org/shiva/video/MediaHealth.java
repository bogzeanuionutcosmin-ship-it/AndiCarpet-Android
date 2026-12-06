package org.shiva.video;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, tab-local observations. Exact URL/key only; never ban an entire CDN. */
final class MediaHealth {
    private static final int LIMIT=256;
    private static final long GONE_MS=10*60*1000L, MISSING_MS=2*60*1000L;
    private final Map<String,Long> retired=new LinkedHashMap<>();
    static boolean expired(int status){return status==404||status==410;}
    synchronized boolean retire(String key,int status,long now){
        if(key==null||key.isEmpty()||!expired(status))return false;
        retired.put(key,now+(status==410?GONE_MS:MISSING_MS));
        while(retired.size()>LIMIT)retired.remove(retired.keySet().iterator().next());
        return true;
    }
    synchronized boolean unavailable(String key,long now){
        Long expiry=retired.get(key);
        if(expiry==null)return false;
        if(expiry<=now){retired.remove(key);return false;}
        return true;
    }
    synchronized int count(long now){
        retired.values().removeIf(t->t<=now);
        return retired.size();
    }
}
