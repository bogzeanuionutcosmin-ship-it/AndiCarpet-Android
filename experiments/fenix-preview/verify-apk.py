#!/usr/bin/env python3
"""Fail closed if a preview APK isn't the expected isolated non-debug browser."""
from pathlib import Path
import re
import sys
import zipfile

PACKAGE = 'org.shiva.video.browserpreview'
FORBIDDEN = ('android.permission.REQUEST_INSTALL_PACKAGES', 'android.permission.REQUEST_DELETE_PACKAGES', 'android.permission.QUERY_ALL_PACKAGES')


def verify_metadata(badging, xml, abi, zip_names):
    if f"package: name='{PACKAGE}'" not in badging:
        raise ValueError('Wrong application identity')
    if "application-debuggable" in badging:
        raise ValueError('Debuggable APK is not permitted')
    for line in xml.splitlines():
        if 'android:debuggable(' in line or 'android:shell(' in line:
            if not re.search(r'0x0\s*$', line.strip()):
                raise ValueError('Debugging/profiling is enabled')
        if 'android:sharedUserId(' in line or 'android:sharedUserMaxSdkVersion(' in line:
            raise ValueError('Shared Android UID is prohibited')
        if 'android:allowBackup(' in line:
            if not re.search(r'0x0\s*$', line.strip()):
                raise ValueError('Browser profile backup is enabled')
    if not any('android:allowBackup(' in line for line in xml.splitlines()):
        raise ValueError('Missing explicit no-backup configuration')
    for permission in FORBIDDEN:
        if permission in badging or permission in xml:
            raise ValueError('Unexpected permission: ' + permission)
    if f'lib/{abi}/libxul.so' not in zip_names:
        raise ValueError('Missing native Gecko engine for requested ABI')
    if f'lib/{abi}/libshiva_mp3.so' not in zip_names or 'assets/SHINE_LICENSE.txt' not in zip_names:
        raise ValueError('Missing native SHIVA MP3 encoder or license')
    if "application-label:'SHIVA Browser Preview'" not in badging:
        raise ValueError('Wrong launcher identity')


def main():
    apk, badging, xml, abi = sys.argv[1:]
    with zipfile.ZipFile(apk) as archive:
        verify_metadata(Path(badging).read_text(), Path(xml).read_text(), abi, archive.namelist())
    print('PASS: isolated non-debug application, no shared UID, no backup/package-management permissions, native ABI:', abi)


if __name__ == '__main__':
    main()
