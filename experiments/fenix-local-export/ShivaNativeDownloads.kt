package org.mozilla.fenix.shiva

import android.content.Context
import android.net.Uri
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.support.utils.DefaultDownloadFileUtils
import org.mozilla.fenix.ext.components

/** Import only completed, regular native downloads. Never expose source URLs or private history. */
object ShivaNativeDownloads {
    data class Media(val uri: Uri, val name: String, val mime: String, val size: Long)

    @JvmStatic
    fun completed(context: Context): List<Media> {
        val files = DefaultDownloadFileUtils(context)
        return context.components.core.store.state.downloads.values.mapNotNull { item ->
            if (item.private || item.status != DownloadState.Status.COMPLETED) return@mapNotNull null
            val name = item.fileName ?: return@mapNotNull null
            val uri = files.findDownloadFileUri(name, item.directoryPath) ?: return@mapNotNull null
            if (uri.scheme != "content") return@mapNotNull null
            val mime = context.contentResolver.getType(uri) ?: item.contentType ?: return@mapNotNull null
            if (!listOf("image/", "video/", "audio/").any { mime.startsWith(it) }) return@mapNotNull null
            val size = item.contentLength ?: item.currentBytesCopied
            Media(uri, name, mime, size.coerceAtLeast(0))
        }
    }
}
