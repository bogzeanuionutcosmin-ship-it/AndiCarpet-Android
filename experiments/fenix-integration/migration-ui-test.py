#!/usr/bin/env python3
"""Exercise the normal Settings UI against a seeded, disposable emulator profile."""
import importlib.util
from pathlib import Path
import re
import time

spec = importlib.util.spec_from_file_location('runtime', Path(__file__).parent.parent / 'fenix-runtime/android-test.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)
if runtime.PACKAGE != 'org.shiva.video.browserpreview':
    raise ValueError('Only the disposable preview is supported')


def scroll_to(names):
    for _ in range(12):
        tree = runtime.screen()
        point = runtime.target(tree, names)
        if point:
            runtime.tap(point)
            return
        bounds = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', tree.find('node').get('bounds',''))
        if not bounds:
            raise AssertionError('Cannot find settings scroll area')
        x1,y1,x2,y2 = map(int,bounds.groups())
        x=(x1+x2)//2
        runtime.adb('shell','input','swipe',str(x),str(y1+int((y2-y1)*.8)),str(x),str(y1+int((y2-y1)*.25)),'400')
        time.sleep(.5)
    raise AssertionError('SHIVA preference not visible: '+', '.join(names))


def verify_migration(select_previous=False):
    runtime.wait_label(('Open menu','Menu','More options','Open menu button'),press=True,timeout=40)
    scroll_to(('Settings',))
    scroll_to(('Importă datele SHIVA',))
    runtime.wait_label(('Importă',), timeout=30)
    tree=runtime.screen()
    assert any('2 taburi, 1 semne de carte' in node.get('text','') and '1 adrese sensibile' in node.get('text','') for node in tree.iter('node')), 'Migration review count or sensitive URL filter mismatch'
    confirm = 'Importă și deschide tabul' if select_previous else 'Importă'
    runtime.wait_label((confirm,),press=True,timeout=15)
    runtime.wait_label(('Datele SHIVA au fost importate',),timeout=45)
    print('PASS: native Settings import consent, two tab records, one bookmark and sensitive URL exclusion',flush=True)


if __name__ == '__main__':
    verify_migration()
