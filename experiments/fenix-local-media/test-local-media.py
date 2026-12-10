import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('local_media', Path(__file__).with_name('patch-local-media.py'))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

class LocalMediaPatchTest(unittest.TestCase):
    def fixture(self, root):
        app = root / 'mobile/android/fenix/app'
        main = app / 'src/main'
        fenix = main / 'java/org/mozilla/fenix'
        (fenix / 'components/menu/compose').mkdir(parents=True)
        (fenix / 'components/menu/compose/MainMenu.kt').write_text(m.MENU_PARAM + '\n' + m.MENU_ANCHOR)
        (fenix / 'components/menu/MenuDialogFragment.kt').write_text(m.DIALOG_ANCHOR)
        (app / 'build.gradle').write_text(m.GRADLE_ANCHOR)
        (main / 'AndroidManifest.xml').write_text(m.MANIFEST_ANCHOR)
        return app, main, fenix

    def test_patch_and_no_second_app(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            app, main, fenix = self.fixture(root)
            m.patch(root)
            self.assertIn('Galerie SHIVA', (fenix / 'components/menu/compose/MainMenu.kt').read_text())
            self.assertIn('!current.content.private', (fenix / 'components/menu/MenuDialogFragment.kt').read_text())
            manifest = (main / 'AndroidManifest.xml').read_text()
            self.assertEqual(manifest.count('android:exported="false"'), 2)
            self.assertNotIn('intent-filter', manifest)
            self.assertNotIn('uses-permission', manifest)
            self.assertIn('media3-exoplayer:1.5.1', (app / 'build.gradle').read_text())
            for name in m.JAVAS:
                self.assertTrue((main / 'java/org/shiva/video' / (name + '.java')).is_file())
            with self.assertRaises(ValueError):
                m.patch(root)

    def test_failed_anchor_writes_nothing(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            app, main, fenix = self.fixture(root)
            (app / 'build.gradle').write_text('changed')
            with self.assertRaises(ValueError):
                m.patch(root)
            self.assertEqual((fenix / 'components/menu/compose/MainMenu.kt').read_text(), m.MENU_PARAM+'\n'+m.MENU_ANCHOR)
            self.assertFalse((main / 'java/org/shiva/video').exists())

    def test_preserve_local_existing_catalog_and_no_transfer_queue(self):
        source = (m.REPO / 'app/src/main/java/org/shiva/video/MediaLibrary.java').read_text()
        result = m.java_source('MediaLibrary', source)
        self.assertIn('getSharedPreferences("media_library",0)', result)
        self.assertIn('getSharedPreferences("stream_downloads", 0)', result)
        self.assertIn('"Finalizat".equals(item.optString("state"))', result)
        self.assertIn('accessible(uri)', result)
        self.assertNotIn('StreamDownloads', result)
        self.assertIn('e.favorite', result)
        self.assertIn('e.category', result)

    def test_player_keeps_playback_without_unimplemented_buttons(self):
        source = (m.REPO / 'app/src/main/java/org/shiva/video/LocalPlayerActivity.java').read_text()
        result = m.java_source('LocalPlayerActivity', source)
        self.assertIn('ExoPlayer.Builder', result)
        self.assertIn('R.layout.shiva_local_player', result)
        self.assertIn('this::capture', result)
        self.assertIn('this::pip', result)
        self.assertNotIn('this::edit', result)
        self.assertNotIn('this::audio', result)
        self.assertNotIn('enqueueExport', result)
        self.assertIn('if(!ShivaLocalMediaBridge.eligible(this)){finish();return;}', result)
        self.assertLess(result.index('void onShivaUnlocked()'), result.index('new ExoPlayer.Builder'))
        self.assertIn('onShivaLocked(){if(player!=null)player.pause();}', result)
        self.assertLess(result.index('ShivaAppProtection.protects(this)'), result.index('enterPictureInPictureMode('))

    def test_protected_gallery_uses_one_activity_gate_before_reading_media(self):
        gate = (m.LOCAL / 'ShivaLocalMediaBridge.java').read_text()
        self.assertIn('Build.VERSION.SDK_INT >= 29', gate)
        self.assertIn('ShivaAppProtection.authorized((Activity) context)', gate)
        source = (m.REPO / 'app/src/main/java/org/shiva/video/GalleryActivity.java').read_text()
        result = m.java_source('GalleryActivity', source)
        self.assertIn('implements ShivaAppProtection.LocalMediaScreen', result)
        self.assertIn('onShivaUnlocked(){refresh();}', result)
        self.assertIn('if(loading||closed||!ShivaAppProtection.authorized(this))return;', result)
        self.assertEqual(result.count('ShivaAppProtection.showLocalDialog('), 2)
        self.assertNotIn('AppLock.authenticate(', result)

if __name__ == '__main__':
    unittest.main()
