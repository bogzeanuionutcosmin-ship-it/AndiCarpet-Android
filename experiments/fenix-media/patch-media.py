#!/usr/bin/env python3
"""Pinned native browser menu + packaged direct-source selector; internal validation only."""
from pathlib import Path
import subprocess
import sys

REVISION = '33d569888c777e03a147c8318550602589eca55d'
LOCAL = Path(__file__).resolve().parent
APP = '        initializeWebExtensionSupport()\n'
APP_NEW = APP + '        org.shiva.video.ShivaMediaBridge.install(components.core.engine, this)\n'
PARAM = '    moreSettingsSubmenu: @Composable () -> Unit,\n    extensionSubmenu: @Composable () -> Unit,\n) {\n    MenuFrame('
PARAM_NEW = '    onShivaMediaClick: (() -> Unit)? = null,\n    moreSettingsSubmenu: @Composable () -> Unit,\n    extensionSubmenu: @Composable () -> Unit,\n) {\n    MenuFrame('
MENU = '        if (accessPoint == MenuAccessPoint.Browser) {\n            ToolsAndActionsMenuGroup('
MENU_NEW = '''        if (accessPoint == MenuAccessPoint.Browser && onShivaMediaClick != null) {
            MenuGroup {
                MenuItem(
                    label = "Rezoluții video SHIVA",
                    beforeIconPainter = painterResource(id = iconsR.drawable.mozac_ic_download_24),
                    onClick = onShivaMediaClick,
                )
            }
        }

''' + MENU
CALL = '                            MainMenu(\n                                accessPoint = args.accesspoint,\n'
CALL_NEW = CALL + '''                                onShivaMediaClick = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private &&
                                    org.shiva.video.ShivaMediaBridge.eligible(context, selectedTab.content.url)
                                ) {
                                    {
                                        val current = browserStore.state.selectedTab
                                        if (current != null && current.id == selectedTab.id && !current.content.private &&
                                            current.content.url == selectedTab.content.url) {
                                            org.shiva.video.ShivaMediaBridge.request(context, current.content.url)
                                        }
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                    }
                                } else null,
'''


def replace(text, old, new):
    if text.count(old) != 1 or new in text:
        raise ValueError('Unexpected pinned Fenix media patch context')
    return text.replace(old, new, 1)


def patch(root):
    app = root / 'mobile/android/fenix/app/src/main'
    java = app / 'java'
    fenix = java / 'org/mozilla/fenix'
    application = fenix / 'FenixApplication.kt'
    menu = fenix / 'components/menu/compose/MainMenu.kt'
    dialog = fenix / 'components/menu/MenuDialogFragment.kt'
    updates = [(application, replace(application.read_text(), APP, APP_NEW)),
               (menu, replace(replace(menu.read_text(), PARAM, PARAM_NEW), MENU, MENU_NEW)),
               (dialog, replace(dialog.read_text(), CALL, CALL_NEW))]
    copies = [(LOCAL / 'ShivaMediaBridge.kt', java / 'org/shiva/video/ShivaMediaBridge.kt')]
    copies += [(p, app / 'assets/shiva-media' / p.name) for p in (LOCAL / 'extension').iterdir() if p.is_file()]
    if any(dst.exists() for _,dst in copies): raise ValueError('Media integration already exists')
    contents = [(dst, src.read_bytes()) for src,dst in copies]
    for dst,data in contents:
        dst.parent.mkdir(parents=True, exist_ok=True); dst.write_bytes(data)
    for file,value in updates: file.write_text(value)


if __name__ == '__main__':
    root = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git','-C',str(root),'rev-parse','HEAD'],text=True).strip() != REVISION:
        raise ValueError('Unexpected source revision')
    patch(root)
    print('SHIVA direct-file resolution menu installed (internal build only).')
