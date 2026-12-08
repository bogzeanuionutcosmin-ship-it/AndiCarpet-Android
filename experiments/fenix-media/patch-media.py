#!/usr/bin/env python3
"""Pinned native browser menu, direct-source selector and short-link status for internal validation."""
from pathlib import Path
import subprocess
import sys

REVISION = '33d569888c777e03a147c8318550602589eca55d'
LOCAL = Path(__file__).resolve().parent
APP = '        initializeWebExtensionSupport()\n'
APP_NEW = APP + '        org.shiva.video.ShivaMediaBridge.install(components.core.engine)\n'
PARAM = '    moreSettingsSubmenu: @Composable () -> Unit,\n    extensionSubmenu: @Composable () -> Unit,\n) {\n    MenuFrame('
PARAM_NEW = '    onShivaMediaClick: (() -> Unit)? = null,\n    onShivaSmartLink: (() -> Unit)? = null,\n    shivaSmartLinkEnabled: Boolean = false,\n    moreSettingsSubmenu: @Composable () -> Unit,\n    extensionSubmenu: @Composable () -> Unit,\n) {\n    MenuFrame('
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

        if (accessPoint == MenuAccessPoint.Browser && onShivaSmartLink != null) {
            MenuGroup {
                MenuItem(
                    label = if (shivaSmartLinkEnabled) {
                        "Smart Link SHIVA · Activat"
                    } else {
                        "Smart Link SHIVA · Dezactivat"
                    },
                    beforeIconPainter = painterResource(id = R.drawable.shiva_smart_link),
                    onClick = onShivaSmartLink,
                )
            }
        }

''' + MENU
DRAG = '                            skipCollapsed = true\n'
DRAG_NEW = DRAG + '''                            isDraggable = args.accesspoint != MenuAccessPoint.Browser
                            // The internal behavior can transition to HIDDEN even without a drag.
                            // Browser content scrolls independently; explicit close and Back still work.
                            isHideable = args.accesspoint != MenuAccessPoint.Browser
'''
SHEET_CALL = '            MenuDialogBottomSheet(\n'
SHEET_CALL_NEW = SHEET_CALL + '                allowSheetDrag = args.accesspoint != MenuAccessPoint.Browser,\n'
SHEET_DOC = ' * @param content The children composable to be laid out.\n'
SHEET_PARAM = '    content: @Composable () -> Unit,\n'
SHEET_MODIFIER = '                    .nestedScroll(rememberNestedScrollInteropConnection())'
SHEET_MODIFIER_NEW = '''                    .then(
                        if (allowSheetDrag) {
                            Modifier.nestedScroll(rememberNestedScrollInteropConnection())
                        } else {
                            Modifier
                        },
                    )'''
CALL = '                            MainMenu(\n                                accessPoint = args.accesspoint,\n'
CALL_NEW = CALL + '''                                shivaSmartLinkEnabled = org.shiva.video.ShivaSmartLink.enabled(context),
                                onShivaSmartLink = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private
                                ) {
                                    {
                                        val activity = requireActivity()
                                        val remainsCurrent = {
                                            val current = browserStore.state.selectedTab
                                            !activity.isFinishing && !activity.isDestroyed &&
                                                current != null && current.id == selectedTab.id && !current.content.private &&
                                                current.content.url == selectedTab.content.url
                                        }
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                        org.shiva.video.ShivaSmartLink.open(activity, selectedTab.content.url, remainsCurrent)
                                    }
                                } else null,
                                onShivaMediaClick = if (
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
    sheet = fenix / 'components/menu/compose/MenuDialogBottomSheet.kt'
    dialog_text = replace(dialog.read_text(), CALL, CALL_NEW)
    dialog_text = replace(dialog_text, DRAG, DRAG_NEW)
    dialog_text = replace(dialog_text, SHEET_CALL, SHEET_CALL_NEW)
    sheet_text = replace(sheet.read_text(), SHEET_DOC,
                         ' * @param allowSheetDrag Whether gestures may reach the containing dialog.\n' + SHEET_DOC)
    sheet_text = replace(sheet_text, SHEET_PARAM, '    allowSheetDrag: Boolean = true,\n' + SHEET_PARAM)
    sheet_text = replace(sheet_text, SHEET_MODIFIER, SHEET_MODIFIER_NEW)
    updates = [(application, replace(application.read_text(), APP, APP_NEW)),
               (menu, replace(replace(menu.read_text(), PARAM, PARAM_NEW), MENU, MENU_NEW)),
               (dialog, dialog_text),
               (sheet, sheet_text)]
    legacy = LOCAL.parent.parent / 'app/src/main'
    copies = [(LOCAL / name, java / 'org/shiva/video' / name) for name in ('ShivaMediaBridge.kt', 'ShivaSmartLink.kt')]
    copies.append((legacy / 'java/org/shiva/video/SmartLinkProvider.java', java / 'org/shiva/video/SmartLinkProvider.java'))
    copies.append((legacy / 'assets/smart_link_status.js', app / 'assets/shiva-media/smart_link_status.js'))
    copies.append((legacy / 'res/drawable/ic_external.xml', app / 'res/drawable/shiva_smart_link.xml'))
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
    print('SHIVA direct-file resolution and short-link status installed (internal build only).')
