#!/usr/bin/env python3
"""Pinned native browser menu, direct-source selector and short-link status for internal validation."""
from pathlib import Path
import argparse
import json
import re
import subprocess

REVISION = '33d569888c777e03a147c8318550602589eca55d'
LOCAL = Path(__file__).resolve().parent
APP = '        initializeWebExtensionSupport()\n'
APP_NEW = APP + '''        org.shiva.video.ShivaMediaBridge.install(components.core.engine)
        org.shiva.video.ShivaBrowserFilters.install(this, components.core.engine)
'''
LOAD = '        interceptErrorPageAction(uri)?.let {'
LOAD_NEW = '''        org.shiva.video.ShivaSmartLinkNavigation.intercept(
            engineSession, uri, isRedirect, isDirectNavigation, isSubframeRequest,
        )?.let { return it }
        if (org.shiva.video.ShivaBrowserFilters.blocksNavigation(
                context, uri, lastUri, isDirectNavigation, isSubframeRequest, isPrivateForSession(engineSession),
            )) {
            return RequestInterceptor.InterceptionResponse.Deny
        }
        if (!isSubframeRequest && !isPrivateForSession(engineSession)) {
            org.shiva.video.ShivaBrowserFilters.applyDesktop(context, engineSession, uri)
        }
''' + LOAD
ERROR = '        val improvedErrorType = improveErrorType(errorType)'
ERROR_NEW = '        org.shiva.video.ShivaSmartLinkNavigation.error(session, uri, errorType)\n' + ERROR
PARAM = '    moreSettingsSubmenu: @Composable () -> Unit,\n    extensionSubmenu: @Composable () -> Unit,\n) {\n    MenuFrame('
PARAM_NEW = '    onShivaAdSettings: (() -> Unit)? = null,\n    onShivaMediaClick: (() -> Unit)? = null,\n    onShivaSmartLink: (() -> Unit)? = null,\n    shivaSmartLinkEnabled: Boolean = false,\n    moreSettingsSubmenu: @Composable () -> Unit,\n    extensionSubmenu: @Composable () -> Unit,\n) {\n    MenuFrame('
# Firefox 161 defaults to the newer, independently implemented MenuFragment.
# SHIVA's integrated menu is MenuDialogFragment; route only the ordinary
# browser toolbar there. Home and external/custom-tab routes remain upstream.
ROUTE = """                    when (settings.isMenuCustomizationEnabled) {
                        true ->
                            BrowserFragmentDirections.actionBrowserFragmentToMenuFragment(
                                accessPoint = MenuAccessPoint.Browser
                            )
                        else ->
                            BrowserFragmentDirections.actionGlobalMenuDialogFragment(
                                accesspoint = MenuAccessPoint.Browser
                            )
                    },"""
ROUTE_NEW = """                    BrowserFragmentDirections.actionGlobalMenuDialogFragment(
                        accesspoint = MenuAccessPoint.Browser
                    ),"""
FRAME = '    MenuFrame(\n        contentModifier ='
FRAME_NEW = """    MenuFrame(
        modifier = if (accessPoint == MenuAccessPoint.Browser) {
            Modifier.semantics {
                testTagsAsResourceId = true
                testTag = "SHIVA_BROWSER_MENU_FIXED"
            }
        } else {
            Modifier
        },
        contentModifier ="""
MENU = '        if (accessPoint == MenuAccessPoint.Browser) {\n            ToolsAndActionsMenuGroup('
MENU_NEW = '''        if (accessPoint == MenuAccessPoint.Browser && onShivaAdSettings != null) {
            MenuGroup {
                MenuItem(
                    label = "AdBlock SHIVA",
                    beforeIconPainter = painterResource(id = R.drawable.shiva_smart_link),
                    onClick = onShivaAdSettings,
                )
            }
        }

        if (accessPoint == MenuAccessPoint.Browser && onShivaMediaClick != null) {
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
DIALOG_IMPORT = 'import androidx.activity.compose.BackHandler\n'
DIALOG_IMPORT_NEW = 'import androidx.activity.ComponentDialog\n' + DIALOG_IMPORT
WINDOW_IMPORT = 'import android.view.KeyEvent\n'
WINDOW_IMPORT_NEW = 'import android.view.Gravity\n' + WINDOW_IMPORT
WINDOW_FEATURE_IMPORT = 'import android.view.ViewGroup\n'
WINDOW_FEATURE_IMPORT_NEW = WINDOW_FEATURE_IMPORT + 'import android.view.Window\n'
CREATE = '        Events.toolbarMenuVisible.record(NoExtras())\n\n        return object : BottomSheetDialog'
CREATE_NEW = '''        Events.toolbarMenuVisible.record(NoExtras())

        if (args.accesspoint == MenuAccessPoint.Browser) {
            isPrivate = requireActivity().components.appStore.state.mode.isPrivate
            // A floating, fixed window has no sheet drag/dismiss behavior.
            // Compose alone handles scrolling in the browser menu.
            return object : ComponentDialog(
                requireContext(),
                android.R.style.Theme_Material_Dialog_NoActionBar,
            ) {
                override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
                    if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_MENU) {
                        if (event.repeatCount == 0) {
                            dismiss()
                        }
                        return true
                    }
                    return super.onKeyDown(keyCode, event)
                }
            }.apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                setCanceledOnTouchOutside(true)
                window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
                window?.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            }
        }

        return object : BottomSheetDialog'''
START = '    override fun onConfigurationChanged(newConfig: Configuration) {\n'
START_NEW = '''    override fun onStart() {
        super.onStart()
        resizeShivaBrowserMenu()
    }

    private fun resizeShivaBrowserMenu() {
        if (args.accesspoint != MenuAccessPoint.Browser) return
        val window = dialog?.window ?: return
        val width = minOf(resources.displayMetrics.widthPixels, calculateMenuSheetWidth())
        val height = calculateMenuSheetHeight().coerceAtLeast(1)
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        window.setLayout(width, height)
    }

''' + START
CONFIG = '        super.onConfigurationChanged(newConfig)\n'
CONFIG_NEW = CONFIG + '        resizeShivaBrowserMenu()\n'
VIEW = '        super.onViewCreated(view, savedInstanceState)\n'
VIEW_NEW = VIEW + '''        if (args.accesspoint == MenuAccessPoint.Browser) {
            view.id = R.id.shiva_browser_menu
        }
'''
MENU_IDS = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <item name="shiva_browser_menu" type="id" />
</resources>
"""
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
DESKTOP_MENU = '''                                onSwitchToDesktopSiteMenuClick = {
                                    if (isDesktopMode) {'''
DESKTOP_MENU_NEW = '''                                onSwitchToDesktopSiteMenuClick = {
                                    val current = browserStore.state.selectedTab
                                    if (args.accesspoint == MenuAccessPoint.Browser && current != null &&
                                        current.id == selectedTab?.id && !current.content.private
                                    ) {
                                        org.shiva.video.ShivaBrowserFilters.rememberDesktop(
                                            context, current.engineState.engineSession, current.content.url, !isDesktopMode,
                                        )
                                    }
                                    if (isDesktopMode) {'''
CALL_NEW = CALL + '''                                shivaSmartLinkEnabled = org.shiva.video.ShivaSmartLink.enabled(context),
                                onShivaAdSettings = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private
                                ) {
                                    {
                                        val activity = requireActivity()
                                        val remainsCurrent = {
                                            val current = browserStore.state.selectedTab
                                            current != null && current.id == selectedTab.id && !current.content.private &&
                                                current.content.url == selectedTab.content.url
                                        }
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                        org.shiva.video.ShivaBrowserFilters.open(
                                            activity, selectedTab.content.url, selectedTab.engineState.engineSession, remainsCurrent,
                                        )
                                    }
                                } else null,
                                onShivaSmartLink = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private
                                ) {
                                    {
                                        val activity = requireActivity()
                                        val remainsCurrentTab = {
                                            val current = browserStore.state.selectedTab
                                            !activity.isFinishing && !activity.isDestroyed &&
                                                current != null && current.id == selectedTab.id && !current.content.private &&
                                                current.engineState.engineSession === selectedTab.engineState.engineSession
                                        }
                                        val remainsCurrent = {
                                            remainsCurrentTab() &&
                                                browserStore.state.selectedTab?.content?.url == selectedTab.content.url
                                        }
                                        this@MenuDialogFragment.dismissAllowingStateLoss()
                                        org.shiva.video.ShivaSmartLink.open(
                                            activity, selectedTab.content.url, selectedTab.engineState.engineSession,
                                            remainsCurrentTab, remainsCurrent,
                                        )
                                    }
                                } else null,
                                onShivaMediaClick = if (
                                    args.accesspoint == MenuAccessPoint.Browser && selectedTab != null && !selectedTab.content.private &&
                                    org.shiva.video.ShivaMediaBridge.eligible(context, selectedTab.content.url)
                                ) {
                                    {
                                        val activity = requireActivity()
                                        val page = selectedTab.content.url
                                        val isCurrent = {
                                            val current = browserStore.state.selectedTab
                                            current != null && current.id == selectedTab.id && !current.content.private &&
                                                !current.content.fullScreen && current.content.url == page &&
                                                org.shiva.video.ShivaAppProtection.authorized(activity)
                                        }
                                        if (isCurrent() && org.shiva.video.ShivaStreamTools.isPublicVideoPage(page)) {
                                            this@MenuDialogFragment.dismissAllowingStateLoss()
                                            org.shiva.video.ShivaStreamTools.open(activity, page, isCurrent)
                                        } else {
                                            if (isCurrent()) org.shiva.video.ShivaMediaBridge.request(activity, page)
                                            this@MenuDialogFragment.dismissAllowingStateLoss()
                                        }
                                    }
                                } else null,
'''


def replace(text, old, new):
    if text.count(old) != 1 or new in text:
        raise ValueError('Unexpected pinned Fenix media patch context')
    return text.replace(old, new, 1)


WINDOW_INTERCEPTOR_PATH = "mobile/android/android-components/components/concept/engine/src/main/java/mozilla/components/concept/engine/request/RequestInterceptor.kt"
WINDOW_GECKO_PATH = "mobile/android/android-components/components/browser/engine-gecko/src/main/java/mozilla/components/browser/engine/gecko/GeckoEngineSession.kt"
WINDOW_HOOK = "    fun interceptsAppInitiatedRequests() = false"
WINDOW_HOOK_NEW = "    fun interceptsAppInitiatedRequests() = false\n\n    /**\n     * Return true to reject a web-content window request before creating a session.\n     *\n     * @param engineSession The opener session.\n     * @param uri The informational destination, possibly empty.\n     * @param lastUri The opener's current URL, if known.\n     */\n    fun shouldBlockNewWindow(engineSession: EngineSession, uri: String, lastUri: String?): Boolean = false"
WINDOW_NATIVE = "            override fun onNewSession(\n                session: GeckoSession,\n                uri: String,\n            ): GeckoResult<GeckoSession> {\n                val newEngineSession ="
WINDOW_NATIVE_NEW = "            override fun onNewSession(\n                session: GeckoSession,\n                uri: String,\n            ): GeckoResult<GeckoSession>? {\n                if (settings.requestInterceptor?.shouldBlockNewWindow(this@GeckoEngineSession, uri, currentUrl) == true) {\n                    return null\n                }\n                val newEngineSession ="
WINDOW_APP = "    override fun onErrorRequest(\n"
WINDOW_APP_NEW = "    override fun shouldBlockNewWindow(engineSession: EngineSession, uri: String, lastUri: String?): Boolean =\n        org.shiva.video.ShivaBrowserFilters.blocksNavigation(\n            context, uri, lastUri, direct = false, subframe = false,\n            privateMode = isPrivateForSession(engineSession),\n        )\n\n    override fun onErrorRequest(\n"

def curated_filter_hosts(source):
    """Reuse the existing Java static hostname fallback."""
    match = re.search(r'private static final String\[\] HOSTS\s*=\s*\{([^}]+)\};', source)
    if match is None:
        raise ValueError('Missing curated Java host list')
    hosts = re.findall(r'"([a-z0-9][a-z0-9.-]*\.[a-z0-9-]+)"', match.group(1))
    if not hosts or re.sub(r'"[a-z0-9][a-z0-9.-]*\.[a-z0-9-]+"|[,\s]', '', match.group(1)):
        raise ValueError('Unexpected curated Java host declaration')
    return ('# Generated from AdBlockRules.HOSTS\n' + '\n'.join(sorted(set(hosts))) + '\n').encode('ascii')


def patch(root, production=False):
    app = root / 'mobile/android/fenix/app/src/main'
    java = app / 'java'
    fenix = java / 'org/mozilla/fenix'
    application = fenix / 'FenixApplication.kt'
    interceptor = fenix / 'AppRequestInterceptor.kt'
    window_interceptor = root / WINDOW_INTERCEPTOR_PATH
    window_gecko = root / WINDOW_GECKO_PATH
    menu = fenix / 'components/menu/compose/MainMenu.kt'
    dialog = fenix / 'components/menu/MenuDialogFragment.kt'
    sheet = fenix / 'components/menu/compose/MenuDialogBottomSheet.kt'
    toolbar = fenix / 'components/toolbar/BrowserToolbarMiddleware.kt'
    dialog_text = replace(dialog.read_text(), CALL, CALL_NEW)
    if dialog_text.count(DESKTOP_MENU) != 2:
        raise ValueError('Unexpected desktop toggle context')
    # MainMenu's browser callback is encountered after the custom-tab callback.
    point = dialog_text.rindex(DESKTOP_MENU)
    dialog_text = dialog_text[:point] + dialog_text[point:].replace(DESKTOP_MENU, DESKTOP_MENU_NEW, 1)
    for old, new in ((DIALOG_IMPORT, DIALOG_IMPORT_NEW), (WINDOW_IMPORT, WINDOW_IMPORT_NEW),
                     (WINDOW_FEATURE_IMPORT, WINDOW_FEATURE_IMPORT_NEW), (CREATE, CREATE_NEW),
                     (START, START_NEW), (CONFIG, CONFIG_NEW), (VIEW, VIEW_NEW)):
        dialog_text = replace(dialog_text, old, new)
    dialog_text = replace(dialog_text, SHEET_CALL, SHEET_CALL_NEW)
    sheet_text = replace(sheet.read_text(), SHEET_DOC,
                         ' * @param allowSheetDrag Whether gestures may reach the containing dialog.\n' + SHEET_DOC)
    sheet_text = replace(sheet_text, SHEET_PARAM, '    allowSheetDrag: Boolean = true,\n' + SHEET_PARAM)
    sheet_text = replace(sheet_text, SHEET_MODIFIER, SHEET_MODIFIER_NEW)
    updates = [(application, replace(application.read_text(), APP, APP_NEW)),
               (interceptor, replace(replace(replace(interceptor.read_text(), LOAD, LOAD_NEW), ERROR, ERROR_NEW), WINDOW_APP, WINDOW_APP_NEW)),
               (window_interceptor, replace(window_interceptor.read_text(), WINDOW_HOOK, WINDOW_HOOK_NEW)),
               (window_gecko, replace(window_gecko.read_text(), WINDOW_NATIVE, WINDOW_NATIVE_NEW)),
               (menu, replace(replace(replace(menu.read_text(), PARAM, PARAM_NEW), MENU, MENU_NEW), FRAME, FRAME_NEW)),
               (toolbar, replace(toolbar.read_text(), ROUTE, ROUTE_NEW)),
               (dialog, dialog_text),
               (sheet, sheet_text)]
    legacy = LOCAL.parent.parent / 'app/src/main'
    copies = [(LOCAL / name, java / 'org/shiva/video' / name)
              for name in ('ShivaMediaBridge.kt', 'ShivaSmartLink.kt', 'ShivaSmartLinkNavigation.kt', 'ShivaBrowserFilters.kt')]
    copies += [(legacy / 'java/org/shiva/video' / name, java / 'org/shiva/video' / name)
               for name in ('SmartLinkProvider.java', 'SmartLinkResolver.java', 'NavigationGuard.java',
                            'AdBlockRules.java', 'MediaSelection.java')]
    copies.append((legacy / 'assets/smart_link_status.js', app / 'assets/shiva-media/smart_link_status.js'))
    copies.append((legacy / 'res/drawable/ic_external.xml', app / 'res/drawable/shiva_smart_link.xml'))
    copies += [(p, app / 'assets/shiva-media' / p.name) for p in (LOCAL / 'extension').iterdir() if p.is_file()]
    copies += [(p, app / 'assets/shiva-filters' / p.name) for p in (LOCAL / 'filters').iterdir() if p.is_file()]
    ids = app / 'res/values/shiva_browser_menu_ids.xml'
    curated = app / 'assets/shiva-filters/curated_hosts.txt'
    if ids.exists() or curated.exists() or any(dst.exists() for _,dst in copies): raise ValueError('Media integration already exists')
    contents = [(dst, src.read_bytes()) for src,dst in copies]
    contents.append((curated, curated_filter_hosts((legacy / 'java/org/shiva/video/AdBlockRules.java').read_text())))
    if production:
        manifest_path = app / 'assets/shiva-media/manifest.json'
        for i, (dst, data) in enumerate(contents):
            if dst == manifest_path:
                manifest = json.loads(data)
                manifest["permissions"].remove("http://127.0.0.1/*")
                contents[i] = (dst, (json.dumps(manifest, indent=2) + '\n').encode())
                break
    for dst,data in contents:
        dst.parent.mkdir(parents=True, exist_ok=True); dst.write_bytes(data)
    ids.parent.mkdir(parents=True, exist_ok=True)
    ids.write_text(MENU_IDS)
    for file,value in updates: file.write_text(value)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('source', type=Path)
    parser.add_argument('--production', action='store_true')
    args = parser.parse_args()
    root = args.source.resolve()
    if subprocess.check_output(['git','-C',str(root),'rev-parse','HEAD'],text=True).strip() != REVISION:
        raise ValueError('Unexpected source revision')
    patch(root, production=args.production)
    print('SHIVA direct-file resolution and short-link status installed (internal build only).')
