package org.shiva.video;

import java.net.URI;
import java.util.Locale;

final class MediaObservation {
    static boolean youtube(String url){
        try {
            String h=URI.create(url).getHost();
            if(h==null)return false;
            h=h.toLowerCase(Locale.ROOT);
            return h.equals("youtube.com")||h.endsWith(".youtube.com")||h.equals("youtu.be")||
                h.equals("youtube-nocookie.com")||h.endsWith(".youtube-nocookie.com");
        }catch(Exception e){return false;}
    }
    static String emptyLabel(boolean player,boolean stream){
        return player||stream?"Video detectat • fără fișier compatibil":"Niciun video detectat";
    }
    static String status(boolean player,boolean stream,boolean youtube,int height){
        if(player||stream){
            String resolution=height>0?" ("+height+"p redare)":"";
            return youtube?"YouTube: flux de redare"+resolution+"; fără fișier descărcabil detectat.":
                "Player/flux detectat"+resolution+" • încearcă Play dacă sursa lipsește.";
        }
        return youtube?"Pornește clipul YouTube. Redarea nu garantează descărcarea.":"Caut automat video • Play dacă sursa lipsește";
    }
}
