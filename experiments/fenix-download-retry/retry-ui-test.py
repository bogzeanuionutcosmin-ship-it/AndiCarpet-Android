#!/usr/bin/env python3
"""Real native download connection loss, force-stop, no partial file, explicit retry."""
import hashlib
import importlib.util
import os
from pathlib import Path
import subprocess
import time
import urllib.request
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location('runtime', Path(__file__).parent.parent / 'fenix-runtime/android-test.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)
assert runtime.PACKAGE == 'org.shiva.video.browserpreview'
assert os.environ.get('ANDROID_SERIAL') == 'emulator-5554'
work = Path(os.environ['RUNNER_TEMP']) / 'fenix-runtime'
events = work / 'events.jsonl'
name = 'shiva-retry-2160.mp4'

def downloads():
    runtime.wait_label(('Open menu', 'Menu', 'More options', 'Open menu button'), press=True, timeout=40)
    runtime.scroll_to_label(('Downloads',), in_browser_menu=True, timeout=40)

try:
    runtime.navigate('/retry-page')
    runtime.wait_label(('Retry fixture active',), timeout=60)
    before = len(runtime.events(events))
    runtime.wait_label(('Download retry fixture',), press=True, timeout=20)
    # Accept only the ordinary native download confirmation, if displayed.
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        try:
            point = runtime.target(runtime.screen(), ('Download', 'Download file'))
            if point:
                runtime.tap(point)
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        if any(e['route']=='/media/retry-2160.mp4' and e['status']==0 for e in runtime.events(events)[before:]):
            break
        time.sleep(.5)
    runtime.await_event(events, '/media/retry-2160.mp4', True, after=before, status=0, timeout=30)
    downloads()
    runtime.wait_label(('Retry',), timeout=80)
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    # Prove restart retention even if the interrupted synthetic file is absent.
    for directory in ('/sdcard/Download', '/sdcard/Downloads'):
        runtime.adb('shell', 'rm', '-f', directory + '/' + name)
    runtime.navigate('/watch')
    runtime.wait_label(('Fixture session active',), timeout=70)
    restored = len(runtime.events(events))
    downloads()
    runtime.wait_label(('Retry',), timeout=60)
    assert not any(e['route'] == '/media/retry-2160.mp4' for e in runtime.events(events)[restored:]), (
        'Restored failed download retried without explicit action'
    )
    mark = len(runtime.events(events))
    with urllib.request.urlopen('http://127.0.0.1:18080/retry-ready', timeout=5) as response:
        assert response.status == 204
    runtime.wait_label(('Retry',), press=True, timeout=15)
    runtime.await_event(events, '/media/retry-2160.mp4', True, after=mark, status=200, timeout=60)
    print('PASS: explicit Retry issued a new authenticated HTTP request', flush=True)
    runtime.FILE = name
    runtime.await_download(hashlib.sha256((work/'media/video-2160.mp4').read_bytes()).digest(), work)
    print('PASS: native failed source survived force-stop and missing partial; explicit retry matches SHA-256', flush=True)
    runtime.navigate('/watch')
    runtime.wait_label(('Fixture session active',), timeout=60)
except Exception:
    try: (work/'failure-ui.xml').write_text(ET.tostring(runtime.screen(), encoding='unicode'))
    except Exception: pass
    raise
