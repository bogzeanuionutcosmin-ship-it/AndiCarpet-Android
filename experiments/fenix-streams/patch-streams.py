#!/usr/bin/env python3
"""Use the existing SHIVA transfer queue and media preview with Gecko transport."""
from pathlib import Path
import re
import sys
import subprocess

LOCAL = Path(__file__).resolve().parent
REPO = LOCAL.parent.parent
REVISION = '33d569888c777e03a147c8318550602589eca55d'
SHIVA = 'org/shiva/video'
PORTS = (
    'DiagnosticJournal', 'DirectDownloadCheckpoint', 'DirectTransfer', 'DownloadError',
    'DownloadRetrySource', 'DownloadsPanel', 'MediaHealth', 'MediaPreview', 'RetrySourceVault',
    'StreamDownloads', 'StreamManifest', 'StreamNetwork', 'TransferRate', 'TransferService',
    'YouTubeEngine', 'YouTubeFormats',
)
PORT_APP = '        org.shiva.video.ShivaMediaBridge.install(components.core.engine)\n'
PORT_APP_NEW = PORT_APP + '''        org.shiva.video.ShivaGeckoConnection.install(
            components.core.geckoRuntime, packageName == "org.shiva.video.browserpreview",
        )
'''
MENU_PARAMETER = '    onShivaAdSettings: (() -> Unit)? = null,\n'
MENU_ANCHOR = '        if (accessPoint == MenuAccessPoint.Browser && onShivaAdSettings != null) {'
MENU_GROUP = '''        if (accessPoint == MenuAccessPoint.Browser && onShivaStreams != null) {
            MenuGroup {
                MenuItem(label = "Fluxuri video SHIVA",
                    beforeIconPainter = painterResource(id = iconsR.drawable.mozac_ic_download_24),
                    onClick = onShivaStreams)
            }
        }
        if (accessPoint == MenuAccessPoint.Browser && onShivaDownloads != null) {
            MenuGroup {
                MenuItem(label = "Transferuri SHIVA",
                    beforeIconPainter = painterResource(id = iconsR.drawable.mozac_ic_download_24),
                    onClick = onShivaDownloads)
            }
        }

'''
DIALOG = '                                onShivaAdSettings = if (\n'
DIALOG_NEW = '''                                onShivaStreams = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private
                                ) {
                                    {
                                        val activity = requireActivity()
                                        val isCurrent = {
                                            val current = browserStore.state.selectedTab
                                            current != null && current.id == selectedTab.id && !current.content.private &&
                                                current.content.url == selectedTab.content.url
                                        }
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                        org.shiva.video.ShivaStreamTools.open(activity, selectedTab.content.url, isCurrent)
                                    }
                                } else null,
                                onShivaDownloads = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private
                                ) {
                                    {
                                        val activity = requireActivity()
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                        if (browserStore.state.selectedTab?.content?.private == false) {
                                            org.shiva.video.ShivaDownloadsActivity.open(activity)
                                        }
                                    }
                                } else null,
''' + DIALOG
MANIFEST_ANCHOR = '    </application>'
MANIFEST_NEW = '''        <activity android:name="org.shiva.video.ShivaDownloadsActivity"
            android:exported="false" android:theme="@android:style/Theme.Material.NoActionBar" />
        <service android:name="org.shiva.video.TransferService"
            android:exported="false" android:foregroundServiceType="dataSync" />
''' + MANIFEST_ANCHOR
GRADLE_ANCHOR = "    implementation 'androidx.media3:media3-ui:1.5.1'\n"
GRADLE_NEW = GRADLE_ANCHOR + '''    implementation 'androidx.media3:media3-exoplayer-hls:1.5.1'
    implementation 'androidx.media3:media3-exoplayer-dash:1.5.1'
    implementation 'io.github.junkfood02.youtubedl-android:library:0.18.1'
'''
IMAGE_CANDIDATE = '            createOpenWithGoogleLensCandidate(context) + createShivaImageCandidate()\n'
IMAGE_METHOD = '    private fun createShivaImageCandidate() =\n'
IMAGE_METHOD_NEW = '''    private fun createShivaImageDownloadCandidate() =
        ContextMenuCandidate(
            id = "shiva.contextmenu.download_original_image",
            label = "Descarcă imaginea originală",
            showFor = { tab, hit ->
                !tab.content.private && tab.content.url.startsWith("https://", ignoreCase = true) &&
                    (hit is HitResult.IMAGE || hit is HitResult.IMAGE_SRC) &&
                    hit.src.startsWith("https://", ignoreCase = true) &&
                    org.shiva.video.ShivaBrowserImage.eligible(requireContext(), tab.content.url, hit.src)
            },
            action = { tab, hit ->
                if (!tab.content.private && (hit is HitResult.IMAGE || hit is HitResult.IMAGE_SRC)) {
                    org.shiva.video.ShivaStreamTools.downloadImage(requireActivity(), tab.content.url, hit.src) {
                        getCurrentTab()?.let { current ->
                            current.id == tab.id && !current.content.private && current.content.url == tab.content.url
                        } == true
                    }
                }
            },
        )

''' + IMAGE_METHOD


def replace(source, old, new):
    if source.count(old) != 1:
        raise ValueError(f'Unexpected Fenix media transfer context: {old.strip()[:96]}')
    return source.replace(old, new, 1)


def between(source, first, last, new=''):
    if source.count(first) != 1 or source.count(last) != 1 or source.index(first) >= source.index(last):
        raise ValueError(f'Unexpected Fenix media transfer block: {first}')
    return source[:source.index(first)] + new + source[source.index(last):]


def gecko_source(name, source):
    if name in ('DirectTransfer', 'StreamNetwork'):
        source = replace(source, 'import android.webkit.CookieManager;\n', '')
        variable = 'target' if name == 'DirectTransfer' else 'url'
        source = replace(source, f'(HttpURLConnection)new URL({variable}).openConnection()',
                         f'new ShivaGeckoConnection(new URL({variable}),referer)')
        if name == 'StreamNetwork':
            source = replace(source, 'this.referer=MediaSelection.origin(referer);',
                             'this.referer=ShivaGeckoConnection.origin(referer);')
        source, count = re.subn(r'^                String cookies=.*\n(?:                if\(cookies.*\n)?', '',
                                source, flags=re.MULTILINE)
        if count != 1:
            raise ValueError('Expected exactly one WebView cookie access to remove')
    elif name == 'StreamDownloads':
        source = between(source, '    synchronized boolean enqueueExport(', '    synchronized void pause(')
        source = between(source, '    private void runExport(', '    private static String baseName(')
    elif name == 'StreamManifest':
        source = replace(source, 'if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||',
                         'if((!"https".equalsIgnoreCase(u.getScheme())&&!ShivaGeckoConnection.isPreviewFixture(u.toASCIIString()))||u.getHost()==null||')
    elif name == 'TransferService':
        source = replace(source, 'new Intent(this,MainActivity.class).putExtra("show_downloads",true)', 'ShivaDownloadsActivity.notice(this)')
        source = replace(source, '.setContentText(description)', '.setVisibility(Notification.VISIBILITY_SECRET).setContentText(description)')
    elif name == 'DownloadsPanel':
        source = replace(source, 'android.webkit.WebSettings.getDefaultUserAgent(a)', '""')
        source = replace(source, 'package org.shiva.video;\n', 'package org.shiva.video;\n\nimport org.mozilla.fenix.R;\n')
        for icon in ('report', 'external', 'reload'):
            source = source.replace(f'R.drawable.ic_{icon}', f'R.drawable.shiva_transfer_{icon}')
        source, count = re.subn(r'new AlertDialog\.Builder\(a\)(.*?)\.show\(\)',
                                r'ShivaAppProtection.showLocalDialog(a,new AlertDialog.Builder(a)\1)', source, flags=re.DOTALL)
        if count != 2:
            raise ValueError('Expected SHIVA transfer confirmation and diagnostic dialogs')
    elif name == 'YouTubeEngine':
        source = replace(source, 'package org.shiva.video;\n', 'package org.shiva.video;\n\nimport org.mozilla.fenix.R;\n')
    elif name == 'MediaPreview':
        for line in ('androidx.media3.datasource.DefaultHttpDataSource', 'androidx.media3.datasource.okhttp.OkHttpDataSource',
                     'okhttp3.OkHttpClient', 'okhttp3.Request', 'android.webkit.CookieManager'):
            source = replace(source, f'import {line};\n', '')
        source = between(source, '            DataSource.Factory http;', '            player=new ExoPlayer.Builder(a)',
                         '            DataSource.Factory http=()->new ShivaGeckoMediaSource(referer);\n')
        source = replace(source, '    private boolean closed,frame,thumbnail,failed;',
                         '    private boolean closed,frame,thumbnail,failed;\n    Runnable onClose;')
        source = replace(source, 'dialog.setOnDismissListener(d->release());dialog.show();',
                         'dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);\n'
                         '        dialog.setOnDismissListener(d->release());dialog.show();')
        source = replace(source, '        if(poster!=null)poster.setImageDrawable(null);',
                         '        if(poster!=null)poster.setImageDrawable(null);\n        if(onClose!=null)onClose.run();')
    if 'CookieManager' in source or 'MainActivity.class' in source:
        raise ValueError(f'WebView dependency in {name}')
    return source


def patch(root, include_engine=True):
    app = root / 'mobile/android/fenix/app'
    main = app / 'src/main'
    target = main / 'java' / SHIVA
    upstream = main / 'java/org/mozilla/fenix'
    legacy = REPO / 'app/src/main'
    gradle = app / 'build.gradle'
    manifest = main / 'AndroidManifest.xml'
    menu = upstream / 'components/menu/compose/MainMenu.kt'
    dialog = upstream / 'components/menu/MenuDialogFragment.kt'
    application = upstream / 'FenixApplication.kt'
    browser = upstream / 'browser/BrowserFragment.kt'
    mp3 = target / 'Mp3Export.java'
    cancel_signature = '    static void convert(File input,File output,ShivaExportQueue.Job job)throws Exception{'
    mp3_content = replace(mp3.read_text(), '                job.checkCancelled();', '                cancellation.check();')
    mp3_content = replace(mp3_content, cancel_signature, cancel_signature + '''
        convert(input,output,job::checkCancelled);
    }
    static void convert(File input,File output,StreamDownloads.Job job)throws Exception{
        convert(input,output,job::checkCancelled);
    }
    private interface Cancellation {void check() throws IOException;}
    private static void convert(File input,File output,Cancellation cancellation)throws Exception{''')
    changes = {
        gradle: replace(gradle.read_text(), GRADLE_ANCHOR, GRADLE_NEW),
        manifest: replace(manifest.read_text(), MANIFEST_ANCHOR, MANIFEST_NEW),
        application: replace(application.read_text(), PORT_APP, PORT_APP_NEW),
        menu: replace(replace(menu.read_text(), MENU_PARAMETER, MENU_PARAMETER +
            '    onShivaStreams: (() -> Unit)? = null,\n    onShivaDownloads: (() -> Unit)? = null,\n'),
            MENU_ANCHOR, MENU_GROUP + MENU_ANCHOR),
        dialog: replace(dialog.read_text(), DIALOG, DIALOG_NEW),
        browser: replace(replace(browser.read_text(), IMAGE_CANDIDATE, IMAGE_CANDIDATE.rstrip() +
                                 ' + createShivaImageDownloadCandidate()\n'), IMAGE_METHOD, IMAGE_METHOD_NEW),
        mp3: mp3_content,
    }
    copies = {target / f'{name}.java': gecko_source(name, (legacy/'java'/SHIVA/f'{name}.java').read_text()).encode()
              for name in PORTS}
    for name in ('ShivaGeckoConnection.java', 'ShivaGeckoMediaSource.java', 'ShivaDownloadsActivity.java', 'ShivaStreamTools.kt'):
        copies[target / name] = (LOCAL / name).read_bytes()
    for icon in ('report', 'external', 'reload'):
        copies[main / f'res/drawable/shiva_transfer_{icon}.xml'] = (legacy / f'res/drawable/ic_{icon}.xml').read_bytes()
    if include_engine:
        copies[main/'res/raw/shiva_ytdlp'] = (legacy/'res/raw/shiva_ytdlp').read_bytes()
    if any(dst.exists() for dst in copies):
        raise ValueError('SHIVA stream port destinations already exist')
    for path, data in copies.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    for path, source in changes.items():
        path.write_text(source)


if __name__ == '__main__':
    source = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git', '-C', str(source), 'rev-parse', 'HEAD'], text=True).strip() != REVISION:
        raise ValueError('Unexpected upstream source revision')
    patch(source)
