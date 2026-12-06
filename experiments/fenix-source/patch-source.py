#!/usr/bin/env python3
"""Give an upstream Fenix source build an isolated SHIVA lab application identity.
No user-agent, cookies, OAuth, TLS, browser security, or authentication code changes.
This patch is for disposable emulator testing only, not for distribution.
"""
from pathlib import Path
import subprocess
import sys

UPSTREAM_REVISION = '9c70d5d48c866afc2e581d6b7ff6de98a1371d99'
PACKAGE = 'org.shiva.video.browserprobe'


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f'Upstream patch context mismatch: {old}')
    return text.replace(old, new, 1)


def patch(root, icon):
    app = root / 'mobile/android/fenix/app'
    gradle = app / 'build.gradle'
    manifest = app / 'src/main/AndroidManifest.xml'
    destination = app / 'src/main/res/drawable/shiva_lab_icon.xml'
    if destination.exists():
        raise ValueError('Lab identity already applied')
    # All build variants remain upstream except for identity changes; only debug is built.
    source = gradle.read_text()
    source = replace_once(source, 'applicationId "org.mozilla"', 'applicationId "org.shiva.video"')
    source = replace_once(source, 'applicationIdSuffix ".fenix.debug"', 'applicationIdSuffix ".browserprobe"')
    source = replace_once(source, 'def deepLinkSchemeValue = "fenix-dev"', 'def deepLinkSchemeValue = "shiva-browser-lab"')
    xml = manifest.read_text()
    xml = replace_once(xml, 'android:icon="@mipmap/ic_launcher"\n        android:label="@string/app_name"', 'android:icon="@mipmap/ic_launcher"\n        android:label="SHIVA Browser Lab"')
    xml = replace_once(xml, 'android:icon="@mipmap/ic_launcher"', 'android:icon="@drawable/shiva_lab_icon"')
    xml = replace_once(xml, 'android:roundIcon="@mipmap/ic_launcher_round"', 'android:roundIcon="@drawable/shiva_lab_icon"')
    icon_bytes = icon.read_bytes()
    gradle.write_text(source)
    manifest.write_text(xml)
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(icon_bytes)


def main():
    root = Path(sys.argv[1]).resolve()
    icon = Path(sys.argv[2]).resolve()
    revision = subprocess.check_output(['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True).strip()
    if revision != UPSTREAM_REVISION:
        raise ValueError('Unexpected upstream source revision; review patch before using a new release')
    if subprocess.check_output(['git', '-C', str(root), 'status', '--porcelain'], text=True).strip():
        raise ValueError('Upstream source checkout must be clean')
    patch(root, icon)
    print(f'Isolated debug browser application ID: {PACKAGE}')


if __name__ == '__main__':
    main()
