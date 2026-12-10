#!/usr/bin/env python3
"""Port the existing public-copy image search panel to the pinned Fenix build."""
from pathlib import Path
import subprocess
import sys

REVISION = "33d569888c777e03a147c8318550602589eca55d"
LOCAL = Path(__file__).resolve().parent
REPO = LOCAL.parent.parent
SOURCES = ("ReverseSearchPanel", "ReverseSearchPlan", "ReverseSearchApi", "SearchImage", "SearchQuotaPause", "SearchSecrets")
ICONS = ("check", "close", "external", "image", "info", "key", "search")
MENU_PARAM = '    onShivaGalleryClick: (() -> Unit)? = null,\n'
MENU_ANCHOR = '        LibraryMenuGroup(\n'
MENU_INSERT = '''        if (accessPoint == MenuAccessPoint.Browser && onShivaImageSearchClick != null) {
            MenuGroup {
                MenuItem(
                    label = "Caută imagini SHIVA",
                    beforeIconPainter = painterResource(id = R.drawable.shiva_search_search),
                    onClick = onShivaImageSearchClick,
                )
            }
        }

'''
DIALOG_ANCHOR = '                                onShivaGalleryClick = if (\n'
DIALOG_INSERT = '''                                onShivaImageSearchClick = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private &&
                                    org.shiva.video.ShivaImageSearchActivity.eligible(context)
                                ) {
                                    {
                                        val current = browserStore.state.selectedTab
                                        if (current != null && current.id == selectedTab.id && !current.content.private) {
                                            org.shiva.video.ShivaImageSearchActivity.open(context)
                                        }
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                    }
                                } else null,
'''
MANIFEST_ANCHOR = '    </application>'
MANIFEST_INSERT = '''        <activity android:name="org.shiva.video.ShivaImageSearchActivity"
            android:exported="false" android:theme="@android:style/Theme.Material.NoActionBar"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden" />
'''
BROWSER_CANDIDATE = '            createOpenWithGoogleLensCandidate(context)\n'
BROWSER_CANDIDATE_NEW = BROWSER_CANDIDATE.rstrip() + ' + createShivaImageCandidate()\n'
BROWSER_METHOD = '    private fun createOpenWithGoogleLensCandidate(context: Context) =\n'
BROWSER_METHOD_NEW = '''    private fun createShivaImageCandidate() =
        ContextMenuCandidate(
            id = "shiva.contextmenu.reverse_image",
            label = "Caută imaginea în SHIVA",
            showFor = { tab, hit ->
                !tab.content.private && (hit is HitResult.IMAGE || hit is HitResult.IMAGE_SRC) &&
                    org.shiva.video.ShivaBrowserImage.eligible(requireContext(), tab.content.url, hit.src)
            },
            action = { tab, hit ->
                if (!tab.content.private && (hit is HitResult.IMAGE || hit is HitResult.IMAGE_SRC)) {
                    org.shiva.video.ShivaBrowserImage.open(requireActivity(), tab.content.url, hit.src) {
                        getCurrentTab()?.let { current ->
                            current.id == tab.id && !current.content.private && current.content.url == tab.content.url
                        } == true
                    }
                }
            },
        )

'''
SEARCH_IMAGE_INPUT = '        ImageDecoder.Source input=ImageDecoder.createSource(c.getContentResolver(),source);\n'
SEARCH_IMAGE_INPUT_NEW = '''        return prepare(c,ImageDecoder.createSource(c.getContentResolver(),source));
    }
    static SearchImage prepare(Context context,File source)throws IOException{
        return prepare(context,ImageDecoder.createSource(source));
    }
    private static SearchImage prepare(Context c,ImageDecoder.Source input)throws IOException{
'''
PANEL_IMPORT = '''    void importImage(Uri uri){
        if(closed)return;'''
PANEL_IMPORT_NEW = '''    void importImage(Uri uri){prepareImage(()->SearchImage.prepare(a.getApplicationContext(),uri),true);}
    void importBrowserImage(java.io.File source){
        prepareImage(()->SearchImage.prepare(a.getApplicationContext(),source),false);
    }
    private interface ImageInput {SearchImage prepare() throws java.io.IOException;}
    private void prepareImage(ImageInput input,boolean offerSearch){
        if(closed)return;'''


def insert(text, anchor, addition, *, before=True):
    if text.count(anchor) != 1 or addition in text:
        raise ValueError(f'Unexpected image search patch context: {anchor.strip()}')
    return text.replace(anchor, addition + anchor if before else anchor + addition, 1)


def replace(text, anchor, replacement):
    if text.count(anchor) != 1:
        raise ValueError(f'Unexpected image search patch context: {anchor.strip()}')
    return text.replace(anchor, replacement, 1)


def patch(root):
    main = root / 'mobile/android/fenix/app/src/main'
    java = main / 'java'
    target = java / 'org/shiva/video'
    menu = java / 'org/mozilla/fenix/components/menu/compose/MainMenu.kt'
    dialog = java / 'org/mozilla/fenix/components/menu/MenuDialogFragment.kt'
    browser = java / 'org/mozilla/fenix/browser/BrowserFragment.kt'
    manifest = main / 'AndroidManifest.xml'
    changes = {
        menu: insert(insert(menu.read_text(), MENU_PARAM,
                            '    onShivaImageSearchClick: (() -> Unit)? = null,\n', before=False), MENU_ANCHOR, MENU_INSERT),
        dialog: insert(dialog.read_text(), DIALOG_ANCHOR, DIALOG_INSERT),
        manifest: insert(manifest.read_text(), MANIFEST_ANCHOR, MANIFEST_INSERT),
        browser: insert(replace(browser.read_text(), BROWSER_CANDIDATE, BROWSER_CANDIDATE_NEW),
                        BROWSER_METHOD, BROWSER_METHOD_NEW),
    }
    legacy = REPO / 'app/src/main'
    copies = {target / (name + '.java'): (legacy / 'java/org/shiva/video' / (name + '.java')).read_text() for name in SOURCES}
    panel = target / 'ReverseSearchPanel.java'
    copies[panel] = insert(copies[panel], 'package org.shiva.video;\n', '\nimport org.mozilla.fenix.R;\n', before=False)
    copies[panel] = replace(copies[panel], PANEL_IMPORT, PANEL_IMPORT_NEW)
    copies[panel] = replace(copies[panel], 'prepared=SearchImage.prepare(a.getApplicationContext(),uri);', 'prepared=input.prepare();')
    copies[panel] = replace(copies[panel], 'if(visible)requestSearch();', 'if(visible&&offerSearch)requestSearch();')
    image = target / 'SearchImage.java'
    copies[image] = replace(copies[image], SEARCH_IMAGE_INPUT, SEARCH_IMAGE_INPUT_NEW)
    for name in ICONS:
        copies[panel] = copies[panel].replace(f'R.drawable.ic_{name}', f'R.drawable.shiva_search_{name}')
        copies[main / f'res/drawable/shiva_search_{name}.xml'] = (legacy / f'res/drawable/ic_{name}.xml').read_text()
    for name in ('ShivaImageSearchActivity.java', 'ShivaBrowserImage.kt'):
        copies[target / name] = (LOCAL / name).read_text()
    if any(path.exists() for path in copies):
        raise ValueError('SHIVA image search resources already exist')
    for path, data in copies.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(data)
    for path, data in changes.items():
        path.write_text(data)


if __name__ == '__main__':
    root = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True).strip() != REVISION:
        raise ValueError('Unexpected upstream source revision')
    patch(root)
