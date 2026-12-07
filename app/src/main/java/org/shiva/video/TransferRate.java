package org.shiva.video;

final class TransferRate {
    private static final long STALL_MS=4_000;
    private long previousBytes,previousChange=-1;
    private double bytesPerSecond;

    long measure(long bytes,long now){
        if(previousChange<0||bytes<previousBytes){
            previousBytes=bytes;
            previousChange=now;
            bytesPerSecond=0;
        }else if(bytes>previousBytes&&now>previousChange){
            long elapsed=now-previousChange;
            double current=(bytes-previousBytes)*1_000.0/elapsed;
            bytesPerSecond=bytesPerSecond==0?current:bytesPerSecond*0.6+current*0.4;
            previousBytes=bytes;
            previousChange=now;
        }else if(now-previousChange>=STALL_MS){
            previousChange=now;
            bytesPerSecond=0;
        }
        return Math.round(bytesPerSecond);
    }

    static long remainingSeconds(long bytes,long total,long speed){
        if(bytes<0||total<=bytes||speed<=0)return -1;
        return 1+(total-bytes-1)/speed;
    }
}
