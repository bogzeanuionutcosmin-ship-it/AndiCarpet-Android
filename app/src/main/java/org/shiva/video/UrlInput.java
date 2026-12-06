package org.shiva.video;

import java.net.URI;
import java.util.Locale;
import java.util.regex.*;

final class UrlInput {
    private static final Pattern SHARED=Pattern.compile("https?://[^\\s<>]+",Pattern.CASE_INSENSITIVE);
    private static final Pattern SCHEME=Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*");
    static String normalize(String input){
        if(input==null)return null;
        String s=input.trim();
        if(s.isEmpty())return null;
        Matcher m=SHARED.matcher(s);
        if(m.find())s=m.group();
        else if(s.startsWith("//"))s="https:"+s;
        else {
            // A bare hostname can include a port, path, query and fragment.
            if(SCHEME.matcher(s).matches()&&!s.matches("^[a-zA-Z0-9.-]+:[0-9]+(?:[/?#].*)?$"))return null;
            if(s.chars().anyMatch(Character::isWhitespace))return null;
            s="https://"+s;
        }
        try{
            URI u=new URI(s);
            String host=u.getHost();
            if(host==null||u.getUserInfo()!=null||host.isEmpty()||(!host.contains(".")&&!host.equalsIgnoreCase("localhost")&&!host.contains(":")))return null;
            if(u.getPort()>65535||u.getPort()==0)return null;
            String scheme=u.getScheme().toLowerCase(Locale.ROOT);
            if(!scheme.equals("https")&&!scheme.equals("http"))return null;
            return "https"+s.substring(s.indexOf(':'));
        }catch(Exception ignored){return null;}
    }
    /** The omnibox is explicit user input; never send malformed URLs or
        potentially credential-bearing strings to a search provider. */
    static String resolveAddress(String input){
        String url=normalize(input);
        if(url!=null)return url;
        if(input==null)return null;
        String s=input.trim();
        if(s.isEmpty()||s.length()>512||s.indexOf(':')>=0||s.indexOf('/')>=0||
                s.indexOf('\\')>=0||s.indexOf('@')>=0||s.indexOf('=')>=0||s.indexOf('?')>=0||
                s.chars().anyMatch(Character::isISOControl))return null;
        // A malformed domain is not a search query.
        if(s.matches("^[^ ]*\\.[^ ]*(?: .*|$)")||s.startsWith("www."))return null;
        if(!s.codePoints().anyMatch(Character::isLetterOrDigit))return null;
        try{return "https://www.google.com/search?q="+java.net.URLEncoder.encode(s,"UTF-8");}
        catch(java.io.UnsupportedEncodingException impossible){return null;}
    }
}

