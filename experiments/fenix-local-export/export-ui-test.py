#!/usr/bin/env python3
"""Real browser download -> app-owned gallery -> trim/compress and genuine MP3 conversion."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

spec=importlib.util.spec_from_file_location('runtime',Path(__file__).parent.parent/'fenix-runtime/android-test.py')
runtime=importlib.util.module_from_spec(spec);spec.loader.exec_module(runtime)
assert runtime.PACKAGE=='org.shiva.video.browserpreview'
assert os.environ.get('ANDROID_SERIAL')=='emulator-5554'
work=Path(os.environ['RUNNER_TEMP'])/'fenix-runtime'
name='shiva-export-source.mp4'
directory='/sdcard/Download/SHIVA'

def file_info(path):
    return json.loads(subprocess.check_output(['ffprobe','-v','error','-show_streams','-show_format','-of','json',str(path)],text=True))

def await_completed(kind):
    title=name+' · '+kind
    deadline=time.monotonic()+120
    while time.monotonic()<deadline:
        tree=runtime.screen()
        for row in tree.iter('node'):
            labels={n.get('text','') for n in row.findall('node')}
            if title in labels:
                if 'Finalizat' in labels:return
                if 'Eșuat' in labels or 'Anulat' in labels:
                    raise AssertionError('Export failed: '+str(labels))
        time.sleep(1)
    raise AssertionError('Export did not finish: '+title)

def await_export(extension):
    deadline=time.monotonic()+120
    pattern=re.compile(r'shiva-export-source_[a-f0-9]{8}\.'+extension+'$')
    while time.monotonic()<deadline:
        # Only the synthetic files created in this disposable emulator.
        listing=runtime.adb('shell','ls','-1',directory,check=False)
        for file in listing.splitlines():
            if not pattern.fullmatch(file):continue
            local=work/file
            result=subprocess.run(['adb','pull',directory+'/'+file,str(local)],capture_output=True,timeout=20)
            if result.returncode==0 and local.is_file():
                try: return file_info(local)
                except subprocess.CalledProcessError: pass
        time.sleep(1)
    raise AssertionError('No valid local '+extension+' export was produced')

def set_end(value):
    tree=runtime.screen()
    edits=[n for n in tree.iter('node') if n.get('class')=='android.widget.EditText']
    assert len(edits)>=2,'Expected start and end editor inputs'
    target=edits[1]
    bounds=re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]',target.get('bounds',''))
    assert bounds,'End input not visible'
    x1,y1,x2,y2=map(int,bounds.groups())
    runtime.tap(((x1+x2)//2,(y1+y2)//2))
    runtime.adb('shell','input','keyevent','123')
    for _ in range(len(target.get('text',''))):runtime.adb('shell','input','keyevent','67')
    runtime.adb('shell','input','text',value)
    if 'mInputShown=true' in runtime.adb('shell','dumpsys','input_method'):
        runtime.adb('shell','input','keyevent','4')
    assert any(n.get('class')=='android.widget.EditText' and n.get('text')==value
               for n in runtime.screen().iter('node')), 'Trim end was not entered'

try:
    runtime.navigate('/export-page')
    runtime.wait_label(('Export fixture active',),timeout=65)
    runtime.wait_label(('Download export fixture',),press=True,timeout=20)
    original_hash=hashlib.sha256((work/'media/video-export.mp4').read_bytes()).digest()
    runtime.FILE=name
    runtime.await_download(original_hash,work)
    runtime.navigate('/watch');runtime.wait_label(('Fixture session active',),timeout=50)
    runtime.wait_label(('Open menu','Menu','More options','Open menu button'),press=True,timeout=40)
    runtime.scroll_to_label(('Galerie SHIVA',), in_browser_menu=True,timeout=50)
    # This file came from Gecko's native download service, not a seeded catalog.
    runtime.scroll_to_label((name,),timeout=60)
    runtime.wait_label(('Editează',),press=True,timeout=40)
    set_end('1.2')
    runtime.wait_label(('Păstrează dimensiunile',),press=True,timeout=20)
    runtime.wait_label(('Comprimă la max. 480p',),press=True,timeout=20)
    runtime.wait_label(('Exportă',),press=True,timeout=20)
    runtime.wait_label(('Vezi exporturile',),press=True,timeout=20)
    await_completed('Export MP4')
    video=await_export('mp4')
    stream=next(s for s in video['streams'] if s['codec_type']=='video')
    assert stream['codec_name']=='h264' and int(stream['height'])<=480,stream
    duration=float(video['format']['duration'])
    assert .7<=duration<=1.6,duration
    print('PASS: native gallery automatically includes browser download; real H.264 trimmed and compressed export',flush=True)
    runtime.adb('shell','input','keyevent','4')
    runtime.wait_label(('MP3',),press=True,timeout=30)
    runtime.wait_label(('Exportă',),press=True,timeout=20)
    runtime.wait_label(('Vezi exporturile',),press=True,timeout=20)
    await_completed('MP3')
    audio=await_export('mp3')
    assert any(s.get('codec_name')=='mp3' for s in audio['streams']),audio
    assert float(audio['format']['duration'])>=1.5,audio
    # The original bytes must still be identical after both conversions.
    runtime.await_download(original_hash,work)
    print('PASS: real pinned-Shine MPEG Layer III file, original source SHA-256 unchanged',flush=True)
    for _ in range(3):runtime.adb('shell','input','keyevent','4')
    runtime.navigate('/watch');runtime.wait_label(('Fixture session active',),timeout=60)
except Exception:
    try:(work/'failure-ui.xml').write_text(ET.tostring(runtime.screen(),encoding='unicode'))
    except Exception:pass
    raise
