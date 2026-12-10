package org.shiva.video;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.Map;

/** Stage 2 native UI gate for the existing SHIVA app-lock preference. No credential storage.
 * Not a release security boundary until window, lifecycle and other surfaces are reviewed.
 */
public final class ShivaAppProtection implements Application.ActivityLifecycleCallbacks {
    private static final int SECURE=WindowManager.LayoutParams.FLAG_SECURE;
    private static final int BG=0xff0d1421;
    private static ShivaAppProtection instance;
    private final Map<Activity,Gate> gates=new IdentityHashMap<>();

    /** Local screens share the application gate and can also require the gallery lock. */
    public interface LocalMediaScreen {
        void onShivaUnlocked();
        default void onShivaLocked() {}
    }

    private static final class Gate {
        final LockSession session=new LockSession();
        final Map<View,Integer> accessibility=new IdentityHashMap<>();
        final ArrayList<AlertDialog> contentDialogs=new ArrayList<>();
        FrameLayout cover;
        Dialog dialog;
        Button unlock;
    }
    public static boolean enabled(Context context){return AppLock.enabled(context,"app");}
    public static boolean galleryEnabled(Context context){return AppLock.enabled(context,"gallery");}
    public static boolean canPreview(Activity activity, String url) {
        return authorized(activity) && BrowserSession.safeUrl(url) && !BrowserAuthentication.sensitive(url);
    }
    public static void setProtection(Activity activity, boolean gallery, boolean enable, Runnable finished) {
        if (!authorized(activity)) {
            finished.run();
            return;
        }
        String scope = gallery ? "gallery" : "app";
        boolean previous = AppLock.enabled(activity, scope);
        String target = gallery ? "galeria" : "aplicația SHIVA";
        AppLock.authenticate(activity, (enable ? "Protejează " : "Deblochează ") + target, () -> {
            if (!activity.isFinishing() && !activity.isDestroyed() && AppLock.enabled(activity, scope) == previous) {
                AppLock.set(activity, scope, enable);
                if (!gallery) activity.recreate();
            }
            finished.run();
        }, finished);
    }
    public static boolean protects(Activity activity) {
        return enabled(activity) ||
                activity instanceof LocalMediaScreen && galleryEnabled(activity);
    }
    /** Call on the main thread. A protected Activity must have its own current grant. */
    public static boolean authorized(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return false;
        if (!protects(activity)) return true;
        Gate state=instance==null?null:instance.gates.get(activity);
        return state!=null&&state.session.unlocked();
    }
    public static void showLocalDialog(Activity activity,AlertDialog.Builder builder) {
        if (!authorized(activity)) return;
        AlertDialog dialog=builder.create();
        if (protects(activity)) {
            dialog.getWindow().addFlags(SECURE);
            Gate state=instance.gates.get(activity);
            state.contentDialogs.add(dialog);
            dialog.setOnDismissListener(ignored->state.contentDialogs.remove(dialog));
        }
        dialog.show();
    }
    public static void install(Application app){
        // Legacy SHIVA minSdk=29. Register before native browser initialization.
        if(Build.VERSION.SDK_INT>=29){
            instance=new ShivaAppProtection();
            app.registerActivityLifecycleCallbacks(instance);
        }
    }
    private Gate gate(Activity a){Gate g=gates.get(a);if(g==null){g=new Gate();gates.put(a,g);}return g;}
    private static void secure(Activity a){a.getWindow().addFlags(SECURE);}
    private static long now(){return SystemClock.elapsedRealtime();}
    private void cover(Activity a,Gate g){
        secure(a);
        View decor=a.getWindow().getDecorView();
        if(!(decor instanceof ViewGroup))throw new IllegalStateException("No activity decor for SHIVA lock");
        ViewGroup parent=(ViewGroup)decor;
        if(g.cover==null){
            // Install an opaque, touch- and focus-absorbing cover before drawing the protected UI.
            g.cover=new FrameLayout(a);g.cover.setBackgroundColor(BG);g.cover.setClickable(true);g.cover.setFocusableInTouchMode(true);
            TextView label=new TextView(a);label.setText("SHIVA · Blocat");label.setTextColor(Color.WHITE);label.setTextSize(20);label.setGravity(Gravity.CENTER);
            g.cover.addView(label,new FrameLayout.LayoutParams(-1,-1));
            parent.addView(g.cover,new ViewGroup.LayoutParams(-1,-1));
        }
        // Suppress underlying accessibility nodes while this Activity is locked.
        for(int i=0;i<parent.getChildCount();i++){
            View v=parent.getChildAt(i);if(v==g.cover)continue;
            if(!g.accessibility.containsKey(v))g.accessibility.put(v,v.getImportantForAccessibility());
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        g.cover.bringToFront();g.cover.requestFocus();
    }
    private void show(Activity a,Gate g){
        if(g.session.unlocked()||a.isFinishing()||a.isDestroyed())return;
        cover(a,g);
        if(g.dialog!=null&&g.dialog.isShowing())return;
        Dialog dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
        dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);
        if(a instanceof LocalMediaScreen){
            dialog.setOnKeyListener((ignored,key,event)->{
                if(key!=KeyEvent.KEYCODE_BACK)return false;
                if(event.getAction()==KeyEvent.ACTION_UP)a.finish();
                return true;
            });
        }
        LinearLayout layout=new LinearLayout(a);layout.setOrientation(LinearLayout.VERTICAL);layout.setGravity(Gravity.CENTER);layout.setBackgroundColor(BG);
        int pad=Math.round(24*a.getResources().getDisplayMetrics().density);layout.setPadding(pad,pad,pad,pad);
        TextView title=new TextView(a);title.setText("SHIVA · Blocat");title.setTextColor(Color.WHITE);title.setTextSize(24);title.setGravity(Gravity.CENTER);layout.addView(title,new LinearLayout.LayoutParams(-1,-2));
        Button button=new Button(a);button.setText("Deblochează SHIVA");button.setAllCaps(false);layout.addView(button,new LinearLayout.LayoutParams(-2,-2));
        button.setEnabled(!g.session.authenticating());button.setOnClickListener(v->authenticate(a,g));
        dialog.setContentView(layout);Window w=dialog.getWindow();if(w==null)throw new IllegalStateException("No SHIVA lock window");
        w.addFlags(SECURE);w.setBackgroundDrawable(new ColorDrawable(BG));
        g.dialog=dialog;g.unlock=button;dialog.show();w.setLayout(-1,-1);
    }
    private void authenticate(Activity a,Gate g){
        long token=g.session.begin();if(token<0)return;
        if(g.unlock!=null)g.unlock.setEnabled(false);
        AppLock.authenticate(a,"Deblochează SHIVA",()->complete(a,g,token,true),()->complete(a,g,token,false));
    }
    private void complete(Activity a,Gate g,long token,boolean success){
        if(gates.get(a)!=g||!g.session.complete(token,success,now()))return;
        if(g.unlock!=null)g.unlock.setEnabled(true);
        if(g.session.unlocked())unlock(a,g);
    }
    private void unlock(Activity a,Gate g){
        reveal(g);
        if(a instanceof LocalMediaScreen)((LocalMediaScreen)a).onShivaUnlocked();
    }
    private void dismissContentDialogs(Gate g){
        for(AlertDialog dialog:new ArrayList<>(g.contentDialogs))dialog.dismiss();
        g.contentDialogs.clear();
    }
    private void reveal(Gate g){
        if(g.dialog!=null){g.dialog.dismiss();g.dialog=null;g.unlock=null;}
        for(Map.Entry<View,Integer> entry:g.accessibility.entrySet())entry.getKey().setImportantForAccessibility(entry.getValue());
        g.accessibility.clear();
        if(g.cover!=null){if(g.cover.getParent() instanceof ViewGroup)((ViewGroup)g.cover.getParent()).removeView(g.cover);g.cover=null;}
        // Do not clear FLAG_SECURE: native private-mode screenshot rules remain separate.
    }
    @Override public void onActivityPreCreated(Activity a,Bundle state){if(protects(a)){secure(a);gate(a);}}
    @Override public void onActivityCreated(Activity a,Bundle state){}
    @Override public void onActivityPostCreated(Activity a,Bundle state){if(protects(a)&&!a.isFinishing())cover(a,gate(a));}
    @Override public void onActivityPreResumed(Activity a){if(protects(a)&&!a.isFinishing())cover(a,gate(a));}
    @Override public void onActivityResumed(Activity a){}
    @Override public void onActivityPostResumed(Activity a){
        if(a.isFinishing())return;
        if(!protects(a)){
            Gate previous=gates.remove(a);
            if(previous!=null){previous.session.destroy();reveal(previous);}
            if(a instanceof LocalMediaScreen)((LocalMediaScreen)a).onShivaUnlocked();
            return;
        }
        Gate g=gate(a);g.session.resume(now());
        if(g.session.unlocked())unlock(a,g);else show(a,g);
    }
    @Override public void onActivityPrePaused(Activity a){
        Gate g=gates.get(a);
        if(g==null)return;
        boolean wasUnlocked=g.session.unlocked();
        g.session.pause();
        dismissContentDialogs(g);
        if(protects(a)&&!a.isFinishing()){
            cover(a,g);
            if(wasUnlocked&&a instanceof LocalMediaScreen)((LocalMediaScreen)a).onShivaLocked();
        }
    }
    @Override public void onActivityPaused(Activity a){}
    @Override public void onActivityStarted(Activity a){}
    @Override public void onActivityStopped(Activity a){}
    @Override public void onActivitySaveInstanceState(Activity a,Bundle state){}
    @Override public void onActivityDestroyed(Activity a){Gate g=gates.remove(a);if(g!=null){g.session.destroy();dismissContentDialogs(g);reveal(g);}}
}
