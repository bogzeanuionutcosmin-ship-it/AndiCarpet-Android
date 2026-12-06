#!/usr/bin/env python3
"""Disposable CI emulator: check the legacy app-lock UI using a synthetic Android PIN.
Do not run against a real phone. Android, not SHIVA, checks the credential.
"""
import importlib.util
import os
from pathlib import Path
import subprocess
import time
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location('runtime', Path(__file__).parent.parent / 'fenix-runtime/android-test.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)
assert runtime.PACKAGE == 'org.shiva.video.browserpreview'
assert os.environ.get('ANDROID_SERIAL') == 'emulator-5554'
PIN = '314159'  # disposable AVD only, never a user credential
LOCK = ('Deblochează SHIVA',)
PAGE = ('Fixture session active', 'End fixture session')
SYSTEM = {'com.android.systemui', 'com.android.settings', 'com.google.android.settings'}


def require_locked():
    runtime.wait_label(LOCK, timeout=30)
    tree = runtime.screen()
    assert runtime.target(tree, LOCK), 'Lock action is missing'
    assert not runtime.target(tree, PAGE), 'Underlying fixture is visible while locked'
    assert not runtime.target(tree, ('Open menu', 'Menu', 'More options')), 'Underlying browser controls are visible while locked'


def credential_screen():
    """Only interact with the real Android credential view, not an app input."""
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        try:
            tree = runtime.screen()
            system_nodes = [n for n in tree.iter('node') if n.get('package') in SYSTEM]
            if system_nodes:
                for node in system_nodes:
                    if node.get('password') == 'true' or node.get('class') == 'android.widget.EditText':
                        return
                point = runtime.target(tree, ('Use PIN', 'Use screen lock', 'Enter PIN', 'Use password'))
                if point:
                    runtime.tap(point)
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(1)
    raise AssertionError('Did not see Android-owned credential entry')


def invoke_credential():
    runtime.wait_label(LOCK, press=True, timeout=30)
    credential_screen()


try:
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    runtime.navigate('/watch')
    require_locked()
    runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    require_locked()
    # The fresh AVD has no PIN yet. Requesting unlock must fail closed.
    runtime.wait_label(LOCK, press=True, timeout=30)
    time.sleep(2)
    require_locked()
    print('PASS: protected legacy profile stays locked without device credentials or after Back', flush=True)
    runtime.adb('shell', 'locksettings', 'set-pin', PIN)
    invoke_credential()
    runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    require_locked()
    print('PASS: cancelling Android device credential authentication does not reveal the browser', flush=True)
    invoke_credential()
    runtime.adb('shell', 'input', 'text', PIN)
    runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_ENTER')
    runtime.wait_label(('Fixture session active',), timeout=70)
    assert not runtime.target(runtime.screen(), LOCK), 'Credential success did not close the gate'
    print('PASS: real Android device credential reveals the same signed-in synthetic browser session', flush=True)
    runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
    time.sleep(2)
    runtime.navigate('/watch')
    require_locked()
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    runtime.navigate('/watch')
    require_locked()
    print('PASS: browser relocks on background and process restart', flush=True)
except Exception:
    try:
        (Path(os.environ['RUNNER_TEMP']) / 'fenix-runtime' / 'failure-ui.xml').write_text(ET.tostring(runtime.screen(), encoding='unicode'))
    except Exception:
        pass
    raise
