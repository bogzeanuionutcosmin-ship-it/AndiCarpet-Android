import importlib.util
from pathlib import Path
import tempfile
import unittest
spec=importlib.util.spec_from_file_location('media_patch',Path(__file__).with_name('patch-media.py'))
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class PatchTest(unittest.TestCase):
    def fixture(self,root):
        fenix=root/'mobile/android/fenix/app/src/main/java/org/mozilla/fenix'
        (fenix/'components/menu/compose').mkdir(parents=True)
        (fenix/'FenixApplication.kt').write_text(m.APP)
        (fenix/'AppRequestInterceptor.kt').write_text(m.LOAD+'\n'+m.ERROR+'\n'+m.WINDOW_APP)
        for path, anchor in ((m.WINDOW_INTERCEPTOR_PATH, m.WINDOW_HOOK), (m.WINDOW_GECKO_PATH, m.WINDOW_NATIVE)):
            file = root/path
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(anchor)
        (fenix/'components/toolbar').mkdir()
        (fenix/'components/toolbar/BrowserToolbarMiddleware.kt').write_text(m.ROUTE)
        (fenix/'components/menu/compose/MainMenu.kt').write_text(m.PARAM+'\n'+m.MENU+'\n'+m.FRAME)
        (fenix/'components/menu/MenuDialogFragment.kt').write_text(m.DIALOG_IMPORT + m.WINDOW_IMPORT + m.WINDOW_FEATURE_IMPORT + m.CREATE + '\n' + m.START + m.CONFIG + m.VIEW + m.SHEET_CALL + m.DESKTOP_MENU + '\n' + m.CALL + m.DESKTOP_MENU)
        (fenix/'components/menu/compose/MenuDialogBottomSheet.kt').write_text(
            m.SHEET_DOC + m.SHEET_PARAM + m.SHEET_MODIFIER)
        return fenix
    def test_exact_pinned_context_and_assets(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);fenix=self.fixture(root);m.patch(root)
            self.assertIn(m.APP_NEW,(fenix/'FenixApplication.kt').read_text())
            interceptor = (fenix/'AppRequestInterceptor.kt').read_text()
            self.assertIn(m.LOAD_NEW, interceptor)
            self.assertIn(m.ERROR_NEW, interceptor)
            self.assertIn(m.WINDOW_APP_NEW, interceptor)
            self.assertIn(m.WINDOW_HOOK_NEW, (root/m.WINDOW_INTERCEPTOR_PATH).read_text())
            self.assertIn(m.WINDOW_NATIVE_NEW, (root/m.WINDOW_GECKO_PATH).read_text())
            self.assertIn('return null\n                }\n                val newEngineSession', (root/m.WINDOW_GECKO_PATH).read_text())
            dialog = (fenix/'components/menu/MenuDialogFragment.kt').read_text()
            sheet = (fenix/'components/menu/compose/MenuDialogBottomSheet.kt').read_text()
            toolbar = (fenix/'components/toolbar/BrowserToolbarMiddleware.kt').read_text()
            self.assertEqual(toolbar, m.ROUTE_NEW)
            self.assertNotIn('actionBrowserFragmentToMenuFragment', toolbar)
            main_menu = (fenix/'components/menu/compose/MainMenu.kt').read_text()
            self.assertIn(m.FRAME_NEW, main_menu)
            # Pinned Compose imports testTag as a semantics property, not Modifier.testTag().
            self.assertIn('testTag = "SHIVA_BROWSER_MENU_FIXED"', main_menu)
            self.assertNotIn('.testTag("SHIVA_BROWSER_MENU_FIXED")', main_menu)
            self.assertIn(m.CALL_NEW, dialog)
            self.assertIn(m.CREATE_NEW, dialog)
            self.assertIn(m.START_NEW, dialog)
            self.assertIn(m.CONFIG_NEW, dialog)
            self.assertIn(m.VIEW_NEW, dialog)
            self.assertIn('return object : BottomSheetDialog', dialog)
            self.assertIn('return object : ComponentDialog', dialog)
            self.assertIn(m.SHEET_CALL_NEW, dialog)
            self.assertIn(m.SHEET_MODIFIER_NEW, sheet)
            main=root/'mobile/android/fenix/app/src/main'
            self.assertTrue((main/'assets/shiva-media/manifest.json').exists())
            self.assertTrue((main/'assets/shiva-media/smart_link_status.js').exists())
            self.assertTrue((main/'assets/shiva-filters/manifest.json').exists())
            curated = (main/'assets/shiva-filters/curated_hosts.txt').read_bytes()
            java = (main/'java/org/shiva/video/AdBlockRules.java').read_text()
            self.assertEqual(curated, m.curated_filter_hosts(java))
            self.assertIn(b'\nadservice.google.com\n', curated)
            self.assertNotIn(b'\ngooglevideo.com\n', curated)
            self.assertNotIn(b'\naccounts.google.com\n', curated)
            with self.assertRaises(ValueError): m.curated_filter_hosts('invalid source')
            self.assertTrue((main/'java/org/shiva/video/ShivaBrowserFilters.kt').exists())
            self.assertTrue((main/'java/org/shiva/video/SmartLinkProvider.java').exists())
            filters = (main/'java/org/shiva/video/ShivaBrowserFilters.kt').read_text()
            self.assertIn('installed.getConnectedPort(CHANNEL) === sent.connection', filters)
            self.assertIn('message.optLong("revision", -1L) == sent.revision', filters)
            self.assertIn('message.optBoolean("rulesReady", false)', filters)
            self.assertIn('confirmed.value = null', filters)
            self.assertIn('destination in allowed || source in allowed', filters)
            self.assertIn('if (direct || subframe || !enabled(context)', filters)
            self.assertIn('lastUri, isDirectNavigation, isSubframeRequest, isPrivateForSession(engineSession)', interceptor)
            dialog = (fenix/'components/menu/MenuDialogFragment.kt').read_text()
            self.assertIn('ShivaStreamTools.isPublicVideoPage(page)', dialog)
            self.assertIn('ShivaStreamTools.open(activity, page, isCurrent)', dialog)
            self.assertIn('ShivaMediaBridge.request(activity, page)', dialog)
            bridge = (main/'java/org/shiva/video/ShivaMediaBridge.kt').read_text()
            # GeckoPort wrappers are recreated for every callback; never compare them directly.
            self.assertIn('extension.getConnectedPort(CHANNEL) !== request.connection', bridge)
            self.assertIn('message.optString("id") != request.id', bridge)
            self.assertIn('port.engineSession != null', bridge)
            self.assertNotIn('connectedPort !== port', bridge)
            self.assertNotIn('connectedPort === port', bridge)
            self.assertTrue((main/'res/drawable/shiva_smart_link.xml').exists())
            self.assertEqual((main/'res/values/shiva_browser_menu_ids.xml').read_text(), m.MENU_IDS)
            with self.assertRaises(ValueError): m.patch(root)
    def test_context_mismatch_does_not_copy(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);fenix=self.fixture(root);(fenix/'components/menu/compose/MainMenu.kt').write_text('changed')
            with self.assertRaises(ValueError): m.patch(root)
            self.assertFalse((root/'mobile/android/fenix/app/src/main/assets/shiva-media').exists())
if __name__=='__main__': unittest.main()
