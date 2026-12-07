package org.shiva.video;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.util.List;

/** A user-started, non-exported foreground service, with a generic notification. */
public final class ShivaExportService extends Service {
    private static final String CHANNEL="shiva_local_exports";
    private static final int NOTICE=90431;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    private int empty;
    static boolean start(Context context){
        try{context.startForegroundService(new Intent(context,ShivaExportService.class));return true;}
        catch(RuntimeException denied){return false;}
    }
    @Override public void onCreate(){
        super.onCreate();
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Exporturi SHIVA",NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTICE,notification(0,0),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        PowerManager power=getSystemService(PowerManager.class);
        wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"shiva:local-exports");
        wake.setReferenceCounted(false);handler.post(tick);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){empty=0;return START_NOT_STICKY;}
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            List<ShivaExportQueue.Job> jobs=ShivaExportQueue.get(ShivaExportService.this).snapshot();
            int active=0,progress=0;
            for(ShivaExportQueue.Job j:jobs)if(j.active()){active++;progress+=j.done;}
            if(active==0){
                if(wake!=null&&wake.isHeld())wake.release();
                if(++empty>=3){stopSelf();return;}
            }else{empty=0;if(wake!=null&&!wake.isHeld())wake.acquire(30*60*1000L);}
            getSystemService(NotificationManager.class).notify(NOTICE,notification(active,active==0?0:progress/active));
            handler.postDelayed(this,1200);
        }
    };
    private Notification notification(int active,int progress){
        Intent intent=new Intent(this,ShivaExportActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open=PendingIntent.getActivity(this,90431,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("SHIVA · Exporturi")
                .setContentText(active==0?"Se pregătesc exporturile":active+" în procesare")
                .setVisibility(Notification.VISIBILITY_SECRET).setContentIntent(open)
                .setOngoing(true).setOnlyAlertOnce(true).setProgress(100,progress,active==0||progress==0).build();
    }
    @Override public void onTimeout(int startId,int fgsType){
        ShivaExportQueue.get(this).cancelAll("Android a atins limita de timp pentru exporturi în fundal.");stopSelf();
    }
    @Override public void onDestroy(){
        handler.removeCallbacks(tick);if(wake!=null&&wake.isHeld())wake.release();
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
