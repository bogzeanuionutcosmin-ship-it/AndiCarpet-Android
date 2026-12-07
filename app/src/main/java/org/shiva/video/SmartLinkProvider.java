package org.shiva.video;

import java.net.URI;
import java.util.Locale;

enum SmartLinkProvider {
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

    SmartLinkProvider(String label, String... domains) {
        this.label = label;
        this.domains = domains;
    }

    static SmartLinkProvider detect(String url) {
        if (!BrowserSession.safeUrl(url) || BrowserAuthentication.sensitive(url)) return null;
        URI uri = URI.create(url);
        if (uri.getPort() != -1 && uri.getPort() != 443) return null;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        for (SmartLinkProvider provider : values()) {
            for (String domain : provider.domains) {
                if (host.equals(domain) || host.endsWith("." + domain)) return provider;
            }
        }
        return null;
    }
}
