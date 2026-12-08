#!/usr/bin/env python3
"""Retain failed HTTP(S) sources and explicitly restart the native service for Retry."""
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

SERVICE = TARGET.with_name('AbstractFetchDownloadService.kt')
SENDER = Path('mobile/android/fenix/app/src/main/java/org/mozilla/fenix/downloads/listscreen/middleware/BroadcastSender.kt')

SENDER_IMPORT_OLD = '''import android.content.Context
import android.content.Intent
import mozilla.components.feature.downloads.INTENT_EXTRA_DOWNLOAD_ID
import mozilla.components.support.base.log.logger.Logger'''
SENDER_IMPORT_NEW = '''import android.app.DownloadManager.EXTRA_DOWNLOAD_ID
import android.content.Context
import android.content.Intent
import mozilla.components.browser.state.state.content.DownloadState.Status.FAILED
import mozilla.components.feature.downloads.AbstractFetchDownloadService
import mozilla.components.feature.downloads.INTENT_EXTRA_DOWNLOAD_ID
import mozilla.components.support.base.log.logger.Logger
import org.mozilla.fenix.downloads.DownloadService
import org.mozilla.fenix.ext.components'''
SENDER_OLD = '''    override fun sendBroadcast(downloadId: String, action: String) {
        val intent ='''
SENDER_NEW = '''    override fun sendBroadcast(downloadId: String, action: String) {
        // SHIVA: the dynamic receiver and its job map may no longer exist after a restart.
        // Only an explicit visible Retry on an ordinary failed network download starts the service.
        if (action == AbstractFetchDownloadService.ACTION_TRY_AGAIN) {
            val download = context.components.core.store.state.downloads[downloadId]
            if (
                download != null && download.status == FAILED && !download.private &&
                    (download.url.startsWith("https://", ignoreCase = true) ||
                        download.url.startsWith("http://", ignoreCase = true))
            ) {
                val retryIntent = Intent(context, DownloadService::class.java).apply {
                    this.action = AbstractFetchDownloadService.ACTION_SHIVA_RETRY_HTTP
                    putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                }
                // This is a foreground UI action. The service promotes itself with its
                // normal download notification only once a valid job exists.
                try {
                    context.startService(retryIntent)
                } catch (e: IllegalStateException) {
                    logger.error("Could not start download retry service", e)
                }
                return
            }
        }
        val intent ='''
SERVICE_START_OLD = '''    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val download ='''
SERVICE_START_NEW = '''    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Explicit UI-only retry of a persisted failed HTTP(S) source, not a restored
        // or automatically redelivered download. Avoid any new foreground obligation
        // until we know the record is valid and there is a job to execute.
        if (intent?.action == ACTION_SHIVA_RETRY_HTTP) {
            val failed = intent.getStringExtra(EXTRA_DOWNLOAD_ID)?.let { store.state.downloads[it] }
            if (
                failed != null && failed.status == FAILED && !failed.private &&
                    (failed.url.startsWith("https://", ignoreCase = true) ||
                        failed.url.startsWith("http://", ignoreCase = true))
            ) {
                retryStoredHttpDownload(failed)
            } else if (downloadJobs.isEmpty()) {
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }

        val download ='''
SERVICE_METHOD_OLD = '''    @VisibleForTesting
    internal fun handleRemovePrivateDownloadIntent(download: DownloadState) {'''
SERVICE_METHOD_NEW = '''    private fun retryStoredHttpDownload(download: DownloadState) {
        val existing = downloadJobs[download.id]
        if (existing != null) {
            // Keep the upstream in-process retry semantics when its actual job survives.
            // Ignore duplicate clicks while the previous job is still active.
            if (getDownloadJobStatus(existing) != FAILED || existing.job?.isActive == true) return
            existing.state = existing.state.copy(response = null)
            if (
                !downloadFileUtils.fileExists(
                    directoryPath = download.directoryPath,
                    fileName = download.fileName,
                )
            ) {
                existing.currentBytesCopied = 0
                existing.state = existing.state.copy(currentBytesCopied = 0, etag = null)
            }
            broadcastReceiver.onReceive(
                context,
                Intent(ACTION_TRY_AGAIN).putExtra(INTENT_EXTRA_DOWNLOAD_ID, download.id),
            )
            setForegroundNotification()
            return
        }

        // A restored record has no live response or reliable partial byte count.
        // Start a fresh request via the regular native download service.
        handleDownloadIntent(
            download.copy(
                status = DOWNLOADING,
                currentBytesCopied = 0,
                response = null,
                etag = null,
            ),
        )
    }

    @VisibleForTesting
    internal fun handleRemovePrivateDownloadIntent(download: DownloadState) {'''
SERVICE_ACTION_OLD = '''        const val ACTION_TRY_AGAIN = "mozilla.components.feature.downloads.TRY_AGAIN"'''
SERVICE_ACTION_NEW = SERVICE_ACTION_OLD + '''
        const val ACTION_SHIVA_RETRY_HTTP = "org.shiva.downloads.RETRY_HTTP"'''

def replace_once(source, old, new, description):
    if source.count(old) != 1 or new in source:
        raise ValueError(f'Unexpected pinned Fenix {description} context')
    return source.replace(old, new, 1)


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
    # Validate every pinned anchor before writing any file.
    restored = replace_once(source, OLD, NEW, 'restoration')
    sender = root / SENDER
    sender_source = sender.read_text()
    sender_source = replace_once(sender_source, SENDER_IMPORT_OLD, SENDER_IMPORT_NEW, 'retry imports')
    sender_source = replace_once(sender_source, SENDER_OLD, SENDER_NEW, 'retry sender')
    service = root / SERVICE
    service_source = service.read_text()
    if 'val currentDownloadJobState = downloadJobs[downloadId] ?: return' not in service_source:
        raise ValueError('Missing upstream in-memory job lookup')
    service_source = replace_once(service_source, SERVICE_START_OLD, SERVICE_START_NEW, 'retry service start')
    service_source = replace_once(service_source, SERVICE_METHOD_OLD, SERVICE_METHOD_NEW, 'retry service method')
    service_source = replace_once(service_source, SERVICE_ACTION_OLD, SERVICE_ACTION_NEW, 'retry action')
    target.write_text(restored)
    sender.write_text(sender_source)
    service.write_text(service_source)

if __name__ == '__main__':
    root = Path(sys.argv[1]).resolve()
    if subprocess.check_output(['git', '-C', str(root), 'rev-parse', 'HEAD'], text=True).strip() != REVISION:
        raise ValueError('Unexpected upstream source revision')
    patch(root)
    print('SHIVA native failed-source restoration and explicit service retry enabled (regular HTTP(S) only).')
