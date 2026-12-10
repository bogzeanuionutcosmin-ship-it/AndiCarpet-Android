#!/usr/bin/env python3
"""Exercise real preferences and browser state on the signed upgrade emulator."""
import re
import importlib.util
import os
from pathlib import Path
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = 'org.shiva.video'
FIXTURE = 'https://shiva-upgrade.invalid/signed-bookmark'
MENU = ('Meniu opțiuni SHIVA', 'Meniu, actualizare disponibilă')
UI_XML = '/sdcard/shiva-signed-upgrade-ui.xml'


def adb(*args):
    return subprocess.run(['adb', '-s', 'emulator-5554', *args], check=True,
                          capture_output=True, text=True, timeout=16).stdout


def match(tree, labels):
    for node in tree.iter('node'):
        if node.get('package') != PACKAGE or node.get('enabled') == 'false':
            continue
        if not any(node.get(attr, '') in labels for attr in ('text', 'content-desc')):
            continue
        bounds = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
        if bounds:
            x1, y1, x2, y2 = map(int, bounds.groups())
            if x2 > x1 and y2 > y1:
                return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def wait_label(*labels, click=False):
    expires = time.monotonic() + 35
    while time.monotonic() < expires:
        try:
            adb('shell', 'uiautomator', 'dump', UI_XML)
            point = match(ET.fromstring(adb('shell', 'cat', UI_XML)), labels)
            if point:
                if click:
                    adb('shell', 'input', 'tap', str(point[0]), str(point[1]))
                return
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(.25)
    raise AssertionError('Signed upgrade UI is missing: ' + ', '.join(labels))


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in ('seed', 'verify', 'verify-fenix'):
        raise ValueError('Expected signed upgrade stage seed, verify or verify-fenix')
    if sys.argv[1] == 'verify-fenix':
        verify_fenix()
        return
    if sys.argv[1] == 'seed':
        adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.SEND', '-t', 'text/plain',
            '--es', 'android.intent.extra.TEXT', FIXTURE, '-n', PACKAGE + '/.MainActivity')
        wait_label(FIXTURE)
        wait_label(*MENU, click=True)
        wait_label('Salvează pagina', click=True)
        wait_label(*MENU, click=True)
        wait_label('Elimină bookmark')
        wait_label(*(f'AdBlock ({n} blocate)' for n in range(10)), click=True)
    wait_label(FIXTURE)
    wait_label(*MENU, click=True)
    wait_label('Elimină bookmark')
    wait_label('AdBlock')
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    print(f'PASS: signed upgrade {sys.argv[1]} checked selected tab, bookmark and disabled AdBlock', flush=True)


def verify_fenix():
    if os.environ.get('SHIVA_FENIX_SIGNED_UPGRADE') != 'true' or os.environ.get('ANDROID_SERIAL') != 'emulator-5554':
        raise ValueError('Only the disposable signed upgrade emulator is supported')
    os.environ['SHIVA_FENIX_PROBE_PACKAGE'] = PACKAGE
    root = Path(__file__).resolve().parents[1]
    script = root / 'experiments/fenix-runtime/android-test.py'
    spec = importlib.util.spec_from_file_location('fenix_runtime', script)
    runtime = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(runtime)
    launch = adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.VIEW', '-d',
                 'https://shiva-fenix-verification.invalid/', '-p', PACKAGE)
    if not re.search(r'^Status: ok\s*$', launch, re.MULTILINE):
        raise AssertionError('The signed Fenix APK did not launch')
    menu = ('Open menu', 'Menu', 'More options', 'Open menu button')
    runtime.wait_label(menu, press=True, onboarding=True, timeout=160)
    runtime.scroll_to_label(('AdBlock SHIVA',), in_browser_menu=True, timeout=45)
    runtime.wait_label(('Pornește AdBlock',), timeout=30)
    runtime.wait_label(('Închide',), press=True, timeout=20)
    runtime.wait_label(menu, press=True, timeout=30)
    runtime.scroll_to_label(('Settings',), in_browser_menu=True, timeout=45)
    wait_label('Importă datele SHIVA', click=True)
    runtime.wait_label(('Importă și deschide tabul',), timeout=30)
    if not any('1 taburi, 1 semne de carte' in node.get('text','') for node in runtime.screen().iter('node')):
        raise AssertionError('The signed candidate did not retain the seeded tab and bookmark')
    runtime.wait_label(('Importă și deschide tabul',), press=True, timeout=20)
    runtime.wait_label(('Datele SHIVA au fost importate',), timeout=50)
    print('PASS: signed Fenix upgrade retained the disabled AdBlock setting and imported the seeded tab and bookmark', flush=True)


if __name__ == '__main__':
    main()
