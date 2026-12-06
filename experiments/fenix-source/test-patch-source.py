import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('patch_source', Path(__file__).with_name('patch-source.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)

GRADLE = '''android {
 defaultConfig { applicationId "org.mozilla"; def deepLinkSchemeValue = "fenix-dev" }
 buildTypes { debug { applicationIdSuffix ".fenix.debug" } }
}
'''
MANIFEST = '''<application android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name" android:roundIcon="@mipmap/ic_launcher_round"/>'''


class Patch(unittest.TestCase):
    def test_isolated_identity_and_reject_repeat(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            app = root / 'mobile/android/fenix/app'
            (app / 'src/main').mkdir(parents=True)
            (app / 'build.gradle').write_text(GRADLE)
            manifest = app / 'src/main/AndroidManifest.xml'
            manifest.write_text(MANIFEST)
            icon = root / 'icon.xml'
            icon.write_text('<vector/>')
            module.patch(root, icon)
            self.assertIn('applicationId "org.shiva.video"', (app / 'build.gradle').read_text())
            self.assertIn('applicationIdSuffix ".browserprobe"', (app / 'build.gradle').read_text())
            self.assertIn('SHIVA Browser Lab', manifest.read_text())
            self.assertEqual((app / 'src/main/res/drawable/shiva_lab_icon.xml').read_bytes(), icon.read_bytes())
            with self.assertRaises(ValueError):
                module.patch(root, icon)

    def test_fail_closed_on_unexpected_source(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            app = root / 'mobile/android/fenix/app'
            (app / 'src/main').mkdir(parents=True)
            gradle = app / 'build.gradle'
            gradle.write_text(GRADLE.replace('org.mozilla', 'unexpected'))
            (app / 'src/main/AndroidManifest.xml').write_text(MANIFEST)
            with self.assertRaises(ValueError):
                module.patch(root, root / 'icon.xml')
            self.assertIn('unexpected', gradle.read_text())


if __name__ == '__main__':
    unittest.main()
