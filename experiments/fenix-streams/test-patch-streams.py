import runpy
import tempfile
import unittest
from pathlib import Path

port = runpy.run_path(str(Path(__file__).with_name('patch-streams.py')))


class Streams(unittest.TestCase):
    def test_existing_queue_uses_gecko_adapter_and_shared_encoder(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            app = root / 'mobile/android/fenix/app'
            main = app / 'src/main'
            java = main / 'java'
            fenix = java / 'org/mozilla/fenix'
            target = java / port['SHIVA']
            menu = fenix / 'components/menu'
            (menu / 'compose').mkdir(parents=True)
            target.mkdir(parents=True)
            (app/'build.gradle').write_text(port['GRADLE_ANCHOR'])
            (main/'AndroidManifest.xml').write_text(port['MANIFEST_ANCHOR'])
            (menu/'MenuDialogFragment.kt').write_text(port['DIALOG'])
            (menu/'compose/MainMenu.kt').write_text(port['MENU_PARAMETER'] + port['MENU_ANCHOR'])
            (fenix/'FenixApplication.kt').write_text(port['PORT_APP'])
            (fenix/'browser').mkdir()
            (fenix/'browser/BrowserFragment.kt').write_text(port['IMAGE_CANDIDATE']+port['IMAGE_METHOD'])
            mp3_source = port['REPO'] / 'app/src/main/java/org/shiva/video/Mp3Export.java'
            (target/'Mp3Export.java').write_text(mp3_source.read_text().replace('StreamDownloads.Job', 'ShivaExportQueue.Job'))
            port['patch'](root, include_engine=False)
            self.assertIn('android:exported="false"', (main/'AndroidManifest.xml').read_text())
            for name in ('DirectTransfer', 'StreamNetwork', 'MediaPreview'):
                data = (target/f'{name}.java').read_text()
                self.assertIn('ShivaGecko', data)
                self.assertNotIn('CookieManager', data)
            queue = (target/'StreamDownloads.java').read_text()
            self.assertIn('new ArrayBlockingQueue<>(8)', queue)
            self.assertIn('RetrySourceVault.seal', queue)
            self.assertIn('void runYouTube', queue)
            self.assertNotIn('VideoExport.convert', queue)
            mp3 = (target/'Mp3Export.java').read_text()
            self.assertIn('ShivaExportQueue.Job', mp3)
            self.assertIn('StreamDownloads.Job', mp3)
            self.assertEqual(mp3.count('native byte[] encode('), 1)


if __name__ == '__main__':
    unittest.main()
