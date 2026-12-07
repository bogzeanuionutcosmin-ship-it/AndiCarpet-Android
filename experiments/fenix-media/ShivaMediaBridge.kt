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

/** Explicit browser-menu action; only a count returns from the browser extension. */
object ShivaMediaBridge {
    private const val ID = "shiva-media@shiva.invalid"
    private const val CHANNEL = "shiva_media"
    private val main = Handler(Looper.getMainLooper())
    private var connectedPort: Port? = null
    private var pending: String? = null
    private var installed = false

    fun install(engine: Engine, context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        engine.installBuiltInWebExtension(ID, "resource://android/assets/shiva-media/", onSuccess = { extension ->
            extension.registerBackgroundMessageHandler(CHANNEL, object : MessageHandler {
                override fun onPortConnected(port: Port) { main.post { connectedPort = port } }
                override fun onPortDisconnected(port: Port) { main.post { if (connectedPort === port) { connectedPort = null; pending = null } } }
                override fun onPortMessage(message: Any, port: Port) {
                    main.post {
                        if (connectedPort !== port || message !is JSONObject || pending == null || message.optString("id") != pending) return@post
                        pending = null
                        val count = message.optInt("count", 0).coerceIn(0, 256)
                        if (count == 0) toast(app, "Nu am găsit fișiere video directe declarate pe această pagină.")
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
        val connection = connectedPort ?: run { toast(context, "Selectorul se inițializează. Încearcă din nou."); return }
        val id = UUID.randomUUID().toString()
        pending = id
        try {
            connection.postMessage(JSONObject().put("action", "scan").put("id", id).put("page", page))
        } catch (_: RuntimeException) {
            pending = null
            toast(context, "Selectorul video nu este disponibil.")
            return
        }
        main.postDelayed({ if (pending == id) { pending = null; toast(context.applicationContext, "Selectorul video nu a răspuns.") } }, 12000)
    }

    private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
