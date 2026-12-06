package org.shiva.video;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Codec-backed local export. Originals are never overwritten. */
@UnstableApi
final class VideoExport {
    static void convert(Context context,Uri uri,File out,long start,long end,int height,StreamDownloads.Job job)throws Exception{
        HandlerThread thread=new HandlerThread("shiva-export-"+job.id.substring(0,8));thread.start();
        Handler handler=new Handler(thread.getLooper());CountDownLatch finished=new CountDownLatch(1);
        AtomicReference<Throwable> error=new AtomicReference<>();AtomicReference<Transformer> transformer=new AtomicReference<>();
        int desiredHeight=height;
        if(height>0){MediaMetadataRetriever metadata=new MediaMetadataRetriever();try{metadata.setDataSource(context,uri);
            int h=Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));if(h>0)desiredHeight=Math.min(height,h);
        }catch(Exception ignored){}finally{metadata.release();}}
        final int scale=desiredHeight;
        handler.post(()->{
            try{
                MediaItem.Builder mb=new MediaItem.Builder().setUri(uri);
                if(start>0||end>0){MediaItem.ClippingConfiguration.Builder cb=new MediaItem.ClippingConfiguration.Builder();cb.setStartPositionMs(start);if(end>0)cb.setEndPositionMs(end);mb.setClippingConfiguration(cb.build());}
                EditedMediaItem.Builder input=new EditedMediaItem.Builder(mb.build());
                Transformer.Builder builder=new Transformer.Builder(context).setLooper(thread.getLooper()).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC);
                if(scale>0){
                    input.setEffects(new Effects(Collections.emptyList(),Collections.singletonList(Presentation.createForHeight(scale))));
                    int bitrate=scale<=480?850000:1800000;
                    builder.setEncoderFactory(new DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(
                        new VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build());
                }
                Transformer t=builder.addListener(new Transformer.Listener(){
                    @Override public void onCompleted(Composition c,ExportResult r){job.done=99;finished.countDown();}
                    @Override public void onError(Composition c,ExportResult r,ExportException e){error.set(e);finished.countDown();}
                }).build();
                transformer.set(t);t.start(input.build(),out.getAbsolutePath());
            }catch(Throwable e){error.set(e);finished.countDown();}
        });
        try{
            while(!finished.await(800,TimeUnit.MILLISECONDS)){
                job.checkCancelled();handler.post(()->{Transformer t=transformer.get();if(t!=null){ProgressHolder p=new ProgressHolder();if(t.getProgress(p)==Transformer.PROGRESS_STATE_AVAILABLE)job.done=Math.min(98,p.progress);}});
            }
            if(error.get()!=null)throw new IOException("Codec-ul nu a putut exporta acest clip.",error.get());
            job.checkCancelled();if(!out.isFile()||out.length()==0)throw new IOException("Export incomplet.");
        }finally{
            CountDownLatch stop=new CountDownLatch(1);handler.post(()->{try{Transformer t=transformer.get();if(t!=null&&finished.getCount()>0)t.cancel();}finally{stop.countDown();}});
            try{stop.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){}thread.quitSafely();
        }
    }
}
