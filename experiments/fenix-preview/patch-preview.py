#!/usr/bin/env python3
"""SHIVA release identity/privacy patch for the preview and signed upgrade test.
No OAuth, cookie, user-agent, TLS, credential storage, or browser security changes.
"""
from pathlib import Path
import argparse
import re
import subprocess
import xml.etree.ElementTree as ET

REVISION = '33d569888c777e03a147c8318550602589eca55d'
PACKAGE = 'org.shiva.video.browserpreview'
LABEL = 'SHIVA Browser Preview'


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f'Unexpected upstream context: {old}')
    return text.replace(old, new, 1)


def patch(root, icon, upgrade_version=None):
    app = root / 'mobile/android/fenix/app'
    gradle = app / 'build.gradle'
    main_manifest = app / 'src/main/AndroidManifest.xml'
    release_manifest = app / 'src/release/AndroidManifest.xml'
    release_strings = app / 'src/release/res/values/static_strings.xml'
    settings = app / 'src/main/java/org/mozilla/fenix/utils/Settings.kt'
    destination = app / 'src/main/res/drawable/shiva_preview_icon.xml'
    if destination.exists():
        raise ValueError('Preview identity already applied')
    source = gradle.read_text()
    source = replace_once(source, 'applicationId "org.mozilla"', 'applicationId "org.shiva.video"')
    suffix = '.browserpreview' if upgrade_version is None else ''
    deep_link = 'shiva-browser-preview' if upgrade_version is None else 'shiva'
    label = LABEL if upgrade_version is None else 'SHIVA Video Downloader'
    source = replace_once(source, 'applicationIdSuffix ".firefox"', f'applicationIdSuffix "{suffix}"\n            debuggable false')
    source = replace_once(source, 'def deepLinkSchemeValue = "fenix"', f'def deepLinkSchemeValue = "{deep_link}"')
    if upgrade_version is not None:
        if not 1043 < upgrade_version < 1_000_000_000:
            raise ValueError('SHIVA Android version must be higher than 1043')
        source = replace_once(source, 'minSdk config.minSdkVersion', 'minSdk 29')
        source = replace_once(
            source, 'def versionCodeOverride = Config.generateFennecVersionCode(abi)',
            f'def versionCodeOverride = {upgrade_version}',
        )
        version_output = 'output.versionName.set(versionName)\n                output.versionCode.set(versionCodeOverride)'
        source = replace_once(source, version_output,
                              version_output.replace('set(versionName)', f'set("0.5.{upgrade_version - 1000}")'))
    source = replace_once(source, "buildConfigField 'boolean', 'CRASH_REPORTING', 'true'", "buildConfigField 'boolean', 'CRASH_REPORTING', 'false'")
    source = replace_once(source, "buildConfigField 'boolean', 'TELEMETRY', 'true'", "buildConfigField 'boolean', 'TELEMETRY', 'false'")
    # The release variant must not share an Android identity with Mozilla Firefox.
    start = source.index('        release releaseTemplate >> {')
    end = source.index('        benchmark releaseTemplate >> {', start)
    release = source[start:end]
    release = replace_once(release, '"sharedUserId": "org.mozilla.firefox.sharedID",', '"sharedUserId": "org.shiva.video.browserpreview.unused",')
    source = source[:start] + release + source[end:]
    # Remove legacy shared UID entirely from the final release manifest.
    relxml = release_manifest.read_text()
    relxml = replace_once(relxml, 'android:sharedUserId="${sharedUserId}"\n    android:sharedUserMaxSdkVersion="32"', 'xmlns:tools="http://schemas.android.com/tools"\n    tools:remove="android:sharedUserId,android:sharedUserMaxSdkVersion"')
    xml = main_manifest.read_text()
    # Restrict unneeded package-management permissions for this auth-only preview.
    xml = replace_once(xml, '<uses-permission-sdk-23 android:name="android.permission.REQUEST_INSTALL_PACKAGES" />', '<uses-permission-sdk-23 android:name="android.permission.REQUEST_INSTALL_PACKAGES" tools:node="remove" />\n    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" tools:node="remove" />')
    xml = replace_once(xml, '<uses-permission android:name="android.permission.QUERY_ALL_PACKAGES"\n        tools:ignore="QueryAllPackagesPermission" />', '<uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" tools:node="remove" />')
    xml = replace_once(xml, '<uses-permission android:name="android.permission.REQUEST_DELETE_PACKAGES" tools:node="replace" />', '<uses-permission android:name="android.permission.REQUEST_DELETE_PACKAGES" tools:node="remove" />')
    xml = replace_once(xml, '<profileable\n            android:shell="true"\n            tools:targetApi="29" />', '<profileable android:shell="false" tools:node="replace" tools:targetApi="29" />')
    # Use SHIVA's original launcher mark for the launcher and all launcher aliases.
    xml, count = re.subn(r'android:(icon|roundIcon)="@mipmap/ic_launcher[^\"]*"', r'android:\1="@drawable/shiva_preview_icon"', xml)
    if count < 2:
        raise ValueError('Launcher icon context mismatch')
    strings = replace_once(release_strings.read_text(), '<string name="app_name" translatable="false">Firefox</string>', f'<string name="app_name" translatable="false">{label}</string>')
    config = settings.read_text()
    config = replace_once(config, 'appContext.getPreferenceKey(R.string.pref_key_telemetry),\n            default = true,', 'appContext.getPreferenceKey(R.string.pref_key_telemetry),\n            default = false,')
    config = replace_once(config, 'val isRemoteDebuggingEnabled by\n        booleanPreference(\n            appContext.getPreferenceKey(R.string.pref_key_remote_debugging),\n            default = false,\n        )', 'val isRemoteDebuggingEnabled: Boolean\n        get() = false // Remote debugging is unavailable in this authentication preview.')
    # Validate XML before writing any changes. Changes are confined to identity/privacy.
    ET.fromstring(xml); ET.fromstring(relxml); ET.fromstring(strings)
    contents = icon.read_bytes(); ET.fromstring(contents)
    for file, value in [(gradle,source),(main_manifest,xml),(release_manifest,relxml),(release_strings,strings),(settings,config)]:
        file.write_text(value)
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(contents)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('source', type=Path)
    parser.add_argument('icon', type=Path)
    parser.add_argument('--upgrade-version', type=int)
    args = parser.parse_args()
    root = args.source.resolve(); icon = args.icon.resolve()
    if subprocess.check_output(['git','-C',str(root),'rev-parse','HEAD'],text=True).strip() != REVISION:
        raise ValueError('Unexpected upstream source revision')
    if subprocess.check_output(['git','-C',str(root),'status','--porcelain'],text=True).strip():
        raise ValueError('Source checkout must be clean')
    patch(root, icon, args.upgrade_version)
    print('SHIVA non-debug identity:', PACKAGE if args.upgrade_version is None else 'org.shiva.video')


if __name__ == '__main__':
    main()
