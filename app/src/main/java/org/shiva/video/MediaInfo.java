package org.shiva.video;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.util.Size;
import java.io.*;
import java.util.Locale;

final class MediaInfo {
    static long number(String s){try{return Long.parseLong(s);}catch(Exception e){return 0;}}
    static void inspect(Context c,MediaLibrary.Entry e){
        Uri u=Uri.parse(e.uri);
        if(e.image()){
            try(InputStream in=c.getContentResolver().openInputStream(u)){BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeStream(in,null,o);e.width=Math.max(0,o.outWidth);e.height=Math.max(0,o.outHeight);}catch(Exception ignored){}
        }else{
            MediaMetadataRetriever r=new MediaMetadataRetriever();
            try{r.setDataSource(c,u);e.duration=number(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));e.width=(int)number(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));e.height=(int)number(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                int rotation=(int)number(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));if(rotation==90||rotation==270){int w=e.width;e.width=e.height;e.height=w;}
            }catch(Exception ignored){}finally{try{r.release();}catch(Exception ignored){}}
        }
    }
    static Bitmap thumbnail(Context c,MediaLibrary.Entry e){
        Uri u=Uri.parse(e.uri);
        try{return c.getContentResolver().loadThumbnail(u,new Size(320,220),null);}catch(Exception ignored){}
        if(e.video()){
            MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(c,u);return r.getScaledFrameAtTime(Math.max(0,Math.min(e.duration*1000/4,3_000_000L)),MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,220);}
            catch(Exception|OutOfMemoryError ignored){}finally{try{r.release();}catch(Exception ignored){}}
        }else if(e.image()){
            try{
                BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                try(InputStream in=c.getContentResolver().openInputStream(u)){BitmapFactory.decodeStream(in,null,o);}
                int factor=1;while(Math.max(o.outWidth,o.outHeight)/factor>500)factor*=2;o.inSampleSize=factor;o.inJustDecodeBounds=false;
                try(InputStream in=c.getContentResolver().openInputStream(u)){return BitmapFactory.decodeStream(in,null,o);}
            }catch(Exception|OutOfMemoryError ignored){}
        }
        return null;
    }
    static String duration(long ms){long s=Math.max(0,ms/1000);return String.format(Locale.ROOT,"%d:%02d",s/60,s%60);}
    static String size(long n){return n>0?String.format(Locale.ROOT,"%.1f MB",n/1048576.0):"— MB";}
}
