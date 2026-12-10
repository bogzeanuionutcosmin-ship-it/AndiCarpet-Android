#!/usr/bin/env python3
"""Open the integrated image search panel without sending any image or credential."""
import importlib.util
import os
from pathlib import Path
import xml.etree.ElementTree as ET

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

runtime.navigate('/image-search')
runtime.wait_label(('Image search fixture active',), timeout=55)
runtime.wait_label(('Synthetic SHIVA image',), timeout=30)
image = runtime.target(runtime.screen(), ('Synthetic SHIVA image',))
assert image, 'Synthetic raster image is not visible'
x, y = map(str, image)
runtime.adb('shell', 'input', 'swipe', x, y, x, y, '2100')
runtime.wait_label(('Caută imaginea în SHIVA',), press=True, timeout=30)
runtime.wait_label(('32 × 24 • două variante pregătite',), timeout=45)
runtime.wait_label(('Decupează imaginea',), press=True, timeout=20)
runtime.wait_label(('Trasează un dreptunghi pe imagine. Poți redesena selecția.',), timeout=20)
runtime.wait_label(('Anulează',), press=True, timeout=15)
try:
    # Wait until the crop window is gone before Back targets the search Activity.
    runtime.wait_label(('Alege poză',), timeout=15)
    runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    runtime.wait_label(('Image search fixture active',), timeout=35)
except AssertionError:
    work = Path(os.environ['RUNNER_TEMP']) / 'fenix-runtime'
    (work / 'failure-ui.xml').write_text(ET.tostring(runtime.screen(), encoding='unicode'))
    activities = runtime.adb('shell', 'dumpsys', 'activity', 'activities')
    print('\n'.join(line for line in activities.splitlines() if 'ResumedActivity' in line), flush=True)
    raise
print('PASS: a long-pressed browser image decodes into the two local search variants and offers crop without upload', flush=True)
