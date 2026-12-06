package org.shiva.video;

import java.io.*;
import java.util.*;

final class AdBlockRules {
    private static final String[] HOSTS={
        "doubleclick.net","googlesyndication.com","googleadservices.com","adservice.google.com",
        "2mdn.net","googleadsserving.cn","doubleclick.com","adnxs.com","adsrvr.org","adform.net","advertising.com","ads.yahoo.com",
        "criteo.com","criteo.net","taboola.com","outbrain.com","amazon-adsystem.com",
        "pubmatic.com","rubiconproject.com","openx.net","smartadserver.com","contextweb.com",
        "casalemedia.com","bidswitch.net","sharethrough.com","adroll.com","media.net",
        "yieldmo.com","spotxchange.com","indexexchange.com","undertone.com","adcolony.com",
        "adlooxtracking.com","scorecardresearch.com","quantserve.com","moatads.com",
        "zedo.com","broadstreetads.com","revcontent.com","mgid.com"
    };
    private static volatile Set<String> resources=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(HOSTS)));
    private static volatile Set<String> popups=Collections.emptySet();
    static void install(InputStream ads,InputStream popup) throws IOException {
        Set<String> a=read(ads);a.addAll(Arrays.asList(HOSTS));
        Set<String> p=read(popup);
        resources=Collections.unmodifiableSet(a);popups=Collections.unmodifiableSet(p);
    }
    private static Set<String> read(InputStream data) throws IOException{
        Set<String> result=new HashSet<>();
        java.util.regex.Pattern host=java.util.regex.Pattern.compile("[a-z0-9][a-z0-9.-]*\\.[a-z0-9-]+");
        try(BufferedReader r=new BufferedReader(new InputStreamReader(data,java.nio.charset.StandardCharsets.UTF_8))){
            String s;while((s=r.readLine())!=null){
                s=s.trim().toLowerCase(Locale.ROOT);
                if(host.matcher(s).matches())result.add(s);
            }
        }
        return result;
    }
    static int hostCount(){return resources.size();}
    static int popupCount(){return popups.size();}
    private static boolean contains(Set<String> domains,String host){
        if(host==null)return false;
        String h=host.toLowerCase(Locale.ROOT);
        if(h.endsWith("."))h=h.substring(0,h.length()-1);
        while(true){
            if(domains.contains(h))return true;
            int dot=h.indexOf('.');if(dot<0)return false;h=h.substring(dot+1);
        }
    }
    static boolean blocks(String host,boolean enabled,boolean mainFrame){
        return enabled&&!mainFrame&&contains(resources,host);
    }
    static boolean blocksNavigation(String host){
        return contains(resources,host)||contains(popups,host);
    }
}
