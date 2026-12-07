import importlib.util
from pathlib import Path
import tempfile
import unittest

spec=importlib.util.spec_from_file_location('export_patch',Path(__file__).with_name('patch-export.py'))
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)

class ExportPatchTest(unittest.TestCase):
    def fixture(self,root):
        app=root/'mobile/android/fenix/app'
        main=app/'src/main';java=main/'java/org/shiva/video';java.mkdir(parents=True)
        for name in ('GalleryActivity','LocalPlayerActivity','MediaLibrary'):
            orig=m.REPO/'app/src/main/java/org/shiva/video'/(name+'.java')
            (java/(name+'.java')).write_text(m.gallery.java_source(name,orig.read_text()))
        (app/'build.gradle').write_text(m.GRADLE_ANCHOR)
        (main/'AndroidManifest.xml').write_text(m.PERMISSION+'\n'+m.MANIFEST_ANCHOR)
        return app,main,java
    def test_existing_edit_mp3_controls_and_same_package_service(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);app,main,java=self.fixture(root);m.patch(root)
            player=(java/'LocalPlayerActivity.java').read_text()
            self.assertIn('this::edit',player);self.assertIn('this::audio',player)
            self.assertIn('ShivaExportQueue.get(this).enqueue',player)
            self.assertNotIn('StreamDownloads',player)
            self.assertIn('ShivaExportQueue.Job',(java/'VideoExport.java').read_text())
            self.assertIn('ShivaExportQueue.Job',(java/'Mp3Export.java').read_text())
            manifest=(main/'AndroidManifest.xml').read_text()
            self.assertEqual(manifest.count('android:exported="false"'),2)
            self.assertNotIn('intent-filter',manifest);self.assertNotIn('MANAGE_EXTERNAL_STORAGE',manifest)
            self.assertIn('media3-transformer:1.5.1',(app/'build.gradle').read_text())
            with self.assertRaises(ValueError):m.patch(root)
    def test_native_downloads_are_scoped_to_own_completed_media(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);_,_,java=self.fixture(root);m.patch(root)
            library=(java/'MediaLibrary.java').read_text()
            for token in ('ShivaNativeDownloads.completed(c)','accessible(uri.toString())'):
                self.assertIn(token,library)
            bridge=(root/'mobile/android/fenix/app/src/main/java/org/mozilla/fenix/shiva/ShivaNativeDownloads.kt').read_text()
            for token in ('item.private', 'DownloadState.Status.COMPLETED','findDownloadFileUri','uri.scheme != "content"'):
                self.assertIn(token,bridge)
            self.assertNotIn('item.url',bridge)
            self.assertIn('getSharedPreferences("stream_downloads", 0)',library)
            self.assertNotIn('MANAGE_EXTERNAL_STORAGE',library)
            gallery=(java/'GalleryActivity.java').read_text()
            self.assertIn('MediaDestination.accept(this,data)',gallery)
            self.assertIn('ShivaExportActivity.open(this)',gallery)
    def test_unexpected_anchor_does_not_modify_sources(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);app,main,java=self.fixture(root)
            player=(java/'LocalPlayerActivity.java').read_text()
            (app/'build.gradle').write_text("different")
            with self.assertRaises(ValueError):m.patch(root)
            self.assertEqual((java/'LocalPlayerActivity.java').read_text(),player)
            self.assertFalse((java/'ShivaExportQueue.java').exists())
    def test_local_queue_cancellation_and_no_original_deletion(self):
        queue=(m.LOCAL/'ShivaExportQueue.java').read_text()
        self.assertIn('"content".equals(uri.getScheme())',queue)
        self.assertIn('executor.getQueue().remainingCapacity()',queue)
        self.assertIn('ShivaLocalMediaBridge.eligible(context)',queue)
        self.assertIn('if(published!=null&&!committed)',queue)
        self.assertIn('delete(published,null,null)',queue)
        self.assertNotIn('delete(source',queue)
        self.assertNotIn('CookieManager',queue)

if __name__=='__main__':unittest.main()
