package org.shiva.video;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.widget.Toast;
import java.io.*;

final class MediaDestination {
    static final int PICK_FOLDER=761;
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("media_destination",0);}
    static String tree(Context c){return prefs(c).getString("tree","");}
    static String label(Context c){
        String value=tree(c);if(value.isEmpty())return "Downloads/SHIVA";
        try{return DocumentsContract.getTreeDocumentId(Uri.parse(value));}catch(Exception e){return "Folder ales";}
    }
    static void choose(Activity a){
        new AlertDialog.Builder(a).setTitle("Folder de salvare").setMessage("Folder curent: "+label(a)+"\nSe aplică noilor descărcări și exporturi.")
            .setPositiveButton("Alege folder",(d,w)->{
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try{a.startActivityForResult(i,PICK_FOLDER);}catch(RuntimeException e){toast(a,"Selectorul de foldere nu este disponibil.");}
            }).setNeutralButton("Implicit",(d,w)->prefs(a).edit().remove("tree").apply()).setNegativeButton("Anulează",null).show();
    }
    static void accept(Activity a,Intent i){
        Uri u=i.getData();if(u==null||!DocumentsContract.isTreeUri(u))return;
        try{a.getContentResolver().takePersistableUriPermission(u,i.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
            prefs(a).edit().putString("tree",u.toString()).commit();toast(a,"Folder de salvare actualizat.");}
        catch(Exception e){toast(a,"Android nu a acordat acces permanent la folder.");}
    }
    private static void toast(Context c,String m){Toast.makeText(c,m,Toast.LENGTH_LONG).show();}
    static String safeName(String name){
        if(name==null)name="SHIVA";String cleaned=name.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]","_").trim();
        if(cleaned.length()>150){int dot=cleaned.lastIndexOf('.');String suffix=dot>0&&cleaned.length()-dot<12?cleaned.substring(dot):"";cleaned=cleaned.substring(0,138)+suffix;}
        return cleaned.isEmpty()||cleaned.equals(".")||cleaned.equals("..")?"SHIVA":cleaned;
    }
    static Uri publish(Context c,File file,String name,String mime,String tree)throws IOException{
        if(!file.isFile()||file.length()==0)throw new IOException("Fișierul este gol.");
        name=safeName(name);ContentResolver cr=c.getContentResolver();Uri uri=null;boolean saf=tree!=null&&!tree.isEmpty();
        try{
            if(saf){Uri t=Uri.parse(tree);Uri parent=DocumentsContract.buildDocumentUriUsingTree(t,DocumentsContract.getTreeDocumentId(t));uri=DocumentsContract.createDocument(cr,parent,mime,name);}
            else{
                ContentValues values=new ContentValues();values.put(MediaStore.Downloads.DISPLAY_NAME,name);values.put(MediaStore.Downloads.MIME_TYPE,mime);
                values.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/SHIVA/");values.put(MediaStore.Downloads.IS_PENDING,1);
                uri=cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            }
            if(uri==null)throw new IOException("Folder inaccesibil sau plin.");
            try(InputStream in=new FileInputStream(file);OutputStream out=cr.openOutputStream(uri,"w")){
                if(out==null)throw new IOException("Folder inaccesibil.");
                byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
            }
            if(!saf){ContentValues values=new ContentValues();values.put(MediaStore.Downloads.IS_PENDING,0);if(cr.update(uri,values,null,null)!=1)throw new IOException("Publicare eșuată.");}
            return uri;
        }catch(Exception e){if(uri!=null)try{cr.delete(uri,null,null);}catch(Exception ignored){}throw e instanceof IOException?(IOException)e:new IOException("Nu se poate scrie în folderul ales.",e);}
    }
}
