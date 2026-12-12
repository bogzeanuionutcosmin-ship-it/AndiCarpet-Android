package org.shiva.video

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Explicit media actions and bounded, read-only availability metadata. */
object ShivaMediaBridge {
    private const val ID = "shiva-media@shiva.invalid"
    private const val CHANNEL = "shiva_media"
    private val main = Handler(Looper.getMainLooper())
    private var mediaExtension: WebExtension? = null
    private data class Request(val id: String, val connection: Port, val receive: (JSONObject?) -> Unit)

    private var pending: Request? = null
    private var metadataPending: Request? = null
    data class MediaSummary(val players: Int, val videos: Int, val highest: Int, val streams: Int)
    private var installed = false

    fun install(engine: Engine) {
        if (installed) return
        installed = true
        engine.installBuiltInWebExtension(ID, "resource://android/assets/shiva-media/", onSuccess = { extension ->
            mediaExtension = extension
            extension.registerBackgroundMessageHandler(CHANNEL, object : MessageHandler {
                override fun onPortConnected(port: Port) {
                    main.post { discardStaleRequest(extension) }
                }

                override fun onPortDisconnected(port: Port) {
                    main.post { discardStaleRequest(extension) }
                }

                override fun onPortMessage(message: Any, port: Port) {
                    main.post {
                        if (message !is JSONObject) return@post
                        val id = message.optString("id")
                        val metadata = metadataPending?.takeIf { it.id == id }
                        val request = metadata ?: pending ?: return@post
                        // GeckoWebExtension creates a fresh GeckoPort wrapper for each callback.
                        // The registered extension's current background port is the stable reference.
                        if (mediaExtension !== extension || port.name() != CHANNEL || port.engineSession != null ||
                            extension.getConnectedPort(CHANNEL) !== request.connection ||
                            message.optString("id") != request.id
                        ) return@post
                        if (metadata != null) metadataPending = null else pending = null
                        request.receive(message)
                    }
                }
            })
        }, onError = { main.post { installed = false; mediaExtension = null } })
    }

    private fun discardStaleRequest(extension: WebExtension) {
        if (mediaExtension !== extension) return
        val connection = extension.getConnectedPort(CHANNEL)
        pending?.let { request ->
            if (connection !== request.connection) {
                pending = null
                request.receive(null)
            }
        }
        metadataPending?.let { request ->
            if (connection !== request.connection) {
                metadataPending = null
                request.receive(null)
            }
        }
    }

    fun eligible(context: Context, url: String?): Boolean {
        if (url == null || ShivaAppProtection.enabled(context)) return false
        if (url == "http://127.0.0.1:18080/watch" || url == "http://127.0.0.1:18080/second" || url == "http://127.0.0.1:18080/selector" ||
            url == "http://127.0.0.1:18080/selector-late") return true
        return BrowserSession.safeUrl(url) && !BrowserAuthentication.sensitive(url)
    }

    fun summaryEligible(context: Context, page: String): Boolean =
        eligible(context, page) || (page == "http://127.0.0.1:18080/streams-hls" &&
            !ShivaAppProtection.enabled(context))

    fun requestSummary(context: Context, page: String, receive: (MediaSummary?) -> Unit) {
        if (!summaryEligible(context, page)) {
            receive(null)
            return
        }
        val connection = mediaExtension?.getConnectedPort(CHANNEL)
        if (connection == null || metadataPending != null || pending != null) {
            receive(null)
            return
        }
        val request = Request(UUID.randomUUID().toString(), connection) { reply ->
            val summary = reply?.optJSONObject("summary")
            val players = summary?.optInt("players", -1) ?: -1
            val videos = summary?.optInt("videos", -1) ?: -1
            val highest = summary?.optInt("highest", -1) ?: -1
            val streams = summary?.optInt("streams", -1) ?: -1
            val valid = players in 0..16 && videos in 0..players && streams in 0..8 &&
                (streams == 0 || players > 0) && (highest == 0 || (highest in 144..8640 && videos > 0))
            receive(if (valid) MediaSummary(players, videos, highest, streams) else null)
        }
        metadataPending = request
        try {
            connection.postMessage(JSONObject().put("action", "summary").put("id", request.id).put("page", page))
        } catch (_: RuntimeException) {
            metadataPending = null
            request.receive(null)
            return
        }
        main.postDelayed({
            if (metadataPending === request) {
                metadataPending = null
                request.receive(null)
            }
        }, 4_000)
    }

    fun request(context: Context, page: String) {
        if (!eligible(context, page)) return
        send("scan", page) { response ->
            val count = response?.optInt("count", 0) ?: 0
            if (response == null) toast(context, "Selectorul video nu este disponibil.")
            else if (count == 0) toast(context, "Nu există o sursă video directă compatibilă detectată. Verifică și Fluxuri video SHIVA.")
        }
    }

    fun requestShortLinkStatus(context: Context, page: String, receive: (JSONObject?) -> Unit) {
        if (!ShivaSmartLink.enabled(context) || ShivaSmartLink.providerLabel(context, page) == null) {
            receive(null)
            return
        }
        send("short-link-status", page) { receive(it?.optJSONObject("status")) }
    }

    fun requestManifests(page: String, receive: (JSONArray?) -> Unit) {
        if ((!BrowserSession.safeUrl(page) && !ShivaGeckoConnection.isPreviewFixture(page)) ||
            BrowserAuthentication.sensitive(page)) {
            receive(null)
            return
        }
        send("manifests", page) { receive(it?.optJSONArray("sources")) }
    }

    fun requestOriginalImage(page: String, image: String, receive: (JSONObject?) -> Unit) {
        if (!BrowserSession.safeUrl(page) || BrowserAuthentication.sensitive(page) || !BrowserSession.safeUrl(image)) {
            receive(null)
            return
        }
        send("original-image", page, image) { receive(it?.optJSONObject("image")) }
    }

    private fun send(action: String, page: String, image: String? = null, receive: (JSONObject?) -> Unit) {
        val connection = mediaExtension?.getConnectedPort(CHANNEL)
        if (connection == null || pending != null) {
            receive(null)
            return
        }
        val request = Request(UUID.randomUUID().toString(), connection, receive)
        pending = request
        try {
            connection.postMessage(JSONObject().put("action", action).put("id", request.id).put("page", page)
                .putOpt("image", image))
        } catch (_: RuntimeException) {
            pending = null
            receive(null)
            return
        }
        main.postDelayed({
            if (pending === request) {
                pending = null
                receive(null)
            }
        }, 12_000)
    }

    private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
