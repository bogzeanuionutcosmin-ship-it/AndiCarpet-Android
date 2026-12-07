#!/usr/bin/env python3
"""Exercise real preferences and browser state on the signed upgrade emulator."""
import re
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
    if len(sys.argv) != 2 or sys.argv[1] not in ('seed', 'verify'):
        raise ValueError('Expected signed upgrade stage seed or verify')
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


if __name__ == '__main__':
    main()
