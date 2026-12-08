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
        sender = root / m.SENDER
        sender.parent.mkdir(parents=True)
        sender.write_text(m.SENDER_IMPORT_OLD + '\n' + m.SENDER_OLD + '\n')
        service = root / m.SERVICE
        service.write_text(m.SERVICE_START_OLD + '\n' + m.SERVICE_METHOD_OLD + '\n' +
                           m.SERVICE_ACTION_OLD + '\n' +
                           'val currentDownloadJobState = downloadJobs[downloadId] ?: return\n')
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

    def test_explicit_retry_starts_service_and_only_ordinary_failed_downloads(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.fixture(root)
            m.patch(root)
            sender = (root / m.SENDER).read_text()
            service = (root / m.SERVICE).read_text()
            self.assertIn('if (action == AbstractFetchDownloadService.ACTION_TRY_AGAIN)', sender)
            self.assertIn('download.status == FAILED && !download.private', sender)
            self.assertIn('Intent(context, DownloadService::class.java)', sender)
            self.assertIn('putExtra(EXTRA_DOWNLOAD_ID, downloadId)', sender)
            self.assertIn('context.startService(retryIntent)', sender)
            self.assertIn('if (intent?.action == ACTION_SHIVA_RETRY_HTTP)', service)
            self.assertIn('failed.status == FAILED && !failed.private', service)
            for scheme in ('http://', 'https://'):
                self.assertIn(f'download.url.startsWith("{scheme}", ignoreCase = true)', sender)
                self.assertIn(f'failed.url.startsWith("{scheme}", ignoreCase = true)', service)
            self.assertIn('return START_NOT_STICKY', service)
            self.assertIn('getDownloadJobStatus(existing) != FAILED || existing.job?.isActive == true', service)
            self.assertIn('Intent(ACTION_TRY_AGAIN).putExtra(INTENT_EXTRA_DOWNLOAD_ID, download.id)', service)
            self.assertIn('currentBytesCopied = 0,', service)
            self.assertIn('response = null,', service)
            self.assertIn('etag = null,', service)
            self.assertIn('status = DOWNLOADING,', service)

    def test_changed_service_anchor_rejects_all_writes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.fixture(root)
            service = root / m.SERVICE
            service.write_text(service.read_text().replace(m.SERVICE_ACTION_OLD, 'unexpected action'))
            before = {p: p.read_text() for p in (root / m.TARGET, root / m.SENDER, service)}
            with self.assertRaises(ValueError):
                m.patch(root)
            for p, original in before.items():
                self.assertEqual(original, p.read_text())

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
