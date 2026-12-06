package org.shiva.video;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;

/** Small original vectors, accessible icon-only controls, and touch feedback. */
final class UiIcons {
    private UiIcons(){}
    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static Drawable background(Context c,int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(ThemePrefs.color(c,color));bg.setCornerRadius(dp(c,radius));
        return new RippleDrawable(ColorStateList.valueOf(0x33ffffff),bg,null);
    }
    static ImageButton button(Context c,int drawable,String label,int color){
        ImageButton b=new ImageButton(c);b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(c,10),dp(c,10),dp(c,10),dp(c,10));
        b.setMinimumWidth(0);b.setMinimumHeight(0);
        b.setBackground(background(c,color,10));
        setIcon(b,drawable,label);return b;
    }
    static void setIcon(ImageButton b,int drawable,String label){
        b.setImageResource(drawable);b.setContentDescription(label);b.setTooltipText(label);
    }
    static void select(ImageButton b,boolean selected,int normal,int accent){
        b.setSelected(selected);b.setBackground(background(b.getContext(),selected?accent:normal,10));
    }
    static void withIcon(Button b,int id){
        Drawable d=b.getContext().getDrawable(id);
        if(d!=null){int size=dp(b.getContext(),18);d.setBounds(0,0,size,size);
            b.setCompoundDrawablesRelative(d,null,null,null);b.setCompoundDrawablePadding(dp(b.getContext(),6));}
    }
}
