package org.shiva.video;

import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.WebRequest;
import org.mozilla.geckoview.WebResponse;

/** Allows the existing SHIVA transfer code to stream normal responses from Gecko. */
public final class ShivaGeckoConnection extends HttpURLConnection {
    private static final String FIXTURE_ORIGIN = "http://127.0.0.1:18080/";
    private static volatile GeckoWebExecutor executor;
    private static volatile boolean preview;
    private final String origin;
    private WebResponse response;

    public static void install(GeckoRuntime runtime, boolean previewBuild) {
        preview = previewBuild;
        executor = new GeckoWebExecutor(runtime);
    }

    static boolean isPreviewFixture(String url) {
        if (!preview || url == null || !url.startsWith(FIXTURE_ORIGIN)) return false;
        String path = url.substring(FIXTURE_ORIGIN.length());
        return path.equals("streams-hls") ||
                path.matches("media/shiva-hls/(?:fixture\\.m3u8|init\\.mp4|segment[01]\\.m4s)");
    }

    static String origin(String url) {
        if (isPreviewFixture(url) || preview && FIXTURE_ORIGIN.equals(url)) return FIXTURE_ORIGIN;
        return MediaSelection.origin(url);
    }

    ShivaGeckoConnection(URL url, String referer) {
        super(url);
        origin = origin(referer);
    }

    @Override public void connect() throws IOException {
        if (connected) return;
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("Media I/O on main thread");
        GeckoWebExecutor transport = executor;
        String target = getURL().toExternalForm();
        if (transport == null || (!BrowserSession.safeUrl(target) && !isPreviewFixture(target)) ||
                BrowserAuthentication.sensitive(target) ||
                MediaSelection.advertising(target)) {
            throw new IOException("Destinație media indisponibilă");
        }
        String method = getRequestMethod();
        if (!"GET".equals(method) && !"HEAD".equals(method)) throw new IOException("Metodă media incompatibilă");
        WebRequest.Builder request = new WebRequest.Builder(target).method(method)
                .cacheMode(WebRequest.CACHE_MODE_RELOAD);
        for (String name : Arrays.asList("Accept-Encoding", "Range", "If-Range")) {
            String value = getRequestProperty(name);
            if (value != null) request.header(name, value);
        }
        int flags = GeckoWebExecutor.FETCH_FLAGS_NO_REDIRECTS;
        if (origin != null && origin.equals(origin(target))) {
            request.referrer(origin);
        } else {
            flags |= GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS;
        }
        GeckoResult<WebResponse> pending = transport.fetch(request.build(), flags);
        try {
            response = pending.poll(Math.max(1000, getConnectTimeout()));
            if (response == null) throw new IOException("Răspuns Gecko indisponibil");
            response.setReadTimeoutMillis(Math.max(1000, getReadTimeout()));
            connected = true;
        } catch (Throwable error) {
            pending.withHandler(new Handler(Looper.getMainLooper())).accept(late -> {
                if (late != null) closeBody(late);
            }, ignored -> {});
            pending.cancel();
            if (error instanceof Error) throw (Error)error;
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IOException("Conexiune media Gecko întreruptă", error);
        }
    }

    @Override public int getResponseCode() throws IOException {
        connect();
        return response.statusCode;
    }

    @Override public InputStream getInputStream() throws IOException {
        connect();
        if (response.body == null) throw new IOException("Sursă media goală");
        return response.body;
    }

    @Override public String getHeaderField(String name) {
        if (response == null || name == null) return null;
        return response.headers.get(name);
    }

    @Override public Map<String, List<String>> getHeaderFields() {
        if (response == null) return Collections.emptyMap();
        Map<String, List<String>> headers = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        response.headers.forEach((name, value) -> headers.put(name, Collections.singletonList(value)));
        return headers;
    }

    @Override public void disconnect() {
        if (response != null) closeBody(response);
        response = null;
        connected = false;
    }

    private static void closeBody(WebResponse response) {
        if (response.body != null) {
            try { response.body.close(); } catch (IOException ignored) {}
        }
    }

    @Override public boolean usingProxy() { return false; }
}
