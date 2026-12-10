package org.shiva.video

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.net.URI
import java.util.Locale
import java.util.WeakHashMap
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import org.json.JSONArray
import org.json.JSONObject

/** Reuses the existing global switch and exact-host rules in the native browser. */
object ShivaBrowserFilters {
    private const val CHANNEL = "shiva_filters"
    private const val ID = "shiva-filters@shiva.invalid"
    private const val EXCEPTIONS = "ad_exceptions"
    private const val DESKTOP = "desktop"
    private val main = Handler(Looper.getMainLooper())
    private var extension: WebExtension? = null
    private var revision = 0L
    private var onApplied: (() -> Unit)? = null
    private val desktopSessions = WeakHashMap<EngineSession, Boolean>()

    private fun settings(context: Context) = context.getSharedPreferences("browser_settings", Context.MODE_PRIVATE)
    private fun sites(context: Context) = context.getSharedPreferences("site_options", Context.MODE_PRIVATE)
    private fun exceptions(context: Context) = sites(context).getStringSet(EXCEPTIONS, emptySet()).orEmpty()
    private fun enabled(context: Context) = settings(context).getBoolean("adblock", true)
    private fun host(url: String): String? = try {
        URI(url).host?.lowercase(Locale.ROOT)?.trimEnd('.')
    } catch (_: java.net.URISyntaxException) {
        null
    }

    fun install(context: Context, engine: Engine) {
        val application = context.applicationContext
        Thread({
            try {
                application.assets.open("shiva-filters/ad_hosts.txt").use { ads ->
                    application.assets.open("shiva-filters/popup_hosts.txt").use { popups ->
                        AdBlockRules.install(ads, popups)
                    }
                }
            } catch (_: java.io.IOException) {
                // The in-code host set is available if a packaged file cannot be read.
            }
        }, "shiva-filters-load").start()
        engine.installBuiltInWebExtension(ID, "resource://android/assets/shiva-filters/", onSuccess = { installed ->
            if (installed.isAllowedInPrivateBrowsing()) {
                connect(application, installed)
            } else {
                engine.setAllowedInPrivateBrowsing(installed, true,
                    onSuccess = { connect(application, it) }, onError = { connect(application, installed) })
            }
        }, onError = { main.post { extension = null } })
    }

    private fun connect(context: Context, installed: WebExtension) {
        extension = installed
        installed.registerBackgroundMessageHandler(CHANNEL, object : MessageHandler {
            override fun onPortConnected(port: Port) {
                main.post { publish(context) }
            }

            override fun onPortMessage(message: Any, port: Port) {
                main.post {
                    if (extension === installed && port.name() == CHANNEL && port.engineSession == null &&
                        message is JSONObject && message.optLong("revision") == revision
                    ) {
                        val action = onApplied
                        onApplied = null
                        action?.invoke()
                    }
                }
            }
        })
        publish(context)
    }

    fun blocksNavigation(context: Context, url: String, direct: Boolean, subframe: Boolean): Boolean {
        return !direct && !subframe && enabled(context) && AdBlockRules.blocksNavigation(host(url))
    }

    fun rememberDesktop(context: Context, session: EngineSession?, url: String, desktop: Boolean) {
        val site = host(url)?.takeIf { BrowserSession.safeUrl(url) } ?: return
        val preferences = sites(context)
        val hosts = preferences.getStringSet(DESKTOP, emptySet()).orEmpty().toMutableSet()
        if (desktop) hosts.add(site) else hosts.remove(site)
        preferences.edit().putStringSet(DESKTOP, hosts).apply()
        if (session != null) desktopSessions[session] = desktop
    }

    fun applyDesktop(context: Context, session: EngineSession, url: String) {
        val site = host(url)?.takeIf { BrowserSession.safeUrl(url) } ?: return
        val desired = site in sites(context).getStringSet(DESKTOP, emptySet()).orEmpty()
        val previous = desktopSessions[session] ?: false
        if (previous != desired) {
            desktopSessions[session] = desired
            // Gecko's normal mobile and desktop profiles control the user agent and viewport.
            session.toggleDesktopMode(desired, reload = false)
        }
    }

    fun open(activity: Activity, page: String, session: EngineSession?, isCurrent: () -> Boolean) {
        if (!ShivaAppProtection.authorized(activity) || !isCurrent()) return
        val site = host(page)?.takeIf { BrowserSession.safeUrl(page) }
        val isEnabled = enabled(activity)
        val isExcepted = site != null && site in exceptions(activity)
        val options = mutableListOf(if (isEnabled) "Oprește AdBlock" else "Pornește AdBlock")
        if (site != null) options += if (isExcepted) "Blochează reclame pe $site" else "Permite reclame pe $site"
        val builder = AlertDialog.Builder(activity).setTitle("AdBlock SHIVA")
            .setNegativeButton("Închide", null)
            .setItems(options.toTypedArray()) { _, index ->
                if (!ShivaAppProtection.authorized(activity) || !isCurrent()) return@setItems
                if (index == 0) {
                    settings(activity).edit().putBoolean("adblock", !isEnabled).apply()
                } else if (site != null) {
                    val next = exceptions(activity).toMutableSet()
                    if (isExcepted) next.remove(site) else next.add(site)
                    sites(activity).edit().putStringSet(EXCEPTIONS, next).apply()
                }
                val applied = {
                    if (isCurrent() && ShivaAppProtection.authorized(activity)) session?.reload()
                    Unit
                }
                if (!publish(activity, applied)) {
                    Toast.makeText(activity, "Setarea se va aplica la reconectarea filtrului.", Toast.LENGTH_SHORT).show()
                }
            }
        ShivaAppProtection.showLocalDialog(activity, builder)
    }

    private fun publish(context: Context, applied: (() -> Unit)? = null): Boolean {
        val port = extension?.getConnectedPort(CHANNEL) ?: return false
        val sent = ++revision
        onApplied = applied
        val config = JSONObject().put("revision", sent).put("enabled", enabled(context))
            .put("exceptions", JSONArray(exceptions(context).toList()))
        return try {
            port.postMessage(config)
            if (applied != null) main.postDelayed({
                if (revision == sent) onApplied = null
            }, 5_000L)
            true
        } catch (_: RuntimeException) {
            onApplied = null
            false
        }
    }
}
