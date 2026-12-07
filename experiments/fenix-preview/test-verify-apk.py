import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('verify_apk', Path(__file__).with_name('verify-apk.py'))
module = importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
BADGING = "package: name='org.shiva.video.browserpreview' versionCode='1'\napplication-label:'SHIVA Browser Preview'"
XML = 'A: android:allowBackup(0x01010280)=(type 0x12)0x0\nA: android:debuggable(0x0101000f)=(type 0x12)0x0\nA: android:shell(0x01010594)=(type 0x12)0x0'
LIBS = ['lib/arm64-v8a/libxul.so','lib/arm64-v8a/libshiva_mp3.so','assets/SHINE_LICENSE.txt']


class APK(unittest.TestCase):
    def test_isolated_preview(self):
        module.verify_metadata(BADGING, XML, 'arm64-v8a', LIBS)

    def test_reject_missing_mp3_and_license(self):
        for missing in ('lib/arm64-v8a/libshiva_mp3.so','assets/SHINE_LICENSE.txt'):
            with self.assertRaises(ValueError):
                module.verify_metadata(BADGING,XML,'arm64-v8a',[name for name in LIBS if name != missing])

    def test_reject_manifest_regression(self):
        for bad, xml, abi in [
            (BADGING.replace('browserpreview', 'video'), XML, 'arm64-v8a'),
            (BADGING + '\napplication-debuggable', XML, 'arm64-v8a'),
            (BADGING, XML + '\nA: android:sharedUserId(0x0101000b)="other"', 'arm64-v8a'),
            (BADGING, XML.replace(')0x0',')0xffffffff',1), 'arm64-v8a'),
            (BADGING + '\nuses-permission: name=\'android.permission.REQUEST_INSTALL_PACKAGES\'', XML, 'arm64-v8a'),
            (BADGING, XML, 'x86_64'),
        ]:
            with self.assertRaises(ValueError):
                module.verify_metadata(bad, xml, abi, LIBS)


if __name__ == '__main__':
    unittest.main()
