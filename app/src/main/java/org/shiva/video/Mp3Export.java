package org.shiva.video;

import android.media.*;
import java.io.*;
import java.nio.*;
import java.util.Arrays;

/** Decode actual audio with Android MediaCodec, encode actual MPEG Layer III using Shine. */
final class Mp3Export {
    private static native long create(int rate,int channels);
    private static native int blockSize(long handle);
    private static native byte[] encode(long handle,short[] pcm)throws IOException;
    private static native byte[] flush(long handle)throws IOException;
    private static native void release(long handle);
    static void convert(File input,File output,StreamDownloads.Job job)throws Exception{
        System.loadLibrary("shiva_mp3");
        MediaExtractor extractor=new MediaExtractor();
        MediaCodec codec=null;long encoder=0;boolean success=false;
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(output))){
            extractor.setDataSource(input.getAbsolutePath());int index=-1;
            for(int i=0;i<extractor.getTrackCount();i++){String mime=extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);if(mime!=null&&mime.startsWith("audio/")){index=i;break;}}
            if(index<0)throw new IOException("Fișierul nu conține audio.");
            MediaFormat format=extractor.getTrackFormat(index);extractor.selectTrack(index);
            if((extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new IOException("Audio protejat.");
            String mime=format.getString(MediaFormat.KEY_MIME);
            codec=MediaCodec.createDecoderByType(mime);codec.configure(format,null,null,0);codec.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean inputEnd=false,outputEnd=false;short[] block=null;int fill=0;long last=System.nanoTime();int channels=0,rate=0;
            while(!outputEnd){
                job.checkCancelled();
                if(!inputEnd){
                    int b=codec.dequeueInputBuffer(10000);if(b>=0){
                        ByteBuffer data=codec.getInputBuffer(b);if(data==null)throw new IOException("Decoder indisponibil.");data.clear();
                        int n=extractor.readSampleData(data,0);
                        if(n<0){codec.queueInputBuffer(b,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}
                        else{if((extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new IOException("Audio protejat.");codec.queueInputBuffer(b,0,n,extractor.getSampleTime(),0);extractor.advance();}
                        last=System.nanoTime();
                    }
                }
                int b=codec.dequeueOutputBuffer(info,10000);
                if(b==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat decoded=codec.getOutputFormat();
                    int newRate=decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE),newChannels=decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    int pcm=decoded.containsKey(MediaFormat.KEY_PCM_ENCODING)?decoded.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
                    if(pcm!=AudioFormat.ENCODING_PCM_16BIT)throw new IOException("Format PCM incompatibil cu MP3.");
                    if(encoder!=0&&(newRate!=rate||newChannels!=channels))throw new IOException("Formatul audio s-a schimbat în timpul conversiei.");
                    if(encoder==0){rate=newRate;channels=newChannels;encoder=create(rate,channels);if(encoder==0)throw new IOException("MP3 acceptă mono/stereo și rate standard.");block=new short[blockSize(encoder)];}
                    last=System.nanoTime();
                }else if(b>=0){
                    ByteBuffer pcm=codec.getOutputBuffer(b);
                    if(info.size>0){
                        if(encoder==0||pcm==null||info.size%2!=0)throw new IOException("Decoder PCM incompatibil.");
                        pcm.position(info.offset);pcm.limit(info.offset+info.size);pcm.order(ByteOrder.LITTLE_ENDIAN);
                        while(pcm.remaining()>=2){
                            block[fill++]=pcm.getShort();
                            if(fill==block.length){out.write(encode(encoder,block));fill=0;}
                        }
                    }
                    outputEnd=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(b,false);last=System.nanoTime();
                }else if(System.nanoTime()-last>30_000_000_000L)throw new IOException("Decoder audio blocat.");
            }
            if(encoder==0)throw new IOException("Audio gol.");
            if(fill>0){Arrays.fill(block,fill,block.length,(short)0);out.write(encode(encoder,block));}
            out.write(flush(encoder));out.flush();success=true;
        }finally{
            if(encoder!=0)release(encoder);
            if(codec!=null){try{codec.stop();}catch(Exception ignored){}codec.release();}
            extractor.release();if(!success)output.delete();
        }
        if(output.length()<256)throw new IOException("MP3 incomplet.");
    }
}
