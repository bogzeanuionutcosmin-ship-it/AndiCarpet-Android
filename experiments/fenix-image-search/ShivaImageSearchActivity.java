package org.shiva.video;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.File;

/** Regular browser entry point for the existing SHIVA image search panel. */
public final class ShivaImageSearchActivity extends Activity implements ShivaAppProtection.LocalMediaScreen {
    public static final String BROWSER_IMAGES = "shiva-browser-images";
    private static final String IMAGE_NAME = "org.shiva.video.BROWSER_IMAGE";
    private ReverseSearchPanel search;
    private Uri pendingImage;
    private File browserImage;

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

    public static boolean openBrowserImage(Activity activity, File image) {
        if (!eligible(activity) || !ShivaAppProtection.authorized(activity)) return false;
        try {
            activity.startActivity(new Intent(activity, ShivaImageSearchActivity.class)
                    .putExtra(IMAGE_NAME, image.getName()));
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!eligible(this)) {
            finish();
            return;
        }
        String fileName = getIntent().getStringExtra(IMAGE_NAME);
        if (fileName != null && fileName.matches("image-[0-9]+\\.cache")) {
            File source = new File(new File(getCacheDir(), BROWSER_IMAGES), fileName);
            if (source.isFile()) browserImage = source;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override public void onShivaUnlocked() {
        if (search == null) {
            search = new ReverseSearchPanel(this, this::openResult);
            setContentView(search);
            if (browserImage != null) search.importBrowserImage(browserImage);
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
        if (browserImage != null && isFinishing()) browserImage.delete();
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
