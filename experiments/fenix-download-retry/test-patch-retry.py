import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('retry', Path(__file__).with_name('patch-retry.py'))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

class NativeRetryPatchTest(unittest.TestCase):
    def fixture(self, root):
        file = root / m.TARGET
        file.parent.mkdir(parents=True)
        file.write_text(m.OLD + '\n' +
            '            } else if (!store.state.downloads.containsKey(download.id) && !download.private) {\n' +
            '        if (download.status !in arrayOf(COMPLETED, CANCELLED, FAILED)) {\n')
        return file

    def test_only_failed_network_sources_survive_missing_partial_file(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            file = self.fixture(root)
            m.patch(root)
            result = file.read_text()
            self.assertIn('download.status == FAILED && !download.private', result)
            self.assertIn('download.url.startsWith("https://", ignoreCase = true)', result)
            self.assertIn('download.url.startsWith("http://", ignoreCase = true)', result)
            self.assertIn('&& !keepFailedSource', result)
            self.assertIn('download.status !in arrayOf(COMPLETED, CANCELLED, FAILED)', result)
            self.assertIn('&& !download.private)', result)
            with self.assertRaises(ValueError):
                m.patch(root)

    def test_missing_private_guard_fails_without_writing(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            file = self.fixture(root)
            source = file.read_text().replace('&& !download.private)', ')')
            file.write_text(source)
            with self.assertRaises(ValueError):
                m.patch(root)
            self.assertEqual(source, file.read_text())

if __name__ == '__main__':
    unittest.main()
