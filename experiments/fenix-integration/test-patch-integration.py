import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('patch_integration', Path(__file__).with_name('patch-integration.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class IntegrationPatch(unittest.TestCase):
    def test_exact_context_and_reused_source(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            source = root / 'mobile/android/fenix/app/src/main/java'
            settings = source / 'org/mozilla/fenix/settings/SettingsFragment.kt'
            settings.parent.mkdir(parents=True)
            settings.write_text('fun onCreatePreferences() {\n'+module.ANCHOR+'}\n')
            (source / 'org/mozilla/fenix/FenixApplication.kt').write_text(module.APP_ANCHOR)
            (source / 'org/mozilla/fenix/HomeActivity.kt').write_text(module.SECURE_ANCHOR + '\n' + module.TRANSLATION_ANCHOR)
            banner = source / 'org/mozilla/fenix/browser/TranslationsBannerIntegration.kt'
            banner.parent.mkdir(parents=True)
            banner.write_text(module.BANNER_ANCHOR)
            module.patch(root)
            self.assertEqual(banner.read_text(), module.BANNER_INSERT)
            self.assertIn(module.APP_INSERT, (source / 'org/mozilla/fenix/FenixApplication.kt').read_text())
            self.assertIn(module.SECURE_INSERT, (source / 'org/mozilla/fenix/HomeActivity.kt').read_text())
            self.assertIn(module.TRANSLATION_INSERT, (source / 'org/mozilla/fenix/HomeActivity.kt').read_text())
            self.assertEqual(settings.read_text().count(module.INSERT), 1)
            for name in module.ORIGINAL:
                self.assertEqual((module.SHIVA / name).read_bytes(), (source / 'org/shiva/video' / name).read_bytes())
            with self.assertRaises(ValueError):
                module.patch(root)

    def test_context_mismatch_fails_before_copy(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            source = root / 'mobile/android/fenix/app/src/main/java'
            settings = source / 'org/mozilla/fenix/settings/SettingsFragment.kt'
            settings.parent.mkdir(parents=True)
            settings.write_text('changed upstream')
            with self.assertRaises(ValueError):
                module.patch(root)
            self.assertFalse((source / 'org/shiva/video').exists())


if __name__ == '__main__':
    unittest.main()
