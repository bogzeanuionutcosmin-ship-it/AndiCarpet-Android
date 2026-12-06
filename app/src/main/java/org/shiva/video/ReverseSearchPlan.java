package org.shiva.video;

import java.net.URI;
import java.util.*;

/** Public image-search entry points, not private or undocumented upload APIs. */
final class ReverseSearchPlan {
    enum Engine {
        GOOGLE("Google Lens","https://www.google.com/", "google.com","www.google.com","images.google.com","lens.google.com","www.google.ro","google.ro"),
        BING("Bing Visual Search","https://www.bing.com/images", "bing.com","www.bing.com"),
        TINEYE("TinEye","https://tineye.com/", "tineye.com","www.tineye.com"),
        YANDEX("Yandex Images","https://yandex.com/images/", "yandex.com","www.yandex.com");
        final String label,entry;
        final Set<String> hosts;
        Engine(String label,String entry,String... hosts){
            this.label=label;this.entry=entry;this.hosts=new HashSet<>(Arrays.asList(hosts));
        }
        boolean accepts(String url){
            try{
                URI u=URI.create(url);
                return "https".equalsIgnoreCase(u.getScheme())&&u.getUserInfo()==null&&u.getHost()!=null&&
                    (u.getPort()==-1||u.getPort()==443)&&hosts.contains(u.getHost().toLowerCase(Locale.ROOT));
            }catch(Exception e){return false;}
        }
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
        for(Engine engine:Engine.values())for(Variant variant:Variant.values())steps.add(new Step(engine,variant));
        return Collections.unmodifiableList(steps);
    }
    static String desktopAgent(String normal){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("Chrome/([0-9.]+)").matcher(normal==null?"":normal);
        // Keep the installed Chromium version rather than inventing a new browser version.
        if(!m.find())return normal;
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"+m.group(1)+" Safari/537.36";
    }
    static int[] fit(int width,int height,int max){
        if(width<=0||height<=0||max<=0)throw new IllegalArgumentException("Invalid dimensions");
        double scale=Math.min(1.0,(double)max/Math.max(width,height));
        return new int[]{Math.max(1,(int)Math.round(width*scale)),Math.max(1,(int)Math.round(height*scale))};
    }
}
