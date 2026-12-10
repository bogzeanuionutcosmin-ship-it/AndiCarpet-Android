package org.shiva.video;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/** Separate view of SHIVA transfers alongside Gecko's native file attachments. */
public final class ShivaDownloadsActivity extends Activity implements ShivaAppProtection.LocalMediaScreen {
    private DownloadsPanel panel;

    public static void open(Activity activity) {
        if (ShivaAppProtection.authorized(activity)) {
            activity.startActivity(new Intent(activity, ShivaDownloadsActivity.class));
        }
    }

    static Intent notice(Context context) {
        return new Intent(context, ShivaDownloadsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!ShivaLocalMediaBridge.eligible(this)) finish();
    }

    @Override public void onShivaUnlocked() {
        if (panel == null) {
            panel = new DownloadsPanel(this, job -> {
                if (!ShivaAppProtection.authorized(this) || !job.hasSourcePage()) return;
                String page = job.retrySource.page;
                if (BrowserSession.safeUrl(page) && !BrowserAuthentication.sensitive(page)) {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(page)).setPackage(getPackageName()));
                }
            });
            setContentView(panel);
        }
        panel.start();
    }

    @Override protected void onPause() {
        if (panel != null) panel.stop();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (panel != null) panel.close();
        panel = null;
        super.onDestroy();
    }
}
