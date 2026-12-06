package org.shiva.video;

import android.app.Activity;
import android.content.Context;
import java.util.function.Consumer;

/** Reuse the existing stable-only release selector; internal builds never offer updates. */
public final class ShivaUpdaterBridge {
    private final Updater updater;
    private final boolean enabled;
    public ShivaUpdaterBridge(Activity activity,Consumer<String> label){
        enabled=eligible(activity);updater=enabled?new Updater(activity,label):null;
    }
    public static boolean eligible(Context context){return "org.shiva.video".equals(context.getPackageName());}
    public void resume(){if(enabled)updater.resume();}
    public void pause(){if(enabled)updater.pause();}
    public void click(){if(enabled)updater.click();}
}
