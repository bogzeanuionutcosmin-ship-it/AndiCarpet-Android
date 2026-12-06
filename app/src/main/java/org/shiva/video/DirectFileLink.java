package org.shiva.video;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Documented first-party file API: no mirror rewriting, token fabrication or challenge bypass. */
final class DirectFileLink {
    private static final Pattern PIXEL_FILE=Pattern.compile("/api/file/([A-Za-z0-9]{8})");
    private static URI officialFile(String url){
        if(!BrowserSession.safeUrl(url))return null;
        URI u=URI.create(url);
        String host=u.getHost().toLowerCase(Locale.ROOT);
        if(u.getPort()!=-1&&u.getPort()!=443)return null;
        if(!host.equals("pixeldrain.com")&&!host.equals("pixeldrain.net")&&!host.equals("pixeldra.in"))return null;
        return PIXEL_FILE.matcher(u.getRawPath()).matches()?u:null;
    }
    static String downloadUrl(String url){
        URI u=officialFile(url);
        if(u==null||u.getRawQuery()!=null)return url;
        int fragment=url.indexOf('#');
        return fragment<0?url+"?download":url.substring(0,fragment)+"?download"+url.substring(fragment);
    }
    static String viewer(String url){
        URI u=officialFile(url);if(u==null)return null;
        Matcher file=PIXEL_FILE.matcher(u.getRawPath());if(!file.matches())return null;
        return "https://"+u.getRawAuthority()+"/u/"+file.group(1);
    }
    static boolean viewerNeeded(int status){return status==401||status==403||status==429;}
    static String videoAttachmentMime(String name,String mime){
        String type=mime==null?"":mime.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        if(!type.isEmpty()&&!type.equals("application/octet-stream")&&!type.equals("binary/octet-stream")&&!type.startsWith("video/"))return null;
        if(type.contains("mpegurl")||type.equals("video/mp2t"))return null;
        String lower=name==null?"":name.toLowerCase(Locale.ROOT);
        if(lower.endsWith(".mp4")||lower.endsWith(".m4v"))return "video/mp4";
        if(lower.endsWith(".webm"))return "video/webm";
        if(lower.endsWith(".mkv"))return "video/x-matroska";
        if(lower.endsWith(".mov"))return "video/quicktime";
        if(lower.endsWith(".3gp"))return "video/3gpp";
        if(lower.endsWith(".avi"))return "video/x-msvideo";
        return null;
    }
}
