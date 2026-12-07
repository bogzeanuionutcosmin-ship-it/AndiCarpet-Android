package org.shiva.video;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import java.util.UUID;

/** ImageDecoder interprets EXIF orientation. Both copies are metadata-free JPEGs. */
final class SearchImage {
    static final String DIR="reverse-search";
    final String token;
    final File dir,original,mirror;
    final int width,height;
    private SearchImage(String token,File dir,int w,int h){
        this.token=token;this.dir=dir;width=w;height=h;
        original=new File(dir,"original.jpg");mirror=new File(dir,"mirror.jpg");
    }
    static SearchImage prepare(Context c,Uri source)throws IOException{
        if(source==null||!"content".equals(source.getScheme()))throw new IOException("Choose a local image");
        ImageDecoder.Source input=ImageDecoder.createSource(c.getContentResolver(),source);
        Bitmap bitmap=ImageDecoder.decodeBitmap(input,(decoder,info,sourceInfo)->{
            int[] d=ReverseSearchPlan.fit(info.getSize().getWidth(),info.getSize().getHeight(),2560);
            decoder.setTargetSize(d[0],d[1]);
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        try{return cacheCopies(c,bitmap);}
        finally{bitmap.recycle();}
    }
    SearchImage crop(Context context,RectF fraction)throws IOException{
        Bitmap full=BitmapFactory.decodeFile(original.getAbsolutePath());
        if(full==null)throw new IOException("Image unavailable");
        Bitmap cropped=null;
        try{
            int[] bounds=ReverseSearchPlan.cropBounds(full.getWidth(),full.getHeight(),
                fraction.left,fraction.top,fraction.right,fraction.bottom);
            cropped=Bitmap.createBitmap(full,bounds[0],bounds[1],bounds[2],bounds[3]);
            return cacheCopies(context,cropped);
        }finally{
            if(cropped!=null&&cropped!=full)cropped.recycle();
            full.recycle();
        }
    }
    private static SearchImage cacheCopies(Context c,Bitmap bitmap)throws IOException{
        String token=UUID.randomUUID().toString();
        File dir=new File(new File(c.getCacheDir(),DIR),token);
        if(!dir.mkdirs())throw new IOException("Cannot create image cache");
        SearchImage result=new SearchImage(token,dir,bitmap.getWidth(),bitmap.getHeight());
        Bitmap flipped=null;
        try{
            write(bitmap,result.original);
            Matrix matrix=new Matrix();
            matrix.setScale(-1,1);
            flipped=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,false);
            write(flipped,result.mirror);
            return result;
        }catch(IOException|RuntimeException|OutOfMemoryError e){
            result.close();
            throw e;
        }finally{
            if(flipped!=null&&flipped!=bitmap)flipped.recycle();
        }
    }
    private static void write(Bitmap image,File f)throws IOException{
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(f))){
            if(!image.compress(Bitmap.CompressFormat.JPEG,96,out))throw new IOException("Image encode failed");
        }
    }
    File file(ReverseSearchPlan.Variant v){return v==ReverseSearchPlan.Variant.MIRROR?mirror:original;}
    byte[] uploadBytes(ReverseSearchPlan.Variant variant)throws IOException{
        Bitmap bmp=BitmapFactory.decodeFile(file(variant).getAbsolutePath());
        if(bmp==null)throw new IOException("Image unavailable");
        try{
            for(int pass=0;pass<6;pass++){
                for(int quality=90;quality>=50;quality-=10){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    if(!bmp.compress(Bitmap.CompressFormat.JPEG,quality,out))throw new IOException("Image encode failed");
                    if(out.size()<=490000)return out.toByteArray();
                }
                int w=Math.max(1,bmp.getWidth()*3/4),h=Math.max(1,bmp.getHeight()*3/4);
                Bitmap smaller=Bitmap.createScaledBitmap(bmp,w,h,true);
                if(smaller==bmp)throw new IOException("Image too large");
                bmp.recycle();bmp=smaller;
            }
            throw new IOException("Image too large");
        }finally{bmp.recycle();}
    }
    Bitmap preview(ReverseSearchPlan.Variant v){
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=Math.max(1,Math.max(width,height)/384);
        return BitmapFactory.decodeFile(file(v).getAbsolutePath(),opts);
    }
    void close(){original.delete();mirror.delete();dir.delete();}
    static void cleanOld(Context c){
        File root=new File(c.getCacheDir(),DIR);File[] folders=root.listFiles();if(folders==null)return;
        long before=System.currentTimeMillis()-12*60*60*1000L;
        for(File f:folders)if(f.isDirectory()&&f.getName().matches("[a-f0-9-]{36}")&&f.lastModified()<before){
            new File(f,"original.jpg").delete();new File(f,"mirror.jpg").delete();f.delete();
        }
    }
}
