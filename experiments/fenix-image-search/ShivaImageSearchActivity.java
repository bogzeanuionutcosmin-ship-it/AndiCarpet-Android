package org.shiva.video;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Toast;

/** Regular browser entry point for the existing SHIVA image search panel. */
public final class ShivaImageSearchActivity extends Activity implements ShivaAppProtection.LocalMediaScreen {
    private ReverseSearchPanel search;
    private Uri pendingImage;

    public static boolean eligible(Context context) {
        return ShivaLocalMediaBridge.eligible(context);
    }

    public static void open(Context context) {
        if (!eligible(context) || context instanceof Activity &&
                !ShivaAppProtection.authorized((Activity) context)) return;
        Intent intent = new Intent(context, ShivaImageSearchActivity.class);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (RuntimeException unavailable) {
            Toast.makeText(context, "Căutarea imaginilor nu este disponibilă.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!eligible(this)) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override public void onShivaUnlocked() {
        if (search == null) {
            search = new ReverseSearchPanel(this, this::openResult);
            setContentView(search);
        }
        search.panelVisible(true);
        if (pendingImage != null) {
            Uri image = pendingImage;
            pendingImage = null;
            search.importImage(image);
        }
    }

    @Override protected void onPause() {
        if (search != null) search.panelVisible(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (search != null) search.close();
        super.onDestroy();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != ReverseSearchPanel.PICK_PHOTO || resultCode != RESULT_OK ||
                data == null) return;
        Uri uri = data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) return;
        pendingImage = uri;
        if (ShivaAppProtection.authorized(this) && hasWindowFocus()) onShivaUnlocked();
    }

    private void openResult(String url) {
        String safe = ReverseSearchPlan.publicLink(url);
        if (safe == null || !ShivaAppProtection.authorized(this)) return;
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(safe)).setPackage(getPackageName());
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            startActivity(intent);
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "Pagina nu a putut fi deschisă în SHIVA.", Toast.LENGTH_SHORT).show();
        }
    }
}
