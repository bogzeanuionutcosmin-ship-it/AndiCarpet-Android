package org.shiva.video;

import java.net.URI;
import java.util.Locale;
import java.util.Objects;

/** Tracks approved, top-level browser navigation. Transport stays in the current tab. */
final class SmartLinkResolver {
    static final String ENABLED = "smart_links_enabled";

    enum Provider {
        CUTTY("Cutty.io", "cutty.io"),
        LINKVERTISE("Linkvertise", "linkvertise.com", "linkvertise.net"),
        LOOTLABS("LootLabs", "lootlabs.gg", "loot-link.com", "loot-links.com"),
        OUO("ouo.io", "ouo.io", "ouo.press"),
        SHRINKME("ShrinkMe", "shrinkme.io"),
        ADFLY("AdFly", "adf.ly"),
        BITLY("Bitly", "bit.ly"),
        TINYURL("TinyURL", "tinyurl.com");

        final String label;
        private final String[] domains;

        Provider(String label, String... domains) {
            this.label = label;
            this.domains = domains;
        }

        static Provider detect(String url) {
            if (!BrowserSession.safeUrl(url) || BrowserAuthentication.sensitive(url)) return null;
            URI uri = URI.create(url);
            if (uri.getPort() != -1 && uri.getPort() != 443) return null;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
            for (Provider provider : values()) {
                for (String domain : provider.domains) {
                    if (host.equals(domain) || host.endsWith("." + domain)) return provider;
                }
            }
            return null;
        }
    }

    private Provider provider;
    private String initial;
    private String expected;
    private Object retryTicket;
    private boolean retried;
    private String destination;
    private String failure;
    private int hops;

    boolean begin(String source, String next) {
        clear();
        provider = Provider.detect(source);
        if (provider == null || !NavigationGuard.chainTarget(source) || !NavigationGuard.chainTarget(next)) {
            clear();
            return false;
        }
        expected = next;
        if (NavigationGuard.sameDocument(source, next)) initial = next;
        hops = initial == null ? 1 : 0;
        return true;
    }

    void redirected(String next) {
        if (expected == null) return;
        expected = next;
        hops++;
    }

    Object deferTransientFailure(String url) {
        if (retried || initial == null || !Objects.equals(initial, url) || !Objects.equals(expected, url)) return null;
        failed(url, "Conexiune întreruptă. Reîncerc linkul aprobat.");
        retryTicket = new Object();
        return retryTicket;
    }

    boolean retry(Object ticket) {
        if (ticket == null || ticket != retryTicket) return false;
        retryTicket = null;
        expected = initial;
        retried = true;
        failure = null;
        return true;
    }

    void cancelRetry(Object ticket) {
        if (ticket != null && ticket == retryTicket) {
            retryTicket = null;
            failure = "Conexiunea a eșuat. Redeschide linkul pentru a reîncerca.";
        }
    }

    void failed(String url, String reason) {
        if (expected != null && NavigationGuard.sameDocument(expected, url)) {
            expected = null;
            failure = reason;
        }
    }

    String finished(String url) {
        if (expected == null || !NavigationGuard.sameDocument(expected, url)) return null;
        expected = null;
        if (Provider.detect(url) != null || !NavigationGuard.chainTarget(url)) return null;
        destination = url;
        return url;
    }

    void clear() {
        provider = null;
        initial = null;
        expected = null;
        retryTicket = null;
        retried = false;
        destination = null;
        failure = null;
        hops = 0;
    }

    boolean resolving() { return expected != null || retryTicket != null; }
    String destination(String currentUrl) { return Objects.equals(destination, currentUrl) ? destination : null; }

    String status(String currentUrl) {
        Provider active = Provider.detect(currentUrl);
        if (expected != null) return provider.label + " · în curs · " + hops + " redirecționări";
        if (destination(currentUrl) != null) return "Destinație deschisă · " + hops + " redirecționări";
        if (failure != null) return failure;
        if (active != null) return active.label + " · urmează pașii indicați pe pagină";
        return "Deschide un link scurtat în tabul curent.";
    }

    static String historyUrl(String url) {
        if (!NavigationGuard.chainTarget(url)) return null;
        URI uri = URI.create(url);
        return uri.getRawQuery() == null && uri.getRawFragment() == null ? url : null;
    }
}
