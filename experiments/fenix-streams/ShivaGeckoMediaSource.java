package org.shiva.video;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSpec;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Private playback of the selected authorized resource using the same scoped transport. */
@UnstableApi
final class ShivaGeckoMediaSource extends BaseDataSource {
    private final String referrer;
    private ShivaGeckoConnection connection;
    private Uri uri;
    private InputStream body;
    private long remaining;
    private boolean started;

    ShivaGeckoMediaSource(String referrer) {
        super(true);
        this.referrer = referrer;
    }

    @Override public long open(DataSpec spec) throws IOException {
        transferInitializing(spec);
        if (spec.httpMethod != DataSpec.HTTP_METHOD_GET) throw new IOException("Metodă preview incompatibilă");
        String target = StreamManifest.resolve(spec.uri.toString(), spec.uri.toString());
        try {
            for (int hop = 0; hop < 6; hop++) {
                connection = new ShivaGeckoConnection(new URL(target), referrer);
                connection.setConnectTimeout(12_000);
                connection.setReadTimeout(15_000);
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (spec.position > 0 || spec.length != C.LENGTH_UNSET) {
                    String last = spec.length == C.LENGTH_UNSET ? "" : Long.toString(spec.position + spec.length - 1);
                    connection.setRequestProperty("Range", "bytes=" + spec.position + "-" + last);
                }
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String next = connection.getHeaderField("Location");
                    if (next == null) throw new IOException("Redirecționare preview fără destinație");
                    target = StreamManifest.resolve(target, next);
                    connection.disconnect();
                    continue;
                }
                if (status != 200 && status != 206) throw new StreamManifest.Unsupported("Eroare preview HTTP " + status, status);
                if (spec.position > 0 && (status != 206 || DirectTransfer.rangeTotal(connection.getHeaderField("Content-Range"), spec.position) < 0)) {
                    throw new IOException("Poziția preview nu a putut fi confirmată");
                }
                uri = Uri.parse(target);
                body = connection.getInputStream();
                remaining = spec.length == C.LENGTH_UNSET ? connection.getContentLengthLong() : spec.length;
                started = true;
                transferStarted(spec);
                return remaining;
            }
            throw new IOException("Prea multe redirecționări preview");
        } catch (IOException | RuntimeException error) {
            close();
            throw error;
        }
    }

    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) return 0;
        if (remaining == 0) return C.RESULT_END_OF_INPUT;
        int allowed = remaining < 0 ? length : (int)Math.min(remaining, length);
        int count = body.read(buffer, offset, allowed);
        if (count < 0) return C.RESULT_END_OF_INPUT;
        if (remaining >= 0) remaining -= count;
        bytesTransferred(count);
        return count;
    }

    @Override public Uri getUri() { return uri; }

    @Override public Map<String, List<String>> getResponseHeaders() {
        return connection == null ? Collections.emptyMap() : connection.getHeaderFields();
    }

    @Override public void close() {
        if (connection != null) connection.disconnect();
        connection = null;
        body = null;
        uri = null;
        if (started) {
            started = false;
            transferEnded();
        }
    }
}
