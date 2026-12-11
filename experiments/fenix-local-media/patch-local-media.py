#!/usr/bin/env python3
"""Port the existing SHIVA local catalog/player into pinned Fenix, internal build only."""
from pathlib import Path
import subprocess
import sys

REVISION = "33d569888c777e03a147c8318550602589eca55d"
LOCAL = Path(__file__).resolve().parent
REPO = LOCAL.parent.parent
JAVAS = ("GalleryActivity", "LocalPlayerActivity", "MediaLibrary", "MediaInfo",
         "MediaDestination", "UiIcons", "ThemePrefs")
MENU_PARAM = '    onShivaMediaClick: (() -> Unit)? = null,\n'
MENU_PARAM_NEW = MENU_PARAM + '    onShivaGalleryClick: (() -> Unit)? = null,\n'
MENU_ANCHOR = '        if (accessPoint == MenuAccessPoint.Browser && onShivaMediaClick != null) {'
MENU_INSERT = '''        if (accessPoint == MenuAccessPoint.Browser && onShivaGalleryClick != null) {
            MenuGroup {
                MenuItem(
                    label = "Galerie SHIVA",
                    beforeIconPainter = painterResource(id = iconsR.drawable.mozac_ic_download_24),
                    onClick = onShivaGalleryClick,
                )
            }
        }

''' + MENU_ANCHOR
DIALOG_ANCHOR = '                                onShivaMediaClick = if (\n'
DIALOG_INSERT = '''                                onShivaGalleryClick = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private &&
                                    org.shiva.video.ShivaLocalMediaBridge.eligible(context)
                                ) {
                                    {
                                        val current = browserStore.state.selectedTab
                                        if (current != null && current.id == selectedTab.id && !current.content.private) {
                                            org.shiva.video.ShivaLocalMediaBridge.open(context)
                                        }
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                    }
                                } else null,
''' + DIALOG_ANCHOR
GRADLE_ANCHOR = "dependencies {\n    implementation project('longfox')"
GRADLE_INSERT = '''dependencies {
    // Same Media3 version as the existing SHIVA local player.
    implementation 'androidx.media3:media3-exoplayer:1.5.1'
    implementation 'androidx.media3:media3-ui:1.5.1'
    implementation project('longfox')'''
MANIFEST_ANCHOR = '    </application>'
MANIFEST_INSERT = '''        <!-- Internal local tools: never exported as public Android entry points. -->
        <activity android:name="org.shiva.video.GalleryActivity"
            android:exported="false" android:theme="@android:style/Theme.Material.NoActionBar" />
        <activity android:name="org.shiva.video.LocalPlayerActivity"
            android:exported="false" android:theme="@android:style/Theme.Material.NoActionBar"
            android:supportsPictureInPicture="true"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden" />
''' + MANIFEST_ANCHOR
OLD_HISTORY = '        for(StreamDownloads.Job j:StreamDownloads.get(c).snapshot())if(j.state.equals("Finalizat")&&!j.uri.isEmpty())add(Uri.parse(j.uri),j.title,j.mime,j.bytes,"","");'
NEW_HISTORY = '''        // Read old completed records, without starting the removed transfer runtime,
        // modifying history, or resurrecting interrupted transfers.
        try {
            JSONArray history = new JSONArray(c.getSharedPreferences("stream_downloads", 0).getString("history", "[]"));
            for (int i = 0; i < history.length(); i++) {
                JSONObject item = history.optJSONObject(i);
                if (item == null || !"Finalizat".equals(item.optString("state"))) continue;
                String uri = item.optString("uri"), mime = item.optString("mime");
                if (!uri.startsWith("content:") || !(mime.startsWith("video/") || mime.startsWith("audio/") || mime.startsWith("image/"))) continue;
                if (accessible(uri)) add(Uri.parse(uri), item.optString("title"), mime, Math.max(0, item.optLong("bytes")), "", "");
            }
        } catch (Exception ignored) {}
'''
VIDEO_ROW = '            row("PiP",this::pip,"Editează",this::edit,"MP3",this::audio);'
VIDEO_ROW_NEW = '            row("PiP",this::pip,"Început",()->player.seekTo(0),"+10 s",()->player.seekTo(Math.min(duration,player.getCurrentPosition()+10000)));'
AUDIO_ROW = '        }else row("MP3",this::audio,"−10 s",()->player.seekTo(Math.max(0,player.getCurrentPosition()-10000)),"+10 s",()->player.seekTo(Math.min(duration,player.getCurrentPosition()+10000)));'
AUDIO_ROW_NEW = '        }else row("Redă / pauză",()->{if(player.isPlaying())player.pause();else player.play();},"−10 s",()->player.seekTo(Math.max(0,player.getCurrentPosition()-10000)),"+10 s",()->player.seekTo(Math.min(duration,player.getCurrentPosition()+10000)));'
IMPORT_R = 'package org.shiva.video;\n'
GALLERY_CREATE = '        super.onCreate(state);library=new MediaLibrary(this);'
GALLERY_CREATE_NEW = '        super.onCreate(state);if(!ShivaLocalMediaBridge.eligible(this)){finish();return;}library=new MediaLibrary(this);'
PLAYER_CREATE = '        super.onCreate(saved);uri=getIntent().getData();'
PLAYER_CREATE_NEW = '        super.onCreate(saved);if(!ShivaLocalMediaBridge.eligible(this)){finish();return;}uri=getIntent().getData();'


def replace_between(source, start, end, new):
    if source.count(start) != 1 or source.count(end) != 1 or source.index(start) >= source.index(end):
        raise ValueError("Unexpected local-media method context: " + start)
    return source[:source.index(start)] + new + source[source.index(end):]


def protect_dialogs(source):
    # These activities use Java AlertDialogs owned by the activity. Track and
    # secure them separately from the activity window on protected profiles.
    import re
    source, count = re.subn(r'new AlertDialog\.Builder\(this\)(.*?)\.show\(\);',
                            r'ShivaAppProtection.showLocalDialog(this, new AlertDialog.Builder(this)\1);',
                            source, flags=re.DOTALL)
    if not count:
        raise ValueError("Expected local media dialog")
    return source


def replace(text, old, new):
    if text.count(old) != 1 or new in text:
        raise ValueError("Unexpected local-media patch context: " + old[:80])
    return text.replace(old, new, 1)


def java_source(name, source):
    if name == "GalleryActivity":
        source = replace(source, IMPORT_R, IMPORT_R + '\nimport org.mozilla.fenix.R;\n')
        source = replace(source, 'R.drawable.ic_back', 'R.drawable.shiva_local_back')
        source = replace(source, GALLERY_CREATE, GALLERY_CREATE_NEW)
        source = replace(source, 'selecting,loading,locked=true,authenticating,closed;\n    private View cover;',
                         'selecting,loading,closed;')
        source = replace_between(source, '    private boolean protectedGallery(){',
                                 '    @Override protected void onDestroy()',
                                 '    @Override public void onShivaUnlocked(){refresh();}\n')
        source = replace(source, 'if(selecting&&!locked)', 'if(selecting&&ShivaAppProtection.authorized(this))')
        source = replace(source, 'if(loading||closed)return;', 'if(loading||closed||!ShivaAppProtection.authorized(this))return;')
        source = protect_dialogs(source)
    elif name == "LocalPlayerActivity":
        source = replace(source, 'surface.addView(view,new FrameLayout.LayoutParams(-1,-1));',
                         'surface.addView(view,new FrameLayout.LayoutParams(-1,-1));\n'
                         '        if(video())view.setControllerAutoShow(false);')
        source = replace(source, IMPORT_R, IMPORT_R + '\nimport org.mozilla.fenix.R;\n')
        source = replace(source, 'R.layout.shiva_player', 'R.layout.shiva_local_player')
        source = replace(source, PLAYER_CREATE, PLAYER_CREATE_NEW)
        source = replace(source, 'closed,authenticating,locked=true,stepping;\n    private View cover;', 'closed,stepping;')
        source = replace(source, '        if(name==null||name.isEmpty())name="Media SHIVA";\n',
                         '        if(name==null||name.isEmpty())name="Media SHIVA";\n'
                         '    }\n'
                         '    @Override public void onShivaUnlocked(){\n'
                         '        if(root!=null||uri==null)return;\n')
        source = replace_between(source, '    private void lock(){', '    @Override protected void onStop()',
                                 '    @Override public void onShivaLocked(){if(player!=null)player.pause();}\n'
                                 '    @Override protected void onPause(){savePosition();super.onPause();}\n')
        source = replace(source, '    private void pip(){\n',
                         '    private void pip(){\n'
                         '        if(ShivaAppProtection.protects(this)){toast("PiP indisponibil pentru un fișier protejat.");return;}\n')
        source = replace(source, VIDEO_ROW, VIDEO_ROW_NEW)
        source = replace(source, AUDIO_ROW, AUDIO_ROW_NEW)
        # Keep local playback, capture, PiP and metadata. No nonfunctional export
        # buttons in this internal build; the original Java player stays untouched.
        source = replace_between(source, '    private void edit(){', '    private void share(){', '')
        source = protect_dialogs(source)
    elif name == "MediaLibrary":
        source = replace(source, OLD_HISTORY, NEW_HISTORY)
    if name in ("GalleryActivity", "LocalPlayerActivity"):
        source = replace(source, 'extends Activity {',
                         'extends Activity implements ShivaAppProtection.LocalMediaScreen {')
    if 'StreamDownloads' in source:
        raise ValueError("Legacy transfer runtime unexpectedly referenced")
    return source


def patch(root, repo=REPO):
    app = root / 'mobile/android/fenix/app'
    main = app / 'src/main'
    java = main / 'java'
    menu = java / 'org/mozilla/fenix/components/menu/compose/MainMenu.kt'
    dialog = java / 'org/mozilla/fenix/components/menu/MenuDialogFragment.kt'
    gradle, manifest = app / 'build.gradle', main / 'AndroidManifest.xml'
    changes = {
        menu: replace(replace(menu.read_text(), MENU_PARAM, MENU_PARAM_NEW), MENU_ANCHOR, MENU_INSERT),
        dialog: replace(dialog.read_text(), DIALOG_ANCHOR, DIALOG_INSERT),
        gradle: replace(gradle.read_text(), GRADLE_ANCHOR, GRADLE_INSERT),
        manifest: replace(manifest.read_text(), MANIFEST_ANCHOR, MANIFEST_INSERT),
    }
    legacy = repo / 'app/src/main'
    target = java / 'org/shiva/video'
    copies = {target / (n + '.java'): java_source(n, (legacy / 'java/org/shiva/video' / (n + '.java')).read_text()) for n in JAVAS}
    copies[target / 'ShivaLocalMediaBridge.java'] = (LOCAL / 'ShivaLocalMediaBridge.java').read_text()
    copies[main / 'res/layout/shiva_local_player.xml'] = (legacy / 'res/layout/shiva_player.xml').read_text()
    copies[main / 'res/drawable/shiva_local_back.xml'] = (legacy / 'res/drawable/ic_back.xml').read_text()
    if any(p.exists() for p in copies):
        raise ValueError("Local media integration already exists")
    # Validate all anchors and all inputs before changing the pinned tree.
    for p, data in copies.items():
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(data)
    for p, data in changes.items():
        p.write_text(data)


if __name__ == '__main__':
    root = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True).strip() != REVISION:
        raise ValueError("Unexpected upstream source revision")
    patch(root)
    print("SHIVA local gallery/player integrated (internal build only).")
