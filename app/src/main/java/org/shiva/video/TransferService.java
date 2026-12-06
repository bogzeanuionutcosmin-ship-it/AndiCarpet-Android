package org.shiva.video;

import android.app.*;
import android.content.*;
import android.os.*;
import android.content.pm.ServiceInfo;
import java.util.List;

/** A user-started data-sync foreground service keeps live transfers running off-screen. */
public final class TransferService extends Service {
    private static final String CHANNEL="shiva_transfers";
    private static final int ID=903;
    private final Handler h=new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    private int emptyChecks;
    static boolean start(Context c){
        try{c.startForegroundService(new Intent(c,TransferService.class));return true;}catch(RuntimeException e){return false;}
    }
    @Override public void onCreate(){
        super.onCreate();
        NotificationManager m=getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel(CHANNEL,"Descărcări SHIVA",NotificationManager.IMPORTANCE_LOW));
        startForeground(ID,notification("Se pregătesc transferurile",0,0),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        PowerManager p=getSystemService(PowerManager.class);wake=p.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"shiva:transfers");wake.setReferenceCounted(false);
        h.post(tick);
    }
    @Override public int onStartCommand(Intent i,int flags,int startId){emptyChecks=0;return START_NOT_STICKY;}
    private final Runnable tick=new Runnable(){
        public void run(){
            List<StreamDownloads.Job> jobs=StreamDownloads.get(TransferService.this).snapshot();
            int active=0,paused=0,progress=0,known=0;
            for(StreamDownloads.Job j:jobs)if(j.active()){active++;if(j.paused)paused++;else if(j.total>0){known++;progress+=(int)(100L*j.done/j.total);}}
            if(active==0){
                if(++emptyChecks>=2){stopSelf();return;}
            }else emptyChecks=0;
            if(active>paused){if(!wake.isHeld())wake.acquire(30*60*1000L);}else if(wake.isHeld())wake.release();
            getSystemService(NotificationManager.class).notify(ID,notification(active+" active • "+paused+" în pauză",known>0?progress/known:0,known));
            h.postDelayed(this,1500);
        }
    };
    private Notification notification(String description,int value,int known){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).putExtra("show_downloads",true),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("SHIVA • Descărcări")
            .setContentText(description).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setProgress(100,value,known==0).build();
    }
    @Override public void onTimeout(int startId,int fgsType){StreamDownloads.get(this).cancelAll("Android a atins limita de timp pentru transferuri în fundal.");stopSelf();}
    @Override public void onDestroy(){h.removeCallbacksAndMessages(null);if(wake!=null&&wake.isHeld())wake.release();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
}
