import runpy
import tempfile
import unittest
from pathlib import Path

patch = runpy.run_path(str(Path(__file__).with_name('patch-image-search.py')))


class ImageSearchPatch(unittest.TestCase):
    def fixture(self, root):
        app = root / 'mobile/android/fenix/app/src/main'
        menu = app / 'java/org/mozilla/fenix/components/menu'
        (menu / 'compose').mkdir(parents=True)
        (menu / 'compose/MainMenu.kt').write_text(patch['MENU_PARAM'] + patch['MENU_ANCHOR'])
        (menu / 'MenuDialogFragment.kt').write_text(patch['DIALOG_ANCHOR'])
        browser = app / 'java/org/mozilla/fenix/browser/BrowserFragment.kt'
        browser.parent.mkdir()
        browser.write_text(patch['BROWSER_CANDIDATE'] + patch['BROWSER_METHOD'])
        (app / 'AndroidManifest.xml').write_text(patch['MANIFEST_ANCHOR'])
        return app, menu

    def test_existing_source_and_private_entry_point(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            app, menu = self.fixture(root)
            patch['patch'](root)
            self.assertIn('Caută imagini SHIVA', (menu / 'compose/MainMenu.kt').read_text())
            self.assertIn('!current.content.private', (menu / 'MenuDialogFragment.kt').read_text())
            self.assertIn('android:exported="false"', (app / 'AndroidManifest.xml').read_text())
            panel = (app / 'java/org/shiva/video/ReverseSearchPanel.java').read_text()
            self.assertIn('import org.mozilla.fenix.R;', panel)
            self.assertIn('if(visible&&offerSearch)requestSearch();', panel)
            self.assertIn('prepareImage(()->SearchImage.prepare(a.getApplicationContext(),source),false);', panel)
            browser = (app / 'java/org/mozilla/fenix/browser/BrowserFragment.kt').read_text()
            self.assertIn('!tab.content.private', browser)
            self.assertIn('Caută imaginea în SHIVA', browser)
            for icon in patch['ICONS']:
                self.assertIn(f'R.drawable.shiva_search_{icon}', panel)
                self.assertTrue((app / f'res/drawable/shiva_search_{icon}.xml').is_file())
            with self.assertRaises(ValueError):
                patch['patch'](root)

    def test_anchor_failure_writes_no_activity(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            app, menu = self.fixture(root)
            (menu / 'MenuDialogFragment.kt').write_text('unexpected upstream')
            with self.assertRaises(ValueError):
                patch['patch'](root)
            self.assertFalse((app / 'java/org/shiva/video/ShivaImageSearchActivity.java').exists())


if __name__ == '__main__':
    unittest.main()
