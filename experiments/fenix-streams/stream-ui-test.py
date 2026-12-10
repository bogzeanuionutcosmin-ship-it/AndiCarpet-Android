#!/usr/bin/env python3
"""Verify an authenticated manifest, rendered preview and byte-identical HLS save."""
import hashlib
import importlib.util
import os
from pathlib import Path
import re
import subprocess
import time

root = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('runtime', root / 'experiments/fenix-runtime/android-test.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)
assert runtime.PACKAGE == 'org.shiva.video.browserpreview'
assert os.environ.get('ANDROID_SERIAL') == 'emulator-5554'
work = Path(os.environ['RUNNER_TEMP']) / 'fenix-runtime'
events = work / 'events.jsonl'


def saved_hls():
    try:
        names = runtime.adb('shell', 'ls', '/sdcard/Download/SHIVA').splitlines()
    except subprocess.CalledProcessError:
        return set()
    return {name.strip() for name in names if re.fullmatch(r'SHIVA_\d+_[0-9a-f]{8}\.mp4', name.strip())}


runtime.navigate('/streams-hls')
runtime.wait_label(('HLS fixture active',), timeout=55)
before = saved_hls()
runtime.wait_label(('Open menu', 'Menu', 'More options', 'Open menu button'), press=True, timeout=40)
runtime.scroll_to_label(('Fluxuri video SHIVA',), in_browser_menu=True)
runtime.wait_label(('Video 1 · HLS · Rezoluție necunoscută',), timeout=30)
runtime.wait_label(('Previzualizează',), press=True, timeout=20)
runtime.wait_label(('Download',), timeout=30)
deadline = time.monotonic() + 30
while time.monotonic() < deadline:
    tree = runtime.screen()
    if any(node.get('text','').startswith('Imagine din sursa selectată') for node in tree.iter('node')):
        break
    time.sleep(.5)
else:
    raise AssertionError('The selected HLS preview did not render a frame')
download_mark = len(runtime.events(events))
runtime.wait_label(('Download',), press=True, timeout=15)
for path in ('fixture.m3u8', 'init.mp4', 'segment0.m4s', 'segment1.m4s'):
    runtime.await_event(events, '/media/shiva-hls/' + path, True, after=download_mark)
expected = hashlib.sha256((work / 'media/streams/expected-hls.mp4').read_bytes()).digest()
deadline = time.monotonic() + 65
while time.monotonic() < deadline:
    for name in saved_hls() - before:
        actual = work / name
        runtime.adb('pull', '/sdcard/Download/SHIVA/' + name, str(actual))
        if hashlib.sha256(actual.read_bytes()).digest() == expected:
            print('PASS: Fenix decoded and downloaded the authorized clear HLS fixture with exact SHA-256', flush=True)
            raise SystemExit(0)
    time.sleep(1)
raise AssertionError('No matching completed HLS file in Android Downloads')
