package org.shiva.video

import android.app.Activity
import android.content.Context
import android.util.Base64
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.concept.fetch.Request
import org.mozilla.fenix.ext.components

/** Stages a user-selected image for the local search panel. Provider consent happens in the panel. */
object ShivaBrowserImage {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_DATA_URL = (MAX_BYTES / 3 + 1) * 4 + 128
    private val imageTypes = setOf("jpeg", "png", "gif", "webp", "avif", "bmp", "heic", "heif")
    private val dataPrefix = Regex("^data:image/([a-z0-9]+);base64,", RegexOption.IGNORE_CASE)

    fun eligible(context: Context, page: String, image: String): Boolean {
        val fixture = context.packageName == "org.shiva.video.browserpreview" &&
            page == "http://127.0.0.1:18080/image-search" && dataType(image) != null
        return fixture || BrowserSession.safeUrl(page) && !BrowserAuthentication.sensitive(page) &&
            (BrowserSession.safeUrl(image) || dataType(image) != null)
    }

    fun open(activity: Activity, page: String, image: String, isCurrent: () -> Boolean) {
        val owner = activity as? LifecycleOwner ?: return
        if (!eligible(activity, page, image) || !ShivaAppProtection.authorized(activity) || !isCurrent()) return
        owner.lifecycleScope.launch {
            val directory = File(activity.cacheDir, ShivaImageSearchActivity.BROWSER_IMAGES)
            var file: File? = null
            try {
                withContext(Dispatchers.IO) {
                    if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Image cache unavailable")
                    val cutoff = System.currentTimeMillis() - 12 * 60 * 60 * 1000L
                    directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
                    val output = File.createTempFile("image-", ".cache", directory)
                    file = output
                    val prefix = dataType(image)
                    if (prefix == null) download(activity, page, image, output)
                    else {
                        val decoded = Base64.decode(image.substring(prefix.range.last + 1), Base64.NO_WRAP)
                        if (decoded.isEmpty() || decoded.size > MAX_BYTES) throw IOException("Image size unsupported")
                        output.writeBytes(decoded)
                    }
                }
                if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    isCurrent() && ShivaAppProtection.authorized(activity) &&
                    ShivaImageSearchActivity.openBrowserImage(activity, checkNotNull(file))
                ) file = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: IOException) {
                if (ShivaAppProtection.authorized(activity) && isCurrent()) {
                    Toast.makeText(activity, "Imaginea selectată nu a putut fi citită.", Toast.LENGTH_SHORT).show()
                }
            } catch (_: IllegalArgumentException) {
                if (ShivaAppProtection.authorized(activity) && isCurrent()) {
                    Toast.makeText(activity, "Format de imagine indisponibil.", Toast.LENGTH_SHORT).show()
                }
            } finally {
                file?.delete()
            }
        }
    }

    private fun dataType(image: String): MatchResult? {
        if (image.length > MAX_DATA_URL || !image.startsWith("data:", ignoreCase = true)) return null
        val match = dataPrefix.find(image) ?: return null
        return match.takeIf { it.groupValues[1].lowercase() in imageTypes }
    }

    private suspend fun download(activity: Activity, page: String, image: String, output: File) {
        val client = activity.components.core.client
        val source = MediaSelection.origin(page)
        val operation = currentCoroutineContext()
        var target = image
        repeat(5) {
            currentCoroutineContext().ensureActive()
            if (!BrowserSession.safeUrl(target) || BrowserAuthentication.sensitive(target)) {
                throw IOException("Image location rejected")
            }
            val sameOrigin = source != null && MediaSelection.origin(target) == source
            client.fetch(Request(
                url = target,
                redirect = Request.Redirect.MANUAL,
                cookiePolicy = if (sameOrigin) Request.CookiePolicy.INCLUDE else Request.CookiePolicy.OMIT,
                referrerUrl = if (sameOrigin) source else null,
                readTimeout = 12L to java.util.concurrent.TimeUnit.SECONDS,
            )).use { response ->
                if (response.status in setOf(301, 302, 303, 307, 308)) {
                    val next = response.headers["Location"] ?: throw IOException("Missing image location")
                    target = URI(target).resolve(next).toASCIIString()
                    return@repeat
                }
                val type = response.headers["Content-Type"]?.substringBefore(';')?.trim()?.lowercase()
                if (response.status != 200 || type == null || !type.startsWith("image/") ||
                    type.removePrefix("image/") !in imageTypes ||
                    (response.headers["Content-Length"]?.toLongOrNull() ?: 0) > MAX_BYTES
                ) throw IOException("Image response rejected")
                response.body.useStream { input ->
                    output.outputStream().buffered().use { result ->
                        val buffer = ByteArray(32 * 1024)
                        var count = 0
                        while (true) {
                            operation.ensureActive()
                            val bytes = input.read(buffer)
                            if (bytes < 0) break
                            count += bytes
                            if (count > MAX_BYTES) throw IOException("Image too large")
                            result.write(buffer, 0, bytes)
                        }
                        if (count == 0) throw IOException("Empty image")
                    }
                }
                return
            }
        }
        throw IOException("Too many image redirects")
    }
}
