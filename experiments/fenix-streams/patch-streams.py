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
MAVEN_REPOSITORIES = Path('mobile/android/gradle/mozconfig.gradle')
MAVEN_ANCHOR = 'gradle.ext.configureMavenRepositories = { handler ->\n'
MAVEN_URL = '            url = repository\n'
MAVEN_URL_NEW = '''            def central = repository.toString().replaceAll('/+$', '') in [
                'https://repo.maven.apache.org/maven2', 'https://repo1.maven.org/maven2',
            ]
            url = central && System.getenv('SHIVA_USE_CENTRAL_MIRROR') == '1' ?
                'https://maven-central.storage-download.googleapis.com/maven2' : repository
'''
MAVEN_NEW = MAVEN_ANCHOR + '''    // The SHIVA build verifies the pinned Maven Central files before Gradle resolves them.
    def shivaVideoMaven = System.getenv("SHIVA_VIDEO_MAVEN")
    if (shivaVideoMaven) {
        handler.maven {
            url = new File(shivaVideoMaven).toURI()
            content { includeGroup("io.github.junkfood02.youtubedl-android") }
        }
    }
'''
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
TOUCH = '    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {\n'
TOUCH_NEW = TOUCH + '        org.shiva.video.ShivaImageHold.motion(this, ev)\n'
CONTEXT_MENU = Path('mobile/android/android-components/components/feature/contextmenu/src/main/java/mozilla/components/feature/contextmenu/ContextMenuFeature.kt')
CONTEXT_PARAM = '    private val shouldHide: () -> Boolean = { false },\n'
CONTEXT_PARAM_NEW = CONTEXT_PARAM + '    private val handleLongPress: suspend (SessionState, HitResult) -> Boolean = { _, _ -> false },\n'
CONTEXT_SHOW = '                            showContextMenu(state, hitResult)\n'
CONTEXT_SHOW_NEW = '''                            if (handleLongPress(state, hitResult)) {
                                val current = store.state.findTabOrCustomTabOrSelectedTab(tabId)
                                if (current != null && current.id == state.id && current.content.hitResult == hitResult) {
                                    useCases.consumeHitResult(state.id)
                                }
                            } else if (store.state.findTabOrCustomTabOrSelectedTab(tabId)?.id == state.id) {
                                showContextMenu(state, hitResult)
                            }
'''
CONTEXT_CALL = '                    candidates = getContextMenuCandidates(context, binding.dynamicSnackbarContainer),\n'
CONTEXT_CALL_NEW = CONTEXT_CALL + '''                    handleLongPress = { tab, hit ->
                        if (this is BrowserFragment && isAdded) {
                            val activity = requireActivity()
                            org.shiva.video.ShivaImageHold.handle(activity, binding.engineView.asView(), tab, hit) {
                                val current = store.state.selectedTab
                                isAdded && current != null && current.id == tab.id && current.content.url == tab.content.url &&
                                    !current.content.private
                            }
                        } else {
                            false
                        }
                    },
'''
THUMBNAILS = Path('mobile/android/android-components/components/browser/thumbnails/src/main/java/mozilla/components/browser/thumbnails/BrowserThumbnails.kt')
THUMBNAIL_PARAMETER = '    private val dispatcher: CoroutineDispatcher = Dispatchers.Main,\n'
THUMBNAIL_PARAMETER_NEW = THUMBNAIL_PARAMETER + '    private val canCapture: (String) -> Boolean = { true },\n'
CAPTURE = '        val startedAt = SystemClock.elapsedRealtime()\n'
CAPTURE_NEW = '''        val selected = store.state.selectedTab ?: return
        val url = selected.content.url
        val permitted = canCapture
        if (selected.content.private || !permitted(url)) return
''' + CAPTURE
SAVED_THUMBNAIL = '            val tabId = store.state.selectedTabId ?: return@captureThumbnail\n'
SAVED_THUMBNAIL_NEW = '''            val current = store.state.selectedTab
            if (current == null || current.id != selected.id || current.content.url != url ||
                current.content.private || !permitted(url)
            ) {
                bitmap.recycle()
                return@captureThumbnail
            }
            val tabId = selected.id
'''
THUMBNAIL_FEATURE = '''        thumbnailsFeature.set(
            feature = BrowserThumbnails(context, binding.engineView, components.core.store),'''
THUMBNAIL_FEATURE_NEW = '''        val thumbnailOwner = java.lang.ref.WeakReference(requireActivity())
        thumbnailsFeature.set(
            feature = BrowserThumbnails(context, binding.engineView, components.core.store, canCapture = { url ->
                thumbnailOwner.get()?.let { org.shiva.video.ShivaAppProtection.canPreview(it, url) } == true
            }),'''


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
        source = replace(source, 'v->new AlertDialog.Builder(a).setTitle("Anulezi transferul?")',
                         'v->ShivaAppProtection.showLocalDialog(a,new AlertDialog.Builder(a).setTitle("Anulezi transferul?")')
        source = replace(source, '.setNegativeButton("Continuă",null).show());',
                         '.setNegativeButton("Continuă",null)));')
        source = replace(source, 'new AlertDialog.Builder(a).setTitle(title).setMessage(report)',
                         'ShivaAppProtection.showLocalDialog(a,new AlertDialog.Builder(a).setTitle(title).setMessage(report)')
        source = replace(source, '}).setNegativeButton("Închide",null).show();',
                         '}).setNegativeButton("Închide",null));')
    elif name == 'YouTubeEngine':
        source = replace(source, 'package org.shiva.video;\n', 'package org.shiva.video;\n\nimport org.mozilla.fenix.R;\n')
    elif name == 'MediaPreview':
        for line in ('androidx.media3.datasource.DefaultHttpDataSource', 'androidx.media3.datasource.okhttp.OkHttpDataSource',
                     'okhttp3.OkHttpClient', 'okhttp3.Request', 'android.webkit.CookieManager'):
            source = replace(source, f'import {line};\n', '')
        source = between(source, '            DataSource.Factory http;', '            player=new ExoPlayer.Builder(a)',
                         '            DataSource.Factory http=()->new ShivaGeckoMediaSource(referer);\n')
        source = replace(source, 'playerView.setUseController(true);',
                         'playerView.setUseController(true);playerView.setControllerAutoShow(false);')
        source = replace(source, 'Apasă Play pentru a verifica redarea (fără sunet).',
                         'Atinge videoclipul pentru comenzile de redare (fără sunet).')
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


QUICK_NAV_ARGS = "    private val tabGroupsStripContent: () -> @Composable () -> Unit,\n"
QUICK_NAV_ARGS_NEW = "    private val tabGroupsStripContent: () -> @Composable () -> Unit,\n    private val shivaActions: (@Composable () -> Unit)? = null,\n"
QUICK_NAV_CONTENT = "        if (uiState.displayState.navigationActions.isNotEmpty()) {"
QUICK_NAV_CONTENT_NEW = "        if (shivaActions != null && !isKeyboardVisible && !uiState.isEditMode()) {\n            shivaActions.invoke()\n        }\n\n        if (uiState.displayState.navigationActions.isNotEmpty()) {"
QUICK_BROWSER_ARGS = "                tabGroupsStripContent = { buildTabGroupsStrip() },\n"
QUICK_BROWSER_ARGS_NEW = "                tabGroupsStripContent = { buildTabGroupsStrip() },\n                shivaActions = if (customTabSessionId == null) {\n                    { org.shiva.video.ShivaQuickActions(activity, store) }\n                } else null,\n"
QUICK_HEIGHT = "    return microsurveyHeight + toolbarHeight + navBarHeight + tabstripHeight + tabGroupsStripHeight"
QUICK_HEIGHT_NEW = "    val shivaHeight =\n        if (includeNavBarIfEnabled) {\n            (org.shiva.video.SHIVA_QUICK_BAR_HEIGHT_DP * requireContext().resources.displayMetrics.density).toInt()\n        } else {\n            0\n        }\n\n    return microsurveyHeight + toolbarHeight + navBarHeight + tabstripHeight + tabGroupsStripHeight + shivaHeight"
QUICK_ICONS = {'preview': 'preview', 'stream': 'go', 'downloads': 'downloads',
               'image': 'image', 'search': 'image_search', 'shield': 'shield'}

DOWNLOADS_FRAGMENT = "                onItemClick = { openItem(it) },"
DOWNLOADS_FRAGMENT_NEW = "                onItemClick = { openItem(it) },\n                onShivaTransfers = run<(() -> Unit)?> {\n                    val host = activity as? org.mozilla.fenix.HomeActivity ?: return@run null\n                    if (host.browsingModeManager.mode.isPrivate ||\n                        !org.shiva.video.ShivaAppProtection.authorized(host)\n                    ) return@run null\n                    {\n                        if (isAdded && activity === host && !host.browsingModeManager.mode.isPrivate &&\n                            org.shiva.video.ShivaAppProtection.authorized(host)\n                        ) {\n                            org.shiva.video.ShivaDownloadsActivity.open(host)\n                        }\n                    }\n                },"
DOWNLOADS_SCREEN = "    onItemClick: (FileItem) -> Unit,\n) {"
DOWNLOADS_SCREEN_NEW = "    onItemClick: (FileItem) -> Unit,\n    onShivaTransfers: (() -> Unit)? = null,\n) {"
DOWNLOADS_ACTION = "                actions = {\n                    if (uiState.isSettingsIconVisible) {"
DOWNLOADS_ACTION_NEW = "                actions = {\n                    if (onShivaTransfers != null && uiState.isSettingsIconVisible) {\n                        IconButton(\n                            onClick = onShivaTransfers,\n                            contentDescription = \"Transferuri multimedia SHIVA\",\n                        ) {\n                            Icon(\n                                painter = painterResource(R.drawable.shiva_quick_downloads),\n                                contentDescription = null,\n                                tint = toolbarConfig.iconColor,\n                            )\n                        }\n                    }\n                    if (uiState.isSettingsIconVisible) {"
DOWNLOADS_DOC = " * @param onItemClick Callback invoked when a download item is clicked."
DOWNLOADS_DOC_NEW = " * @param onItemClick Callback invoked when a download item is clicked.\n * @param onShivaTransfers Optional shortcut to the authorized SHIVA multimedia queue."

def patch(root, include_engine=True):
    app = root / 'mobile/android/fenix/app'
    main = app / 'src/main'
    target = main / 'java' / SHIVA
    upstream = main / 'java/org/mozilla/fenix'
    legacy = REPO / 'app/src/main'
    gradle = app / 'build.gradle'
    maven = root / MAVEN_REPOSITORIES
    manifest = main / 'AndroidManifest.xml'
    menu = upstream / 'components/menu/compose/MainMenu.kt'
    dialog = upstream / 'components/menu/MenuDialogFragment.kt'
    application = upstream / 'FenixApplication.kt'
    browser = upstream / 'browser/BrowserFragment.kt'
    base_browser = upstream / 'browser/BaseBrowserFragment.kt'
    navigation_bar = upstream / 'components/toolbar/BrowserNavigationBar.kt'
    toolbar_heights = upstream / 'ext/BaseBrowserFragment.kt'
    home = upstream / 'HomeActivity.kt'
    downloads_fragment = upstream / 'downloads/listscreen/DownloadFragment.kt'
    downloads_screen = upstream / 'downloads/listscreen/DownloadsScreen.kt'
    context_menu = root / CONTEXT_MENU
    thumbnails = root / THUMBNAILS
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
        maven: replace(replace(maven.read_text(), MAVEN_ANCHOR, MAVEN_NEW), MAVEN_URL, MAVEN_URL_NEW),
        manifest: replace(manifest.read_text(), MANIFEST_ANCHOR, MANIFEST_NEW),
        application: replace(application.read_text(), PORT_APP, PORT_APP_NEW),
        menu: replace(replace(menu.read_text(), MENU_PARAMETER, MENU_PARAMETER +
            '    onShivaStreams: (() -> Unit)? = null,\n    onShivaDownloads: (() -> Unit)? = null,\n'),
            MENU_ANCHOR, MENU_GROUP + MENU_ANCHOR),
        dialog: replace(dialog.read_text(), DIALOG, DIALOG_NEW),
        browser: replace(replace(replace(browser.read_text(), IMAGE_CANDIDATE, IMAGE_CANDIDATE.rstrip() +
                                 ' + createShivaImageDownloadCandidate()\n'), IMAGE_METHOD, IMAGE_METHOD_NEW),
                         THUMBNAIL_FEATURE, THUMBNAIL_FEATURE_NEW),
        base_browser: replace(replace(base_browser.read_text(), CONTEXT_CALL, CONTEXT_CALL_NEW), QUICK_BROWSER_ARGS, QUICK_BROWSER_ARGS_NEW),
        navigation_bar: replace(replace(navigation_bar.read_text(), QUICK_NAV_ARGS, QUICK_NAV_ARGS_NEW), QUICK_NAV_CONTENT, QUICK_NAV_CONTENT_NEW),
        toolbar_heights: replace(toolbar_heights.read_text(), QUICK_HEIGHT, QUICK_HEIGHT_NEW),
        home: replace(home.read_text(), TOUCH, TOUCH_NEW),
        downloads_fragment: replace(downloads_fragment.read_text(), DOWNLOADS_FRAGMENT, DOWNLOADS_FRAGMENT_NEW),
        downloads_screen: replace(replace(replace(downloads_screen.read_text(), DOWNLOADS_SCREEN, DOWNLOADS_SCREEN_NEW),
                                           DOWNLOADS_ACTION, DOWNLOADS_ACTION_NEW), DOWNLOADS_DOC, DOWNLOADS_DOC_NEW),
        context_menu: replace(replace(context_menu.read_text(), CONTEXT_PARAM, CONTEXT_PARAM_NEW), CONTEXT_SHOW, CONTEXT_SHOW_NEW),
        thumbnails: replace(replace(replace(thumbnails.read_text(), THUMBNAIL_PARAMETER, THUMBNAIL_PARAMETER_NEW),
                                    CAPTURE, CAPTURE_NEW), SAVED_THUMBNAIL, SAVED_THUMBNAIL_NEW),
        mp3: mp3_content,
    }
    copies = {target / f'{name}.java': gecko_source(name, (legacy/'java'/SHIVA/f'{name}.java').read_text()).encode()
              for name in PORTS}
    for name in ('ShivaGeckoConnection.java', 'ShivaGeckoMediaSource.java', 'ShivaDownloadsActivity.java',
                 'ShivaStreamTools.kt', 'ShivaImageHold.kt', 'ShivaQuickActions.kt'):
        copies[target / name] = (LOCAL / name).read_bytes()
    for icon in ('report', 'external', 'reload'):
        copies[main / f'res/drawable/shiva_transfer_{icon}.xml'] = (legacy / f'res/drawable/ic_{icon}.xml').read_bytes()
    for name, original in QUICK_ICONS.items():
        copies[main / f'res/drawable/shiva_quick_{name}.xml'] = (legacy / f'res/drawable/ic_{original}.xml').read_bytes()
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
