#!/usr/bin/env python3
"""Synthetic byte-level fixtures; no real APKs or signing material."""
from io import BytesIO
from pathlib import Path
import importlib.util
import struct
import unittest
import warnings
import zipfile

spec = importlib.util.spec_from_file_location('universal', Path(__file__).with_name('verify-fenix-universal.py'))
universal = importlib.util.module_from_spec(spec)
spec.loader.exec_module(universal)


def header(abi):
    elf_class, machine = universal.EXPECTED[abi]
    size = 52 if elf_class == 1 else 64
    data = bytearray(size)
    data[:7] = b'\x7fELF' + bytes((elf_class, 1, 1))
    struct.pack_into('<HHI', data, 16, 3, machine, 1)
    struct.pack_into('<H', data, 40 if elf_class == 1 else 52, size)
    return bytes(data)


def archive(files):
    stream = BytesIO()
    with zipfile.ZipFile(stream, 'w') as result:
        for name, value in files:
            result.writestr(name, value)
    return zipfile.ZipFile(stream)


class UniversalTests(unittest.TestCase):
    def setUp(self):
        self.baseline = [(f'lib/{abi}/liblegacy.so', b'legacy') for abi in universal.EXPECTED]
        self.full = [(f'lib/{abi}/{library}', header(abi)) for abi in universal.EXPECTED for library in universal.LIBRARIES]

    def verify(self, files, baseline=None):
        with archive(self.baseline if baseline is None else baseline) as old, archive(files) as new:
            return universal.verify_architectures(old, new)

    def test_complete_real_header_matrix(self):
        self.assertEqual(self.verify(self.full), sorted(universal.EXPECTED))

    def test_arm64_only_is_not_stable_compatible(self):
        with self.assertRaisesRegex(ValueError, 'drops existing ABIs'):
            self.verify([(name, data) for name, data in self.full if '/arm64-v8a/' in name])

    def test_other_native_library_does_not_replace_gecko(self):
        files = [(name, data) for name, data in self.full if name != 'lib/x86/libxul.so']
        with self.assertRaisesRegex(ValueError, 'Missing real native component: lib/x86/libxul.so'):
            self.verify(files)

    def test_wrong_machine_cannot_be_renamed_to_another_abi(self):
        files = [(name, header('armeabi-v7a') if name == 'lib/x86/libxul.so' else data) for name, data in self.full]
        with self.assertRaisesRegex(ValueError, 'wrong ELF shared-library type, architecture or version'):
            self.verify(files)

    def test_truncated_elf_is_rejected(self):
        files = [(name, data[:20] if name == 'lib/arm64-v8a/libxul.so' else data) for name, data in self.full]
        with self.assertRaisesRegex(ValueError, 'missing complete ELF header'):
            self.verify(files)

    def test_duplicate_zip_paths_are_rejected(self):
        with warnings.catch_warnings():
            warnings.simplefilter('ignore', UserWarning)
            with self.assertRaisesRegex(ValueError, 'duplicate ZIP entries'):
                self.verify(self.full + [self.full[0]])

    def test_changed_baseline_requires_review(self):
        with self.assertRaisesRegex(ValueError, 'Stable ABI baseline changed'):
            self.verify(self.full, self.baseline[:-1])

    def test_unexpected_architecture_requires_review(self):
        with self.assertRaisesRegex(ValueError, 'Unexpected native architectures'):
            self.verify(self.full + [('lib/mips/libxul.so', b'extra')])

    def test_existing_metadata_checker_remains_required(self):
        check = universal.load_metadata_verifier()
        with self.assertRaisesRegex(ValueError, 'Wrong application identity'):
            check('', '', 'x86', [], 1079)
        with self.assertRaisesRegex(ValueError, 'Missing native Gecko'):
            check("package: name='org.shiva.video' versionCode='1079' \nsdkVersion:'29'",
                  'android:allowBackup(0x01010280)=(type 0x12)0x0',
                  'x86', [], 1079)


if __name__ == '__main__':
    unittest.main()
