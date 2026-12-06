package org.shiva.video;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import androidx.core.content.FileProvider;
import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;

final class Updater {
    private static final String API = "https://api.github.com/repos/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/releases?per_page=100";
    private final Activity a;
    private final Button button;
    private final SharedPreferences prefs;
    private final DownloadManager dm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean checking, resumed, installing, validating;
    private long offeredVersion = -1;
    private String offeredUrl, offeredDigest;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    Updater(Activity activity, Button control) {
        a = activity; button = control;
        prefs = a.getSharedPreferences("updates", Context.MODE_PRIVATE);
        dm = (DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);
        button.setOnClickListener(v -> action());
    }

    void resume() { resumed = true; installing = false; handler.removeCallbacks(tick); tick.run(); }
    void pause() { resumed = false; handler.removeCallbacks(tick); }
    private long installed() throws PackageManager.NameNotFoundException {
        return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).getLongVersionCode();
    }
    private File file(long version) {
        File base = a.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (base == null) throw new IllegalStateException("Stocare indisponibilă");
        return new File(base, "shiva-updates/update-" + version + ".apk");
    }

    void check(boolean interactive) {
        if (checking || prefs.getLong("id", -1) != -1) return;
        checking = true;
        button.setText("Verific…");
        new Thread(() -> {
            try {
                long current = installed(), best = current;
                String link = null, digest = null;
                HttpURLConnection c = (HttpURLConnection)new URL(API).openConnection();
                c.setConnectTimeout(12000); c.setReadTimeout(12000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "SHIVA-Video-Downloader");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try(InputStream in = c.getInputStream()) {
                    byte[] b = new byte[8192]; int n;
                    while ((n = in.read(b)) != -1) {
                        if (out.size()+n > 4_000_000) throw new IOException("Răspuns prea mare");
                        out.write(b,0,n);
                    }
                } finally { c.disconnect(); }
                JSONArray releases = new JSONArray(out.toString("UTF-8"));
                for(int i=0;i<releases.length();i++) {
                    JSONObject rel=releases.getJSONObject(i);
                    if (rel.optBoolean("draft") || rel.optBoolean("prerelease")) continue;
                    String tag=rel.optString("tag_name");
                    JSONArray assets=rel.optJSONArray("assets");
                    if (assets==null) continue;
                    for(int j=0;j<assets.length();j++) {
                        JSONObject asset=assets.getJSONObject(j);
                        String candidate=asset.optString("browser_download_url");
                        String hash=asset.optString("digest");
                        if(ReleasePolicy.accepts(tag,asset.optString("name"),candidate,best) && hash.matches("sha256:[0-9a-fA-F]{64}")) {
                            best=ReleasePolicy.version(tag); link=candidate; digest=hash.substring(7).toLowerCase(Locale.ROOT);
                        }
                    }
                }
                final long version=best; final String target=link, expectedDigest=digest;
                a.runOnUiThread(() -> {
                    checking=false;
                    if(a.isDestroyed()) return;
                    offeredVersion=version; offeredUrl=target; offeredDigest=expectedDigest;
                    refresh();
                    if(interactive) {
                        if(target!=null) offer();
                        else toast("Nu există o versiune SHIVA mai nouă.");
                    }
                });
            } catch(Exception e) {
                a.runOnUiThread(() -> { checking=false; if(a.isDestroyed())return; refresh(); if(interactive)toast("Verificarea actualizării a eșuat. Încearcă din nou."); });
            }
        }, "shiva-update-check").start();
    }

    private void action() {
        long id=prefs.getLong("id",-1);
        if(id!=-1) {
            int status=status(id);
            if(status==DownloadManager.STATUS_SUCCESSFUL) install();
            else if(status==DownloadManager.STATUS_FAILED || status==-1) { clear(); check(true); }
            else new AlertDialog.Builder(a).setMessage("Actualizarea se descarcă în fundal.").setPositiveButton("OK",null)
                    .setNegativeButton("Anulează descărcarea",(d,w)->{clear();refresh();}).show();
        } else if(offeredUrl!=null) offer();
        else check(true);
    }

    private void offer() {
        if(a.isFinishing() || a.isDestroyed() || !resumed || offeredUrl==null) return;
        new AlertDialog.Builder(a).setTitle("Actualizare disponibilă")
            .setMessage("Build "+offeredVersion+". Descarcă și confirmă instalarea în Android.")
            .setPositiveButton("Actualizează",(d,w)->startDownload()).setNegativeButton("Mai târziu",null).show();
    }

    private void startDownload() {
        try {
            File dest=file(offeredVersion);
            if(!dest.getParentFile().exists() && !dest.getParentFile().mkdirs()) throw new IOException("Director indisponibil");
            if(dest.exists() && !dest.delete()) throw new IOException("Fișier indisponibil");
            DownloadManager.Request req=new DownloadManager.Request(Uri.parse(offeredUrl));
            req.setTitle("SHIVA • actualizare");
            req.setMimeType("application/vnd.android.package-archive");
            req.setDestinationInExternalFilesDir(a,Environment.DIRECTORY_DOWNLOADS,"shiva-updates/"+dest.getName());
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            long id=dm.enqueue(req);
            prefs.edit().putLong("id",id).putLong("version",offeredVersion).putString("sha256",offeredDigest).apply();
            offeredUrl=null; refresh();
        } catch(Exception e) { toast("Nu s-a putut porni actualizarea."); }
    }

    private int status(long id) {
        try(Cursor c=dm.query(new DownloadManager.Query().setFilterById(id))) {
            if(c!=null && c.moveToFirst()) return c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
        } catch(Exception ignored) {}
        return -1;
    }

    private void refresh() {
        if(a.isDestroyed()) return;
        long id=prefs.getLong("id",-1), version=prefs.getLong("version",-1);
        if(id!=-1) {
            try { if(version<=installed()){clear();id=-1;} } catch(Exception ignored){}
        }
        if(id!=-1) {
            int s=status(id);
            if(s==DownloadManager.STATUS_SUCCESSFUL) button.setText(validating?"Verific APK…":"Instalează");
            else if(s==DownloadManager.STATUS_FAILED || s==-1) {clear();button.setText("Reîncearcă");}
            else button.setText("Actualizare…");
        } else button.setText(checking?"Verific…":offeredUrl!=null?"Actualizare ↑":"Update");
    }

    private void install() {
        if(validating || installing) return;
        long version=prefs.getLong("version",-1);
        validating=true; refresh();
        new Thread(()->{
            try {
                File apk=file(version);
                String expected=prefs.getString("sha256","");
                if(!expected.equals(sha256(apk)))throw new SecurityException("Checksum mismatch");
                PackageManager pm=a.getPackageManager();
                PackageInfo current=pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
                PackageInfo next=pm.getPackageArchiveInfo(apk.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
                if(next==null || !a.getPackageName().equals(next.packageName) ||
                        next.getLongVersionCode()!=version || version<=current.getLongVersionCode() ||
                        current.signingInfo==null || next.signingInfo==null ||
                        !new HashSet<>(Arrays.asList(current.signingInfo.getApkContentsSigners())).equals(
                        new HashSet<>(Arrays.asList(next.signingInfo.getApkContentsSigners()))))
                    throw new SecurityException("Pachet sau certificat incompatibil");
                a.runOnUiThread(()->{
                    validating=false;
                    if(!resumed || a.isDestroyed())return;
                    try {
                        if(!pm.canRequestPackageInstalls()) {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
                            toast("Permite instalarea pentru SHIVA, revino și apasă Instalează.");
                            return;
                        }
                        Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".updates",apk);
                        Intent i=new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(uri,"application/vnd.android.package-archive");
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        installing=true; a.startActivity(i);
                    } catch(Exception e) {installing=false;toast("Instalatorul Android nu a putut fi deschis.");}
                });
            } catch(Exception e) {
                a.runOnUiThread(()->{validating=false;if(!a.isDestroyed()){clear();refresh();toast("APK incompatibil sau semnătură diferită. Nu s-a instalat nimic.");}});
            }
        },"shiva-verify-update").start();
    }
    private static String sha256(File f)throws Exception{
        java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(f)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}
        StringBuilder out=new StringBuilder();for(byte b:md.digest())out.append(String.format(Locale.ROOT,"%02x",b&0xff));return out.toString();
    }
    private void clear(){long id=prefs.getLong("id",-1);if(id!=-1)dm.remove(id);prefs.edit().remove("id").remove("version").remove("sha256").apply();}
    private void toast(String message){Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
}
