package org.shiva.video;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.view.*;
import android.webkit.*;
import android.widget.*;

/** Standard mobile viewport and a user-controlled native fit, without modifying page markup. */
final class BrowserViewport {
    static final int NORMAL=100, MIN=60, PRESET=75;
    static int clamp(int percent){return Math.max(MIN,Math.min(NORMAL,percent));}
    static int layoutSize(int available,int percent){
        return (int)Math.ceil(Math.max(0,available)*100.0/clamp(percent));
    }
    static void configure(WebView web){
        WebSettings s=web.getSettings();
        // Honor responsive HTML viewport in both mobile and desktop user-agent modes.
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setTextZoom(100);
        s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        web.setInitialScale(0);
        web.setVerticalScrollBarEnabled(true);
        web.setHorizontalScrollBarEnabled(true);
    }
    static void immersive(Activity a,boolean enabled){
        Window w=a.getWindow();
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController c=w.getInsetsController();
            if(c!=null){
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if(enabled)c.hide(WindowInsets.Type.systemBars());else c.show(WindowInsets.Type.systemBars());
                return;
            }
        }
        w.getDecorView().setSystemUiVisibility(enabled?
            View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE:0);
    }
    /**
     * WebViews receive a larger viewport at reduced fit, then the native view
     * transform scales it to the available rectangle. Android dispatches touch
     * events in child-local coordinates. No HTML/CSS/JS or frame changes.
     */
    static final class Host extends FrameLayout {
        private int percent=NORMAL;
        Host(Context c){super(c);setClipChildren(true);setClipToPadding(true);}
        int fit(){return percent;}
        void fit(int value){
            int next=clamp(value);if(percent==next)return;percent=next;requestLayout();invalidate();
        }
        @Override protected void onMeasure(int ws,int hs){
            int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
            int cw=MeasureSpec.makeMeasureSpec(layoutSize(w,percent),MeasureSpec.EXACTLY);
            int ch=MeasureSpec.makeMeasureSpec(layoutSize(h,percent),MeasureSpec.EXACTLY);
            for(int i=0;i<getChildCount();i++){View child=getChildAt(i);if(child.getVisibility()!=View.GONE)child.measure(cw,ch);}
            setMeasuredDimension(w,h);
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            float scale=percent/100f;
            for(int i=0;i<getChildCount();i++){View child=getChildAt(i);if(child.getVisibility()==View.GONE)continue;
                child.layout(0,0,child.getMeasuredWidth(),child.getMeasuredHeight());
                child.setPivotX(0);child.setPivotY(0);child.setScaleX(scale);child.setScaleY(scale);
            }
        }
    }
    /** Small visible native escape/fit controls, outside the web page. */
    static final class Controls extends LinearLayout {
        private final Host host;
        private final Button minus,fit,plus;
        Controls(Context c,Host host,Runnable close){
            super(c);this.host=host;setGravity(Gravity.CENTER_VERTICAL);setPadding(UiIcons.dp(c,4),0,UiIcons.dp(c,4),0);
            setBackgroundColor(ThemePrefs.color(c,0xff0d1421));
            ImageButton exit=UiIcons.button(c,R.drawable.ic_fullscreen_exit,"Revino la browser",0xff1a2636);
            addView(exit,new LayoutParams(UiIcons.dp(c,40),UiIcons.dp(c,40)));exit.setOnClickListener(v->close.run());
            TextView label=new TextView(c);label.setText("Pagină extinsă");label.setTextColor(0xffe6eefb);label.setTextSize(12);label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);label.setPadding(UiIcons.dp(c,6),0,0,0);
            addView(label,new LayoutParams(0,-2,1));
            minus=action(c,"−","Micșorează pagina",40,()->adjust(host.fit()-10));
            fit=action(c,"100%","Potrivește pagina la 75% sau revino la 100%",68,()->adjust(host.fit()==NORMAL?PRESET:NORMAL));
            plus=action(c,"+","Mărește pagina",40,()->adjust(host.fit()+10));
            refresh();
        }
        private Button action(Context c,String title,String desc,int width,Runnable work){
            Button b=new Button(c);b.setText(title);b.setAllCaps(false);b.setTextColor(0xffe6eefb);b.setTextSize(14);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(0,0,0,0);b.setBackground(UiIcons.background(c,0xff1a2636,8));
            b.setContentDescription(desc);b.setTooltipText(desc);
            LayoutParams p=new LayoutParams(UiIcons.dp(c,width),UiIcons.dp(c,40));p.leftMargin=UiIcons.dp(c,3);addView(b,p);
            b.setOnClickListener(v->work.run());return b;
        }
        private void adjust(int value){host.fit(value);refresh();}
        void refresh(){
            fit.setText(host.fit()+"%");
            fit.setContentDescription("Scară pagină "+host.fit()+"%. "+(host.fit()==NORMAL?"Potrivește la 75%":"Revino la 100%"));
            minus.setEnabled(host.fit()>MIN);plus.setEnabled(host.fit()<NORMAL);
        }
    }
}
