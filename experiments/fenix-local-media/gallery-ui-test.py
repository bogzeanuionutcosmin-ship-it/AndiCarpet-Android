#!/usr/bin/env python3
"""Disposable emulator test: same-app gallery, legacy image import and local player."""
import importlib.util
import os
from pathlib import Path
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location('runtime', Path(__file__).parent.parent / 'fenix-runtime/android-test.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)
assert runtime.PACKAGE == 'org.shiva.video.browserpreview'
assert os.environ.get('ANDROID_SERIAL') == 'emulator-5554'
work = Path(os.environ['RUNNER_TEMP']) / 'fenix-runtime'

try:
    runtime.navigate('/watch')
    runtime.wait_label(('Fixture session active',), timeout=80)
    runtime.wait_label(('Open menu', 'Menu', 'More options', 'Open menu button'), press=True, timeout=40)
    runtime.scroll_to_label(('Galerie SHIVA',), in_browser_menu=True, timeout=40)
    runtime.wait_label(('SHIVA-local-fixture.png',), press=True, timeout=50)
    # This label is emitted only after the actual content URI was decoded.
    runtime.wait_label(('64×48',), timeout=30)
    runtime.wait_label(('★',), press=True, timeout=20)
    runtime.adb('shell', 'input', 'keyevent', '4')
    runtime.wait_label(('★ SHIVA-local-fixture.png',), timeout=30)
    runtime.adb('shell', 'input', 'keyevent', '4')
    runtime.wait_label(('Fixture session active',), timeout=30)
    print('PASS: native SHIVA gallery imports legacy file URI, decodes image, and persists favorite', flush=True)
except Exception:
    try:
        (work / 'failure-ui.xml').write_text(ET.tostring(runtime.screen(), encoding='unicode'))
    except Exception:
        pass
    raise
