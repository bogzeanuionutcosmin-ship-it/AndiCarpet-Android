package org.shiva.video;

import java.util.Locale;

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
    static boolean blocks(String host,boolean enabled,boolean mainFrame){
        if(!enabled||mainFrame||host==null)return false;
        String h=host.toLowerCase(Locale.ROOT);
        if(h.endsWith("."))h=h.substring(0,h.length()-1);
        for(String d:HOSTS)if(h.equals(d)||h.endsWith("."+d))return true;
        return false;
    }
}
