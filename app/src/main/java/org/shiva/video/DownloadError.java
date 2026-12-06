package org.shiva.video;

final class DownloadError {
    static String describe(int code){
        switch(code){
            case 401:return "HTTP 401 — autentificare necesară";
            case 403:return "HTTP 403 — serverul a refuzat accesul";
            case 404:return "HTTP 404 — sursa nu mai există";
            case 410:return "HTTP 410 — sursa a expirat sau a fost eliminată";
            case 416:return "HTTP 416 — interval de date respins";
            case 429:return "HTTP 429 — prea multe cereri";
            case 1000:return "Android 1000 — eroare necunoscută";
            case 1001:return "Android 1001 — eroare de fișier";
            case 1002:return "Android 1002 — răspuns HTTP neacceptat";
            case 1004:return "Android 1004 — eroare în transferul HTTP";
            case 1005:return "Android 1005 — prea multe redirecționări";
            case 1006:return "Android 1006 — spațiu insuficient";
            case 1007:return "Android 1007 — stocare indisponibilă";
            case 1008:return "Android 1008 — descărcarea nu poate fi reluată";
            case 1009:return "Android 1009 — fișierul există deja";
            default:return code>=400&&code<600?"HTTP "+code+" — eroare server/cerere":"Android — cod "+code;
        }
    }
    static String suggestion(int code){
        if(code==401||code==403)return "Serverul poate refuza transferul chiar dacă videoclipul este public (sesiune, adresă expirată sau restricție). Reîncarcă pagina pentru o sursă nouă; autentifică-te normal doar dacă site-ul o cere.";
        if(code==404||code==410)return "Reîncarcă pagina și detectează din nou sursa.";
        if(code==429)return "Așteaptă înainte să reîncerci.";
        if(code>=500&&code<600)return "Serverul a raportat o eroare; încearcă mai târziu.";
        if(code==1006)return "Eliberează spațiu și reîncearcă.";
        if(code==1007||code==1001||code==1009)return "Verifică disponibilitatea stocării și numele fișierului.";
        if(code==1004||code==1008||code==416)return "Verifică rețeaua și pornește din nou descărcarea de la o sursă actuală.";
        return "Reîncarcă pagina și încearcă din nou. Codul este raportat de Android; cauza exactă poate necesita investigații.";
    }
}
