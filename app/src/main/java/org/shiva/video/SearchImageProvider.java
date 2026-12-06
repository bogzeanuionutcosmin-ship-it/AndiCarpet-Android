package org.shiva.video;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.List;

/** Only explicitly selected, generated search images; never exposes the user's files. */
public final class SearchImageProvider extends ContentProvider {
    static final String DIR="reverse-search";
    @Override public boolean onCreate(){return true;}
    static Uri uri(Context c,String token,String filename){
        return new Uri.Builder().scheme("content").authority(c.getPackageName()+".searchimages").appendPath(token).appendPath(filename).build();
    }
    private File checked(Uri uri) throws FileNotFoundException{
        List<String> p=uri.getPathSegments();
        if(p.size()!=2||!p.get(0).matches("[a-f0-9-]{36}")||!p.get(1).matches("(original|mirror)\\.jpg")||getContext()==null)
            throw new FileNotFoundException("Invalid search image");
        File f=new File(new File(new File(getContext().getCacheDir(),DIR),p.get(0)),p.get(1));
        if(!f.isFile())throw new FileNotFoundException("Search image expired");
        return f;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException("Read only");
        return ParcelFileDescriptor.open(checked(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri){try{checked(uri);return "image/jpeg";}catch(FileNotFoundException e){return null;}}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor c=new MatrixCursor(columns);
        try{
            File f=checked(uri);Object[] values=new Object[columns.length];
            for(int i=0;i<columns.length;i++){
                if(OpenableColumns.DISPLAY_NAME.equals(columns[i]))values[i]="SHIVA-"+f.getName();
                else if(OpenableColumns.SIZE.equals(columns[i]))values[i]=f.length();
            }
            c.addRow(values);
        }catch(FileNotFoundException ignored){}
        return c;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException("Read only");}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException("Read only");}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException("Read only");}
}
