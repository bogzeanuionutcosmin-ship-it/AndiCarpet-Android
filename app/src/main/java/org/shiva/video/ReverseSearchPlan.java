package org.shiva.video;

import java.net.URI;
import java.util.*;

final class ReverseSearchPlan {
    enum Engine {
        GOOGLE("Google Lens","google_lens"), BING("Bing","bing_reverse_image");
        final String label,id;
        Engine(String label,String id){this.label=label;this.id=id;}
    }
    enum Variant {
        ORIGINAL("Originală"), MIRROR("Oglindită");
        final String label;
        Variant(String label){this.label=label;}
    }
    static final class Step {
        final Engine engine;final Variant variant;
        Step(Engine e,Variant v){engine=e;variant=v;}
        String label(){return engine.label+" · "+variant.label;}
    }
    static List<Step> all(){
        List<Step> steps=new ArrayList<>();
        for(Variant variant:Variant.values())for(Engine engine:Engine.values())steps.add(new Step(engine,variant));
        return Collections.unmodifiableList(steps);
    }
    static String publicLink(String raw){
        try {
            URI u=URI.create(raw.trim());String h=u.getHost();
            if(h==null||u.getUserInfo()!=null||!"https".equalsIgnoreCase(u.getScheme())||
                (u.getPort()!=-1&&u.getPort()!=443)||!h.contains(".")||h.matches("[0-9.]+")||
                h.endsWith(".local")||h.endsWith(".localhost")||h.endsWith(".internal"))return null;
            // Do not present search-provider navigation as a matching image result.
            h=h.toLowerCase(Locale.ROOT);
            if(h.equals("serpapi.com")||h.endsWith(".serpapi.com")||h.equals("lens.google.com")||
                h.equals("google.com")||h.equals("www.google.com")||h.equals("bing.com")||h.endsWith(".bing.com"))return null;
            String ascii=u.toASCIIString();int hash=ascii.indexOf('#');return hash<0?ascii:ascii.substring(0,hash);
        }catch(Exception e){return null;}
    }
    static String resultKey(String url){
        // Remove fragments already removed by publicLink; keep query data intact.
        // Case-fold only the host, never case-sensitive paths.
        URI u=URI.create(url);
        return u.getHost().toLowerCase(Locale.ROOT)+(u.getRawPath()==null||u.getRawPath().isEmpty()?"/":u.getRawPath())+
            (u.getRawQuery()==null?"":"?"+u.getRawQuery());
    }
    static int[] fit(int width,int height,int max){
        if(width<=0||height<=0||max<=0)throw new IllegalArgumentException("Invalid dimensions");
        double scale=Math.min(1.0,(double)max/Math.max(width,height));
        return new int[]{Math.max(1,(int)Math.round(width*scale)),Math.max(1,(int)Math.round(height*scale))};
    }
}
