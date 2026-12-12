package org.shiva.video

import android.app.Activity
import android.app.AlertDialog
import android.widget.Toast
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** Probe only explicitly declared manifests when requested from the selected tab. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
object ShivaStreamTools {
    private val probing = Mutex()
    private const val MAX_MANIFESTS = 8
    private data class Candidate(val player: Int, val url: String, val kind: String)
    private data class Option(val player: Int, val manifest: String, val variant: StreamManifest.Variant)

    fun downloadImage(activity: Activity, page: String, source: String, isCurrent: () -> Boolean) {
        val origin = MediaSelection.origin(page) ?: return
        if (!isCurrent() || !ShivaAppProtection.authorized(activity)) return
        ShivaMediaBridge.requestOriginalImage(page, source) { result ->
            if (!isCurrent() || !ShivaAppProtection.authorized(activity)) return@requestOriginalImage
            val url = result?.optString("url")?.takeIf(::eligibleMediaUrl) ?: source
            if (!eligibleMediaUrl(url)) return@requestOriginalImage
            val description = when {
                result?.optBoolean("explicit") == true -> "Pagina indică o sursă originală."
                result?.optBoolean("variant") == true -> "Varianta cu cea mai mare rezoluție declarată."
                else -> "Se folosește imaginea afișată. Rezoluția originală nu este confirmată."
            }
            val title = java.net.URI.create(url).path?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Imagine SHIVA"
            ShivaAppProtection.showLocalDialog(activity, AlertDialog.Builder(activity)
                .setTitle("Descarcă imaginea").setMessage(description).setNegativeButton("Anulează", null)
                .setPositiveButton("Descarcă") { _, _ ->
                    if (isCurrent() && ShivaAppProtection.authorized(activity)) {
                        val queued = StreamDownloads.get(activity).enqueueDirect(
                            url, "", origin, MediaDestination.safeName(title), "image/*", false, "", "", page,
                        )
                        toast(activity, if (queued) "Imagine adăugată." else "Imaginea este deja în coadă sau coada este plină.")
                    }
                })
        }
    }

    private fun eligibleMediaUrl(url: String): Boolean = (BrowserSession.safeUrl(url) || ShivaGeckoConnection.isPreviewFixture(url)) &&
        url.length <= 16_384 &&
        !BrowserAuthentication.sensitive(url) && !MediaSelection.advertising(url)

    /** A canonical page is only a hint; the explicit format check may still return no sources. */
    fun isPublicVideoPage(page: String): Boolean = YouTubeFormats.videoId(page) != null

    fun open(activity: Activity, page: String, isCurrent: () -> Boolean) {
        val owner = activity as? LifecycleOwner ?: return
        val origin = ShivaGeckoConnection.origin(page) ?: return
        if (!isCurrent() || !ShivaAppProtection.authorized(activity) || BrowserAuthentication.sensitive(page)) return
        val videoId = YouTubeFormats.videoId(page)
        if (videoId != null) {
            resolvePublicFormats(activity, owner, page, videoId, isCurrent)
            return
        }
        ShivaMediaBridge.requestManifests(page) { result ->
            if (!isCurrent() || !ShivaAppProtection.authorized(activity)) return@requestManifests
            val candidates = (0 until minOf(result?.length() ?: 0, MAX_MANIFESTS)).mapNotNull { index ->
                val value = result?.optJSONObject(index) ?: return@mapNotNull null
                val source = value.optString("url")
                val kind = value.optString("kind")
                if (!eligibleMediaUrl(source) || kind != "HLS" && kind != "DASH"
                ) return@mapNotNull null
                Candidate(value.optInt("player"), source, kind)
            }.distinctBy { it.url }
            if (candidates.isEmpty()) {
                toast(activity, "Pagina nu declară fluxuri HLS sau DASH compatibile.")
                return@requestManifests
            }
            owner.lifecycleScope.launch {
                if (!probing.tryLock()) return@launch
                try {
                    val options = withContext(Dispatchers.IO) {
                        val network = StreamNetwork("", origin)
                        candidates.flatMap { candidate ->
                            currentCoroutineContext().ensureActive()
                            try {
                                val manifest = network.manifest(candidate.url)
                                val variants = if (candidate.kind == "HLS") {
                                    StreamManifest.hls(manifest.url, manifest.text)
                                } else {
                                    StreamManifest.dash(manifest.url, manifest.text)
                                }
                                variants.take(36).map { Option(candidate.player, manifest.url, it) }
                            } catch (_: java.io.IOException) {
                                emptyList()
                            }
                        }.sortedWith { a, b ->
                            val group = a.player.compareTo(b.player)
                            if (group != 0) group else MediaSelection.compareQuality(
                                a.variant.width, a.variant.height, a.variant.bandwidth,
                                b.variant.width, b.variant.height, b.variant.bandwidth,
                            )
                        }
                    }
                    if (!visible(activity, owner, isCurrent)) return@launch
                    if (options.isEmpty()) {
                        toast(activity, "Fluxul este indisponibil, protejat sau incompatibil.")
                        return@launch
                    }
                    choose(activity, options.map {
                        "Video ${it.player} · ${it.variant.label} · ${quality(it.variant.height)}"
                    }) { index ->
                        if (!visible(activity, owner, isCurrent)) return@choose
                        val option = options[index]
                        val variant = option.variant
                        owner.lifecycleScope.launch previewLaunch@{
                            if (!clearForPreview(variant, origin)) {
                                if (visible(activity, owner, isCurrent)) {
                                    toast(activity, "Playlistul selectat este indisponibil, protejat sau incompatibil.")
                                }
                                return@previewLaunch
                            }
                            if (!visible(activity, owner, isCurrent)) return@previewLaunch
                            val previewUrl = if (variant.label == "DASH") option.manifest else variant.url
                            preview(activity, owner, previewUrl, variant.label, origin, null,
                                variant.width, variant.height, variant.bandwidth, isCurrent) { audio ->
                                StreamDownloads.get(activity).enqueue(variant, "", origin, audio, "", "", page)
                            }
                        }
                    }
                } finally {
                    probing.unlock()
                }
            }
        }
    }

    private suspend fun clearForPreview(variant: StreamManifest.Variant, origin: String): Boolean {
        if (variant.label != "HLS") return true
        val tracks = listOfNotNull(variant.url.takeIf { variant.video == null }, variant.audioUrl)
        if (tracks.isEmpty()) return true
        return withContext(Dispatchers.IO) {
            val network = StreamNetwork("", origin)
            tracks.all { url ->
                try {
                    val manifest = network.manifest(url)
                    val parsed = StreamManifest.hls(manifest.url, manifest.text)
                    parsed.singleOrNull()?.video != null
                } catch (_: java.io.IOException) {
                    false
                }
            }
        }
    }

    private fun resolvePublicFormats(
        activity: Activity,
        owner: LifecycleOwner,
        page: String,
        videoId: String,
        isCurrent: () -> Boolean,
    ) {
        owner.lifecycleScope.launch {
            if (!probing.tryLock()) return@launch
            try {
                val choices = withContext(Dispatchers.IO) { YouTubeEngine.resolve(activity.applicationContext, videoId) }
                if (!visible(activity, owner, isCurrent)) return@launch
                if (choices.isEmpty()) {
                    toast(activity, "Nu sunt disponibile formate publice compatibile.")
                    return@launch
                }
                choose(activity, choices.map { "${quality(it.video.height)} · ${it.ext}" }) { index ->
                    if (!visible(activity, owner, isCurrent)) return@choose
                    val choice = choices[index]
                    preview(activity, owner, choice.video.previewUrl, "DIRECT", null, choice.videoId,
                        choice.video.width, choice.video.height, 0, isCurrent) { audio ->
                        StreamDownloads.get(activity).enqueueYouTube(choice, audio, page)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (visible(activity, owner, isCurrent)) toast(activity, "Motorul a întâmpinat o eroare sau furnizorul a refuzat sursa.")
            } finally {
                probing.unlock()
            }
        }
    }

    private fun quality(height: Int) = if (height > 0) "${height}p" else "Rezoluție necunoscută"

    private fun choose(activity: Activity, labels: List<String>, preview: (Int) -> Unit) {
        var index = 0
        ShivaAppProtection.showLocalDialog(activity, AlertDialog.Builder(activity)
            .setTitle("Surse video SHIVA").setSingleChoiceItems(labels.toTypedArray(), index) { _, selected -> index = selected }
            .setNegativeButton("Anulează", null).setPositiveButton("Previzualizează") { _, _ -> preview(index) })
    }

    private fun preview(
        activity: Activity, owner: LifecycleOwner, url: String, kind: String, origin: String?, videoId: String?,
        width: Int, height: Int, bitrate: Long, isCurrent: () -> Boolean, enqueue: (Boolean) -> Boolean,
    ) {
        val player = MediaPreview(activity, url, kind, "", origin, "Previzualizare SHIVA", quality(height),
            videoId, width, height, bitrate, 0, { audio ->
                if (visible(activity, owner, isCurrent)) {
                    if (enqueue(audio)) toast(activity, "Descărcare adăugată.")
                    else toast(activity, "Transferul este deja în coadă sau coada este plină.")
                }
            }, null, null)
        val observer = object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                player.close()
                owner.lifecycle.removeObserver(this)
            }
        }
        player.onClose = { owner.lifecycle.removeObserver(observer) }
        owner.lifecycle.addObserver(observer)
        player.show()
    }

    private fun visible(activity: Activity, owner: LifecycleOwner, isCurrent: () -> Boolean): Boolean =
        owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            isCurrent() && ShivaAppProtection.authorized(activity)

    private fun toast(activity: Activity, message: String) = Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
}
