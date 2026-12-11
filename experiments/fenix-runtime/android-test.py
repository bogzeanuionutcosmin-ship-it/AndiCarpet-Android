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
SIGNED_UPGRADE = (PACKAGE == 'org.shiva.video'
                  and os.environ.get('SHIVA_FENIX_SIGNED_UPGRADE') == 'true'
                  and os.environ.get('ANDROID_SERIAL') == 'emulator-5554')
if PACKAGE not in ('org.mozilla.firefox', 'org.shiva.video.browserprobe', 'org.shiva.video.browserpreview') and not SIGNED_UPGRADE:
    raise ValueError('Only the specified disposable emulator browser packages are allowed')
BASE = 'http://127.0.0.1:18080'
FILE = 'shiva-fenix-fixture-2160.mp4'


def adb(*args, check=True, timeout=30):
    return subprocess.run(['adb', *args], check=check, timeout=timeout, capture_output=True, text=True).stdout.strip()


def screen():
    dump = '/sdcard/shiva-fixture-ui.xml'
    # UIAutomator can return exit code zero without replacing an earlier dump.
    adb('shell', 'rm', '-f', dump)
    result = adb('shell', f'uiautomator dump {dump} 2>&1', timeout=20)
    if 'ERROR:' in result:
        raise subprocess.SubprocessError(result)
    return ET.fromstring(adb('shell', 'cat', dump))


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


def system_anr_title(tree):
    for node in tree.iter('node'):
        if (node.get('package') == 'android' and node.get('resource-id') == 'android:id/alertTitle'
                and "isn't responding" in node.get('text', '') and node.get('visible-to-user') != 'false'):
            return node.get('text')
    return None


def launcher_anr_point(tree):
    """Only the disposable emulator's exact Pixel Launcher ANR, never an app error."""
    if system_anr_title(tree) != "Pixel Launcher isn't responding":
        return None
    for node in tree.iter('node'):
        if (node.get('package') == 'android' and node.get('resource-id') == 'android:id/aerr_close'
                and node.get('text') == 'Close app'):
            return target(node, ('Close app',))
    return None


def notification_permission_controller(tree):
    """Match the exact AOSP or Google system notification prompt for the isolated preview."""
    controllers = {'com.android.permissioncontroller', 'com.google.android.permissioncontroller'}
    for node in tree.iter('node'):
        if (node.get('package') in controllers
                and node.get('resource-id') == 'com.android.permissioncontroller:id/permission_message'
                and node.get('text') == 'Allow SHIVA Browser Preview to send you notifications?'
                and node.get('visible-to-user') != 'false'):
            return node.get('package')
    return None


def notification_permission_point(tree):
    controller = notification_permission_controller(tree)
    if controller is None:
        return None
    for node in tree.iter('node'):
        if (node.get('package') == controller
                and node.get('resource-id') == 'com.android.permissioncontroller:id/permission_allow_button'):
            return target(node, ('Allow',))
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
    result = adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.VIEW', '-d', BASE + path, '-p', PACKAGE)
    # Keep Android's intent-delivery status in the disposable fixture log.
    # No retries or alternate navigation: a wrong page must still fail the test.
    status = [line.strip() for line in result.splitlines()
              if line.strip().startswith(('Status:', 'Activity:', 'LaunchState:', 'Warning:', 'Error:', 'TotalTime:', 'WaitTime:'))]
    print('Fixture navigation ' + path + ': ' + (' | '.join(status) or 'no activity status'), flush=True)


def wait_label(names, *, onboarding=False, press=False, timeout=90):
    deadline = time.monotonic() + timeout
    launcher_recovered = False
    notification_answered = False
    tree = None
    last_screen_error = None
    while time.monotonic() < deadline:
        try:
            tree = screen()
        except (ET.ParseError, subprocess.SubprocessError) as error:
            last_screen_error = error
            time.sleep(1)
            continue
        anr = system_anr_title(tree)
        if anr is not None:
            recovery = launcher_anr_point(tree)
            if (not onboarding or launcher_recovered or recovery is None
                    or os.environ.get('ANDROID_SERIAL') != 'emulator-5554'):
                raise AssertionError('System ANR prevents fixture test: ' + anr)
            launcher_recovered = True
            print('Recovering once from unrelated Pixel Launcher ANR on disposable emulator', flush=True)
            tap(recovery)
            time.sleep(2)
            navigate('/watch')
            continue
        if notification_permission_controller(tree):
            permission = notification_permission_point(tree)
            if (notification_answered or permission is None
                    or PACKAGE != 'org.shiva.video.browserpreview'
                    or os.environ.get('ANDROID_SERIAL') != 'emulator-5554'):
                raise AssertionError('Unexpected notification permission prompt in fixture test')
            notification_answered = True
            print('Allowing download notifications on isolated SHIVA preview emulator only', flush=True)
            tap(permission)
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
            if not SIGNED_UPGRADE and target(tree, ('Search or enter address', 'Search or enter URL', 'Search or enter a URL')):
                navigate('/watch')
                time.sleep(2)
        time.sleep(1)
    if (names == ('Download',) and PACKAGE == 'org.shiva.video.browserpreview'
            and os.environ.get('ANDROID_SERIAL') == 'emulator-5554'):
        # This control only becomes enabled after the HLS player renders a frame.
        if tree is not None:
            print('HLS preview window: ' + ET.tostring(tree, encoding='unicode'), flush=True)
        if last_screen_error is not None:
            print('HLS preview window capture error: ' + str(last_screen_error), flush=True)
        try:
            player_log = adb('logcat', '-d', '-t', '3500', 'ExoPlayerImplInternal:E',
                             'MediaCodecVideoRenderer:E', 'MediaCodecAudioRenderer:E', 'MediaCodec:E', '*:S',
                             check=False, timeout=10)
            print('HLS preview player log:\n' + player_log, flush=True)
        except subprocess.SubprocessError:
            pass
    raise AssertionError('Visible fixture controls not found: ' + ', '.join(names))


def browser_menu(tree):
    """Identify the integrated SHIVA menu, never the alternate upstream sheet."""
    if tree.find(f'.//node[@resource-id="{PACKAGE}:id/design_bottom_sheet"]') is not None:
        return None
    ids = {PACKAGE + ':id/shiva_browser_menu',
           'SHIVA_BROWSER_MENU_FIXED',
           PACKAGE + ':id/SHIVA_BROWSER_MENU_FIXED'}
    for node in tree.iter('node'):
        if (node.get('package') == PACKAGE and node.get('resource-id') in ids
                and node.get('visible-to-user') != 'false'):
            return node
    return None


def scroll_viewport(tree):
    areas = []
    for node in tree.iter('node'):
        if node.get('scrollable') != 'true' or node.get('package') != PACKAGE:
            continue
        bounds = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
        if bounds:
            x1, y1, x2, y2 = map(int, bounds.groups())
            if x2 > x1 and y2 - y1 >= 80:
                areas.append((x1, y1, x2, y2, node))
    return max(areas, key=lambda a: (a[2] - a[0]) * (a[3] - a[1]), default=None)


def viewport_labels(container):
    return tuple((n.get('text', ''), n.get('content-desc', ''), n.get('bounds', ''))
                 for n in container.iter('node') if n.get('text') or n.get('content-desc'))


def scroll_gesture(viewport, toward_start):
    x1, y1, x2, y2, _ = viewport
    x = (x1 + x2) // 2
    upper = y1 + int((y2 - y1) * .28)
    lower = y1 + int((y2 - y1) * .68)
    start, end = (upper, lower) if toward_start else (lower, upper)
    return x, start, x, end


def swipe(gesture):
    adb('shell', 'input', 'swipe', *(str(value) for value in gesture), '650')


class ScrollSearch:
    """Search the real scroll viewport, including content above an initial offset."""
    def __init__(self):
        self.toward_start = True
        self.last = None
        self.stalled = 0

    def step(self, tree):
        viewport = scroll_viewport(tree)
        if viewport is None:
            return None
        # The same labels can stay visible during a partial scroll.
        fingerprint = viewport_labels(viewport[-1])
        if fingerprint == self.last:
            self.stalled += 1
        else:
            self.stalled = 0
        self.last = fingerprint
        if self.stalled >= 2:
            self.toward_start = not self.toward_start
            self.stalled = 0
        return scroll_gesture(viewport, self.toward_start)


def assert_browser_menu_scrolls():
    """Exercise both directions on the compact emulator and require the menu to stay open."""
    wait_label(('Close menu',), timeout=15)
    tree = screen()
    menu = browser_menu(tree)
    ids = tuple(n.get('resource-id') for n in tree.iter('node') if n.get('resource-id'))
    print(f'Browser menu accessibility IDs: {ids}', flush=True)
    assert menu is not None, 'Integrated SHIVA fixed menu not opened; wrong native menu route or missing marker'
    print(f'PASS: integrated SHIVA browser menu opened ({menu.get("resource-id")})', flush=True)
    viewport = scroll_viewport(menu)
    assert viewport is not None, 'Browser menu content has no scrollable viewport'
    moved = set()
    # Start towards later rows, then reverse, then check later rows again.
    # This exercises both directions even if the opening position is a boundary.
    for toward_start in (False, True, False):
        before = viewport_labels(viewport[-1])
        gesture = scroll_gesture(viewport, toward_start)
        direction = 'start' if toward_start else 'end'
        print(f'Menu scroll toward {direction}: {gesture}; visible before: {before}', flush=True)
        swipe(gesture)
        tree = screen()
        menu = browser_menu(tree)
        if menu is None:
            print(f'Menu missing; visible after: {viewport_labels(tree)}', flush=True)
            raise AssertionError(f'Integrated SHIVA menu closed after scrolling toward {direction}')
        viewport = scroll_viewport(menu)
        assert viewport is not None, 'Browser menu lost its scrollable viewport after scrolling'
        after = viewport_labels(viewport[-1])
        print(f'Menu scroll toward {direction}; visible after: {after}', flush=True)
        if after != before:
            moved.add(toward_start)
    assert moved == {True, False}, 'Browser menu did not scroll in both directions'


def visible_bounds(node):
    if node.get('enabled') == 'false' or node.get('visible-to-user') == 'false':
        return None
    match = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
    if not match:
        return None
    x1, y1, x2, y2 = map(int, match.groups())
    return (x1, y1, x2, y2) if x2 > x1 and y2 > y1 else None


def gallery_grid(tree):
    """Recognize the app-owned gallery, not an arbitrary GridView or web page."""
    if not any(n.get('package') == PACKAGE and n.get('content-desc') == 'Opțiuni galerie'
               for n in tree.iter('node')):
        return None
    grids = [n for n in tree.iter('node') if n.get('package') == PACKAGE
             and n.get('class') == 'android.widget.GridView' and visible_bounds(n)]
    return grids[0] if len(grids) == 1 else None


def gallery_preview_point(grid, names):
    """Use the exact named card's thumbnail, never a sibling or a fixed coordinate."""
    normalized = {name.casefold() for name in names}
    matched_cards = 0
    matches = []
    viewport = visible_bounds(grid)
    if not viewport:
        return None
    for card in grid.findall('node'):
        if card.get('package') != PACKAGE or not visible_bounds(card):
            continue
        labels = [n for n in card.findall('node') if n.get('package') == PACKAGE
                  and n.get('text', '').strip().casefold() in normalized
                  and visible_bounds(n)]
        if len(labels) != 1:
            continue
        matched_cards += 1
        previews = [n for n in card.iter('node') if n.get('package') == PACKAGE
                    and n.get('class') == 'android.widget.ImageView' and visible_bounds(n)]
        if len(previews) != 1:
            continue
        x1, y1, x2, y2 = visible_bounds(previews[0])
        vx1, vy1, vx2, vy2 = viewport
        # Reject a clipped-out preview instead of tapping an adjacent card.
        x1, y1, x2, y2 = max(x1,vx1), max(y1,vy1), min(x2,vx2), min(y2,vy2)
        if x2 - x1 >= 24 and y2 - y1 >= 24:
            matches.append(((x1+x2)//2, (y1+y2)//2))
    return matches[0] if matched_cards == 1 and len(matches) == 1 else None


def gallery_open_diagnostics():
    # The runner has a disposable profile with only synthetic media and local URLs.
    for args in (('shell', 'dumpsys', 'activity', 'activities'), ('logcat', '-b', 'crash', '-d', '-t', '80')):
        try:
            output = adb(*args, check=False, timeout=15)
            if args[0] == 'shell':
                output = '\n'.join(line for line in output.splitlines()
                                   if any(k in line for k in ('topResumedActivity', 'mResumedActivity', 'LocalPlayerActivity', 'GalleryActivity')))
            print('Gallery open diagnostic: ' + ' '.join(args) + '\n' + output[-12000:], flush=True)
        except (OSError, subprocess.SubprocessError) as err:
            print('Could not read gallery diagnostic: ' + str(err), flush=True)


def open_visible_gallery_card(names, point, *, timeout=45):
    """Tap stable thumbnail bounds; require the actual local-player transition.

    One bounded second tap is allowed only if the same exact gallery card remains.
    An unexpected screen, system ANR, or a player that cannot be opened is a failure.
    """
    assert PACKAGE == 'org.shiva.video.browserpreview'
    assert os.environ.get('ANDROID_SERIAL') == 'emulator-5554'
    deadline = time.monotonic() + timeout
    taps = 0
    candidate = point
    stable = False
    while time.monotonic() < deadline:
        time.sleep(.5)
        try:
            tree = screen()
        except (ET.ParseError, subprocess.SubprocessError):
            stable = False
            continue
        if system_anr_title(tree):
            gallery_open_diagnostics()
            raise AssertionError('System ANR while opening gallery card: ' + system_anr_title(tree))
        grid = gallery_grid(tree)
        if grid is None:
            owned = [n for n in tree.iter('node') if n.get('package') == PACKAGE]
            labels = {(n.get('text') or '').strip().casefold() for n in owned if visible_bounds(n)}
            # Name in the player title AND a real player action, not the gallery card.
            if (taps and labels.intersection(name.casefold() for name in names)
                    and labels.intersection({'editează', 'mp3', 'zoom −', 'viteză'})):
                print('PASS: opened the exact local gallery item in the real player', flush=True)
                return
            # May be a brief activity transition; never tap an unidentified screen.
            candidate, stable = None, False
            continue
        actual = gallery_preview_point(grid, names)
        if actual is None or actual != candidate:
            candidate, stable = actual, False
            continue
        if not stable:
            stable = True
            continue
        if taps < 2:
            print(f'Opening exact gallery card {names!r} using thumbnail at {actual} (tap {taps+1}/2)', flush=True)
            taps += 1
            try:
                tap(actual)
            except subprocess.SubprocessError as err:
                gallery_open_diagnostics()
                raise AssertionError('Gallery input command failed') from err
            stable = False
            candidate = None
            # Do not tap another control during the native activity transition.
            time.sleep(2)
    gallery_open_diagnostics()
    raise AssertionError('Exact gallery card did not open its local player: ' + ', '.join(names))


def scroll_to_label(names, *, in_browser_menu=False, timeout=40):
    """Select an exact visible label, searching in both scroll directions."""
    deadline = time.monotonic() + timeout
    search = ScrollSearch()
    menu_opened = False
    while time.monotonic() < deadline:
        try:
            tree = screen()
            if in_browser_menu:
                tree = browser_menu(tree)
                if tree is None:
                    if menu_opened:
                        raise AssertionError('Integrated SHIVA menu closed while searching for: ' + ', '.join(names))
                    time.sleep(.5)
                    continue
                menu_opened = True
            grid = gallery_grid(tree) if not in_browser_menu and PACKAGE == 'org.shiva.video.browserpreview' else None
            if grid is not None:
                point = gallery_preview_point(grid, names)
                if point:
                    open_visible_gallery_card(names, point)
                    return
            else:
                point = target(tree, names)
                if point:
                    tap(point)
                    return
            gesture = search.step(tree)
            if gesture:
                swipe(gesture)
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(.5)
    raise AssertionError('Menu label not found after bidirectional scrolling: ' + ', '.join(names))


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
