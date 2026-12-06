package org.shiva.video;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import java.util.function.Consumer;
import org.json.*;
import java.net.*;
import java.io.*;

/** Checks the official release feed; installation is left to the user's browser and Android. */
final class Updater {
    private static final String API = "https://api.github.com/repos/bogzeanuionutcosmin-ship-it/AndiCarpet-Android/releases?per_page=100";
    private final Activity a;
    private final Consumer<String> changed;
    private String label="Update";
    private boolean checking,resumed;
    private long offeredVersion=-1;
    private String offeredUrl;
    Updater(Activity activity,Consumer<String> changed){a=activity;this.changed=changed;}
    String label(){return label;}
    boolean available(){return offeredUrl!=null;}
    void click(){if(offeredUrl!=null)offer();else check(true);}
    private void label(String value){label=value;changed.accept(value);}
    void resume(){resumed=true;}
    void pause(){resumed=false;}
    void check(boolean interactive){
        if(checking)return;
        checking=true;label("Verific…");
        new Thread(()->{
            try{
                long current=a.getPackageManager().getPackageInfo(a.getPackageName(),0).getLongVersionCode(),best=current;
                String selected=null;
                HttpURLConnection c=(HttpURLConnection)new URL(API).openConnection();
                c.setConnectTimeout(12000);c.setReadTimeout(12000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("User-Agent","SHIVA-Video-Downloader");
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){
                    byte[] buf=new byte[8192];int count;
                    while((count=in.read(buf))!=-1){if(data.size()+count>4000000)throw new IOException("Response too large");data.write(buf,0,count);}
                }finally{c.disconnect();}
                JSONArray releases=new JSONArray(data.toString("UTF-8"));
                for(int i=0;i<releases.length();i++){
                    JSONObject r=releases.getJSONObject(i);
                    if(r.optBoolean("draft")||r.optBoolean("prerelease"))continue;
                    String tag=r.optString("tag_name");
                    JSONArray assets=r.optJSONArray("assets");if(assets==null)continue;
                    for(int j=0;j<assets.length();j++){
                        JSONObject asset=assets.getJSONObject(j);
                        String candidate=asset.optString("browser_download_url");
                        if(ReleasePolicy.accepts(tag,asset.optString("name"),candidate,best)&&asset.optString("digest").matches("sha256:[0-9a-fA-F]{64}")){
                            best=ReleasePolicy.version(tag);selected=candidate;
                        }
                    }
                }
                final long version=best;final String url=selected;
                a.runOnUiThread(()->{
                    checking=false;if(a.isDestroyed())return;
                    offeredVersion=version;offeredUrl=url;label(url==null?"Update":"Actualizare ↑");
                    if(interactive){if(url!=null)offer();else toast("Nu există o versiune SHIVA mai nouă.");}
                });
            }catch(Exception e){
                a.runOnUiThread(()->{checking=false;if(a.isDestroyed())return;label("Update");if(interactive)toast("Verificarea actualizării a eșuat.");});
            }
        },"shiva-release-check").start();
    }
    private void offer(){
        if(!resumed||a.isFinishing()||a.isDestroyed()||offeredUrl==null)return;
        new AlertDialog.Builder(a).setTitle("Actualizare disponibilă")
            .setMessage("Versiunea "+offeredVersion+". Browserul va deschide descărcarea din GitHub; Android va verifica și confirma instalarea.")
            .setPositiveButton("Actualizează",(d,w)->{
                try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(offeredUrl)).addCategory(Intent.CATEGORY_BROWSABLE));}
                catch(Exception e){toast("Nu s-a găsit un browser pentru actualizare.");}
            }).setNegativeButton("Mai târziu",null).show();
    }
    private void toast(String message){Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
}
