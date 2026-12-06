package org.shiva.video;
import java.net.URI;
import java.util.*;

final class ImageSource {
    static final class Candidate{
        final String url;final long rank;final String kind;
        Candidate(String url,long rank,String kind){this.url=url;this.rank=rank;this.kind=kind;}
    }
    static boolean valid(String s){
        try{URI u=new URI(s);return "https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null;}catch(Exception e){return false;}
    }
    static Candidate best(List<Candidate> options){
        Candidate best=null;
        for(Candidate c:options){if(c!=null&&valid(c.url)&&(best==null||c.rank>best.rank))best=c;}
        return best;
    }
}
