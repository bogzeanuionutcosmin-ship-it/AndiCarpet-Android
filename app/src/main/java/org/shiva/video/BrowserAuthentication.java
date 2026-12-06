package org.shiva.video;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only verified HTTPS provider hosts; never match a lookalike or an arbitrary query. */
final class BrowserAuthentication {
    private static final Pattern AUTH_PATH=Pattern.compile("(?:^|/)(?:login|log-in|signin|sign-in|sign_in|signup|sign-up|authenticate|authentication|oauth|oauth2|authorize|authorization|sso|captcha|challenge|password|passkey|verify|verification|2fa|mfa)(?:\\.(?:php|aspx?|html?))?(?:/|$)",Pattern.CASE_INSENSITIVE);
    private static String host(String url){
        if(!BrowserSession.safeUrl(url))return "";
        String h=URI.create(url).getHost().toLowerCase(Locale.ROOT);
        return h.endsWith(".")?h.substring(0,h.length()-1):h;
    }
    static boolean externalRequired(String url){
        return "accounts.google.com".equals(host(url));
    }
    static boolean sensitive(String url){
        if(!BrowserSession.safeUrl(url))return false;
        String h=host(url);
        if(externalRequired(url)||h.equals("login.microsoftonline.com")||h.equals("login.live.com")||
            h.equals("appleid.apple.com")||h.equals("account.apple.com")||h.equals("auth.roblox.com"))return true;
        String path=URI.create(url).getPath();
        return path!=null&&AUTH_PATH.matcher(path).find();
    }
    /** Restart the site in the same external browser context, not a detached OAuth redirect. */
    static String handoff(String initiatingPage,String target){
        if(BrowserSession.safeUrl(initiatingPage)&&!externalRequired(initiatingPage))return initiatingPage;
        // Never replay an authorization request carrying state/nonce from an isolated WebView.
        return externalRequired(target)?"https://accounts.google.com/":null;
    }
}
