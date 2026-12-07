package org.shiva.video;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Signed/CDN source URLs may be sensitive: keep only per-job authenticated ciphertext on disk. */
final class RetrySourceVault {
    private static final String ALIAS="shiva.download.retry.v1";
    private static synchronized SecretKey key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        if(!create)throw new IllegalStateException("Retry key unavailable");
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    static String seal(String jobId,DownloadRetrySource source)throws Exception{
        return sealBytes(jobId,source.encode());
    }
    static DownloadRetrySource open(String jobId,String blob)throws Exception{
        return DownloadRetrySource.decode(openBytes(jobId,blob));
    }
    static String sealBytes(String purpose,byte[] payload)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));
        cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(payload),Base64.NO_WRAP);
    }
    static byte[] openBytes(String purpose,String blob)throws Exception{
        if(blob==null||blob.length()>350000)throw new IllegalArgumentException("Invalid retry ciphertext");
        String[] parts=blob.split(":",2);
        if(parts.length!=2)throw new IllegalArgumentException("Invalid retry ciphertext");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP));
    }
}
