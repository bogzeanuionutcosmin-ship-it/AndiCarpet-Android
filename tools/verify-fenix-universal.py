#!/usr/bin/env python3
"""Check that a full native candidate really contains Gecko and SHIVA for every legacy ABI.
This supplements, never replaces, the stable certificate/version/digest verifier.
No signing, release mutation, network access or APK modification.
"""
from pathlib import Path
import argparse
import importlib.util
import re
import struct
import zipfile

# ELF class, e_machine. The existing stable feed supports these four ABIs.
EXPECTED = {
    'arm64-v8a': (2, 183),
    'armeabi-v7a': (1, 40),
    'x86_64': (2, 62),
    'x86': (1, 3),
}
LIBRARIES = ('libxul.so', 'libshiva_mp3.so')
NATIVE = re.compile(r'^lib/([^/]+)/[^/]+\.so$')
ROOT = Path(__file__).resolve().parents[1]


def native_abis(names):
    return {match.group(1) for name in names if (match := NATIVE.fullmatch(name))}


def check_elf(archive, name, abi):
    with archive.open(name) as stream:
        header = stream.read(64)
    expected_class, expected_machine = EXPECTED[abi]
    size = 52 if expected_class == 1 else 64
    if len(header) < size or header[:4] != b'\x7fELF':
        raise ValueError(f'{name}: missing complete ELF header')
    if header[4] != expected_class or header[5:7] != b'\x01\x01':
        raise ValueError(f'{name}: wrong ELF class, byte order or identifier version')
    kind, machine, version = struct.unpack_from('<HHI', header, 16)
    if kind != 3 or machine != expected_machine or version != 1:
        raise ValueError(f'{name}: wrong ELF shared-library type, architecture or version')
    header_size = struct.unpack_from('<H', header, 40 if expected_class == 1 else 52)[0]
    if header_size != size:
        raise ValueError(f'{name}: wrong ELF header size')


def verify_architectures(previous, candidate):
    old_names = previous.namelist()
    names = candidate.namelist()
    if len(names) != len(set(names)) or len(old_names) != len(set(old_names)):
        raise ValueError('APK has duplicate ZIP entries')
    baseline = native_abis(old_names)
    if baseline != set(EXPECTED):
        raise ValueError('Stable ABI baseline changed: review required')
    available = native_abis(names)
    missing = baseline - available
    if missing:
        raise ValueError('Native candidate drops existing ABIs: ' + ', '.join(sorted(missing)))
    if available != baseline:
        raise ValueError('Unexpected native architectures: review required')
    for abi in sorted(baseline):
        for library in LIBRARIES:
            name = f'lib/{abi}/{library}'
            if name not in names:
                raise ValueError(f'Missing real native component: {name}')
            check_elf(candidate, name, abi)
    return sorted(baseline)


def load_metadata_verifier():
    location = ROOT / 'experiments/fenix-preview/verify-apk.py'
    spec = importlib.util.spec_from_file_location('fenix_apk_metadata', location)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.verify_metadata


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('previous', type=Path)
    parser.add_argument('candidate', type=Path)
    parser.add_argument('badging', type=Path)
    parser.add_argument('manifest', type=Path)
    parser.add_argument('version', type=int)
    args = parser.parse_args()
    if not 1078 < args.version < 1_000_000_000:
        raise ValueError('Candidate must upgrade existing 1078 phone installations')
    verify_metadata = load_metadata_verifier()
    with zipfile.ZipFile(args.previous) as previous, zipfile.ZipFile(args.candidate) as candidate:
        abis = verify_architectures(previous, candidate)
        badging, manifest = args.badging.read_text(), args.manifest.read_text()
        for abi in abis:
            verify_metadata(badging, manifest, abi, candidate.namelist(), args.version)
        if candidate.testzip() is not None:
            raise ValueError('Candidate APK ZIP integrity check failed')
    print('PASS: native stable metadata and real ELF headers for all existing ABIs: ' + ', '.join(abis))
    print('This check is not a signature, runtime, provenance or publication approval.')


if __name__ == '__main__':
    main()
