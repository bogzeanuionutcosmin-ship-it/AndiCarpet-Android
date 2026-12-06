package org.shiva.geckoprobe;

import android.app.Activity;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebExtension;

/** Deliberately isolated engine harness. Never used by the production app. */
public final class ProbeActivity extends Activity {
    static final String ORIGIN = "http://127.0.0.1:18080";
    static final String EXT_ID = "gecko-probe@shiva.invalid";
    static final String CHANNEL = "fixture_metadata";

    private static GeckoRuntime runtime;
    private GeckoView view;
    private Tab active;
    private final List<Tab> tabs = new ArrayList<>();
    private WebExtension extension;
    volatile boolean extensionReady;
    volatile String extensionError;

    static final class Tab {
        final GeckoSession session;
        volatile String title = "";
        volatile String location = "";
        volatile boolean pageSuccess;
        volatile int maxHeight;
        Tab(GeckoSession session) { this.session = session; }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        view = new GeckoView(this);
        setContentView(view);
        if (runtime == null) runtime = GeckoRuntime.create(getApplicationContext());
        runtime.getWebExtensionController()
            .ensureBuiltIn("resource://android/assets/probe/", EXT_ID)
            .accept(installed -> {
                if (isDestroyed()) return;
                if (installed == null) {
                    extensionError = "No extension returned";
                    return;
                }
                extension = installed;
                for (Tab tab : tabs) attachExtension(tab);
                extensionReady = true;
            }, error -> extensionError = String.valueOf(error));
    }

    private static boolean allowed(String uri) {
        return "about:blank".equals(uri) ||
            (ORIGIN + "/account").equals(uri) ||
            (ORIGIN + "/login").equals(uri) ||
            (ORIGIN + "/media").equals(uri);
    }

    Tab newTab(boolean privateMode) {
        GeckoSession session = new GeckoSession(new GeckoSessionSettings.Builder()
            .usePrivateMode(privateMode).build());
        Tab tab = new Tab(session);
        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onTitleChange(GeckoSession s, String title) {
                tab.title = title == null ? "" : title;
            }
        });
        session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override public void onPageStart(GeckoSession s, String url) {
                tab.pageSuccess = false;
            }
            @Override public void onPageStop(GeckoSession s, boolean success) {
                tab.pageSuccess = success;
            }
        });
        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public GeckoResult<AllowOrDeny> onLoadRequest(
                    GeckoSession s, LoadRequest request) {
                return GeckoResult.fromValue(allowed(request.uri) ? AllowOrDeny.ALLOW : AllowOrDeny.DENY);
            }
            @Override public GeckoResult<AllowOrDeny> onSubframeLoadRequest(
                    GeckoSession s, LoadRequest request) {
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }
            @Override public void onLocationChange(GeckoSession session, String url,
                    java.util.List<GeckoSession.PermissionDelegate.ContentPermission> permissions,
                    Boolean hasUserGesture) {
                tab.location = url == null ? "" : url;
            }
        });
        tabs.add(tab);
        session.open(runtime);
        if (extension != null) attachExtension(tab);
        select(tab);
        return tab;
    }

    private void attachExtension(Tab tab) {
        tab.session.getWebExtensionController().setMessageDelegate(extension,
            new WebExtension.MessageDelegate() {
                @Override public GeckoResult<Object> onMessage(String name, Object message,
                        WebExtension.MessageSender sender) {
                    android.util.Log.d("ShivaProbe", "Fixture metadata message received");
                    if (!CHANNEL.equals(name) || sender.session != tab.session ||
                        !EXT_ID.equals(sender.webExtension.id) ||
                        !sender.isTopLevel() ||
                        sender.environmentType != WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT ||
                        !(ORIGIN + "/media").equals(sender.url) ||
                        !(message instanceof JSONObject)) {
                        android.util.Log.w("ShivaProbe", "Fixture metadata message rejected by sender checks");
                        return null;
                    }
                    Object height = ((JSONObject) message).opt("maxHeight");
                    if (height instanceof Number) {
                        double h = ((Number) height).doubleValue();
                        if (h >= 144 && h <= 4320 && h == Math.floor(h)) {
                            tab.maxHeight = (int) h;
                            android.util.Log.d("ShivaProbe", "Accepted bounded metadata height: " + tab.maxHeight);
                        }
                    }
                    return null;
                }
            }, CHANNEL);
    }

    void select(Tab tab) {
        if (!tabs.contains(tab)) throw new IllegalArgumentException("Unknown tab");
        if (active == tab) return;
        if (active != null) {
            view.releaseSession();
            active.session.setActive(false);
        }
        active = tab;
        view.setSession(tab.session);
        tab.session.setActive(true);
    }

    void navigate(Tab tab, String path) {
        String url = ORIGIN + path;
        if (!allowed(url)) throw new IllegalArgumentException("Fixture paths only");
        tab.title = "";
        tab.location = "";
        tab.pageSuccess = false;
        tab.maxHeight = 0;
        tab.session.loadUri(url);
    }

    @Override public void onDestroy() {
        if (active != null) view.releaseSession();
        for (Tab tab : tabs) tab.session.close();
        tabs.clear();
        active = null;
        super.onDestroy();
    }
}
