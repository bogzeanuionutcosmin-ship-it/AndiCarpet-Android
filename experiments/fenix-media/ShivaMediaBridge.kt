package org.shiva.video

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import org.json.JSONObject
import java.util.UUID

/** Explicit browser-menu actions with bounded replies from the packaged extension. */
object ShivaMediaBridge {
    private const val ID = "shiva-media@shiva.invalid"
    private const val CHANNEL = "shiva_media"
    private val main = Handler(Looper.getMainLooper())
    private var connectedPort: Port? = null
    private data class Request(val id: String, val receive: (JSONObject?) -> Unit)

    private var pending: Request? = null
    private var installed = false

    fun install(engine: Engine) {
        if (installed) return
        installed = true
        engine.installBuiltInWebExtension(ID, "resource://android/assets/shiva-media/", onSuccess = { extension ->
            extension.registerBackgroundMessageHandler(CHANNEL, object : MessageHandler {
                override fun onPortConnected(port: Port) { main.post { connectedPort = port } }
                override fun onPortDisconnected(port: Port) {
                    main.post {
                        if (connectedPort === port) {
                            connectedPort = null
                            val request = pending
                            pending = null
                            request?.receive?.invoke(null)
                        }
                    }
                }
                override fun onPortMessage(message: Any, port: Port) {
                    main.post {
                        val request = pending ?: return@post
                        if (connectedPort !== port || message !is JSONObject || message.optString("id") != request.id) return@post
                        pending = null
                        request.receive(message)
                    }
                }
            })
        }, onError = { main.post { installed = false; connectedPort = null } })
    }

    fun eligible(context: Context, url: String?): Boolean {
        if (url == null || ShivaAppProtection.enabled(context)) return false
        if (url == "http://127.0.0.1:18080/watch" || url == "http://127.0.0.1:18080/second" || url == "http://127.0.0.1:18080/selector") return true
        return BrowserSession.safeUrl(url) && !BrowserAuthentication.sensitive(url)
    }

    fun request(context: Context, page: String) {
        if (!eligible(context, page)) return
        send("scan", page) { response ->
            val count = response?.optInt("count", 0) ?: 0
            if (response == null) toast(context, "Selectorul video nu este disponibil.")
            else if (count == 0) toast(context, "Nu am găsit fișiere video directe declarate pe această pagină.")
        }
    }

    fun requestShortLinkStatus(context: Context, page: String, receive: (JSONObject?) -> Unit) {
        if (!ShivaSmartLink.enabled(context) || ShivaSmartLink.providerLabel(context, page) == null) {
            receive(null)
            return
        }
        send("short-link-status", page) { receive(it?.optJSONObject("status")) }
    }

    private fun send(action: String, page: String, receive: (JSONObject?) -> Unit) {
        val connection = connectedPort
        if (connection == null || pending != null) {
            receive(null)
            return
        }
        val request = Request(UUID.randomUUID().toString(), receive)
        pending = request
        try {
            connection.postMessage(JSONObject().put("action", action).put("id", request.id).put("page", page))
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
