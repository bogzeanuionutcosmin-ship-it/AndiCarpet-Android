package org.shiva.video;

final class ReleasePolicy {
    static final String PREFIX = "shiva-personal-";
    static final String APK = "SHIVA-Video-Downloader.apk";
    static final String BASE = "https://github.com/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/releases/download/";

    static long version(String tag) {
        if (tag == null || !tag.matches("shiva-personal-[1-9][0-9]{0,8}")) return -1;
        return Long.parseLong(tag.substring(PREFIX.length()));
    }

    static boolean accepts(String tag, String name, String url, long installed) {
        return version(tag) > installed && APK.equals(name) && (BASE + tag + "/" + APK).equals(url);
    }
}
