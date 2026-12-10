#!/usr/bin/env python3
"""Port the existing SHIVA native local exporters into the stage-4 gallery/player."""
from pathlib import Path
import subprocess
import sys
import importlib.util

REVISION = '33d569888c777e03a147c8318550602589eca55d'
LOCAL = Path(__file__).resolve().parent
REPO = LOCAL.parent.parent
spec = importlib.util.spec_from_file_location('gallery_patch', LOCAL.parent / 'fenix-local-media/patch-local-media.py')
gallery = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gallery)

GRADLE_ANCHOR = "    implementation 'androidx.media3:media3-ui:1.5.1'\n"
GRADLE_INSERT = GRADLE_ANCHOR + """    implementation 'androidx.media3:media3-transformer:1.5.1'
    implementation 'androidx.media3:media3-effect:1.5.1'
"""
PERMISSION = '    <uses-permission android:name="android.permission.INTERNET" />'
EXPORT_PERMISSIONS = (
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "android.permission.WAKE_LOCK",
)
MANIFEST_ANCHOR = '    </application>'
MANIFEST_INSERT = '''        <activity android:name="org.shiva.video.ShivaExportActivity"
            android:exported="false" android:theme="@android:style/Theme.Material.NoActionBar" />
        <service android:name="org.shiva.video.ShivaExportService"
            android:exported="false" android:foregroundServiceType="dataSync" />
''' + MANIFEST_ANCHOR
OLD_QUEUE = '''        if(StreamDownloads.get(this).enqueueExport(uri,name,mime,start,end,size,audio))toast("Export în fundal. Vezi Descărcări.");
        else toast("Coada este plină sau exportul este deja în curs.");'''
NEW_QUEUE = '''        if(ShivaExportQueue.get(this).enqueue(uri,name,mime,start,end,size,audio)){
            new AlertDialog.Builder(this).setTitle("Export pornit")
                .setMessage("Se procesează în fundal. Fișierul original rămâne neschimbat.")
                .setPositiveButton("Vezi exporturile",(d,w)->ShivaExportActivity.open(this))
                .setNegativeButton("Continuă",null).show();
        }else toast("Coada este plină, sursa nu este disponibilă sau exportul este deja în curs.");'''
OLD_GALLERY = '''        Button choose=btn("Selectează");bar.addView(choose,new LinearLayout.LayoutParams(dp(96),dp(42)));choose.setOnClickListener(v->{selecting=!selecting;selected.clear();applyFilter();});'''
NEW_GALLERY = '''        Button choose=btn("⋮");choose.setContentDescription("Opțiuni galerie");bar.addView(choose,new LinearLayout.LayoutParams(dp(42),dp(42)));
        choose.setOnClickListener(v->{
            PopupMenu options=new PopupMenu(this,choose);
            options.getMenu().add(0,1,0,selecting?"Termină selecția":"Selectează");
            options.getMenu().add(0,2,1,"Exporturi SHIVA");
            options.getMenu().add(0,3,2,"Folder de salvare");
            options.setOnMenuItemClickListener(item->{
                switch(item.getItemId()){
                    case 1: selecting=!selecting;selected.clear();applyFilter();return true;
                    case 2: ShivaExportActivity.open(this);return true;
                    case 3: MediaDestination.choose(this);return true;
                    default:return false;
                }
            });options.show();
        });'''
OLD_RESULT = '        super.onActivityResult(request,result,data);if(request!=PICK||result!=RESULT_OK||data==null)return;'
NEW_RESULT = '''        super.onActivityResult(request,result,data);
        if(request==MediaDestination.PICK_FOLDER&&result==RESULT_OK&&data!=null){MediaDestination.accept(this,data);return;}
        if(request!=PICK||result!=RESULT_OK||data==null)return;'''
LIBRARY_ANCHOR = '    void importPrevious(){'
NATIVE_IMPORT = '''    /** Import only completed, regular native downloads whose content URI is accessible. */
    private void importNativeDownloads(){
        try{
            for(org.mozilla.fenix.shiva.ShivaNativeDownloads.Media item:org.mozilla.fenix.shiva.ShivaNativeDownloads.completed(c)){
                Uri uri=item.getUri();
                if(accessible(uri.toString()))add(uri,item.getName(),item.getMime(),item.getSize(),"","");
            }
        }catch(Exception ignored){}
    }
''' + LIBRARY_ANCHOR + '\n        importNativeDownloads();'

def replace(source, old, new):
    if source.count(old) != 1 or new in source:
        raise ValueError('Unexpected local export patch context: '+old[:100])
    return source.replace(old,new,1)

def player_source(ported, legacy):
    source = replace(ported, gallery.VIDEO_ROW_NEW, gallery.VIDEO_ROW)
    source = replace(source, gallery.AUDIO_ROW_NEW, gallery.AUDIO_ROW)
    begin, end = '    private void edit(){', '    private void share(){'
    if legacy.count(begin) != 1 or legacy.count(end) != 1 or legacy.index(begin) >= legacy.index(end):
        raise ValueError('Missing legacy export implementation')
    methods = replace(legacy[legacy.index(begin):legacy.index(end)], OLD_QUEUE, NEW_QUEUE)
    methods = gallery.protect_dialogs(methods)
    source = replace(source, end, methods+end)
    if 'StreamDownloads' in source: raise ValueError('Unexpected legacy transfer queue')
    return source

def patch(root, repo=REPO):
    app=root/'mobile/android/fenix/app'
    main=app/'src/main'
    java=main/'java/org/shiva/video'
    legacy=repo/'app/src/main/java/org/shiva/video'
    player=java/'LocalPlayerActivity.java'
    gallery_file=java/'GalleryActivity.java'
    library=java/'MediaLibrary.java'
    gradle=app/'build.gradle'
    manifest=main/'AndroidManifest.xml'
    manifest_text=manifest.read_text()
    missing=''.join('    <uses-permission android:name="'+p+'" />\n' for p in EXPORT_PERMISSIONS if p not in manifest_text)
    if missing:
        manifest_text=replace(manifest_text,PERMISSION,PERMISSION+'\n'+missing.rstrip())
    changes={
        player:player_source(player.read_text(),(legacy/'LocalPlayerActivity.java').read_text()),
        gallery_file:replace(replace(gallery_file.read_text(),OLD_GALLERY,NEW_GALLERY),OLD_RESULT,NEW_RESULT),
        library:replace(library.read_text(),LIBRARY_ANCHOR,NATIVE_IMPORT),
        gradle:replace(gradle.read_text(),GRADLE_ANCHOR,GRADLE_INSERT),
        manifest:replace(manifest_text,MANIFEST_ANCHOR,MANIFEST_INSERT),
    }
    copies={java/p.name:p.read_text() for p in LOCAL.glob('ShivaExport*.java')}
    if set(p.name for p in copies)!={'ShivaExportActivity.java','ShivaExportQueue.java','ShivaExportService.java'}:
        raise ValueError('Missing export components')
    native=LOCAL/'ShivaNativeDownloads.kt'
    copies[main/'java/org/mozilla/fenix/shiva'/native.name]=native.read_text()
    for name in ('VideoExport.java','Mp3Export.java'):
        source=(legacy/name).read_text()
        copies[java/name]=replace(source,'StreamDownloads.Job','ShivaExportQueue.Job')
    if any(p.exists() for p in copies): raise ValueError('Export integration already exists')
    for p,s in {**changes,**copies}.items():
        p.parent.mkdir(parents=True,exist_ok=True);p.write_text(s)

if __name__=='__main__':
    root=Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git','-C',str(root),'rev-parse','HEAD'],text=True).strip()!=REVISION:
        raise ValueError('Unexpected upstream source revision')
    patch(root)
    print('SHIVA local trim/compression and MP3 queue installed (internal build only).')
