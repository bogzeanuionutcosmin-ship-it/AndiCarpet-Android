#!/usr/bin/env python3
"""Test real browser UI against the local fixture. No remote debugger or cookies."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = os.environ.get('SHIVA_FENIX_PROBE_PACKAGE', 'org.mozilla.firefox')
if PACKAGE not in ('org.mozilla.firefox', 'org.shiva.video.browserprobe', 'org.shiva.video.browserpreview'):
    raise ValueError('Only the specified disposable emulator browser packages are allowed')
BASE = 'http://127.0.0.1:18080'
FILE = 'shiva-fenix-fixture-2160.mp4'


def adb(*args, check=True, timeout=30):
    return subprocess.run(['adb', *args], check=check, timeout=timeout, capture_output=True, text=True).stdout.strip()


def screen():
    adb('shell', 'uiautomator', 'dump', '/sdcard/shiva-fixture-ui.xml', timeout=20)
    return ET.fromstring(adb('shell', 'cat', '/sdcard/shiva-fixture-ui.xml'))


def target(tree, names):
    """Match exact visible labels, not arbitrary URL fragments or coordinates."""
    normalized = {name.casefold() for name in names}
    for node in tree.iter('node'):
        if node.get('enabled') == 'false' or node.get('visible-to-user') == 'false':
            continue
        if not any(node.get(attr, '').strip().casefold() in normalized for attr in ('text', 'content-desc')):
            continue
        bounds = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
        if bounds:
            x1, y1, x2, y2 = map(int, bounds.groups())
            if x2 > x1 and y2 > y1:
                return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def onboarding_point(tree):
    # Decline the disposable emulator's optional default-browser role dialog.
    if any('as your default browser app?' in node.get('text', '') for node in tree.iter('node')):
        return target(tree, ('Cancel',))
    point = target(tree, ('Skip', 'Not now', 'Start browsing', 'Skip for now', 'Maybe later', 'No thanks', 'Get started'))
    if point:
        return point
    # The stock release displays its terms on the first-run onboarding screen.
    # Advance only this known onboarding step on an empty CI test profile.
    if any('Terms of Use' in (node.get('content-desc', '') + node.get('text', ''))
           and node.get('package') == PACKAGE for node in tree.iter('node')):
        return target(tree, ('Continue',))
    return None


def tap(point):
    adb('shell', 'input', 'tap', str(point[0]), str(point[1]))


def navigate(path):
    adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.VIEW', '-d', BASE + path, '-p', PACKAGE)


def wait_label(names, *, onboarding=False, press=False, timeout=90):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            tree = screen()
        except (ET.ParseError, subprocess.SubprocessError):
            time.sleep(1)
            continue
        point = target(tree, names)
        if point:
            if press:
                tap(point)
            return
        if onboarding:
            # Only these explicit skip / finish choices on the fresh CI emulator.
            point = onboarding_point(tree)
            if point:
                tap(point)
                time.sleep(1)
                continue
            # Some first-run builds discard the initial VIEW intent when onboarding finishes.
            if target(tree, ('Search or enter address', 'Search or enter URL', 'Search or enter a URL')):
                navigate('/watch')
                time.sleep(2)
        time.sleep(1)
    raise AssertionError('Visible fixture controls not found: ' + ', '.join(names))


def scroll_to_label(names, *, timeout=40):
    """Select a visible menu label, scrolling the real accessibility container if needed."""
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            tree = screen()
            point = target(tree, names)
            if point:
                tap(point)
                return
            areas = []
            for node in tree.iter('node'):
                if node.get('scrollable') != 'true' or node.get('package') != PACKAGE:
                    continue
                bounds = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
                if bounds:
                    x1,y1,x2,y2 = map(int,bounds.groups())
                    if x2>x1 and y2-y1>=80:
                        areas.append((x1,y1,x2,y2))
            if areas:
                x1,y1,x2,y2 = max(areas,key=lambda a:(a[2]-a[0])*(a[3]-a[1]))
                x=(x1+x2)//2
                adb('shell','input','swipe',str(x),str(y1+int((y2-y1)*.86)),str(x),str(y1+int((y2-y1)*.2)),'400')
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(.5)
    raise AssertionError('Menu label not found after scrolling: '+', '.join(names))


def events(path):
    if not path.exists():
        return []
    result = []
    for line in path.read_text().splitlines():
        try:
            result.append(json.loads(line))
        except json.JSONDecodeError:
            pass  # The fixture may be appending its final event concurrently.
    return result


def await_event(path, route, authorized, *, after=0, status=200, timeout=60):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if any(e.get('route') == route and e.get('authorized') is authorized and e.get('status') == status for e in events(path)[after:]):
            return
        time.sleep(.5)
    raise AssertionError(f'No fixture request {route}, authorized={authorized}, status={status}')


def await_download(expected, out):
    deadline = time.monotonic() + 90
    actual = out / FILE
    while time.monotonic() < deadline:
        # Browser-native download: check exact bytes in public Downloads.
        for directory in ('/sdcard/Download', '/sdcard/Downloads'):
            result = subprocess.run(['adb', 'pull', directory + '/' + FILE, str(actual)], capture_output=True, timeout=15)
            if result.returncode == 0 and actual.is_file() and hashlib.sha256(actual.read_bytes()).digest() == expected:
                print('PASS: native Firefox download matches synthetic 2160p file SHA-256', flush=True)
                return
        try:
            point = target(screen(), ('Download', 'Download file'))
            if point:
                tap(point)
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(1)
    raise AssertionError('No matching completed native download in Android Downloads')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('event_file', type=Path)
    parser.add_argument('media_file', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    try:
        navigate('/watch')
        wait_label(('Start fixture session',), onboarding=True, press=True, timeout=210)
        wait_label(('Fixture session active',))
        await_event(args.event_file, '/watch', True)
        assert len([e for e in events(args.event_file) if e['route'] == '/login']) == 1
        print('PASS: real Firefox first-party login', flush=True)
        mark = len(events(args.event_file))
        wait_label(('Open second fixture tab',), press=True)
        await_event(args.event_file, '/second', True, after=mark)
        print('PASS: session shared by browser-created second tab', flush=True)
        adb('shell', 'am', 'force-stop', PACKAGE)
        mark = len(events(args.event_file))
        navigate('/watch')
        wait_label(('Fixture session active',))
        await_event(args.event_file, '/watch', True, after=mark)
        assert len([e for e in events(args.event_file) if e['route'] == '/login']) == 1
        print('PASS: persistent first-party session after Firefox process restart', flush=True)
        mark = len(events(args.event_file))
        wait_label(('Download fixture 2160p',), press=True)
        await_download(hashlib.sha256(args.media_file.read_bytes()).digest(), args.output)
        await_event(args.event_file, '/media/video-2160.mp4', True, after=mark)
        # Separate, simulated external-provider sign in, not Google OAuth.
        navigate('/watch')
        wait_label(('End fixture session',), press=True)
        wait_label(('Fixture signed out',))
        mark = len(events(args.event_file))
        wait_label(('Continue with demo identity provider',), press=True)
        wait_label(('Approve demo connection',), press=True)
        wait_label(('Fixture session active',))
        await_event(args.event_file, '/sso/callback', False, status=303, after=mark)
        await_event(args.event_file, '/watch', True, after=mark)
        print('PASS: cross-site synthetic provider redirect authenticates the original browser site', flush=True)
        mark = len(events(args.event_file))
        wait_label(('Open second fixture tab',), press=True)
        await_event(args.event_file, '/second', True, after=mark)
        adb('shell', 'am', 'force-stop', PACKAGE)
        mark = len(events(args.event_file))
        navigate('/watch')
        wait_label(('Fixture session active',))
        await_event(args.event_file, '/watch', True, after=mark)
        assert len([e for e in events(args.event_file) if e['route'] == '/login']) == 1
        print('PASS: synthetic external-provider session shared across tabs and retained after browser restart', flush=True)
        # A provider window must return to the actual opener. A later manual VIEW
        # intent would mask the very integration failure this case is testing.
        wait_label(('End fixture session',), press=True)
        wait_label(('Fixture signed out',))
        mark = len(events(args.event_file))
        wait_label(('Connect in demo sign-in window',), press=True)
        await_event(args.event_file, '/sso/popup-start', False, status=303, after=mark)
        wait_label(('Approve demo connection',), press=True)
        await_event(args.event_file, '/sso/callback', False, status=303, after=mark)
        await_event(args.event_file, '/sso/popup-complete', True, after=mark)
        wait_label(('Fixture session active',))
        await_event(args.event_file, '/watch', True, after=mark)
        print('PASS: synthetic external-provider popup closes and original site authenticates without manual navigation', flush=True)
    except Exception:
        try:
            (args.output / 'failure-ui.xml').write_text(ET.tostring(screen(), encoding='unicode'))
        except Exception:
            pass
        raise


if __name__ == '__main__':
    main()
