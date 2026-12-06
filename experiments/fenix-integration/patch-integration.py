#!/usr/bin/env python3
"""Integrate original SHIVA metadata and stable updater into pinned Fenix settings.

Internal compilation only. Does not change package identity, OAuth, cookies,
Web PKI, browser security, or enable production distribution.
"""
from pathlib import Path
import subprocess
import sys

REVISION = '33d569888c777e03a147c8318550602589eca55d'
LOCAL = Path(__file__).resolve().parent
SHIVA = LOCAL.parent.parent / 'app/src/main/java/org/shiva/video'
ORIGINAL = ('BrowserSession.java', 'BrowserAuthentication.java', 'BrowserStorage.java',
            'ReleasePolicy.java', 'Updater.java')
INTEGRATION = ('LegacyBrowserImportPlan.java', 'LegacyBrowserImport.java', 'ShivaUpdaterBridge.java')
ANCHOR = '        setPreferencesFromResource(R.xml.preferences, rootKey)\n'
INSERT = '        org.mozilla.fenix.shiva.ShivaMigrationPreferences.install(this)\n'


def patch(root):
    app = root / 'mobile/android/fenix/app/src/main/java'
    settings = app / 'org/mozilla/fenix/settings/SettingsFragment.kt'
    original = settings.read_text()
    if original.count(ANCHOR) != 1 or INSERT in original:
        raise ValueError('Unexpected SettingsFragment context; inspect before porting')
    copies = [(SHIVA / name, app / 'org/shiva/video' / name) for name in ORIGINAL]
    copies += [(LOCAL / name, app / 'org/shiva/video' / name) for name in INTEGRATION]
    copies += [(LOCAL / 'ShivaMigrationPreferences.kt', app / 'org/mozilla/fenix/shiva/ShivaMigrationPreferences.kt')]
    if any(dst.exists() for _, dst in copies):
        raise ValueError('SHIVA integration destinations already exist')
    # Validate all inputs before modifying the upstream source.
    contents = [(dst, src.read_bytes()) for src, dst in copies]
    for dst, content in contents:
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(content)
    settings.write_text(original.replace(ANCHOR, ANCHOR+INSERT, 1))


if __name__ == '__main__':
    root = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True).strip() != REVISION:
        raise ValueError('Unexpected upstream source revision')
    patch(root)
    print('SHIVA native settings integration applied (metadata only, internal build).')
