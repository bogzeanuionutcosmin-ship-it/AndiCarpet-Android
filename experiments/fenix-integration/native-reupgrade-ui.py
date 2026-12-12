#!/usr/bin/env python3
"""Real native UI on a disposable emulator; no production profile or credentials."""
import importlib.util
import os
from pathlib import Path
import re
import sys
import time
import xml.etree.ElementTree as ET

if (os.environ.get('GITHUB_ACTIONS') != 'true' or
        os.environ.get('ANDROID_SERIAL') != 'emulator-5554' or
        os.environ.get('SHIVA_FENIX_SIGNED_UPGRADE') != 'true'):
    raise ValueError('Native reupgrade requires the disposable CI emulator')
os.environ['SHIVA_FENIX_PROBE_PACKAGE'] = 'org.shiva.video'
spec = importlib.util.spec_from_file_location('runtime', Path(__file__).parent.parent / 'fenix-runtime/android-test.py')
runtime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runtime)

MENU = ('Open menu', 'Menu', 'More options', 'Open menu button')
PAGES = (('SHIVA Upgrade Alpha', 'Alpha fixture content'), ('SHIVA Upgrade Beta', 'Beta fixture content'))
COUNTER = re.compile(r'Non-private Tabs Open: (\d+)\. Tap to switch tabs\.?', re.I)


def launcher():
    # Use the actual default launcher alias declared in the pinned Fenix manifest.
    # No VIEW intent, tab creation, force-enabled component or fallback activity.
    component = runtime.PACKAGE + '/.App'
    result = runtime.adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.MAIN',
                         '-c', 'android.intent.category.LAUNCHER', '-n', component, check=False)
    print('Native launcher result: ' + result, flush=True)
    if not re.search(r'^Status: ok\s*


def counter(tap=False):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        for node in runtime.screen().iter('node'):
            label = node.get('content-desc', '')
            match = COUNTER.fullmatch(label)
            if match:
                point = runtime.target(node, (label,))
                if point:
                    if tap:
                        runtime.tap(point)
                    return int(match.group(1))
        time.sleep(.5)
    raise AssertionError('Regular tab counter not found')


def select_tab(index):
    title, content = PAGES[index]
    counter(tap=True)
    runtime.wait_label((title,), press=True, timeout=40)
    runtime.wait_label((content,), timeout=40)


def menu_item(*names):
    runtime.wait_label(MENU, press=True, timeout=40)
    runtime.scroll_to_label(names, in_browser_menu=True, timeout=45)


def assert_bookmarked_page():
    # The menu label is generated from the existing bookmark state. Do not enter
    # the editor: its navigation stack is unrelated to upgrade persistence.
    runtime.wait_label(MENU, press=True, timeout=40)
    search = runtime.ScrollSearch()
    deadline = time.monotonic() + 40
    opened = False
    while time.monotonic() < deadline:
        tree = runtime.browser_menu(runtime.screen())
        if tree is None:
            if opened:
                raise AssertionError('Bookmark verification menu closed unexpectedly')
            time.sleep(.5)
            continue
        opened = True
        if runtime.target(tree, ('Edit bookmark',)):
            runtime.adb('shell', 'input', 'keyevent', '4')
            runtime.wait_label((PAGES[1][1],), timeout=30)
            assert runtime.browser_menu(runtime.screen()) is None, 'Back did not close bookmark verification menu'
            return
        if runtime.target(tree, ('Bookmark page',)):
            raise AssertionError('Expected existing bookmark, but page is not bookmarked')
        gesture = search.step(tree)
        if gesture:
            runtime.swipe(gesture)
        time.sleep(.5)
    raise AssertionError('Existing bookmark action not visible')


def verify_profile(expected_count):
    assert counter() == expected_count, 'Native regular tab count changed'
    select_tab(0)
    select_tab(1)
    # The two original tabs must be selectable and the second must already be bookmarked.
    assert_bookmarked_page()
    menu_item('AdBlock SHIVA')
    runtime.wait_label(('Pornește AdBlock',), timeout=20)
    runtime.wait_label(('Închide',), press=True, timeout=20)
    runtime.wait_label((PAGES[1][1],), timeout=30)
    assert counter() == expected_count, 'Verification changed the regular tab count'


def seed(state):
    runtime.navigate('/alpha.html')
    runtime.wait_label(MENU, onboarding=True, timeout=170)
    # An initial VIEW intent may have been discarded by first-run onboarding.
    if not runtime.target(runtime.screen(), (PAGES[0][1],)):
        runtime.navigate('/alpha.html')
    runtime.wait_label((PAGES[0][1],), timeout=45)
    initial_count = counter()
    runtime.wait_label(('Open beta in new tab',), press=True, timeout=20)
    # Wait for native tab creation, without assuming foreground vs background.
    deadline = time.monotonic() + 40
    while counter() != initial_count + 1:
        if time.monotonic() >= deadline:
            raise AssertionError('Second fixture tab was not opened')
        time.sleep(.5)
    select_tab(1)
    menu_item('Bookmark page')
    runtime.wait_label((PAGES[1][1],), timeout=30)
    menu_item('AdBlock SHIVA')
    runtime.wait_label(('Oprește AdBlock',), press=True, timeout=20)
    runtime.wait_label((PAGES[1][1],), timeout=30)
    expected_count = counter()
    verify_profile(expected_count)
    # Background then stop, as a normal Android application update does.
    runtime.adb('shell', 'input', 'keyevent', '3')
    time.sleep(3)
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    state.write_text(str(expected_count), encoding='ascii')
    print('PASS: 1077-source native profile seeded and verified, tabs=' + str(expected_count), flush=True)


def verify(state):
    expected_count = int(state.read_text(encoding='ascii'))
    # No VIEW intents after update; those would create replacement tabs.
    launcher()
    verify_profile(expected_count)
    runtime.adb('shell', 'input', 'keyevent', '3')
    time.sleep(2)
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    launcher()
    verify_profile(expected_count)
    print('PASS: native tabs, bookmark and disabled AdBlock survived update and process restart', flush=True)


if __name__ == '__main__':
    if len(sys.argv) != 3 or sys.argv[1] not in ('seed', 'verify'):
        raise ValueError('Expected seed or verify and a local state file')
    try:
        (seed if sys.argv[1] == 'seed' else verify)(Path(sys.argv[2]))
    except Exception:
        try:
            print('Disposable fixture UI at failure: ' + ET.tostring(runtime.screen(), encoding='unicode'), flush=True)
        except Exception as error:
            print('Could not capture fixture UI: ' + str(error), flush=True)
        raise
, result, re.M):
        raise AssertionError('Native launcher did not start: ' + result)


def counter(tap=False):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        for node in runtime.screen().iter('node'):
            label = node.get('content-desc', '')
            match = COUNTER.fullmatch(label)
            if match:
                point = runtime.target(node, (label,))
                if point:
                    if tap:
                        runtime.tap(point)
                    return int(match.group(1))
        time.sleep(.5)
    raise AssertionError('Regular tab counter not found')


def select_tab(index):
    title, content = PAGES[index]
    counter(tap=True)
    runtime.wait_label((title,), press=True, timeout=40)
    runtime.wait_label((content,), timeout=40)


def menu_item(*names):
    runtime.wait_label(MENU, press=True, timeout=40)
    runtime.scroll_to_label(names, in_browser_menu=True, timeout=45)


def assert_bookmarked_page():
    # The menu label is generated from the existing bookmark state. Do not enter
    # the editor: its navigation stack is unrelated to upgrade persistence.
    runtime.wait_label(MENU, press=True, timeout=40)
    search = runtime.ScrollSearch()
    deadline = time.monotonic() + 40
    opened = False
    while time.monotonic() < deadline:
        tree = runtime.browser_menu(runtime.screen())
        if tree is None:
            if opened:
                raise AssertionError('Bookmark verification menu closed unexpectedly')
            time.sleep(.5)
            continue
        opened = True
        if runtime.target(tree, ('Edit bookmark',)):
            runtime.adb('shell', 'input', 'keyevent', '4')
            runtime.wait_label((PAGES[1][1],), timeout=30)
            assert runtime.browser_menu(runtime.screen()) is None, 'Back did not close bookmark verification menu'
            return
        if runtime.target(tree, ('Bookmark page',)):
            raise AssertionError('Expected existing bookmark, but page is not bookmarked')
        gesture = search.step(tree)
        if gesture:
            runtime.swipe(gesture)
        time.sleep(.5)
    raise AssertionError('Existing bookmark action not visible')


def verify_profile(expected_count):
    assert counter() == expected_count, 'Native regular tab count changed'
    select_tab(0)
    select_tab(1)
    # The two original tabs must be selectable and the second must already be bookmarked.
    assert_bookmarked_page()
    menu_item('AdBlock SHIVA')
    runtime.wait_label(('Pornește AdBlock',), timeout=20)
    runtime.wait_label(('Închide',), press=True, timeout=20)
    runtime.wait_label((PAGES[1][1],), timeout=30)
    assert counter() == expected_count, 'Verification changed the regular tab count'


def seed(state):
    runtime.navigate('/alpha.html')
    runtime.wait_label(MENU, onboarding=True, timeout=170)
    # An initial VIEW intent may have been discarded by first-run onboarding.
    if not runtime.target(runtime.screen(), (PAGES[0][1],)):
        runtime.navigate('/alpha.html')
    runtime.wait_label((PAGES[0][1],), timeout=45)
    initial_count = counter()
    runtime.wait_label(('Open beta in new tab',), press=True, timeout=20)
    # Wait for native tab creation, without assuming foreground vs background.
    deadline = time.monotonic() + 40
    while counter() != initial_count + 1:
        if time.monotonic() >= deadline:
            raise AssertionError('Second fixture tab was not opened')
        time.sleep(.5)
    select_tab(1)
    menu_item('Bookmark page')
    runtime.wait_label((PAGES[1][1],), timeout=30)
    menu_item('AdBlock SHIVA')
    runtime.wait_label(('Oprește AdBlock',), press=True, timeout=20)
    runtime.wait_label((PAGES[1][1],), timeout=30)
    expected_count = counter()
    verify_profile(expected_count)
    # Background then stop, as a normal Android application update does.
    runtime.adb('shell', 'input', 'keyevent', '3')
    time.sleep(3)
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    state.write_text(str(expected_count), encoding='ascii')
    print('PASS: 1077-source native profile seeded and verified, tabs=' + str(expected_count), flush=True)


def verify(state):
    expected_count = int(state.read_text(encoding='ascii'))
    # No VIEW intents after update; those would create replacement tabs.
    launcher()
    verify_profile(expected_count)
    runtime.adb('shell', 'input', 'keyevent', '3')
    time.sleep(2)
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    launcher()
    verify_profile(expected_count)
    print('PASS: native tabs, bookmark and disabled AdBlock survived update and process restart', flush=True)


if __name__ == '__main__':
    if len(sys.argv) != 3 or sys.argv[1] not in ('seed', 'verify'):
        raise ValueError('Expected seed or verify and a local state file')
    try:
        (seed if sys.argv[1] == 'seed' else verify)(Path(sys.argv[2]))
    except Exception:
        try:
            print('Disposable fixture UI at failure: ' + ET.tostring(runtime.screen(), encoding='unicode'), flush=True)
        except Exception as error:
            print('Could not capture fixture UI: ' + str(error), flush=True)
        raise
