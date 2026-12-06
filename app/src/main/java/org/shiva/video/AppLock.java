package org.shiva.video;

import android.app.*;
import android.content.*;
import android.hardware.biometrics.*;
import android.os.*;
import android.widget.Toast;

/** Credential-backed access gate. Never stores or reads biometric data. */
final class AppLock {
    static boolean enabled(Context c,String key){return c.getSharedPreferences("device_lock",0).getBoolean(key,false);}
    static void set(Context c,String key,boolean value){c.getSharedPreferences("device_lock",0).edit().putBoolean(key,value).apply();}
    static boolean available(Context c){KeyguardManager k=(KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE);return k!=null&&k.isDeviceSecure();}
    static void authenticate(Activity a,String label,Runnable success,Runnable cancelled){
        if(!available(a)){Toast.makeText(a,"Configurează mai întâi o parolă/PIN sau biometrie în Android.",Toast.LENGTH_LONG).show();cancelled.run();return;}
        try{
            BiometricPrompt.Builder b=new BiometricPrompt.Builder(a).setTitle(label).setSubtitle("Confirmă identitatea cu metoda de blocare Android");
            if(Build.VERSION.SDK_INT>=30)b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG|BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            else b.setDeviceCredentialAllowed(true);
            b.build().authenticate(new CancellationSignal(),a.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){success.run();}
                @Override public void onAuthenticationError(int code,CharSequence err){cancelled.run();}
            });
        }catch(RuntimeException e){Toast.makeText(a,"Autentificarea nu este disponibilă.",Toast.LENGTH_LONG).show();cancelled.run();}
    }
}
