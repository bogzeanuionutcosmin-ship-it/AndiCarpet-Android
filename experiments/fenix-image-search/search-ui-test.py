#!/usr/bin/env python3
"""Open the integrated image search panel without sending any image or credential."""
import importlib.util
import os
from pathlib import Path

spec = importlib.util.spec_from_file_location('runtime', Path(__file__).parent.parent / 'fenix-runtime/android-test.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)
assert runtime.PACKAGE == 'org.shiva.video.browserpreview'
assert os.environ.get('ANDROID_SERIAL') == 'emulator-5554'

runtime.navigate('/watch')
runtime.wait_label(('Fixture session active',), timeout=70)
runtime.wait_label(('Open menu', 'Menu', 'More options', 'Open menu button'), press=True, timeout=40)
runtime.scroll_to_label(('Caută imagini SHIVA',), in_browser_menu=True)
runtime.wait_label(('Alege poză',), timeout=40)
runtime.wait_label(('Nicio imagine selectată',), timeout=20)
runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
runtime.wait_label(('Fixture session active',), timeout=60)
print('PASS: native SHIVA image search opens locally and returns to the same browser session', flush=True)
