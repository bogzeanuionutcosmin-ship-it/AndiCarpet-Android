#!/usr/bin/env python3
"""Integrate SHIVA metadata, stable updater and legacy app-lock UI into pinned Fenix.

Internal compilation only. Does not change package identity, OAuth, cookies,
Web PKI, upstream web security, or enable production distribution.
"""
from pathlib import Path
import subprocess
import sys

REVISION = '33d569888c777e03a147c8318550602589eca55d'
LOCAL = Path(__file__).resolve().parent
SHIVA = LOCAL.parent.parent / 'app/src/main/java/org/shiva/video'
ORIGINAL = ('BrowserSession.java', 'BrowserAuthentication.java', 'BrowserStorage.java',
            'ReleasePolicy.java', 'Updater.java', 'AppLock.java')
INTEGRATION = ('LegacyBrowserImportPlan.java', 'LegacyBrowserImport.java', 'ShivaUpdaterBridge.java',
               'LockSession.java', 'ShivaAppProtection.java')
ANCHOR = '        setPreferencesFromResource(R.xml.preferences, rootKey)\n'
INSERT = '        org.mozilla.fenix.shiva.ShivaMigrationPreferences.install(this)\n'
APP_ANCHOR = '        super.onCreate()\n        initializeFenixProcess()\n'
APP_INSERT = '        super.onCreate()\n        org.shiva.video.ShivaAppProtection.install(this)\n        initializeFenixProcess()\n'
SECURE_ANCHOR = '        if (mode == BrowsingMode.Private && !components.settings.shouldSecureModeBeOverridden) {'
SECURE_INSERT = '        if (org.shiva.video.ShivaAppProtection.enabled(this) ||\n            (mode == BrowsingMode.Private && !components.settings.shouldSecureModeBeOverridden)) {'
TRANSLATION_ANCHOR = '        restorePendingSendToDevicesTab(savedInstanceState)\n'
TRANSLATION_INSERT = '        org.shiva.video.ShivaAutomaticTranslation.attach(this)\n'

BANNER_ANCHOR = "                if (it.pageTranslationStatus.isTranslated) {"
BANNER_INSERT = "                if (it.pageTranslationStatus.isTranslated &&\n                    org.shiva.video.ShivaAutomaticTranslation.showBanner(binding.root.context)\n                ) {"


def patch(root):
    app = root / 'mobile/android/fenix/app/src/main/java'
    settings = app / 'org/mozilla/fenix/settings/SettingsFragment.kt'
    original = settings.read_text()
    if original.count(ANCHOR) != 1 or INSERT in original:
        raise ValueError('Unexpected SettingsFragment context; inspect before porting')
    application = app / 'org/mozilla/fenix/FenixApplication.kt'
    home = app / 'org/mozilla/fenix/HomeActivity.kt'
    application_source, home_source = application.read_text(), home.read_text()
    banner = app / 'org/mozilla/fenix/browser/TranslationsBannerIntegration.kt'
    banner_source = banner.read_text()
    if banner_source.count(BANNER_ANCHOR) != 1 or BANNER_INSERT in banner_source:
        raise ValueError('Unexpected translation banner context')
    if (application_source.count(APP_ANCHOR) != 1 or home_source.count(SECURE_ANCHOR) != 1
            or home_source.count(TRANSLATION_ANCHOR) != 1):
        raise ValueError('Unexpected native application-lock context')
    copies = [(SHIVA / name, app / 'org/shiva/video' / name) for name in ORIGINAL]
    copies += [(LOCAL / name, app / 'org/shiva/video' / name) for name in INTEGRATION]
    copies += [(LOCAL / 'ShivaMigrationPreferences.kt', app / 'org/mozilla/fenix/shiva/ShivaMigrationPreferences.kt')]
    copies += [(LOCAL / 'ShivaAutomaticTranslation.kt', app / 'org/shiva/video/ShivaAutomaticTranslation.kt')]
    if any(dst.exists() for _, dst in copies):
        raise ValueError('SHIVA integration destinations already exist')
    # Validate all inputs before modifying the upstream source.
    contents = [(dst, src.read_bytes()) for src, dst in copies]
    for dst, content in contents:
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(content)
    settings.write_text(original.replace(ANCHOR, ANCHOR+INSERT, 1))
    application.write_text(application_source.replace(APP_ANCHOR, APP_INSERT, 1))
    home.write_text(home_source.replace(SECURE_ANCHOR, SECURE_INSERT, 1)
                    .replace(TRANSLATION_ANCHOR, TRANSLATION_ANCHOR + TRANSLATION_INSERT, 1))
    banner.write_text(banner_source.replace(BANNER_ANCHOR, BANNER_INSERT, 1))


if __name__ == '__main__':
    root = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True).strip() != REVISION:
        raise ValueError('Unexpected upstream source revision')
    patch(root)
    print('SHIVA native settings integration applied (metadata and app-lock gate, internal build).')
