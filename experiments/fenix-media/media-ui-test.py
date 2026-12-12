#!/usr/bin/env python3
"""Disposable Fenix emulator: native menu, before-play selector, actual authenticated file."""
import hashlib
import importlib.util
import os
from pathlib import Path
import time
import xml.etree.ElementTree as ET
spec=importlib.util.spec_from_file_location('runtime',Path(__file__).parent.parent/'fenix-runtime/android-test.py')
runtime=importlib.util.module_from_spec(spec);spec.loader.exec_module(runtime)
assert runtime.PACKAGE=='org.shiva.video.browserpreview'
assert os.environ.get('ANDROID_SERIAL')=='emulator-5554'
work=Path(os.environ['RUNNER_TEMP'])/'fenix-runtime'
events=work/'events.jsonl'
try:
    # The player is attached after six seconds and its declared file has no extension.
    delayed_mark = len(runtime.events(events))
    runtime.navigate('/selector-late')
    runtime.wait_label(('Delayed selector fixture',), timeout=70)
    runtime.wait_label(('Video detectat · 2160p',), timeout=45)
    assert not any(e['route'] == '/media/selector-late' for e in runtime.events(events)[delayed_mark:]), 'Delayed metadata scan fetched media'
    print('PASS: delayed typed direct source detected without playback or transfer', flush=True)
    runtime.navigate('/selector')
    runtime.wait_label(('Selector fixture active',), timeout=70)
    mark=len(runtime.events(events))
    runtime.wait_label(('Video detectat · 2160p',), timeout=30)
    assert not any(e['route'].startswith('/media/selector-') for e in runtime.events(events)[mark:]), 'Automatic summary unexpectedly requested media'
    runtime.wait_label(('Rezoluții video SHIVA', 'Video detectat · 2160p'), timeout=30)
    runtime.wait_label(('Transferuri SHIVA',), timeout=15)
    runtime.wait_label(('Galerie SHIVA',), timeout=15)
    runtime.wait_label(('Caută imagini SHIVA',), timeout=15)
    print('PASS: SHIVA commands visible in main browser toolbar', flush=True)
    runtime.wait_label(('Transferuri SHIVA',), press=True, timeout=15)
    runtime.wait_label(('Transferuri multimedia SHIVA',), press=True, timeout=30)
    runtime.wait_label(('Diagnostic / Error log',), timeout=30)
    runtime.adb('shell', 'input', 'keyevent', '4')
    runtime.wait_label(('Transferuri multimedia SHIVA',), timeout=30)
    runtime.adb('shell', 'input', 'keyevent', '4')
    runtime.wait_label(('Selector fixture active',), timeout=30)
    print('PASS: main SHIVA shortcut opens native downloads with multimedia queue access', flush=True)
    runtime.wait_label(('Open menu','Menu','More options','Open menu button'),press=True,timeout=40)
    runtime.assert_browser_menu_scrolls()
    print('PASS: browser menu scrolls without closing on the compact emulator', flush=True)
    runtime.adb('shell', 'input', 'keyevent', '4')
    runtime.wait_label(('Selector fixture active',), timeout=15)
    assert runtime.browser_menu(runtime.screen()) is None, 'Explicit Back did not close the browser menu'
    runtime.wait_label(('Open menu','Menu','More options','Open menu button'),press=True,timeout=40)
    runtime.scroll_to_label(('Rezoluții video SHIVA',), in_browser_menu=True, timeout=40)
    runtime.wait_label(('2160p · maxim declarat',),timeout=45)
    tree=runtime.screen()
    high=runtime.target(tree,('2160p · maxim declarat',));low=runtime.target(tree,('480p',))
    assert high and low and high[1]<low[1], 'All declared qualities must appear highest first before Play'
    assert not any(e['route'].startswith('/media/selector-') for e in runtime.events(events)[mark:]), 'Scan unexpectedly downloaded media'
    assert not runtime.target(tree, ('Descarcă sursa previzualizată',)), 'Download offered before source preview'
    runtime.tap(high)
    runtime.wait_label(('Previzualizare disponibilă · 2160p',),timeout=45)
    download_mark=len(runtime.events(events))
    runtime.wait_label(('Descarcă sursa previzualizată',),press=True,timeout=20)
    runtime.FILE='shiva-selector-2160.mp4'
    runtime.await_download(hashlib.sha256((work/'media/video-2160.mp4').read_bytes()).digest(),work)
    runtime.await_event(events,'/media/selector-2160.mp4',True,after=download_mark)
    assert not any(e['route']=='/media/selector-480.mp4' for e in runtime.events(events)[mark:]), 'Wrong resolution downloaded'
    print('PASS: native SHIVA menu lists maximum quality before playback, requires a decoded preview and downloads exact authenticated bytes',flush=True)
    # Return to the ordinary signed-in page for the following migration/lock checks.
    runtime.navigate('/watch');runtime.wait_label(('Fixture session active',),timeout=60)
    menu_button = ('Open menu', 'Menu', 'More options', 'Open menu button')
    runtime.wait_label(menu_button, press=True, timeout=40)
    runtime.scroll_to_label(('Smart Link SHIVA · Dezactivat',), in_browser_menu=True)
    runtime.wait_label(('Smart Link este dezactivat.',), timeout=15)
    runtime.wait_label(('Activează',), press=True, timeout=15)
    runtime.wait_label(('Deschide un link scurtat acceptat în tabul curent.',), timeout=15)
    runtime.wait_label(('Închide',), press=True, timeout=15)
    runtime.adb('shell', 'am', 'force-stop', runtime.PACKAGE)
    runtime.navigate('/short-link-demo')
    runtime.wait_label(('Smart Link fixture active',), timeout=60)
    runtime.wait_label(menu_button, press=True, timeout=40)
    runtime.scroll_to_label(('Smart Link SHIVA · Activat',), in_browser_menu=True)
    runtime.wait_label(('Smart Link fixture\nFinalizează verificarea CAPTCHA pe pagina serviciului.',), timeout=20)
    runtime.wait_label(('Dezactivează',), press=True, timeout=15)
    runtime.wait_label(('Smart Link fixture active',), timeout=20)
    runtime.navigate('/watch')
    runtime.wait_label(('Fixture session active',), timeout=60)
    print('PASS: native Smart Link opt-in persisted and reported the visible fixture verification', flush=True)
except Exception:
    try: (work/'failure-ui.xml').write_text(ET.tostring(runtime.screen(),encoding='unicode'))
    except Exception: pass
    raise
