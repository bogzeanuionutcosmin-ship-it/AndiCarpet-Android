#!/usr/bin/env python3
"""Retain retriable native failed HTTP(S) downloads even when Android removed their partial file."""
from pathlib import Path
import subprocess
import sys

REVISION = '33d569888c777e03a147c8318550602589eca55d'
TARGET = Path('mobile/android/android-components/components/feature/downloads/src/main/java/mozilla/components/feature/downloads/DownloadMiddleware.kt')
OLD = '''        downloadStorage.getDownloadsList().forEach { download ->
            if (
                !downloadFileUtils.fileExists(
                    directoryPath = download.directoryPath,
                    fileName = download.fileName,
                ) && download.status != DownloadState.Status.DOWNLOADING
            ) {'''
NEW = '''        downloadStorage.getDownloadsList().forEach { download ->
            // SHIVA: the URL belongs to an existing, ordinary failed download.
            // No partial file is necessary for an explicit user-initiated retry.
            // Never restore private, data: or blob: download sources this way.
            val keepFailedSource =
                download.status == FAILED && !download.private &&
                    (download.url.startsWith("https://", ignoreCase = true) ||
                        download.url.startsWith("http://", ignoreCase = true))
            if (
                !downloadFileUtils.fileExists(
                    directoryPath = download.directoryPath,
                    fileName = download.fileName,
                ) && download.status != DownloadState.Status.DOWNLOADING && !keepFailedSource
            ) {'''

def patch(root):
    target = root / TARGET
    source = target.read_text()
    if source.count(OLD) != 1 or NEW in source:
        raise ValueError('Unexpected pinned Fenix download restoration context')
    # Preserve the upstream private-download exclusion and explicit retry gate.
    if 'else if (!store.state.downloads.containsKey(download.id) && !download.private)' not in source:
        raise ValueError('Missing private download guard')
    if 'download.status !in arrayOf(COMPLETED, CANCELLED, FAILED)' not in source:
        raise ValueError('Missing explicit failed-download retry guard')
    target.write_text(source.replace(OLD, NEW, 1))

if __name__ == '__main__':
    root = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True).strip() != REVISION:
        raise ValueError('Unexpected upstream source revision')
    patch(root)
    print('SHIVA native retry source restoration enabled (regular HTTP(S) failures only).')
