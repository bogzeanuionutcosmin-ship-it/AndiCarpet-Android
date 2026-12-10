#!/usr/bin/env python3
"""Disposable CI emulator: check the legacy app-lock UI using a synthetic Android PIN.
Do not run against a real phone. Android, not SHIVA, checks the credential.
"""
import importlib.util
import os
from pathlib import Path
import subprocess
import sys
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


def unlock():
    invoke_credential()
    runtime.adb('shell', 'input', 'text', PIN)
    runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_ENTER')


def check_gallery(open_player):
    runtime.wait_label(('Open menu', 'Menu', 'More options', 'Open menu button'), press=True, timeout=40)
    runtime.scroll_to_label(('Galerie SHIVA',), in_browser_menu=True, timeout=40)
    filename = ('★ SHIVA-local-fixture.png',)
    runtime.wait_label(LOCK, timeout=30)
    assert not runtime.target(runtime.screen(), filename), 'Locked gallery exposes a file'
    invoke_credential()
    runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    runtime.wait_label(LOCK, timeout=30)
    assert not runtime.target(runtime.screen(), filename), 'Credential cancellation exposed a file'
    unlock()
    runtime.wait_label(filename, press=open_player, timeout=40)
    if open_player:
        runtime.wait_label(LOCK, timeout=30)
        assert not runtime.target(runtime.screen(), ('SHIVA-local-fixture.png', '64×48')), 'Locked player exposes media'
        unlock()
        runtime.wait_label(('64×48',), timeout=30)
        runtime.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
        runtime.wait_label(LOCK, timeout=30)
        assert not runtime.target(runtime.screen(), filename), 'Gallery did not relock on return from player'
    print('PASS: protected gallery is available and stays covered until Android credential confirmation', flush=True)


if sys.argv[1:] == ['--gallery-only']:
    runtime.navigate('/watch')
    runtime.wait_label(('Fixture session active',), timeout=70)
    assert not runtime.target(runtime.screen(), LOCK), 'Gallery-only lock also covers the browser'
    check_gallery(open_player=True)
    sys.exit(0)

if sys.argv[1:] == ['--protected-import']:
    runtime.navigate('/watch')
    require_locked()
    unlock()
    runtime.wait_label(('Fixture session active',), timeout=70)
    migration_spec = importlib.util.spec_from_file_location('migration', Path(__file__).with_name('migration-ui-test.py'))
    migration = importlib.util.module_from_spec(migration_spec)
    migration_spec.loader.exec_module(migration)
    migration.verify_migration(select_previous=True)
    sys.exit(0)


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
    unlock()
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
    unlock()
    runtime.wait_label(('Fixture session active',), timeout=70)
    check_gallery(open_player=False)
except Exception:
    try:
        (Path(os.environ['RUNNER_TEMP']) / 'fenix-runtime' / 'failure-ui.xml').write_text(ET.tostring(runtime.screen(), encoding='unicode'))
    except Exception:
        pass
    raise
