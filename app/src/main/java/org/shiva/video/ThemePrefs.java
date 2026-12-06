package org.shiva.video;

import android.content.Context;

final class ThemePrefs {
    static final String[] NAMES={"Ocean","Carbon","Amethyst","Forest","Crimson"};
    private static final int[][] PALETTES={
        {0xff0d1421,0xff1a2636,0xff2563eb},
        {0xff101114,0xff25272b,0xff5478bb},
        {0xff191329,0xff2a2140,0xff8254d6},
        {0xff101d17,0xff20372b,0xff22845b},
        {0xff241317,0xff392329,0xffb93655}
    };
    static int index(Context c){return Math.max(0,Math.min(NAMES.length-1,c.getSharedPreferences("appearance",0).getInt("palette",0)));}
    static void set(Context c,int i){c.getSharedPreferences("appearance",0).edit().putInt("palette",i).apply();}
    static int color(Context c,int value){
        int i=value==0xff0d1421?0:value==0xff1a2636?1:value==0xff2563eb?2:-1;
        return i<0?value:PALETTES[index(c)][i];
    }
}
