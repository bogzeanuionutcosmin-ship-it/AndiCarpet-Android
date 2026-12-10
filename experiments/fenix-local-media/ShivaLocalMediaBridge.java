package org.shiva.video;

import android.content.Context;
import android.content.Intent;
import android.app.Activity;
import android.os.Build;
import android.widget.Toast;

/** Regular-browser local media entry point; no external app or broad storage permissions. */
public final class ShivaLocalMediaBridge {
    private ShivaLocalMediaBridge() {}
    public static boolean eligible(Context context) {
        return Build.VERSION.SDK_INT >= 29;
    }
    public static void open(Context context) {
        if (!eligible(context) || context instanceof Activity &&
                !ShivaAppProtection.authorized((Activity) context)) return;
        Intent intent = new Intent(context, GalleryActivity.class);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (RuntimeException unavailable) {
            Toast.makeText(context, "Galeria nu este disponibilă.", Toast.LENGTH_SHORT).show();
        }
    }
}
