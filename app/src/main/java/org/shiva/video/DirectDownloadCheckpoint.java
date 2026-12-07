package org.shiva.video;

import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Private checkpoint for direct HTTP Range retries across process termination. */
final class DirectDownloadCheckpoint {
    private static final long MAX_AGE_MS=48L*60*60*1000;
    private static final String METADATA="range-checkpoint";
    static final class State {
        final String validator,target;
        final long length;
        State(String validator,String target,long length){
            this.validator=validator;this.target=target;this.length=length;
        }
    }

    private final AtomicFile metadata;
    private final String purpose;

    DirectDownloadCheckpoint(File directory,String id,String sourceKey){
        metadata=new AtomicFile(new File(directory,METADATA));
        purpose="direct-range:"+id+":"+sourceKey;
    }

    static boolean validId(String value){
        return value!=null&&value.matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");
    }

    static boolean visiblePartial(File directory,File input){
        File metadata=new File(directory,METADATA);
        return input.isFile()&&input.length()>0&&input.lastModified()>=System.currentTimeMillis()-MAX_AGE_MS&&
            metadata.isFile()&&metadata.length()>0&&metadata.length()<=8192;
    }

    State load(File input){
        if(!visiblePartial(input.getParentFile(),input))return null;
        try{
            byte[] data=RetrySourceVault.openBytes(purpose,new String(metadata.readFully(),StandardCharsets.UTF_8));
            JSONObject json=new JSONObject(new String(data,StandardCharsets.UTF_8));
            String validator=json.getString("validator"),target=json.getString("destination");
            long length=json.getLong("length");
            if(!strongValidator(validator)||!target.matches("[0-9a-f]{64}")||input.length()>=length)return null;
            return new State(validator,target,length);
        }catch(Exception unavailable){return null;}
    }

    static boolean strongValidator(String value){
        return value!=null&&value.length()<=512&&value.matches("\"[!#-~]+\"");
    }

    void save(String validator,String target,long length){
        if(!strongValidator(validator)||length<=0||target.isEmpty()){clear();return;}
        FileOutputStream output=null;
        try{
            JSONObject json=new JSONObject().put("validator",validator).put("destination",target).put("length",length);
            byte[] data=RetrySourceVault.sealBytes(purpose,json.toString().getBytes(StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8);
            output=metadata.startWrite();
            output.write(data);
            metadata.finishWrite(output);
        }catch(Exception unavailable){
            if(output!=null)metadata.failWrite(output);
            clear();
        }
    }

    void clear(){metadata.delete();}
}
