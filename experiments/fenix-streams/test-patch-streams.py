import runpy
import subprocess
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
            maven = root / port['MAVEN_REPOSITORIES']
            maven.parent.mkdir(parents=True, exist_ok=True)
            maven.write_text(port['MAVEN_ANCHOR'] + port['MAVEN_URL'])
            (main/'AndroidManifest.xml').write_text(port['MANIFEST_ANCHOR'])
            (menu/'MenuDialogFragment.kt').write_text(port['DIALOG'])
            (menu/'compose/MainMenu.kt').write_text(port['MENU_PARAMETER'] + port['MENU_ANCHOR'])
            (fenix/'FenixApplication.kt').write_text(port['PORT_APP'])
            (fenix/'browser').mkdir()
            navigation_bar = fenix/'components/toolbar/BrowserNavigationBar.kt'
            navigation_bar.parent.mkdir(parents=True)
            navigation_bar.write_text(port['QUICK_NAV_ARGS']+'\n'+port['QUICK_NAV_CONTENT'])
            toolbar_heights = fenix/'ext/BaseBrowserFragment.kt'
            toolbar_heights.parent.mkdir()
            toolbar_heights.write_text(port['QUICK_HEIGHT'])
            (fenix/'browser/BrowserFragment.kt').write_text(
                port['IMAGE_CANDIDATE']+port['IMAGE_METHOD']+port['THUMBNAIL_FEATURE'])
            (fenix/'browser/BaseBrowserFragment.kt').write_text(port['CONTEXT_CALL']+'\n'+port['QUICK_BROWSER_ARGS'])
            (fenix/'HomeActivity.kt').write_text(port['TOUCH'])
            downloads = fenix/'downloads/listscreen'
            downloads.mkdir(parents=True)
            (downloads/'DownloadFragment.kt').write_text(port['DOWNLOADS_FRAGMENT'])
            (downloads/'DownloadsScreen.kt').write_text(port['DOWNLOADS_DOC']+'\n'+port['DOWNLOADS_SCREEN']+'\n'+port['DOWNLOADS_ACTION'])
            context_menu = root / port['CONTEXT_MENU']
            context_menu.parent.mkdir(parents=True)
            context_menu.write_text(port['CONTEXT_PARAM']+port['CONTEXT_SHOW'])
            thumbnails = root / port['THUMBNAILS']
            thumbnails.parent.mkdir(parents=True)
            thumbnails.write_text(port['THUMBNAIL_PARAMETER']+port['CAPTURE']+port['SAVED_THUMBNAIL'])
            mp3_source = port['REPO'] / 'app/src/main/java/org/shiva/video/Mp3Export.java'
            (target/'Mp3Export.java').write_text(mp3_source.read_text().replace('StreamDownloads.Job', 'ShivaExportQueue.Job'))
            port['patch'](root, include_engine=False)
            self.assertIn(port['QUICK_NAV_ARGS_NEW'], navigation_bar.read_text())
            self.assertIn(port['QUICK_NAV_CONTENT_NEW'], navigation_bar.read_text())
            self.assertIn(port['QUICK_HEIGHT_NEW'], toolbar_heights.read_text())
            self.assertIn(port['QUICK_BROWSER_ARGS_NEW'], (fenix/'browser/BaseBrowserFragment.kt').read_text())
            self.assertIn(port['DOWNLOADS_FRAGMENT_NEW'], (downloads/'DownloadFragment.kt').read_text())
            self.assertIn(port['DOWNLOADS_ACTION_NEW'], (downloads/'DownloadsScreen.kt').read_text())
            self.assertIn(port['DOWNLOADS_SCREEN_NEW'], (downloads/'DownloadsScreen.kt').read_text())
            quick = (target/'ShivaQuickActions.kt').read_text()
            self.assertIn('selected.id == tab.id', quick)
            self.assertIn('SHIVA_QUICK_BAR_HEIGHT_DP = 48', quick)
            self.assertIn('surface.luminance()', quick)
            self.assertIn('tint = if (enabled) tint', quick)
            self.assertIn('stateDescription = status', quick)
            self.assertNotIn('TextButton(', quick)
            self.assertIn('nav.navigate(R.id.action_global_downloadsFragment)', quick)
            self.assertIn('nav?.currentDestination?.id == R.id.browserFragment', quick)
            self.assertIn('selected.content.url == page', quick)
            self.assertIn('ShivaAppProtection.authorized(activity)', quick)
            self.assertIn('tab.content.private || tab.content.fullScreen', quick)
            self.assertIn('media && ShivaStreamTools.isPublicVideoPage(page)', quick)
            self.assertIn('detected.videos == 0 && detected.streams > 0', quick)
            self.assertIn('publicVideoPage || observedOnly || streamOnly -> warning', quick)
            self.assertIn('formate neconfirmate', quick)
            self.assertIn('if (publicVideoPage || streamOnly) {', quick)
            self.assertIn('ShivaStreamTools.open(activity, page, current)', quick)
            self.assertIn('ShivaMediaBridge.request(activity, page)', quick)
            self.assertIn('fun isPublicVideoPage(page: String): Boolean = YouTubeFormats.videoId(page) != null',
                          (target/'ShivaStreamTools.kt').read_text())
            for name in port['QUICK_ICONS']:
                self.assertTrue((main/f'res/drawable/shiva_quick_{name}.xml').exists())
            self.assertIn('content { includeGroup("io.github.junkfood02.youtubedl-android") }', maven.read_text())
            self.assertIn("central && System.getenv('SHIVA_USE_CENTRAL_MIRROR') == '1'", maven.read_text())
            parser = root / 'ParseJava.java'
            parser.write_text('''
import com.sun.source.util.JavacTask;
import java.nio.file.Path;
import java.util.Arrays;
import javax.tools.*;

class ParseJava {
    public static void main(String[] args) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, null, null)) {
            var input = files.getJavaFileObjectsFromPaths(Arrays.stream(args).map(Path::of).toList());
            ((JavacTask) compiler.getTask(null, files, diagnostics, null, null, input)).parse();
        }
        for (var diagnostic : diagnostics.getDiagnostics()) {
            if (diagnostic.getKind() == Diagnostic.Kind.ERROR) throw new AssertionError(diagnostic);
        }
    }
}
''')
            subprocess.run(['java', str(parser), *map(str, sorted(target.glob('*.java')))], check=True)
            panel = (target/'DownloadsPanel.java').read_text()
            self.assertEqual(panel.count('ShivaAppProtection.showLocalDialog(a,'), 2)
            self.assertIn('Toast.makeText(a,"Log copiat.",Toast.LENGTH_SHORT).show();', panel)
            self.assertIn('android:exported="false"', (main/'AndroidManifest.xml').read_text())
            self.assertIn('useCases.consumeHitResult(state.id)', context_menu.read_text())
            hold = (target/'ShivaImageHold.kt').read_text()
            self.assertIn('HOLD_MS = 2_000L', hold)
            self.assertIn('MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN', hold)
            self.assertIn('current.id != selected.id || current.content.url != url', thumbnails.read_text())
            self.assertIn('bitmap.recycle()', thumbnails.read_text())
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
