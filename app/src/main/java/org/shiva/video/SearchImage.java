package org.shiva.video;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import java.util.UUID;

/** ImageDecoder interprets EXIF orientation. Both copies are metadata-free JPEGs. */
final class SearchImage {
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
        Bitmap bitmap=null,flipped=null;
        SearchImage result=null;
        try{
            bitmap=ImageDecoder.decodeBitmap(input,(decoder,info,s)->{
                int[] d=ReverseSearchPlan.fit(info.getSize().getWidth(),info.getSize().getHeight(),2560);
                decoder.setTargetSize(d[0],d[1]);decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            String token=UUID.randomUUID().toString();
            File dir=new File(new File(c.getCacheDir(),SearchImageProvider.DIR),token);
            if(!dir.mkdirs())throw new IOException("Cannot create image cache");
            result=new SearchImage(token,dir,bitmap.getWidth(),bitmap.getHeight());
            write(bitmap,result.original);
            Matrix matrix=new Matrix();matrix.setScale(-1,1);
            flipped=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,false);
            write(flipped,result.mirror);
            return result;
        }catch(IOException|RuntimeException e){if(result!=null)result.close();throw e;}
        finally{
            if(flipped!=null&&flipped!=bitmap)flipped.recycle();
            if(bitmap!=null)bitmap.recycle();
        }
    }
    private static void write(Bitmap image,File f)throws IOException{
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(f))){
            if(!image.compress(Bitmap.CompressFormat.JPEG,96,out))throw new IOException("Image encode failed");
        }
    }
    File file(ReverseSearchPlan.Variant v){return v==ReverseSearchPlan.Variant.MIRROR?mirror:original;}
    Uri uri(Context c,ReverseSearchPlan.Variant v){return SearchImageProvider.uri(c,token,file(v).getName());}
    Bitmap preview(ReverseSearchPlan.Variant v){
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=Math.max(1,Math.max(width,height)/384);
        return BitmapFactory.decodeFile(file(v).getAbsolutePath(),opts);
    }
    void close(){original.delete();mirror.delete();dir.delete();}
    static void cleanOld(Context c){
        File root=new File(c.getCacheDir(),SearchImageProvider.DIR);File[] folders=root.listFiles();if(folders==null)return;
        long before=System.currentTimeMillis()-12*60*60*1000L;
        for(File f:folders)if(f.isDirectory()&&f.getName().matches("[a-f0-9-]{36}")&&f.lastModified()<before){
            new File(f,"original.jpg").delete();new File(f,"mirror.jpg").delete();f.delete();
        }
    }
}
