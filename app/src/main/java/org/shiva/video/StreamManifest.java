package org.shiva.video;

import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.regex.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/** Finite, clear streaming manifests only. No keys, DRM or access-control workarounds. */
final class StreamManifest {
    static final int LIMIT=20000;
    static final class Unsupported extends IOException {
        final int httpCode;
        Unsupported(String message){this(message,0);}
        Unsupported(String message,int code){super(message);httpCode=code;}
    }
    static final class Track {
        final List<String> urls=new ArrayList<>();
        boolean mp4;
        void add(String url) throws IOException {
            if(urls.size()>=LIMIT)throw new Unsupported("Prea multe segmente.");
            urls.add(url);
        }
    }
    static final class Variant {
        final String url,audioUrl,label;
        final int width,height;
        final long bandwidth;
        final Track video,audio;
        Variant(String u,String a,String l,int w,int h,long b,Track v,Track at){
            url=u;audioUrl=a;label=l;width=w;height=h;bandwidth=b;video=v;audio=at;
        }
    }
    static String resolve(String base,String ref) throws IOException {
        try {
            URI u=URI.create(base).resolve(ref.trim());
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getFragment()!=null)
                throw new IllegalArgumentException();
            return u.toASCIIString();
        }catch(Exception e){throw new Unsupported("Sursa nu este un URL HTTPS valid.");}
    }
    static String kind(String url,String mime) {
        try {
            URI uri=URI.create(url);
            String p=uri.getPath().toLowerCase(Locale.ROOT);
            String query=uri.getRawQuery();
            String q=query==null?"":query.toLowerCase(Locale.ROOT);
            String m=mime==null?"":mime.toLowerCase(Locale.ROOT);
            if(p.endsWith(".m3u8")||m.contains("mpegurl")||q.matches(".*(?:^|&)(?:format|type|manifest|playlist|ext)=(?:hls|m3u8)(?:&|$).*"))return "HLS";
            if(p.endsWith(".mpd")||m.contains("dash+xml")||q.matches(".*(?:^|&)(?:format|type|manifest|ext)=(?:dash|mpd)(?:&|$).*"))return "DASH";
        }catch(Exception ignored){}
        return "";
    }
    private static long number(String s,long fallback){try{return Long.parseLong(s);}catch(Exception e){return fallback;}}
    private static int dimension(String s){return (int)Math.max(0,Math.min(32768,number(s,0)));}
    static Map<String,String> attrs(String s) {
        Map<String,String> result=new HashMap<>();
        Matcher m=Pattern.compile("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").matcher(s);
        while(m.find()){String v=m.group(2).trim();result.put(m.group(1),v.startsWith("\"")&&v.endsWith("\"")?v.substring(1,v.length()-1):v);}
        return result;
    }
    static List<Variant> hls(String base,String source) throws IOException {
        String[] lines=source.replace("\uFEFF","").split("\\r?\\n");
        if(lines.length==0||!lines[0].trim().equals("#EXTM3U"))throw new Unsupported("Răspunsul nu este un manifest HLS.");
        Map<String,String> audio=new HashMap<>();
        List<Variant> result=new ArrayList<>();
        boolean end=false,master=false,range=false,discontinuity=false;
        for(String raw:lines){
            String l=raw.trim();
            if(l.startsWith("#EXT-X-KEY:")||l.startsWith("#EXT-X-SESSION-KEY:")){
                if(!"NONE".equals(attrs(l).get("METHOD")))throw new Unsupported("Flux criptat sau protejat; descărcarea nu este acceptată.");
            }
            if(l.startsWith("#EXT-X-MEDIA:")){
                Map<String,String> a=attrs(l);
                if("AUDIO".equals(a.get("TYPE"))&&a.containsKey("GROUP-ID")&&a.containsKey("URI")){
                    String group=a.get("GROUP-ID"),u=resolve(base,a.get("URI"));
                    if(!audio.containsKey(group)||"YES".equals(a.get("DEFAULT")))audio.put(group,u);
                }
            }
            if(l.equals("#EXT-X-ENDLIST"))end=true;
            if(l.startsWith("#EXT-X-BYTERANGE")||l.startsWith("#EXT-X-MAP:")&&attrs(l).containsKey("BYTERANGE"))range=true;
            if(l.equals("#EXT-X-DISCONTINUITY"))discontinuity=true;
            if(l.startsWith("#EXT-X-STREAM-INF:"))master=true;
        }
        if(master){
            for(int i=0;i<lines.length;i++){
                String l=lines[i].trim();if(!l.startsWith("#EXT-X-STREAM-INF:"))continue;
                Map<String,String> a=attrs(l);int j=i+1;while(j<lines.length&&lines[j].trim().isEmpty())j++;
                if(j>=lines.length||lines[j].trim().startsWith("#"))throw new Unsupported("Variantă HLS incompletă.");
                String[] d=a.getOrDefault("RESOLUTION","").split("x");
                int w=d.length==2?dimension(d[0]):0,h=d.length==2?dimension(d[1]):0;
                result.add(new Variant(resolve(base,lines[j]),audio.get(a.get("AUDIO")),"HLS",w,h,number(a.get("BANDWIDTH"),0),null,null));
                if(result.size()>100)throw new Unsupported("Prea multe variante HLS.");
            }
        }else{
            if(!end)throw new Unsupported("Flux live sau manifest incomplet. Doar VOD finalizat.");
            if(range||discontinuity)throw new Unsupported("HLS cu byte-range sau discontinuități nu este încă acceptat.");
            Track t=new Track();
            for(String raw:lines){
                String l=raw.trim();
                if(l.startsWith("#EXT-X-MAP:")){
                    String init=attrs(l).get("URI");
                    if(init==null||!t.urls.isEmpty())throw new Unsupported("Inițializare HLS multiplă sau invalidă.");
                    t.mp4=true;t.add(resolve(base,init));
                }else if(!l.isEmpty()&&!l.startsWith("#"))t.add(resolve(base,l));
            }
            if(t.urls.size()<(t.mp4?2:1))throw new Unsupported("Manifest HLS fără segmente.");
            result.add(new Variant(base,null,"HLS",0,0,0,t,null));
        }
        if(result.isEmpty())throw new Unsupported("Nicio variantă HLS disponibilă.");
        return result;
    }
    private static List<Element> children(Element e,String name){
        List<Element> out=new ArrayList<>();NodeList nodes=e.getChildNodes();
        for(int i=0;i<nodes.getLength();i++)if(nodes.item(i) instanceof Element){
            Element child=(Element)nodes.item(i);String n=child.getLocalName();
            if(name.equals(n==null?child.getTagName():n))out.add(child);
        }return out;
    }
    private static Element one(Element e,String name){List<Element> all=children(e,name);return all.isEmpty()?null:all.get(0);}
    private static String attr(Element e,String key,String fallback){if(e==null||!e.hasAttribute(key))return fallback;return e.getAttribute(key);}
    private static String base(String parent,Element e) throws IOException {
        List<Element> bases=children(e,"BaseURL");
        return bases.isEmpty()?parent:resolve(parent,bases.get(0).getTextContent());
    }
    private static double duration(String s){
        Matcher m=Pattern.compile("PT(?:(\\d+(?:\\.\\d+)?)H)?(?:(\\d+(?:\\.\\d+)?)M)?(?:(\\d+(?:\\.\\d+)?)S)?").matcher(s);
        if(!m.matches())return -1;
        double total=0;double[] seconds={3600,60,1};for(int i=0;i<3;i++)if(m.group(i+1)!=null)total+=Double.parseDouble(m.group(i+1))*seconds[i];
        return total;
    }
    static List<Variant> dash(String url,String xml) throws IOException {
        try{
            if(xml.toUpperCase(Locale.ROOT).contains("<!DOCTYPE")||xml.toUpperCase(Locale.ROOT).contains("<!ENTITY"))
                throw new Unsupported("Declarații XML externe neacceptate.");
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
            try{f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);}catch(javax.xml.parsers.ParserConfigurationException ignored){}
            try{f.setFeature("http://xml.org/sax/features/external-general-entities",false);}catch(javax.xml.parsers.ParserConfigurationException ignored){}
            try{f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);}catch(javax.xml.parsers.ParserConfigurationException ignored){}
            f.setExpandEntityReferences(false);
            Element root=f.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
            if(!"MPD".equals(root.getLocalName())||!"static".equals(attr(root,"type","static")))throw new Unsupported("Doar manifest DASH static.");
            if(root.getElementsByTagNameNS("*","ContentProtection").getLength()>0)throw new Unsupported("DASH protejat; descărcarea nu este acceptată.");
            List<Element> periods=children(root,"Period");
            if(periods.size()!=1)throw new Unsupported("DASH cu mai multe perioade nu este încă acceptat.");
            Element period=periods.get(0);String periodBase=base(base(url,root),period);
            double seconds=duration(attr(period,"duration",attr(root,"mediaPresentationDuration","")));
            List<Variant> videos=new ArrayList<>();Track audio=null;long audioRate=-1;boolean hasAudio=false;int allSegments=0;
            for(Element a:children(period,"AdaptationSet")){
                String aBase=base(periodBase,a);
                for(Element rep:children(a,"Representation")){
                    String mime=attr(rep,"mimeType",attr(a,"mimeType",""));
                    String type=attr(rep,"contentType",attr(a,"contentType",mime.split("/")[0]));
                    if(!type.equals("video")&&!type.equals("audio"))continue;
                    if(type.equals("audio"))hasAudio=true;
                    if(!mime.endsWith("/mp4")&&!mime.isEmpty())continue;
                    long rate=number(attr(rep,"bandwidth","0"),0);
                    Track track=track(base(aBase,rep),period,a,rep,seconds);
                    allSegments+=track.urls.size();if(allSegments>100000)throw new Unsupported("Manifest DASH prea complex.");
                    if(type.equals("audio")){if(rate>audioRate){audio=track;audioRate=rate;}}
                    else videos.add(new Variant(url,null,"DASH",dimension(attr(rep,"width",attr(a,"width","0"))),dimension(attr(rep,"height",attr(a,"height","0"))),rate,track,null));
                    if(videos.size()>100)throw new Unsupported("Prea multe variante DASH.");
                }
            }
            if(hasAudio&&audio==null)throw new Unsupported("Pista audio DASH nu este acceptată.");
            if(videos.isEmpty())throw new Unsupported("Nicio pistă video MP4 DASH acceptată.");
            List<Variant> result=new ArrayList<>();for(Variant v:videos)result.add(new Variant(v.url,null,v.label,v.width,v.height,v.bandwidth,v.video,audio));return result;
        }catch(Unsupported e){throw e;}catch(Exception e){throw new Unsupported("Manifest DASH invalid sau structură neacceptată.");}
    }
    private static Track track(String b,Element period,Element adaptation,Element rep,double seconds) throws IOException {
        Track t=new Track();t.mp4=true;
        Element list=one(rep,"SegmentList");if(list==null)list=one(adaptation,"SegmentList");if(list==null)list=one(period,"SegmentList");
        if(list!=null){
            Element init=one(list,"Initialization");
            if(init==null||init.hasAttribute("range")||!init.hasAttribute("sourceURL"))throw new Unsupported("Inițializare DASH neacceptată.");
            t.add(resolve(b,init.getAttribute("sourceURL")));
            for(Element seg:children(list,"SegmentURL")){
                if(seg.hasAttribute("mediaRange")||!seg.hasAttribute("media"))throw new Unsupported("DASH byte-range nu este încă acceptat.");
                t.add(resolve(b,seg.getAttribute("media")));
            }
        }else{
            Element p=one(period,"SegmentTemplate"),a=one(adaptation,"SegmentTemplate"),r=one(rep,"SegmentTemplate");
            if(p==null&&a==null&&r==null)throw new Unsupported("DASH fără SegmentList/SegmentTemplate acceptat.");
            String media=inherit(p,a,r,"media",""),init=inherit(p,a,r,"initialization","");
            if(media.isEmpty()||init.isEmpty())throw new Unsupported("Șablon DASH incomplet.");
            long start=number(inherit(p,a,r,"startNumber","1"),1),scale=number(inherit(p,a,r,"timescale","1"),1);
            String id=attr(rep,"id",""),bw=attr(rep,"bandwidth","0");
            if(start<0||scale<=0||start>Long.MAX_VALUE-LIMIT)throw new Unsupported("Șablon DASH invalid.");
            t.add(resolve(b,expand(init,id,bw,start,0)));
            Element timeline=r==null?null:one(r,"SegmentTimeline");if(timeline==null&&a!=null)timeline=one(a,"SegmentTimeline");if(timeline==null&&p!=null)timeline=one(p,"SegmentTimeline");
            if(timeline!=null){
                long n=start,time=0;
                for(Element s:children(timeline,"S")){
                    long d=number(attr(s,"d","0"),0),repeat=number(attr(s,"r","0"),0);
                    time=number(attr(s,"t",Long.toString(time)),time);
                    if(d<=0||repeat<0||repeat>=LIMIT||time<0)throw new Unsupported("Cronologie DASH nelimitată sau invalidă.");
                    for(long k=0;k<=repeat;k++){
                        t.add(resolve(b,expand(media,id,bw,n++,time)));
                        if(time>Long.MAX_VALUE-d)throw new Unsupported("Cronologie DASH invalidă.");
                        time+=d;
                    }
                }
            }else{
                long d=number(inherit(p,a,r,"duration","0"),0);
                if(d<=0||seconds<=0)throw new Unsupported("Durata segmentelor DASH nu este disponibilă.");
                double count=Math.ceil(seconds*scale/d);
                if(!Double.isFinite(count)||count>LIMIT-1||count<=0)throw new Unsupported("Prea multe segmente DASH.");
                for(long i=0;i<(long)count;i++){
                    if(i>Long.MAX_VALUE/d)throw new Unsupported("Cronologie DASH invalidă.");
                    t.add(resolve(b,expand(media,id,bw,start+i,i*d)));
                }
            }
        }
        if(t.urls.size()<2)throw new Unsupported("Pistă DASH fără segmente.");return t;
    }
    private static String inherit(Element p,Element a,Element r,String key,String fallback){return attr(r,key,attr(a,key,attr(p,key,fallback)));}
    static String expand(String pattern,String id,String bw,long n,long time) throws IOException {
        StringBuffer out=new StringBuffer();
        // Tokenize strictly: $$ or a closing-dollar template identifier.
        Pattern tokens=Pattern.compile("\\$\\$|\\$(RepresentationID|Bandwidth|Number(?:%0[1-9]d)?|Time(?:%0[1-9]d)?)\\$");
        Matcher m=tokens.matcher(pattern);int last=0;
        while(m.find()){
            if(pattern.substring(last,m.start()).contains("$"))throw new Unsupported("Token DASH neacceptat.");
            String key=m.group(1),value;
            if(key==null)value="$";else if(key.equals("RepresentationID"))value=id;else if(key.equals("Bandwidth"))value=bw;
            else{long v=key.startsWith("Number")?n:time;int percent=key.indexOf('%');value=percent<0?Long.toString(v):String.format(Locale.ROOT,key.substring(percent),v);}
            m.appendReplacement(out,Matcher.quoteReplacement(value));last=m.end();
        }
        if(pattern.substring(last).contains("$"))throw new Unsupported("Token DASH neacceptat.");
        m.appendTail(out);return out.toString();
    }
}
